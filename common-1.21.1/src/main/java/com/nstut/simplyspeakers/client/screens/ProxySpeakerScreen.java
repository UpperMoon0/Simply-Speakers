package com.nstut.simplyspeakers.client.screens;

import com.nstut.openui.api.Ui;
import com.nstut.openui.api.UIComponent;
import com.nstut.openui.api.VStack;
import com.nstut.openui.controls.Slider;
import com.nstut.openui.layout.Justification;
import com.nstut.openui.state.Signal;
import com.nstut.openui.state.Signals;
import com.nstut.openui.state.Subscription;
import com.nstut.simplyspeakers.Config;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import com.nstut.simplyspeakers.client.ui.SimplySpeakersUiScreen;
import com.nstut.simplyspeakers.client.ui.SpeakerButtonWidget;
import dev.architectury.networking.NetworkManager;
import com.nstut.simplyspeakers.network.SetSpeakerIdPacketC2S;
import com.nstut.simplyspeakers.network.UpdateProxyAudioDropoffPacketC2S;
import com.nstut.simplyspeakers.network.UpdateProxyMaxRangePacketC2S;
import com.nstut.simplyspeakers.network.UpdateProxyMaxVolumePacketC2S;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Proxy Speaker configuration screen, migrated to OpenUI.
 *
 * <p>Preserves all existing proxy packet semantics: speaker id, max volume, max range and
 * audio dropoff are previewed locally on the client BE and forwarded through the dedicated
 * proxy packets. No audio list is shown (the proxy follows its linked speaker's selection).</p>
 */
public class ProxySpeakerScreen extends SimplySpeakersUiScreen {
    private static final int PANEL_WIDTH = 320;

    private final BlockPos blockEntityPos;
    private final Signal<com.nstut.simplyspeakers.permissions.AccessViewSnapshot> rights =
            Signals.of(com.nstut.simplyspeakers.permissions.AccessViewSnapshot.EMPTY);
    private int refreshTicks;

    public void updateProxyRights(BlockPos pos, com.nstut.simplyspeakers.permissions.AccessViewSnapshot value) {
        if (blockEntityPos.equals(pos)) rights.set(value);
    }

    @Override public void tick() {
        super.tick();
        if (refreshTicks-- <= 0 && speaker != null) {
            refreshTicks = 39;
            sendToServer(new com.nstut.simplyspeakers.network.RequestPlaylistPacketC2S(blockEntityPos));
        }
    }
    private ProxySpeakerBlockEntity speaker;

    private final Signal<String> speakerId = Signals.of("");
    private final Signal<Double> maxVolume = Signals.of(1.0);
    private final Signal<Double> maxRange = Signals.of(16.0);
    private final Signal<Double> audioDropoff = Signals.of(1.0);

    private final List<Subscription> sliderSubs = new ArrayList<>();

    private ProxySpeakerBlockEntity mounted;

    public ProxySpeakerScreen(ProxySpeakerBlockEntity mounted) {
        this(mounted.getBlockPos());
        this.mounted = mounted;
    }

    public ProxySpeakerScreen(BlockPos blockEntityPos) {
        super(Component.translatable("gui.simplyspeakers.proxy_speaker.title"));
        this.blockEntityPos = blockEntityPos;
    }

    @Override
    protected void init() {
        closeControlSubscriptions();
        fetchDataFromBlockEntity();
        if (speaker != null) {
            speakerId.set(speaker.getSpeakerId());
            maxVolume.set((double) speaker.getMaxVolume());
            maxRange.set((double) speaker.getMaxRange());
            audioDropoff.set((double) speaker.getAudioDropoff());
        }
        super.init();
        wireControlSubscriptions();
    }

    @Override
    protected UIComponent buildUI() {
        VStack panel = Ui.column(
                buildHeader(),
                Ui.divider(),
                (speaker != null ? buildSettingsView() : buildNotFound()).flex()
        ).gap(10);
        panel.width(Math.min(PANEL_WIDTH, width - 40));
        return buildWindow(panel, PANEL_WIDTH);
    }

    private UIComponent buildHeader() {
        return Ui.row(
                Ui.heading(Component.translatable("gui.simplyspeakers.proxy_speaker.title")),
                buildThemeToggle()
        ).align(com.nstut.openui.layout.Alignment.CENTER).justify(Justification.SPACE_BETWEEN);
    }

    private UIComponent buildNotFound() {
        return Ui.emptyState(Component.translatable("gui.simplyspeakers.proxy_speaker.not_found"));
    }

    private UIComponent buildSettingsView() {
        return Ui.scroll(Ui.column(
                Ui.text(Component.translatable("gui.simplyspeakers.access.proxy_help")).wrap(),
                buildSpeakerIdRow(),
                Ui.divider(),
                sliderRow(
                        Component.translatable("gui.simplyspeakers.max_volume"),
                        () -> Component.literal(Math.round(maxVolume.get()*100)+"%"),
                        maxVolume, 0.0, 1.0,
                        Component.translatable("gui.simplyspeakers.proxy_max_volume.tooltip")
                ),
                sliderRow(
                        Component.translatable("gui.simplyspeakers.max_range", (int) Config.speakerRange),
                        () -> Component.literal(Math.round(maxRange.get())+" blocks"),
                        maxRange, 1.0, Config.speakerRange,
                        Component.translatable("gui.simplyspeakers.proxy_max_range.tooltip")
                ),
                sliderRow(
                        Component.translatable("gui.simplyspeakers.audio_dropoff"),
                        () -> Component.literal(Math.round(audioDropoff.get()*100)+"%"),
                        audioDropoff, 0.0, 1.0,
                        Component.translatable("gui.simplyspeakers.audio_dropoff.tooltip")
                )
        ).gap(10)).fillHeight().key("settings.content");
    }

    private UIComponent buildSpeakerIdRow() {
        return Ui.switcher(Signals.computed(() -> rights.get().canManage()))
                .when(false, () -> Ui.text(() -> Component.translatable("gui.simplyspeakers.access.id_value",
                        speakerId.get().isEmpty() ? Component.translatable("gui.simplyspeakers.access.unset") : Component.literal(speakerId.get()))).wrap())
                .when(true, this::buildSpeakerIdRowEditable);
    }

    private UIComponent buildSpeakerIdRowEditable() {
        return Ui.row(
                Ui.textField(speakerId)
                        .placeholder(Component.translatable("gui.simplyspeakers.speaker_id.placeholder").getString()).key("settings.speaker_id")
                        .tooltip(Component.translatable("gui.simplyspeakers.proxy_speaker_id.tooltip"))
                        .flex(),
                SpeakerButtonWidget.button(Component.translatable("gui.simplyspeakers.save"), () -> {
                    if (speaker != null) {
                        String newId = speakerId.get();
                        speaker.setSpeakerIdClient(newId);
                        sendToServer(new SetSpeakerIdPacketC2S(blockEntityPos, newId));
                    }
                }).primary().enabledWhen(() -> rights.get().canManage()).tooltip(Component.translatable("gui.simplyspeakers.proxy_speaker_id.save.tooltip")).key("settings.save_speaker_id")
        ).gap(6);
    }

    private UIComponent sliderRow(Component label, Supplier<Component> valueSupplier,
                                   Signal<Double> signal, double min, double max, Component tooltip) {
        Slider slider = Ui.slider(signal, min, max);
        slider.fillWidth();
        UIComponent row = Ui.column(
                Ui.row(Ui.text(label).nowrap().marquee().flex().tooltip(tooltip), Ui.text(valueSupplier).nowrap().tooltip(tooltip)).align(com.nstut.openui.layout.Alignment.CENTER).justify(Justification.SPACE_BETWEEN),
                Ui.switcher(Signals.computed(() -> signal == maxVolume ? rights.get().canControl() : rights.get().canEdit()))
                        .when(true, () -> slider).when(false, Ui::column)
        ).gap(4);
        if (tooltip != null) { row.tooltip(tooltip); slider.tooltip(tooltip); }
        return row;
    }

    private void sendToServer(Object packet) {
        if (Minecraft.getInstance().getConnection() != null) NetworkManager.sendToServer((net.minecraft.network.protocol.common.custom.CustomPacketPayload) packet);
    }

    private void wireControlSubscriptions() {
        sliderSubs.add(maxVolume.subscribe(this::sendProxyVolume));
        sliderSubs.add(maxRange.subscribe(this::sendProxyRange));
        sliderSubs.add(audioDropoff.subscribe(this::sendProxyDropoff));
    }

    private void closeControlSubscriptions() {
        for (Subscription subscription : sliderSubs) subscription.close();
        sliderSubs.clear();
    }

    private void sendProxyVolume(double v) {
        if (!rights.get().canControl()) return;
        float f = (float) v;
        if (speaker != null) speaker.setMaxVolumeClient(f);
        sendToServer(new UpdateProxyMaxVolumePacketC2S(blockEntityPos, f));
    }

    private void sendProxyRange(double v) {
        if (!rights.get().canEdit()) return;
        int i = (int) Math.round(v);
        if (speaker != null) speaker.setMaxRangeClient(i);
        sendToServer(new UpdateProxyMaxRangePacketC2S(blockEntityPos, i));
    }

    private void sendProxyDropoff(double v) {
        if (!rights.get().canEdit()) return;
        float f = (float) v;
        if (speaker != null) speaker.setAudioDropoffClient(f);
        sendToServer(new UpdateProxyAudioDropoffPacketC2S(blockEntityPos, f));
    }

    protected void fetchDataFromBlockEntity() {
        if (Minecraft.getInstance().level == null) {
            this.speaker = null;
            return;
        }
        BlockEntity blockEntity = (mounted != null ? mounted : Minecraft.getInstance().level.getBlockEntity(blockEntityPos));
        if (blockEntity instanceof ProxySpeakerBlockEntity proxy) {
            this.speaker = proxy;
        } else {
            this.speaker = null;
        }
    }

    @Override
    public void removed() {
        closeControlSubscriptions();
        super.removed();
    }
}
