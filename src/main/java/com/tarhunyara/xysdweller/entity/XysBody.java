package com.tarhunyara.xysdweller.entity;

import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class XysBody {
    private final XysDwellerEntity v;

    public XysBody(XysDwellerEntity v) {
        this.v = v;
    }

    public void tick(PlayerEntity player) {
        if (v.forceCrawlTicks > 0) v.forceCrawlTicks--;
        updatePose();
        updateCrawlSpeedModifier();
        updateRotation(player);
        updateSmoothedSpeed();
        updateHunger();
    }

    private void updatePose() {
        if (!hasClearUpperHalf() || v.isLeaping || v.crawlInFlight || v.forceCrawlTicks > 0) {
            v.setCrawling(true);
            return;
        }
        v.setCrawling(XysPathfinder.shouldCrawlNow(v));
    }

    public boolean hasClearUpperHalf() {
        double x = v.getX();
        double y = v.getY();
        double z = v.getZ();
        Box upperHalf = new Box(x - 0.36, y + 0.76, z - 0.36, x + 0.36, y + 1.56, z + 0.36);
        return v.getWorld().isSpaceEmpty(v, upperHalf);
    }

    private void updateCrawlSpeedModifier() {
        EntityAttributeInstance attr = v.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        if (attr == null) return;
        double targetBase = (v.isCrawling() && !v.isLeaping) ? 0.20D : 0.29D;
        if (Math.abs(attr.getBaseValue() - targetBase) > 0.001D) {
            attr.setBaseValue(targetBase);
        }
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
