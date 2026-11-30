package com.pintland.regiontool.client.mixin;

import com.pintland.regiontool.client.SelectionTool;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While the tool is on, the mouse belongs to it: left click never breaks a block or hits anything,
 * and right click never places or uses anything. The tool only selects.
 */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void pintlandRegionTool$noAttack(CallbackInfoReturnable<Boolean> cir) {
        if (SelectionTool.get().consumesInput()) cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void pintlandRegionTool$noBreaking(boolean leftDown, CallbackInfo ci) {
        if (SelectionTool.get().consumesInput()) ci.cancel();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void pintlandRegionTool$noUse(CallbackInfo ci) {
        if (SelectionTool.get().consumesInput()) ci.cancel();
    }
}
