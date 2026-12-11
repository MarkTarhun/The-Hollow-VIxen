package com.tarhunyara.xysdweller.mixin;

import com.tarhunyara.xysdweller.item.ShotgunItem;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class GameRendererFovMixin {
    private static float xysdweller$zoom = 1.0f;

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void xysdweller$zoomOnShotgunSneak(Camera camera, float tickDelta, boolean changingFov,
                                               CallbackInfoReturnable<Double> cir) {
        Entity focused = camera.getFocusedEntity();
        float target = 1.0f;
        if (focused instanceof PlayerEntity p
                && p.isSneaking()
                && p.getMainHandStack().getItem() instanceof ShotgunItem) {
            target = 0.72f;
        }
        xysdweller$zoom += (target - xysdweller$zoom) * 0.15f;
        if (Math.abs(xysdweller$zoom - 1.0f) > 0.001f) {
            cir.setReturnValue(cir.getReturnValue() * xysdweller$zoom);
        }
    }
}