package com.nstut.mixin;

/** The world call, including Iris final composition, has returned; hand depth has not been cleared. */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class ZonePreviewCompositeMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method="renderLevel", at=@org.spongepowered.asm.mixin.injection.At(
        value="CONSTANT", args="stringValue=hand"))
    private void simplyspeakers$drawCompositedZone(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.nstut.simplyspeakers.client.DirectionalPreview.renderCapturedWorld();
    }
}
