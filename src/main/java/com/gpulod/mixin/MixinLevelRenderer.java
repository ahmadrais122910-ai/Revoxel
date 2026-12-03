package com.gpulod.mixin;

import com.gpulod.LodMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hook cadangan jika event render Fabric API tidak tersedia. Non-fatal (require = 0). */
@Mixin(targets = "net.minecraft.client.renderer.LevelRenderer")
public class MixinLevelRenderer {
    @Inject(method = "renderLevel", at = @At("TAIL"), require = 0)
    private void gpulod$tail(CallbackInfo ci) {
        try { LodMod.renderHook(); } catch (Throwable ignored) { }
    }
}
