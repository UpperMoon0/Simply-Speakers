package com.nstut.simplyspeakers.client.screens;

import com.nstut.openui.api.Ui;
import com.nstut.openui.api.VStack;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ControllerModeSearchTest {
    @Test
    void searchMatchesNamesDescriptionsAndIdsAndRestoresChoices() {
        var list = new VStack();
        var next = Ui.button("Next track", () -> {});
        next.key("controller.mode.next").tooltip(Component.literal("Advance playback on a rising pulse"));
        var volume = Ui.button("Volume", () -> {});
        volume.key("controller.mode.volume").tooltip(Component.literal("Power strength scales maximum volume"));
        var empty = Ui.text("No matching modes.").key("controller.mode_empty");
        list.addChild(next);
        list.addChild(volume);
        list.addChild(empty);

        RedstoneControllerScreen.filterModeChoices(list, "  NEXT  ");
        assertTrue(next.isVisible());
        assertFalse(volume.isVisible());
        assertFalse(empty.isVisible());

        RedstoneControllerScreen.filterModeChoices(list, "STRENGTH maximum");
        assertTrue(volume.isVisible());
        assertFalse(next.isVisible());
        assertFalse(empty.isVisible());

        RedstoneControllerScreen.filterModeChoices(list, "notfound");
        assertFalse(next.isVisible());
        assertFalse(volume.isVisible());
        assertTrue(empty.isVisible());

        RedstoneControllerScreen.filterModeChoices(list, "");
        assertTrue(next.isVisible());
        assertTrue(volume.isVisible());
        assertFalse(empty.isVisible());
    }
    @Test
    void announcementListDoesNotReserveEmptyRowsAndCapsVisibleHeight() {
        assertEquals(0,RedstoneControllerScreen.announcementListHeight(0));
        assertEquals(24,RedstoneControllerScreen.announcementListHeight(1));
        assertEquals(48,RedstoneControllerScreen.announcementListHeight(2));
        assertEquals(72,RedstoneControllerScreen.announcementListHeight(3));
        assertEquals(72,RedstoneControllerScreen.announcementListHeight(1000));
    }
}
