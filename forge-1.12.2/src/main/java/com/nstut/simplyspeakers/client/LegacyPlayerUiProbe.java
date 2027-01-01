package com.nstut.simplyspeakers.client;

import com.nstut.openui.api.ButtonWidget;
import com.nstut.openui.api.UIComponent;
import com.nstut.openui.state.Signal;
import com.nstut.simplyspeakers.SpeakerAccess;
import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import com.nstut.simplyspeakers.client.ui.UiThemeMode;
import com.nstut.simplyspeakers.network.PlaylistSyncPacketS2C;
import com.nstut.simplyspeakers.permissions.AccessViewSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

/** Native LWJGL 2 equivalent of the vectors audit. Run once per window size. */
public final class LegacyPlayerUiProbe {
    private static final String[] TABS = {"AUDIO", "PLAYLIST", "QUEUE", "SETTINGS"};
    private static int phase, ticks;
    private static SpeakerScreen screen;

    private LegacyPlayerUiProbe() {}

    public static void tick(Minecraft client) {
        if (phase >= 8 || (screen == null && !(client.currentScreen instanceof GuiMainMenu))) return;
        try {
            if (++ticks == 1) {
                client.gameSettings.guiScale = client.displayWidth == 1920 ? 3 : 2;
                screen = new SpeakerScreen(BlockPos.ORIGIN) {
                    @Override protected void fetchDataFromBlockEntity() {
                        try {
                            Field field = SpeakerScreen.class.getDeclaredField("speaker");
                            field.setAccessible(true);
                            field.set(this, new com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity());
                        } catch (ReflectiveOperationException failure) {
                            throw new IllegalStateException("Preview speaker unavailable", failure);
                        }
                    }
                };
                signal("themeMode").set(phase < 4 ? UiThemeMode.DARK : UiThemeMode.LIGHT);
                client.displayGuiScreen(screen);
                access(true);
                screen.updateAudioList(Arrays.asList(new AudioFileMetadata("a","Workshop ambience.wav","",272),
                        new AudioFileMetadata("b","Night drive.wav","",198)));
                SpeakerState state = new SpeakerState("a","Workshop ambience",false,false,-1);
                state.getPlaylist().add("a","Workshop ambience");
                state.getPlaylist().playFromStart();
                state.getPlaylist().queueLast("b");
                state.startPlaybackAt(0,83);
                screen.updatePlaylistModel(PlaylistSyncPacketS2C.fromState(BlockPos.ORIGIN,"",state,0));
                Signal<Object> tab = signal("tab");
                tab.set(Enum.valueOf(tab.get().getClass().asSubclass(Enum.class), TABS[phase % 4]));
                return;
            }
            if (ticks < 5) return;
            screen.uiRuntime().flushFrameTasks();
            screen.uiRuntime().preRender(0,0);
            screen.uiRuntime().mouseScrolled(0,0,0);
            UIComponent controls = find(screen.uiRuntime().root(),"player.transport");
            ButtonWidget shuffle = (ButtonWidget)controls.child(0);
            if (ticks == 5) {
                for (UIComponent button : controls.children())
                    if (button.getWidth()!=24 || button.getHeight()!=24 || button.tooltip()==null)
                        throw new IllegalStateException("Player hit area or tooltip missing: " + button.getWidth() + "x" + button.getHeight() + " tooltip=" + button.tooltip());
                click(shuffle);
                if (!Boolean.TRUE.equals(signal("playlistShuffle").get())) throw new IllegalStateException("Shuffle click missed");
                shuffle.requestFocus();
                if (!shuffle.isFocused() || !screen.uiRuntime().keyPressed(257,0,0)
                        || !Boolean.FALSE.equals(signal("playlistShuffle").get())) throw new IllegalStateException("Enter missed");
                access(false);
            }
            if (ticks == 8) {
                click(shuffle);
                if (shuffle.isEnabled() || shuffle.isFocused() || Boolean.TRUE.equals(signal("playlistShuffle").get()))
                    throw new IllegalStateException("Disabled shuffle accepted input");
                access(true);
            }
            if (ticks < 12) return;
            if (phase % 4 == 3 && find(screen.uiRuntime().root(),"settings.priority") == null)
                throw new IllegalStateException("Settings did not mount the playback priority control");
            String id = "audit-" + client.displayWidth + (phase < 4 ? "-dark-" : "-light-") + TABS[phase % 4];
            ScreenShotHelper.saveScreenshot(client.gameDir,id+".png",client.displayWidth,client.displayHeight,client.getFramebuffer());
            System.out.println("SIMPLYSPEAKERS_UI_CASE_PASS " + id + " viewport=" + screen.width + "x" + screen.height);
            ticks=0;
            if (++phase == 8) {
                System.out.println("SIMPLYSPEAKERS_UI_AUDIT_PASS cases=8");
                client.shutdown();
            }
        } catch (Exception failure) { throw new IllegalStateException("Player UI audit phase " + phase, failure); }
    }

    private static void access(boolean allowed) {
        screen.updateAccessModel(new AccessViewSnapshot(new UUID(0,1),"Preview owner", SpeakerAccess.OWNER_ONLY,
                Collections.emptyList(),allowed,allowed,true));
    }

    private static void click(UIComponent button) {
        int x=button.getX()+button.getWidth()/2, y=button.getY()+button.getHeight()/2;
        screen.uiRuntime().preRender(x,y);
        screen.uiRuntime().mouseClicked(x,y,0);
        screen.uiRuntime().mouseReleased(x,y,0);
    }

    private static UIComponent find(UIComponent root,String key) {
        if (key.equals(root.key())) return root;
        for (UIComponent child : root.children()) {
            UIComponent match=find(child,key);
            if (match!=null) return match;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Signal<Object> signal(String name) throws ReflectiveOperationException {
        Class<?> owner = name.equals("themeMode") ? SpeakerScreen.class.getSuperclass() : SpeakerScreen.class;
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return (Signal<Object>)field.get(screen);
    }
}
