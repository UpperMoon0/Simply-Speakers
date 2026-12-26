package com.nstut.simplyspeakers.client.ui;
import com.nstut.openui.api.ButtonWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;

/** Consistent 64x64 texture icons fitted inside compact, accessible buttons. */
public final class SpeakerIconButton extends ButtonWidget {
    public enum Icon { PLUS, PLAY, PAUSE, STOP, PREVIOUS, NEXT, BACK, FORWARD, RESTART, REPEAT, SHUFFLE, MORE, JUMP, VOLUME, SUN, MOON, TRASH }
    private Supplier<String> textureName;
    private final java.util.Map<String, com.nstut.openui.controls.IconWidget> textures = new java.util.HashMap<>();
    /** Mode textures retain their 64x64 source while fitting this 24-unit button. */
    public SpeakerIconButton texture(Supplier<String> value) { textureName=value;return this; }
    private boolean primaryIcon;
    private boolean pointerPress;
    private Supplier<Boolean> enabledCondition;
    public SpeakerIconButton enabledWhen(Supplier<Boolean> value) {enabledCondition=value;return this;}
    @Override public boolean mouseClicked(double mx,double my,int button) { boolean handled=super.mouseClicked(mx,my,button);pointerPress=handled;if(handled)clearFocus();return handled; }
    @Override public boolean mouseReleased(double mx,double my,int button) { boolean handled=super.mouseReleased(mx,my,button);if(pointerPress && button==0){clearFocus();pointerPress=false;}return handled; }
    @Override public ButtonWidget primary() { primaryIcon=true; return super.primary(); }
    private final Supplier<Icon> icon;
    private final Supplier<Component> hint;
    public SpeakerIconButton(Icon icon, Component hint, Runnable action) { this(() -> icon, () -> hint, action); }
    public SpeakerIconButton(Supplier<Icon> icon, Supplier<Component> hint, Runnable action) {
        super(Component.empty()); this.icon=icon; this.hint=hint;
        onPress(action); ghost().small(); width(24); height(24); tooltip(hint.get());
    }
    @Override public int preferredWidth(Font font) { return 24; }
    @Override public int preferredHeight(Font font) { return 24; }
    @Override public void render(GuiGraphicsExtractor g, Font font, int mx, int my, float pt) {
        if(enabledCondition!=null)enabled(enabledCondition.get());
        // An opaque ghost fill keeps the focus outline from tinting the entire icon target.
        if(!primaryIcon) setColors(theme().colors().surfaceRaised(),theme().colors().surfaceVariant());
        tooltip(hint.get()); super.render(g,font,mx,my,pt);
        // OpenUI draws an outline for ghost buttons too. Preserve its keyboard focus ring.
        if (!isFocused()) {
            int edge = pointerPress ? theme().colors().primary()
                    : (getHoverProgress() > 0.1 ? theme().colors().surfaceVariant() : theme().colors().surfaceRaised());
            // Rounded OpenUI strokes turn inward two pixels at the corners.
            if (width >= 8 && height >= 8) {
                for (int left = x + 1; left <= x + width - 3; left += width - 4) {
                    g.fill(left, y + 1, left + 2, y + 3, edge);
                    g.fill(left, y + height - 3, left + 2, y + height - 1, edge);
                }
            }
            g.fill(x,y,x+width,y+1,edge);
            g.fill(x,y+height-1,x+width,y+height,edge);
            g.fill(x,y+1,x+1,y+height-1,edge);
            g.fill(x+width-1,y+1,x+width,y+height-1,edge);
        }
        String name = textureName != null ? textureName.get() : switch (icon.get()) {
            case REPEAT -> "loop_all";
            case SHUFFLE -> "order_random";
            default -> icon.get().name().toLowerCase(java.util.Locale.ROOT);
        };
        int surface = primaryIcon ? theme().colors().primaryDim() : theme().colors().surfaceRaised();
        int brightness = 3 * ((surface >> 16) & 255) + 6 * ((surface >> 8) & 255) + (surface & 255);
        var texture = textures.computeIfAbsent(brightness > 1400 ? "dark_" + name : name, value ->
                com.nstut.openui.controls.IconWidget.texture("simplyspeakers", "textures/gui/playlist/"+value+".png",64,64).size(16));
        texture.layoutTree(font,x,y,width,height);
        texture.render(g,font,mx,my,pt);
        if (!isEnabled()) g.fill(x,y,x+width,y+height,(theme().colors().surfaceRaised() & 0x00ffffff) | 0x99000000);
    }
}
