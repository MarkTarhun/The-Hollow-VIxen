package com.tarhunyara.xysdweller.client;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

public class XysDwellerModel extends GeoModel<XysDwellerEntity> {
    @Override
    public Identifier getModelResource(XysDwellerEntity animatable) {
        return Identifier.of(Xysdweller.MOD_ID, "geo/xysdweller.geo.json");
    }

    @Override
    public Identifier getTextureResource(XysDwellerEntity animatable) {
        return Identifier.of(Xysdweller.MOD_ID, "textures/entity/xysdweller.png");
    }

    @Override
    public Identifier getAnimationResource(XysDwellerEntity animatable) {
        return Identifier.of(Xysdweller.MOD_ID, "animations/xysdweller.animation.json");
    }

    @Override
    public void setCustomAnimations(XysDwellerEntity animatable, long instanceId, AnimationState<XysDwellerEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);

        GeoBone headBone = this.getAnimationProcessor().getBone("head");

        if (headBone != null) {
            PlayerEntity player = animatable.getWorld().getClosestPlayer(animatable, 40.0D);
            // Используем hasCleanLOS чтобы голова не вертелась сквозь стены
            if (player != null && animatable.hasCleanLOS(player)) {
                double d0 = player.getX() - animatable.getX();
                double d1 = player.getZ() - animatable.getZ();
                double d2 = player.getEyeY() - animatable.getEyeY();
                double horizontalDistance = Math.sqrt(d0 * d0 + d1 * d1);

                float targetYaw = (float)(MathHelper.atan2(d1, d0) * (180D / Math.PI)) - 90.0F;
                float targetPitch = (float)(-(MathHelper.atan2(d2, horizontalDistance) * (180D / Math.PI)));

                float yawDiff = MathHelper.wrapDegrees(targetYaw - animatable.bodyYaw);

                yawDiff = MathHelper.clamp(yawDiff, -75.0F, 75.0F);
                targetPitch = MathHelper.clamp(targetPitch, -40.0F, 40.0F);

                float smoothYaw = MathHelper.lerp(0.2F, headBone.getRotY(), (float)Math.toRadians(-yawDiff));
                float smoothPitch = MathHelper.lerp(0.2F, headBone.getRotX(), (float)Math.toRadians(-targetPitch));

                headBone.setRotY(smoothYaw);
                headBone.setRotX(smoothPitch);
                headBone.setRotZ(0.0F);
            }
        }
    }
}