package com.tarhunyara.xysdweller.entity;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class XysBody {
    private final XysDwellerEntity v;

    public XysBody(XysDwellerEntity v) {
        this.v = v;
    }

    public void tick(PlayerEntity player) {
        updatePose();
        updateRotation(player);
        updateSmoothedSpeed();
        updateHunger();
    }

    private void updatePose() {
        if (v.isLeaping && v.crawlInFlight) {
            v.setCrawling(true);
            return;
        }
        if (v.isLeaping) {
            v.setCrawling(false);
            return;
        }
        if (v.currentState == XysDwellerEntity.State.FLEE
                || v.currentState == XysDwellerEntity.State.BREACH
                || v.currentState == XysDwellerEntity.State.WATCHING) {
            boolean ceilingLow = !v.getWorld().getBlockState(v.getBlockPos().up())
                    .getCollisionShape(v.getWorld(), v.getBlockPos().up()).isEmpty();
            v.setCrawling(ceilingLow);
            return;
        }
        v.setCrawling(XysPathfinder.shouldCrawlNow(v));
    }

    private void updateRotation(PlayerEntity player) {
        Vec3d vel = v.getVelocity();
        double horiz = Math.hypot(vel.x, vel.z);
        float targetYaw;
        if (horiz > 0.04) {
            targetYaw = (float) (Math.atan2(vel.z, vel.x) * (180.0 / Math.PI)) - 90.0f;
        } else if (player != null && v.hasCleanLOS(player)) {
            double dx = player.getX() - v.getX();
            double dz = player.getZ() - v.getZ();
            targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        } else {
            return;
        }
        v.currentYaw = MathHelper.lerpAngleDegrees(0.35f, v.currentYaw, targetYaw);
        v.setYaw(v.currentYaw);
        v.bodyYaw = v.currentYaw;
        v.headYaw = v.currentYaw;
    }

    private void updateSmoothedSpeed() {
        Vec3d vel = v.getVelocity();
        float raw = (float) Math.hypot(vel.x, vel.z);
        v.smoothedSpeed = MathHelper.lerp(0.25f, v.smoothedSpeed, raw);
    }

    private void updateHunger() {
        if (v.age % 20 == 0 && v.currentState != XysDwellerEntity.State.BREAKFAST) {
            v.hunger = Math.min(100.0f, v.hunger + 0.12f);
        }
    }
}
