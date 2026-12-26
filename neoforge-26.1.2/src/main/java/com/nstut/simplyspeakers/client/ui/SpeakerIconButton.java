package com.nstut.simplyspeakers.client.ui;
import com.nstut.openui.api.ButtonWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;

/** Consistent 64x64 texture icons fitted inside compact, accessible buttons. */
public final class SpeakerIconButton extends SpeakerButtonBase {
    public enum Icon { PLUS, PLAY, PAUSE, STOP, PREVIOUS, NEXT, BACK, FORWARD, RESTART, REPEAT, SHUFFLE, MORE, JUMP, VOLUME, SUN, MOON, TRASH }
    private Supplier<String> textureName;
    private final java.util.Map<String, com.nstut.openui.controls.IconWidget> textures = new java.util.HashMap<>();
    /** Mode textures retain their 64x64 source while fitting this 24-unit button. */
    public SpeakerIconButton texture(Supplier<String> value) { textureName=value;return this; }
    private Supplier<Boolean> enabledCondition;
    private int iconBackground;

    public SpeakerIconButton enabledWhen(Supplier<Boolean> value) {
        enabledCondition = value;
        enabled(value.get());
        return this;
    }

    @Override public ButtonWidget primary() { return action(Action.CONFIRM); }

    @Override public com.nstut.openui.theme.ButtonAppearance.Paint appearance(float hover, boolean enabled, boolean focused) {
        var paint = super.appearance(hover, enabled, focused);
        iconBackground = paint.fill();
        return paint;
    }

    private final Supplier<Icon> icon;
    private final Supplier<Component> hint;
    public SpeakerIconButton(Icon icon, Component hint, Runnable action) { this(() -> icon, () -> hint, action); }
    public SpeakerIconButton(Supplier<Icon> icon, Supplier<Component> hint, Runnable action) {
        super(Component.empty()); this.icon=icon; this.hint=hint;
        onPress(action); action(Action.SECONDARY).small(); width(24); height(24); tooltip(hint.get());
    }
    @Override public int preferredWidth(Font font) { return 24; }
    @Override public int preferredHeight(Font font) { return 24; }
    @Override public void render(GuiGraphicsExtractor g, Font font, int mx, int my, float pt) {
        if (enabledCondition != null) enabled(enabledCondition.get());
        tooltip(hint.get());
        super.render(g,font,mx,my,pt);
        String name = textureName != null ? textureName.get() : switch (icon.get()) {
            case REPEAT -> "loop_all";
            case SHUFFLE -> "order_random";
            default -> icon.get().name().toLowerCase(java.util.Locale.ROOT);
        };
        boolean dark = com.nstut.openui.theme.ButtonAppearance.contrast(iconBackground, 0xff000000)
                > com.nstut.openui.theme.ButtonAppearance.contrast(iconBackground, 0xffffffff);
        var texture = textures.computeIfAbsent(dark ? "dark_" + name : name, value ->
                com.nstut.openui.controls.IconWidget.texture("simplyspeakers", "textures/gui/playlist/"+value+".png",64,64).size(16));
        texture.layoutTree(font,x,y,width,height);
        texture.render(g,font,mx,my,pt);
        if (!isEnabled() && width>2 && height>2) g.fill(x+1,y+1,x+width-1,y+height-1,(theme().colors().surfaceRaised() & 0x00ffffff) | 0x99000000);
    }
}
