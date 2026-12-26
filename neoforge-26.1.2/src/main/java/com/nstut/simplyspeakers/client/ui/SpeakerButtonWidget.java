package com.nstut.simplyspeakers.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;

/** Theme-aware button fills keep focus rings separate and primary labels readable on hover. */
public class SpeakerButtonWidget extends SpeakerButtonBase {
    private java.util.function.BooleanSupplier enabledSupplier;
    public SpeakerButtonWidget(Component label) { super(label); }
    public SpeakerButtonWidget(Supplier<Component> label) { super(label); }
    public static SpeakerButtonWidget button(Component label, Runnable action) { return new SpeakerButtonWidget(label).onPress(action); }
    public static SpeakerButtonWidget button(Supplier<Component> label, Runnable action) { return new SpeakerButtonWidget(label).onPress(action); }
    @Override public SpeakerButtonWidget ghost() { super.ghost(); return this; }
    @Override public SpeakerButtonWidget primary() { super.primary(); return this; }
    @Override public SpeakerButtonWidget danger() { super.danger(); return this; }
    @Override public SpeakerButtonWidget onPress(Runnable action) {super.onPress(action);return this;}
    @Override public SpeakerButtonWidget small() {super.small();return this;}
    public SpeakerButtonWidget enabledWhen(java.util.function.BooleanSupplier condition) {
        enabledSupplier=condition;enabled(condition.getAsBoolean());return this;
    }
    @Override public void render(GuiGraphicsExtractor g, Font font,int mx,int my,float pt) {
        if(enabledSupplier!=null)enabled(enabledSupplier.getAsBoolean());
        super.render(g,font,mx,my,pt);
    }
}
