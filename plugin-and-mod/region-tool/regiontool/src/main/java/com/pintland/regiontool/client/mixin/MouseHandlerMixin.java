package com.pintland.regiontool.client.mixin;

import com.pintland.regiontool.client.SelectionTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scrolling while pointing at a face of the selection pushes or pulls that face instead of changing the hotbar slot. */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void pintlandRegionTool$scroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (Minecraft.getInstance().screen == null && SelectionTool.get().onScroll(yOffset)) ci.cancel();
    }
}
