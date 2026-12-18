package com.nstut.simplyspeakers.client;

import com.nstut.openui.controls.TextField;
import com.nstut.openui.state.Signals;
import net.minecraft.client.gui.Font;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntegratedOpenUiInputTest {
    @Test void afterLayoutWaitForTheNativeEditBoxBeforeSendingInput() {
        Font font = mock(Font.class);
        when(font.plainSubstrByWidth(anyString(), anyInt())).thenReturn("");
        when(font.plainSubstrByWidth(anyString(), anyInt(), anyBoolean())).thenReturn("");
        TextField input = new TextField(Signals.of(""), font);
        input.layoutTree(font, 60, 220, 100, 18);
        assertFalse(IntegratedAudioClientProbe.readyToType(input, input));

        // A render places the inner EditBox in the newly laid-out wrapper.
        input.getEditBox().x = 64;
        input.getEditBox().y = 224;
        assertTrue(IntegratedAudioClientProbe.readyToType(input, input));

        input.layoutTree(font, 60, 100, 100, 18);
        assertFalse(IntegratedAudioClientProbe.readyToType(input, input));
        input.getEditBox().y = 104;
        assertTrue(IntegratedAudioClientProbe.readyToType(input, input));
        input.setVisible(false);
        assertFalse(IntegratedAudioClientProbe.readyToType(input, input));
    }
}
