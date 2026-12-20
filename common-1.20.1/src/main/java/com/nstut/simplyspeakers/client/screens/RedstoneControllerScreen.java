package com.nstut.simplyspeakers.client.screens;
import com.nstut.openui.api.*;
import com.nstut.openui.controls.Card;
import com.nstut.openui.controls.Dialog;
import com.nstut.openui.controls.ScrollView;
import com.nstut.openui.overlay.OverlayHandle;
import com.nstut.openui.state.*;
import com.nstut.openui.layout.Justification;
import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity;
import com.nstut.simplyspeakers.client.ui.SimplySpeakersUiScreen;
import com.nstut.simplyspeakers.client.ui.SpeakerButtonWidget;
import com.nstut.simplyspeakers.control.ControllerAction;
import com.nstut.simplyspeakers.network.*;
import dev.architectury.networking.NetworkManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import java.util.List;
import java.util.function.Supplier;

/** Small action-specific form; no face assignments or user-defined trigger rules. */
public class RedstoneControllerScreen extends SimplySpeakersUiScreen {
    private final BlockPos pos;
    private final Signal<String> network=Signals.of(""), proxyCoordinates=Signals.of(""), clip=Signals.of("");
    private final Signal<Boolean> proxy=Signals.of(false), restart=Signals.of(false);
    private final Signal<ControllerAction> action=Signals.of(ControllerAction.TOGGLE);
    private final Signal<Double> ceiling=Signals.of(1.0);
    private final Signal<List<AudioFileMetadata>> clips=Signals.of(List.of());
    private final Signal<String> search=Signals.of("");
    private final Computed<List<AudioFileMetadata>> filteredClips=Signals.computed(() -> clips.get().stream()
        .filter(a -> search.get().isBlank() || a.hasTag(search.get().trim().toLowerCase(java.util.Locale.ROOT))).toList());
    private final Signal<Integer> signal = Signals.of(-1);
    private final Signal<String> controllerStatus = Signals.of("missing_target");
    private boolean fetched;
    private Subscription ceilingUpdates;
    private final Signal<Boolean> invalidCoordinates=Signals.of(false);
    private RedstoneControllerBlockEntity mounted;

    public RedstoneControllerScreen(RedstoneControllerBlockEntity mounted) {
        this(mounted.getBlockPos());
        this.mounted = mounted;
    }

    public RedstoneControllerScreen(BlockPos pos) {
        super(text("title")); this.pos=pos;
        ceilingUpdates=ceiling.subscribe(value -> { if (fetched) saveConfiguration(); });
    }
    @Override public void removed() {
        if (ceilingUpdates != null) ceilingUpdates.close();
        ceilingUpdates=null;
        super.removed();
    }
    private static Component text(String key) { return Component.translatable("gui.simplyspeakers.controller."+key); }
    @Override protected void init() {
        if (!fetched && Minecraft.getInstance().level != null
            && (mounted != null ? mounted : Minecraft.getInstance().level.getBlockEntity(pos)) instanceof RedstoneControllerBlockEntity controller) {
            network.set(controller.getNetworkId()); proxy.set(controller.isProxyTarget());
            BlockPos p=controller.getProxyPos(); proxyCoordinates.set(p.getX()+" "+p.getY()+" "+p.getZ());
            action.set(controller.getAction()); clip.set(controller.getAudioId()); restart.set(controller.isRestartAnnouncement());
            ceiling.set((double)controller.getVolumeCeiling()); fetched=true;
        }
        readLiveStatus();
        super.init();
        if (ceilingUpdates == null) ceilingUpdates=ceiling.subscribe(value -> { if (fetched) saveConfiguration(); });
        if (Minecraft.getInstance().getConnection() != null) PacketRegistries.CHANNEL.sendToServer(new RequestAudioListPacketC2S(pos));
    }
    @Override protected UIComponent buildUI() {
        var form=Ui.column(
            Ui.switcher(action)
                .when(ControllerAction.TOGGLE, () -> paragraph(text("help.toggle")))
                .when(ControllerAction.TRACK, () -> paragraph(text("help.track")))
                .when(ControllerAction.NEXT, () -> paragraph(text("help.next")))
                .when(ControllerAction.PREVIOUS, () -> paragraph(text("help.previous")))
                .when(ControllerAction.ANNOUNCEMENT, () -> paragraph(text("help.announcement")))
                .when(ControllerAction.ENABLED, () -> paragraph(text("help.enabled")))
                .when(ControllerAction.VOLUME, () -> paragraph(text("help.volume")))
                .when(ControllerAction.STOP, () -> paragraph(text("help.stop")))
                .when(ControllerAction.RESTART, () -> paragraph(text("help.restart"))),
            Ui.text(text("target")),
            Ui.textField(network).placeholder(text("target_placeholder").getString()).fillWidth().tooltip(text("network_help")),
            SpeakerButtonWidget.button((Supplier<Component>)() -> text(proxy.get()?"proxy":"network"), () -> {
                proxy.set(!proxy.get());
                if (proxy.get() && !action.get().supportsProxy()) action.set(ControllerAction.ENABLED);
            }).tooltip(text("target_type_help")).key("controller.target_type"),
            Ui.switcher(proxy).when(false, () -> Ui.spacer().height(0))
                .when(true, () -> Ui.column(Ui.text(text("proxy_position")),
                    Ui.textField(proxyCoordinates).placeholder("X Y Z").fillWidth().tooltip(text("proxy_help"))).gap(4)),
            Ui.divider(),
            Ui.switcher(action)
                .when(ControllerAction.ANNOUNCEMENT,this::announcementOptions)
                .when(ControllerAction.VOLUME,() -> Ui.column(
                    Ui.text((Supplier<Component>)() -> Component.translatable("gui.simplyspeakers.controller.ceiling", Math.round(ceiling.get()*100))),
                    Ui.slider(ceiling,0,1).fillWidth()).gap(4))
                .when(ControllerAction.TOGGLE,() -> Ui.text(Component.empty()))
                .when(ControllerAction.TRACK,() -> Ui.text(Component.empty()))
                .when(ControllerAction.NEXT,() -> Ui.text(Component.empty()))
                .when(ControllerAction.PREVIOUS,() -> Ui.text(Component.empty()))
                .when(ControllerAction.ENABLED,() -> Ui.text(Component.empty()))
                .when(ControllerAction.STOP,() -> Ui.text(Component.empty()))
                .when(ControllerAction.RESTART,() -> Ui.text(Component.empty())),
            statusPanel()
        ).gap(6);
        return buildWindow(Ui.column(
            Ui.row(Ui.heading(text("title")),buildThemeToggle()).align(com.nstut.openui.layout.Alignment.CENTER).justify(Justification.SPACE_BETWEEN),
            Ui.row(Ui.text(text("action")).flex(),
                SpeakerButtonWidget.button((Supplier<Component>)() -> Component.translatable("gui.simplyspeakers.controller.mode_selected", text("action."+action.get().id())),this::chooseAction)
                    .ghost().width(Math.max(96, Math.min(180, width-100))).key("controller.mode")).align(com.nstut.openui.layout.Alignment.CENTER).gap(6),
            Ui.scroll(form).flex(),
            Ui.row(SpeakerButtonWidget.button(Component.translatable("gui.simplyspeakers.save"),this::save).primary().tooltip(text("save_help")).key("controller.save"),
                SpeakerButtonWidget.button(text("close"),this::onClose).ghost()).justify(Justification.CENTER).gap(6)
        ).gap(8),320);
    }
    // The filter owns no subscription beyond the lifetime of this picker.
    private void chooseAction() {
        OverlayHandle[] handle = {null};
        Signal<String> query = Signals.of("");
        VStack choices = new VStack() {
            private Subscription searchSubscription = Subscription.EMPTY;
            @Override protected void onMount() {
                super.onMount();
                searchSubscription = query.subscribe(term -> {
                    filterModeChoices(this, term);
                    if (parent() instanceof ScrollView) ((ScrollView) parent()).scrollTo(0);
                });
                filterModeChoices(this, query.get());
            }
            @Override protected void onUnmount() {
                searchSubscription.close();
                searchSubscription = Subscription.EMPTY;
                super.onUnmount();
            }
        };
        choices.gap(4).fillWidth();
        ButtonWidget selectedOption = null;
        for (var mode : ControllerAction.values()) {
            if (proxy.get() && !mode.supportsProxy()) continue;
            String id = mode.id();
            ButtonWidget option = SpeakerButtonWidget.button(text("action."+id), () -> {
                action.set(mode);
                handle[0].close();
            });
            option.ghost();
            option.alignLeft().activeIndicator();
            option.setActive(mode == action.get());
            option.fillWidth().tooltip(text("help."+id)).key("controller.mode."+id);
            choices.addChild(option);
            if (mode == action.get()) selectedOption = option;
        }
        var empty = Ui.text(text("mode_empty")).wrap().key("controller.mode_empty");
        empty.setVisible(false);
        choices.addChild(empty);
        ScrollView scroll = Ui.scroll(choices);
        scroll.height(Math.max(24, Math.min(260, height-126))).fillWidth().key("controller.choices");
        if (selectedOption != null) scroll.reveal(selectedOption);
        var card = Ui.card(Ui.column(
                Ui.heading(text("mode_picker")),
                Ui.textField(query).maxLength(96).placeholder(text("mode_search").getString()).fillWidth().key("controller.mode_search"),
                scroll,
                SpeakerButtonWidget.button(text("close"), () -> handle[0].close()).ghost().fillWidth()
        ).gap(6)).padding(12);
        card.width(Math.max(100, Math.min(300, width-24)));
        handle[0] = Dialog.show(uiRuntime().overlays(), card);
    }

    static void filterModeChoices(VStack choices, String query) {
        String term = query.trim().toLowerCase(java.util.Locale.ROOT);
        UIComponent empty = null;
        boolean found = false;
        for (UIComponent child : choices.children()) {
            if ("controller.mode_empty".equals(child.key())) {
                empty = child;
                continue;
            }
            if (!(child instanceof ButtonWidget)) continue;
            ButtonWidget option = (ButtonWidget) child;
            String searchable = (option.getLabel().getString() + " " + option.tooltip().getString()
                    + " " + option.key().substring("controller.mode.".length())).toLowerCase(java.util.Locale.ROOT);
            boolean match = true;
            for (String word : term.split("\\s+"))
                if (!searchable.contains(word)) { match = false; break; }
            option.setVisible(match);
            found |= match;
        }
        if (empty != null) empty.setVisible(!found);
    }

    private UIComponent paragraph(Component text) {
        return Ui.text(text).wrap().fillWidth().key("controller.paragraph");
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        super.tick();
        readLiveStatus();
    }
    private void readLiveStatus() {
        int next=-1;
        String status="missing_target";
        if (Minecraft.getInstance().level != null && (mounted != null ? mounted : Minecraft.getInstance().level.getBlockEntity(pos)) instanceof RedstoneControllerBlockEntity c) {
            next=Math.max(0,Math.min(15,c.getLastSignal()));
            status=c.getStatus();
        }
        if (next!=signal.get() || !status.equals(controllerStatus.get())) {
            signal.set(next); controllerStatus.set(status);
            if (uiRuntime()!=null) uiRuntime().requestLayout();
        }
    }
    private UIComponent statusPanel() {
        return Ui.card(Ui.column(
            Ui.heading(text("status_label")),
            Ui.text(() -> text("status."+controllerStatus.get())).wrap().fillWidth().key("controller.status_value"),
            Ui.row(Ui.text(text("signal_label")).flex(),
                Ui.text(() -> signal.get()<0 ? text("signal_unknown") :
                    Component.translatable("gui.simplyspeakers.controller.signal_value",signal.get()))).gap(6),
            Ui.progress(Signals.computed(() -> Math.max(0,signal.get())/15.0)).fillWidth().height(6).key("controller.signal_meter"),
            Ui.text(() -> signal.get()<0 ? text("signal_unknown") : text(signal.get()==0?"unpowered":"powered")).wrap(),
            Ui.switcher(invalidCoordinates).when(false,()->Ui.spacer().height(0))
                .when(true,()->Ui.text(text("invalid_coordinates")).wrap())
        ).gap(4)).padding(8).fillWidth().key("controller.status_panel");
    }
    static int announcementListHeight(int count) {
        return Math.max(0,Math.min(3,count))*24;
    }
    private UIComponent announcementClipList() {
        var empty=Signals.computed(() -> filteredClips.get().isEmpty());
        return Ui.switcher(empty)
            .when(true, () -> Ui.text(() -> text(clips.get().isEmpty()?"clips_empty":"clips_no_match"))
                .wrap().fillWidth().key("controller.clips_empty"))
            .when(false, () -> new com.nstut.openui.controls.VirtualList<AudioFileMetadata>(filteredClips,this::clipRow) {
                @Override public int preferredHeight(net.minecraft.client.gui.Font font) {
                    return announcementListHeight(filteredClips.get().size());
                }
            }.key(AudioFileMetadata::getUuid).itemHeight(24).fillWidth())
            .fillWidth().key("controller.clips");
    }
    private UIComponent announcementOptions() {
        return Ui.column(
            Ui.text(text("clip")).tooltip(text("clip_help")),
            Ui.text((Supplier<Component>)() -> {
                for (var a : clips.get()) if (a.getUuid().equals(clip.get())) return Component.literal(a.effectiveDisplayName());
                return text("choose_clip");
            }).wrap(),
            Ui.textField(search).placeholder(Component.translatable("gui.simplyspeakers.search.placeholder").getString()).tooltip(text("clip_search_help")).fillWidth(),
            announcementClipList(),
            SpeakerButtonWidget.button((Supplier<Component>)() -> text(restart.get()?"retrigger_restart":"retrigger_ignore"),() -> restart.set(!restart.get())).tooltip(text("retrigger_help")).key("controller.retrigger")
        ).gap(5);
    }
    private UIComponent clipRow(AudioFileMetadata audio) {
        return new SpeakerButtonWidget(Component.literal(audio.effectiveDisplayName())) {
            @Override public void render(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.gui.Font font,int mx,int my,float pt) {
                int available=Math.max(0,getWidth()-12);String name=audio.effectiveDisplayName();
                setLabel(Component.literal(font.width(name)>available ? font.plainSubstrByWidth(name,Math.max(0,available-font.width("…")))+"…" : name));
                setActive(audio.getUuid().equals(clip.get()));super.render(g,font,mx,my,pt);
            }
        }.onPress(() -> clip.set(audio.getUuid())).ghost().small().tooltip(Component.translatable("gui.simplyspeakers.controller.clip_row_help",audio.effectiveDisplayName())).key("clip.title");
    }
    public void updateAudioList(List<AudioFileMetadata> list) {
        clips.set(list.stream().filter(a -> a.getDurationSeconds()>0).toList());
    }
    @Override public void onClose() {
        if (fetched && !saveConfiguration()) return;
        super.onClose();
    }
    private void save() { saveConfiguration(); }
    private boolean saveConfiguration() {
        invalidCoordinates.set(false);
        BlockPos target=BlockPos.ZERO;
        if (proxy.get()) {
            try {
                String[] coordinates=proxyCoordinates.get().trim().split("\\s+");
                if (coordinates.length != 3) { invalidCoordinates.set(true); return false; }
                target=new BlockPos(Integer.parseInt(coordinates[0]),Integer.parseInt(coordinates[1]),Integer.parseInt(coordinates[2]));
            } catch (NumberFormatException e) { invalidCoordinates.set(true); return false; }
        }
        if (Minecraft.getInstance().getConnection() == null) return true;
        PacketRegistries.CHANNEL.sendToServer(new ConfigureControllerPacketC2S(pos,network.get().trim(),proxy.get(),target,action.get().id(),clip.get(),restart.get(),ceiling.get().floatValue()));
        return true;
    }
}
