package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.Map;

public final class XysParkour {
    private XysParkour() {}
    public static String lastReason = "OK";

    public static final class JumpPlan {
        public final Vec3d takeoffPos;
        public final Vec3d aimPos;
        public final boolean crawlHitbox;
        public final boolean gapDive;
        public final boolean targetsPlayer;
        public final String label;

        public JumpPlan(Vec3d takeoffPos, Vec3d aimPos, boolean crawlHitbox, boolean gapDive, boolean targetsPlayer, String label) {
            this.takeoffPos = takeoffPos;
            this.aimPos = aimPos;
            this.crawlHitbox = crawlHitbox;
            this.gapDive = gapDive;
            this.targetsPlayer = targetsPlayer;
            this.label = label;
        }
    }

    public static boolean isAirbornePassable(World w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        if (st.isAir() || XysPathfinder.isIgnorableFoliage(st)) return true;
        if (!st.getFluidState().isEmpty()) return true;
        if (st.isOf(Blocks.COBWEB) || st.isOf(Blocks.SWEET_BERRY_BUSH)) return true;
        return st.getCollisionShape(w, pos).isEmpty();
    }

    public static boolean isHazard(World w, BlockPos feet) {
        BlockState at = w.getBlockState(feet);
        BlockState below = w.getBlockState(feet.down());
        return at.isIn(BlockTags.FIRE) || at.isIn(BlockTags.CAMPFIRES) || !at.getFluidState().isEmpty()
                || below.isIn(BlockTags.FIRE) || below.isIn(BlockTags.CAMPFIRES)
                || below.isOf(Blocks.MAGMA_BLOCK) || !below.getFluidState().isEmpty();
    }

    public static boolean isValidLanding(World w, BlockPos feet, boolean allowOneBlockHigh) {
        if (isHazard(w, feet)) return false;
        BlockState below = w.getBlockState(feet.down());
        if (below.getCollisionShape(w, feet.down()).isEmpty() && !below.isIn(BlockTags.LEAVES)) return false;
        if (below.isIn(BlockTags.FENCES) || below.isIn(BlockTags.WALLS)) return false;
        if (!isAirbornePassable(w, feet)) return false;
        if (allowOneBlockHigh) return true;
        return isAirbornePassable(w, feet.up());
    }

    public static boolean hasClearTrajectory(World w, Vec3d from, Vec3d to, boolean lowProfile) {
        BlockPos startFloor = BlockPos.ofFloored(from);
        if (!lowProfile && !isAirbornePassable(w, startFloor.up(2))) return false;
        double dy = to.y - from.y;
        double arcBoost = lowProfile ? 0.25 : (dy > 0 ? Math.min(2.2, dy * 0.25 + 1.15) : 0.85);
        int steps = Math.max(8, (int) Math.ceil(from.distanceTo(to) * 3.0));
        double hCheck = lowProfile ? 0.55 : 1.35;

        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            double x = from.x + (to.x - from.x) * t;
            double z = from.z + (to.z - from.z) * t;
            double y = from.y + (to.y - from.y) * t + Math.sin(Math.PI * t) * arcBoost;
            BlockPos low = BlockPos.ofFloored(x, y + 0.15, z);
            BlockPos high = BlockPos.ofFloored(x, y + hCheck, z);
            if (!isAirbornePassable(w, low) || !isAirbornePassable(w, high)) return false;
        }
        return true;
    }

    public static Vec3d computeLaunchVelocity(Vec3d from, Vec3d to, boolean gapDive) {
        Vec3d diff = to.subtract(from);
        double horiz = Math.hypot(diff.x, diff.z);
        double dy = diff.y;
        if (horiz < 0.05 && Math.abs(dy) < 0.1) return null;

        Vec3d dir = horiz > 0.05 ? new Vec3d(diff.x, 0, diff.z).normalize() : Vec3d.ZERO;
        if (gapDive) {
            double vy = dy > 0.25 ? Math.min(0.66, 0.42 + dy * 0.22) : 0.32;
            double speed = Math.min(0.86, Math.max(0.50, horiz * 0.40));
            return new Vec3d(dir.x * speed, vy, dir.z * speed);
        }

        double vy = dy > 0.15
                ? Math.min(1.36, Math.sqrt(2.0 * 0.08 * (dy + 1.45)))
                : Math.max(0.46, 0.40 + horiz * 0.022);

        double tUp = vy / 0.08;
        double peakY = from.y + (vy * vy) / (2.0 * 0.08);
        double fallDist = Math.max(0.15, peakY - to.y);
        double tDown = Math.sqrt(2.0 * fallDist / 0.08);
        double totalTicks = Math.max(7.0, tUp + tDown);
        double vHoriz = Math.min(1.12, Math.max(0.28, (horiz / totalTicks) * 1.35));
        return new Vec3d(dir.x * vHoriz, vy, dir.z * vHoriz);
    }

    public static JumpPlan findGapDive(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        Vec3d selfPos = v.getPos();
        Vec3d pVec = player.getPos();
        double curDist = selfPos.distanceTo(pVec);
        JumpPlan best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos gap = self.add(dx, dy, dz);
                    if (!XysPathfinder.isOneBlockGap(w, gap)) continue;
                    for (Direction dir : Direction.Type.HORIZONTAL) {
                        BlockPos entry = gap.offset(dir);
                        BlockPos exit = gap.offset(dir.getOpposite());
                        if (!isAirbornePassable(w, exit)) continue;
                        BlockPos standEntry = isValidLanding(w, entry, false) ? entry : (isValidLanding(w, entry.down(), false) ? entry.down() : null);
                        if (standEntry == null) continue;
                        int heightStep = gap.getY() - standEntry.getY();
                        if (heightStep < 0 || heightStep > 1) continue;
                        Vec3d entryVec = Vec3d.ofBottomCenter(standEntry);
                        Vec3d exitVec = Vec3d.ofBottomCenter(exit);
                        if (exitVec.distanceTo(pVec) >= entryVec.distanceTo(pVec) - 0.25) continue;
                        if (exitVec.distanceTo(pVec) >= curDist - 0.5) continue;
                        Vec3d aim = Vec3d.ofBottomCenter(gap).add(dir.getOpposite().getOffsetX() * 0.55, 0.14, dir.getOpposite().getOffsetZ() * 0.55);
                        if (!hasClearTrajectory(w, entryVec, aim, true)) continue;
                        double score = 45.0 - selfPos.distanceTo(entryVec) * 1.3 - exitVec.distanceTo(pVec) * 1.8;
                        if (score > bestScore) { bestScore = score; best = new JumpPlan(entryVec, aim, true, true, false, heightStep == 1 ? "WINDOW_DIVE" : "GAP_DIVE"); }
                    }
                }
            }
        }
        return best;
    }

    public static JumpPlan planParkour(XysDwellerEntity v, PlayerEntity player, AggressionTier tier, Map<BlockPos, Integer> failed) {
        if (tier == AggressionTier.GREEN) { lastReason = "TIER"; return null; }
        World w = v.getWorld();
        Vec3d selfPos = v.getPos();
        Vec3d pPos = player.getPos();
        double dy = pPos.y - selfPos.y;
        double hDist = Math.hypot(pPos.x - selfPos.x, pPos.z - selfPos.z);
        if (dy <= -2.0 && (v.getNavigation().isIdle() || hDist > 16.0)) {
            Vec3d dir = hDist > 0.1 ? new Vec3d(pPos.x - selfPos.x, 0, pPos.z - selfPos.z).normalize() : Vec3d.fromPolar(0, v.getYaw());
            Vec3d dropAim = selfPos.add(dir.x * 4.5, -2.5, dir.z * 4.5);
            if (hasClearTrajectory(w, selfPos, dropAim, false)) { lastReason = "OK"; return new JumpPlan(selfPos, dropAim, false, false, false, "DROP_DOWN"); }
        }
        if (dy > 14.0) { lastReason = "TOO_HIGH"; return null; }
        if (hDist > 22.0) { lastReason = "TOO_FAR"; return null; }
        boolean directWalk = XysPathfinder.hasDirectWalkablePath(v, player);
        Vec3d directAim = pPos.add(0, 0.35, 0);
        if (directWalk) {
            if (Math.abs(dy) <= 1.5 && hDist >= 3.2 && hDist <= 6.2 && hasClearTrajectory(w, selfPos, directAim, false)) { lastReason = "OK"; return new JumpPlan(selfPos, directAim, false, false, true, "POUNCE"); }
            lastReason = "WALK"; return null;
        }
        if (Math.abs(dy) <= 2.2 && hDist >= 3.0 && hDist <= 11.5 && v.hasCleanLOS(player)) {
            if (hasClearTrajectory(w, selfPos, directAim, false)) { lastReason = "OK"; return new JumpPlan(selfPos, directAim, false, false, true, "SHORTCUT_JUMP"); }
        }
        JumpPlan gapDive = findGapDive(v, player);
        if (gapDive != null && dy <= 2.4) { lastReason = "OK"; return gapDive; }
        double minClearHoriz = Math.max(2.3, dy * 0.6);
        if (dy >= 1.5 && dy <= 7.2 && hDist >= minClearHoriz && hDist <= 10.5) {
            if (hasClearTrajectory(w, selfPos, directAim, false)) { lastReason = "OK"; return new JumpPlan(selfPos, directAim, false, false, true, "LEAP_DIRECT"); }
        }
        JumpPlan climb = findClimbingStep(v, player, failed);
        if (climb != null) { lastReason = "OK"; return climb; }
        lastReason = "NO_ROUTE"; return null;
    }

    public static JumpPlan findClimbingStep(XysDwellerEntity v, PlayerEntity player, Map<BlockPos, Integer> failed) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        Vec3d selfPos = v.getPos();
        Vec3d pPos = player.getPos();
        double curDistToPlayer = selfPos.distanceTo(pPos);

        BlockPos bestLedge = null;
        double bestScore = -Double.MAX_VALUE;

        for (int yOff = 1; yOff <= 7; yOff++) {
            for (int dx = -11; dx <= 11; dx++) {
                for (int dz = -11; dz <= 11; dz++) {
                    BlockPos cand = self.add(dx, yOff, dz);
                    if (failed.getOrDefault(cand, 0) >= 2) continue;
                    boolean tight = XysTactics.isTightHeadroom(w, cand);
                    if (!isValidLanding(w, cand, tight)) continue;

                    Vec3d cVec = Vec3d.ofBottomCenter(cand);
                    double distSelf = cVec.distanceTo(selfPos);
                    double horizSelf = Math.hypot(cVec.x - selfPos.x, cVec.z - selfPos.z);
                    double heightGain = cand.getY() - selfPos.y;
                    if (distSelf < 1.5 || distSelf > 12.5) continue;
                    if (horizSelf < Math.max(1.8, heightGain * 0.55)) continue;

                    double newDistToPlayer = cVec.distanceTo(pPos);
                    double progress = curDistToPlayer - newDistToPlayer;
                    if (heightGain < 1.5 && progress < 1.0) continue;

                    double horizToPlayer = Math.hypot(pPos.x - cVec.x, pPos.z - cVec.z);
                    boolean isRoofOverPlayer = (cand.getY() > pPos.y + 1.5) && (horizToPlayer <= 5.5);

                    double score = heightGain * 5.2 + progress * 2.8 - distSelf * 0.65;
                    if (isRoofOverPlayer) score += 18.0;
                    if (w.getBlockState(cand.down()).isIn(BlockTags.LEAVES)) score += 3.5;

                    if (score > bestScore) {
                        bestScore = score;
                        bestLedge = cand;
                    }
                }
            }
        }

        if (bestLedge == null) return null;

        Vec3d aim = Vec3d.ofBottomCenter(bestLedge).add(0, 0.15, 0);
        boolean tight = XysTactics.isTightHeadroom(w, bestLedge);
        if (hasClearTrajectory(w, selfPos, aim, tight)) {
            return new JumpPlan(selfPos, aim, tight, false, false, "PARKOUR_UP");
        }

        BlockPos takeoff = findTakeoffSpot(v, aim, tight, failed);
        if (takeoff != null) {
            return new JumpPlan(Vec3d.ofBottomCenter(takeoff), aim, tight, false, false, "PARKOUR_RUN");
        }
        return null;
    }

    private static BlockPos findTakeoffSpot(XysDwellerEntity v, Vec3d aim, boolean tight, Map<BlockPos, Integer> failed) {
        World w = v.getWorld();
        BlockPos base = BlockPos.ofFloored(aim.x, v.getY(), aim.z);
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int r = 2; r <= 8; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos pos = base.add(dx, dy, dz);
                        if (failed.getOrDefault(pos, 0) >= 2) continue;
                        if (!isValidLanding(w, pos, false)) continue;
                        Vec3d c = Vec3d.ofBottomCenter(pos);
                        double hd = Math.hypot(aim.x - c.x, aim.z - c.z);
                        if (hd < 2.1 || hd > 9.5) continue;
                        if (!hasClearTrajectory(w, c, aim, tight)) continue;

                        double score = -c.distanceTo(v.getPos()) * 1.4;
                        if (score > bestScore) {
                            bestScore = score;
                            best = pos;
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    public static BlockPos findSafeSpawnPos(net.minecraft.server.world.ServerWorld w, double cx, double cz, double minDist, double maxDist) {
        for (int i = 0; i < 16; i++) {
            double angle = w.getRandom().nextDouble() * Math.PI * 2.0;
            double dist = minDist + w.getRandom().nextDouble() * (maxDist - minDist);
            int tx = (int) Math.floor(cx + Math.cos(angle) * dist);
            int tz = (int) Math.floor(cz + Math.sin(angle) * dist);
            BlockPos top = w.getTopPosition(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(tx, 0, tz));
            if (!w.getBlockState(top).getFluidState().isEmpty() || !w.getBlockState(top.down()).isSolidBlock(w, top.down())) continue;
            net.minecraft.util.math.Box spawnBox = new net.minecraft.util.math.Box(top.getX() + 0.1, top.getY() + 0.05, top.getZ() + 0.1, top.getX() + 0.9, top.getY() + 2.0, top.getZ() + 0.9);
            if (w.isSpaceEmpty(spawnBox) && !isHazard(w, top)) return top;
        }
        return null;
    }

    public static Vec3d findAntiUnderPlayerSpot(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        Vec3d pPos = player.getPos();
        Vec3d best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int r = 3; r <= 8; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos pos = self.add(dx, dy, dz);
                        if (!isValidLanding(w, pos, false)) continue;
                        Vec3d c = Vec3d.ofBottomCenter(pos);
                        double hd = Math.hypot(pPos.x - c.x, pPos.z - c.z);
                        if (hd < 3.4 || hd > 10.5) continue;
                        double score = hd * 1.8 - c.distanceTo(v.getPos());
                        if (hasClearTrajectory(w, c, pPos.add(0, 0.35, 0), false)) score += 22.0;
                        if (score > bestScore) {
                            bestScore = score;
                            best = c;
                        }
                    }
                }
            }
        }
        return best;
    }
}
