package com.normandioo.bmcatlas.mixin;

import com.normandioo.bmcatlas.BmcAtlasClient;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a video is exported the map covers the whole screen: the 3D world behind it is not drawn. */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"), cancellable = true, require = 0)   // not found: the export is only slower
    private void bmcatlas$skipWorld(CallbackInfo ci) {
        if (BmcAtlasClient.exportingVideo()) ci.cancel();
    }
}
