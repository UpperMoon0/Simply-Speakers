package com.nstut.simplyspeakers.client.ui;

import com.nstut.openui.theme.Theme;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpeakerIconButtonTest {
    @Test void disabledBeforeFirstPaintAndFocusHasItsOwnEdge() {
        var button = new SpeakerIconButton(SpeakerIconButton.Icon.PLAY, Component.literal("Play"), () -> fail())
                .enabledWhen(() -> false);
        assertFalse(button.isEnabled());
        for (Theme theme : new Theme[]{Theme.dark(), Theme.light()}) {
            button.theme(theme);
            button.ghost();
            var idle = button.appearance(0, true, false);
            assertEquals(theme.colors().surfaceRaised(), idle.fill());
            assertNotEquals(0xffffffff, idle.border());
            assertNotEquals(0xff000000, idle.border());
            assertNotEquals(idle.border(), button.appearance(0, true, true).border());
        }
    }
}
