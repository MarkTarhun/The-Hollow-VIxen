package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

public final class XysTactics {
    private XysTactics() {}

    public static final class LeapPlan {
        public final Vec3d takeoffPos;
        public final Vec3d targetPos;
        public final boolean crawlInFlight;
        public final boolean torpedo;

        public LeapPlan(Vec3d takeoffPos, Vec3d targetPos, boolean crawlInFlight, boolean torpedo) {
            this.takeoffPos = takeoffPos;
            this.targetPos = targetPos;
            this.crawlInFlight = crawlInFlight;
            this.torpedo = torpedo;
        }
    }

    public static LeapPlan evaluateLeap(XysDwellerEntity v, PlayerEntity player) {
        Vec3d selfPos = v.getPos();
        Vec3d playerPos = player.getPos();
        double horizDist = Math.hypot(playerPos.x - selfPos.x, playerPos.z - selfPos.z);
        double dy = playerPos.y - selfPos.y;

        if (horizDist < 4.2 && Math.abs(dy) < 1.3) return null;

        if (horizDist >= 7.5 && horizDist <= 22.0 && Math.abs(dy) <= 3.0 && v.hasCleanLOS(player)) {
            Vec3d aim = playerPos.add(0, 0.5, 0);
            if (isArcClear(v, selfPos, aim, false)) return new LeapPlan(selfPos, aim, false, true);
        }

        if (dy >= 1.2 && dy <= 7.5 && horizDist <= 14.0) {
            Vec3d directAim = playerPos.add(0, 0.4, 0);
            if (isArcClear(v, selfPos, directAim, false)) return new LeapPlan(selfPos, directAim, false, false);
            Vec3d takeoff = findBestTakeoff(v, directAim, false);
            if (takeoff != null) return new LeapPlan(takeoff, directAim, false, false);
        }

        Vec3d highGap = findElevatedCrawlGap(v, player);
        if (highGap != null) {
            if (isArcClear(v, selfPos, highGap, true)) return new LeapPlan(selfPos, highGap, true, false);
            Vec3d takeoff = findBestTakeoff(v, highGap, true);
            if (takeoff != null) return new LeapPlan(takeoff, highGap, true, false);
        }
        return null;
    }

    public static Vec3d findElevatedCrawlGap(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos pPos = player.getBlockPos();
        Vec3d selfPos = v.getPos();
        Vec3d best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    BlockPos ledge = pPos.add(dx, dy, dz);
                    double heightGain = ledge.getY() - selfPos.y;
                    if (heightGain < 1.5 || heightGain > 4.2) continue;
                    BlockState floor = w.getBlockState(ledge.down());
                    if (!floor.isSolidBlock(w, ledge.down())) continue;
                    if (!w.getBlockState(ledge).getCollisionShape(w, ledge).isEmpty()) continue;
                    if (w.getBlockState(ledge.up()).getCollisionShape(w, ledge.up()).isEmpty()) continue;
                    Vec3d center = Vec3d.ofBottomCenter(ledge);
                    double dist = center.distanceTo(selfPos);
                    if (dist < 2.2 || dist > 11.0) continue;
                    double score = dist + center.distanceTo(player.getPos()) * 1.3;
                    if (score < bestScore) { bestScore = score; best = center; }
                }
            }
        }
        return best;
    }

    private static Vec3d findBestTakeoff(XysDwellerEntity v, Vec3d aim, boolean lowProfile) {
        World w = v.getWorld();
        Vec3d origin = v.getPos();
        Vec3d best = null;
        double bestScore = Double.MAX_VALUE;
        for (int radius = 3; radius <= 7; radius += 2) {
            for (int i = 0; i < 12; i++) {
                double ang = (Math.PI * 2.0 * i) / 12.0;
                BlockPos bp = BlockPos.ofFloored(origin.x + Math.cos(ang) * radius, origin.y, origin.z + Math.sin(ang) * radius);
                BlockPos ground = findGroundNear(w, bp);
                if (ground == null) continue;
                Vec3d candidate = Vec3d.ofBottomCenter(ground);
                double distFromAim = candidate.distanceTo(aim);
                if (distFromAim < 2.8 || distFromAim > 13.5) continue;
                if (!isArcClear(v, candidate, aim, lowProfile)) continue;
                double score = candidate.distanceTo(origin) + Math.abs(distFromAim - 5.5) * 0.8;
                if (score < bestScore) { bestScore = score; best = candidate; }
            }
        }
        return best;
    }

    private static BlockPos findGroundNear(World w, BlockPos p) {
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos check = p.add(0, dy, 0);
            if (w.getBlockState(check.down()).isSolidBlock(w, check.down())
                    && w.getBlockState(check).getCollisionShape(w, check).isEmpty()
                    && w.getBlockState(check.up()).getCollisionShape(w, check.up()).isEmpty()) return check;
        }
        return null;
    }

    public static boolean isArcClear(XysDwellerEntity v, Vec3d from, Vec3d to, boolean lowProfile) {
        double dist = from.distanceTo(to);
        if (dist < 1.8 || dist > 23.0) return false;
        double dy = to.y - from.y;
        double peakBoost = Math.max(0.9, dy * 0.45 + dist * 0.14);
        double bodyHeight = lowProfile ? 0.75 : 1.45;
        Vec3d prev = from.add(0, 0.35, 0);
        for (int i = 1; i <= 10; i++) {
            double t = i / 10.0;
            double x = from.x + (to.x - from.x) * t;
            double z = from.z + (to.z - from.z) * t;
            double y = from.y + dy * t + 4.0 * peakBoost * t * (1.0 - t);
            Vec3d foot = new Vec3d(x, y + 0.25, z);
            Vec3d head = new Vec3d(x, y + bodyHeight, z);
            if (rayBlocked(v, prev, foot)) return false;
            if (i < 9 && rayBlocked(v, foot, head)) return false;
            prev = foot;
        }
        return true;
    }

    private static boolean rayBlocked(XysDwellerEntity v, Vec3d a, Vec3d b) {
        return v.getWorld().raycast(new RaycastContext(a, b, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, v)).getType() != HitResult.Type.MISS;
    }

    public static Vec3d computeLeapVelocity(Vec3d from, Vec3d to, boolean torpedo) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double dy = to.y - from.y;
        double horiz = Math.max(0.5, Math.hypot(dx, dz));
        double ticks = torpedo
                ? Math.max(7.0, Math.min(16.0, horiz * 0.72))
                : Math.max(9.0, Math.min(20.0, horiz * 1.05 + Math.max(0.0, dy) * 1.4));
        double vy = Math.max(0.32, Math.min(1.18, (dy / ticks) + 0.04 * ticks + (torpedo ? 0.06 : 0.14)));
        return new Vec3d(dx / ticks, vy, dz / ticks);
    }
}
