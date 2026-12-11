package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

public final class XysWaterMovement {
    private XysWaterMovement() {}

    public static void tickWater(XysDwellerEntity v, PlayerEntity target, boolean hunting) {
        World w = v.getWorld();
        v.setAir(v.getMaxAir());

        if (target == null) {
            Vec3d shore = findNearestShore(v, 14);
            if (shore != null) {
                steerTowards(v, shore, 0.34, true);
            } else {
                v.setVelocity(v.getVelocity().x * 0.9, 0.08, v.getVelocity().z * 0.9);
            }
            return;
        }

        if (target.isTouchingWater() || target.isSubmergedInWater()) {
            double speed = hunting ? 0.44 : 0.32;
            Vec3d aim = target.getPos().add(0, target.getHeight() * 0.45, 0);
            steerTowards(v, aim, speed, false);
            return;
        }

        Vec3d shore = findShoreTowardPlayer(v, target, 16);
        Vec3d dest = shore != null ? shore : target.getPos();
        double speed = hunting ? 0.42 : 0.32;
        steerTowards(v, dest, speed, true);

        if (v.horizontalCollision) {
            Vec3d vel = v.getVelocity();
            v.setVelocity(vel.x, 0.46, vel.z);
        }
    }

    private static void steerTowards(XysDwellerEntity v, Vec3d dest, double speed, boolean stayAtSurface) {
        Vec3d pos = v.getPos();
        Vec3d diff = dest.subtract(pos);
        double horizDist = Math.hypot(diff.x, diff.z);
        double vx = horizDist > 0.1 ? (diff.x / horizDist) * speed : 0.0;
        double vz = horizDist > 0.1 ? (diff.z / horizDist) * speed : 0.0;

        double vy;
        if (stayAtSurface) {
            boolean headSubmerged = !v.getWorld().getFluidState(BlockPos.ofFloored(pos.x, pos.y + 0.65, pos.z)).isEmpty();
            vy = headSubmerged ? 0.14 : (diff.y > 0.4 ? 0.18 : 0.02);
        } else {
            double dy = diff.y;
            vy = Math.max(-0.28, Math.min(0.28, dy * 0.18));
        }

        v.setVelocity(vx, vy, vz);
        if (horizDist > 0.15) {
            float yaw = (float) (Math.atan2(vz, vx) * 180.0 / Math.PI) - 90.0f;
            v.setYaw(yaw);
            v.bodyYaw = yaw;
            v.headYaw = yaw;
        }
    }

    private static Vec3d findShoreTowardPlayer(XysDwellerEntity v, PlayerEntity player, int radius) {
        World w = v.getWorld();
        BlockPos origin = v.getBlockPos();
        Vec3d playerPos = player.getPos();
        Vec3d best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                for (int dy = -2; dy <= 3; dy++) {
                    BlockPos p = origin.add(dx, dy, dz);
                    if (!isWalkableShore(w, p)) continue;
                    Vec3d c = Vec3d.ofBottomCenter(p);
                    double distToSelf = c.distanceTo(v.getPos());
                    double distToPlayer = c.distanceTo(playerPos);
                    double score = distToSelf * 1.1 + distToPlayer * 1.4;
                    if (score < bestScore) {
                        bestScore = score;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    private static Vec3d findNearestShore(XysDwellerEntity v, int radius) {
        World w = v.getWorld();
        BlockPos origin = v.getBlockPos();
        Vec3d best = null;
        double bestDist = Double.MAX_VALUE;

        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                for (int dy = -2; dy <= 3; dy++) {
                    BlockPos p = origin.add(dx, dy, dz);
                    if (!isWalkableShore(w, p)) continue;
                    Vec3d c = Vec3d.ofBottomCenter(p);
                    double d = c.distanceTo(v.getPos());
                    if (d < bestDist) {
                        bestDist = d;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isWalkableShore(World w, BlockPos p) {
        if (!w.getFluidState(p).isEmpty()) return false;
        BlockState floor = w.getBlockState(p.down());
        if (!floor.isSolidBlock(w, p.down())) return false;
        return w.getBlockState(p).getCollisionShape(w, p).isEmpty()
                && w.getBlockState(p.up()).getCollisionShape(w, p.up()).isEmpty();
    }
}
