package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import java.util.Map;

public final class XysTactics {
    private XysTactics() {}
    public static String lastRejectReason = "OK";

    public static final class LeapPlan {
        public final Vec3d takeoffPos;
        public final Vec3d aimPos;
        public final boolean crawlInFlight;
        public final boolean torpedo;
        public final String label;

        public LeapPlan(Vec3d takeoffPos, Vec3d aimPos, boolean crawlInFlight, boolean torpedo, String label) {
            this.takeoffPos = takeoffPos;
            this.aimPos = aimPos;
            this.crawlInFlight = crawlInFlight;
            this.torpedo = torpedo;
            this.label = label;
        }
    }

    public static LeapPlan evaluateLeap(XysDwellerEntity v, PlayerEntity player, AggressionTier tier, Map<BlockPos, Integer> failedTakeoffs) {
        if (tier == AggressionTier.GREEN) { lastRejectReason = "TIER"; return null; }
        double dy = player.getY() - v.getY();
        double hDist = Math.hypot(player.getX() - v.getX(), player.getZ() - v.getZ());
        if (dy > 8.5) { lastRejectReason = "TOO_HIGH"; return null; }
        if (dy < -12.0) { lastRejectReason = "TOO_LOW"; return null; }
        if (hDist > 16.0) { lastRejectReason = "TOO_FAR"; return null; }
        if (hasBlockedCeiling(v)) { lastRejectReason = "CEIL"; return null; }

        Vec3d selfPos = v.getPos();
        Vec3d playerCenter = player.getPos().add(0, 0.35, 0);

        if (dy >= 1.1) {
            if (hDist >= 1.2 && canDirectJumpTo(v, selfPos, playerCenter)) {
                lastRejectReason = "OK";
                return new LeapPlan(selfPos, playerCenter, false, false, "JUMP_DIRECT");
            }
            BlockPos ledge = findBestLedge(v, player, failedTakeoffs);
            if (ledge != null) {
                Vec3d aim = Vec3d.ofBottomCenter(ledge).add(0, 0.15, 0);
                boolean tight = isTightHeadroom(v.getWorld(), ledge);
                if (canDirectJumpTo(v, selfPos, aim)) {
                    lastRejectReason = "OK";
                    return new LeapPlan(selfPos, aim, tight, false, "LEDGE_NOW");
                }
                BlockPos takeoff = findTakeoffForTarget(v, aim, failedTakeoffs);
                if (takeoff != null) {
                    lastRejectReason = "OK";
                    return new LeapPlan(Vec3d.ofBottomCenter(takeoff), aim, tight, false, "LEDGE_RUN");
                }
            }
            BlockPos directTakeoff = findTakeoffForTarget(v, playerCenter, failedTakeoffs);
            if (directTakeoff != null) {
                lastRejectReason = "OK";
                return new LeapPlan(Vec3d.ofBottomCenter(directTakeoff), playerCenter, false, false, "RUN_UP");
            }
            lastRejectReason = "NO_LEDGE";
            return null;
        }

        if (hDist >= 2.6 && hDist <= 14.0 && Math.abs(dy) <= 3.0) {
            boolean needsTorpedo = XysPathfinder.shouldCrawlNow(v);
            if (canDirectJumpTo(v, selfPos, playerCenter)) {
                lastRejectReason = "OK";
                return new LeapPlan(selfPos, playerCenter, needsTorpedo, needsTorpedo, needsTorpedo ? "TORPEDO" : "POUNCE");
            }
        }

        lastRejectReason = "NO_LINE";
        return null;
    }

    public static Vec3d findRetreatSpotForLeap(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        Vec3d playerPos = player.getPos();
        Vec3d best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int r = 2; r <= 7; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos pos = self.add(dx, dy, dz);
                        if (!isStandable(w, pos, false)) continue;
                        Vec3d cand = Vec3d.ofBottomCenter(pos);
                        double hd = Math.hypot(playerPos.x - cand.x, playerPos.z - cand.z);
                        if (hd < 2.2 || hd > 9.5) continue;
                        double score = hd * 2.0 - cand.distanceTo(v.getPos());
                        if (canDirectJumpTo(v, cand, playerPos.add(0, 0.35, 0))) score += 25.0;
                        if (hasRaycastLOS(w, cand.add(0, 1.3, 0), player.getEyePos(), v)) score += 12.0;
                        if (score > bestScore) {
                            bestScore = score;
                            best = cand;
                        }
                    }
                }
            }
        }
        return best;
    }

    public static BlockPos findBestLedge(XysDwellerEntity v, PlayerEntity player, Map<BlockPos, Integer> failedTakeoffs) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        BlockPos pPos = player.getBlockPos();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int dy = 1; dy <= 7; dy++) {
            for (int dx = -7; dx <= 7; dx++) {
                for (int dz = -7; dz <= 7; dz++) {
                    BlockPos pos = self.add(dx, dy, dz);
                    if (failedTakeoffs.getOrDefault(pos, 0) >= 2) continue;
                    if (!isStandable(w, pos, true)) continue;
                    Vec3d c = Vec3d.ofBottomCenter(pos);
                    double distToPlayer = c.distanceTo(player.getPos());
                    double distFromSelf = c.distanceTo(v.getPos());
                    if (distFromSelf < 1.1 || distFromSelf > 9.5) continue;
                    double progress = v.getPos().distanceTo(player.getPos()) - distToPlayer;
                    double heightGain = pos.getY() - v.getY();
                    if (progress < -1.5 && heightGain < 1.5) continue;
                    double score = heightGain * 4.5 + progress * 3.5 - distFromSelf * 0.6;
                    if (hasRaycastLOS(w, c.add(0, 0.9, 0), player.getEyePos(), v)) score += 6.0;
                    if (score > bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        if (best != null) return best;

        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    BlockPos pos = pPos.add(dx, dy, dz);
                    if (failedTakeoffs.getOrDefault(pos, 0) >= 2) continue;
                    if (!isStandable(w, pos, true)) continue;
                    Vec3d c = Vec3d.ofBottomCenter(pos);
                    if (c.distanceTo(v.getPos()) <= 9.5) return pos;
                }
            }
        }
        return null;
    }

    public static BlockPos findTakeoffForTarget(XysDwellerEntity v, Vec3d aimPos, Map<BlockPos, Integer> failedTakeoffs) {
        World w = v.getWorld();
        BlockPos aimBlock = BlockPos.ofFloored(aimPos);
        double dy = aimPos.y - v.getY();
        double minHd = dy >= 3.5 ? 1.8 : 1.1;
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int r = 1; r <= 7; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int yOff = -1; yOff <= 2; yOff++) {
                        BlockPos pos = aimBlock.add(dx, -((int) Math.round(dy)) + yOff, dz);
                        if (failedTakeoffs.getOrDefault(pos, 0) >= 2) continue;
                        if (!isStandable(w, pos, false)) continue;
                        Vec3d c = Vec3d.ofBottomCenter(pos);
                        double hd = Math.hypot(aimPos.x - c.x, aimPos.z - c.z);
                        if (hd < minHd || hd > 8.5) continue;
                        if (!canDirectJumpTo(v, c, aimPos)) continue;
                        double score = -c.distanceTo(v.getPos()) * 1.5 - Math.abs(hd - Math.max(2.0, dy * 0.45));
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

    public static boolean canDirectJumpTo(XysDwellerEntity v, Vec3d from, Vec3d to) {
        World w = v.getWorld();
        BlockPos startFloor = BlockPos.ofFloored(from);
        if (!w.getBlockState(startFloor.up(2)).getCollisionShape(w, startFloor.up(2)).isEmpty()) return false;
        double dy = to.y - from.y;
        double peakOffset = dy > 0 ? dy + 1.15 : 1.05;
        Vec3d mid = from.add(to).multiply(0.5).add(0, peakOffset * 0.65, 0);
        if (!hasRaycastLOS(w, from.add(0, 0.8, 0), mid, v)) return false;
        return hasRaycastLOS(w, mid, to.add(0, 0.5, 0), v);
    }

    private static boolean hasRaycastLOS(World w, Vec3d from, Vec3d to, XysDwellerEntity v) {
        return w.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, v)).getType() == HitResult.Type.MISS;
    }

    public static Vec3d computeLeapVelocity(Vec3d from, Vec3d to, boolean torpedo) {
        Vec3d diff = to.subtract(from);
        double horiz = Math.hypot(diff.x, diff.z);
        double dy = diff.y;
        if (horiz < 0.05 && Math.abs(dy) < 0.1) return null;

        if (torpedo) {
            Vec3d dir = horiz > 0.05 ? new Vec3d(diff.x, 0, diff.z).normalize() : Vec3d.ZERO;
            return new Vec3d(dir.x * 0.92, Math.max(0.24, dy * 0.25 + 0.22), dir.z * 0.92);
        }

        double vy = dy > 0.2 ? Math.min(1.18, Math.sqrt(2.0 * 0.08 * (dy + 1.15))) : Math.max(0.42, 0.36 + horiz * 0.025);
        double tUp = vy / 0.08;
        double peakY = from.y + (vy * vy) / (2.0 * 0.08);
        double fallDist = Math.max(0.1, peakY - to.y);
        double tDown = Math.sqrt(2.0 * fallDist / 0.08);
        double totalTicks = Math.max(6.0, tUp + tDown);
        double vHoriz = Math.min(1.05, Math.max(0.26, (horiz / totalTicks) * 1.32));
        Vec3d dir = horiz > 0.05 ? new Vec3d(diff.x, 0, diff.z).normalize() : Vec3d.ZERO;
        return new Vec3d(dir.x * vHoriz, vy, dir.z * vHoriz);
    }

    public static boolean hasBlockedCeiling(XysDwellerEntity v) {
        World w = v.getWorld();
        BlockPos p = v.getBlockPos();
        return !w.getBlockState(p.up(2)).getCollisionShape(w, p.up(2)).isEmpty();
    }

    public static boolean isTightHeadroom(World w, BlockPos feet) {
        return w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty()
                && !w.getBlockState(feet.up(2)).getCollisionShape(w, feet.up(2)).isEmpty();
    }

    public static boolean isStandable(World w, BlockPos feet, boolean allowCrawlSpace) {
        BlockState below = w.getBlockState(feet.down());
        if (below.getCollisionShape(w, feet.down()).isEmpty() || below.isIn(BlockTags.FENCES) || below.isIn(BlockTags.WALLS)) return false;
        if (!w.getBlockState(feet).getCollisionShape(w, feet).isEmpty()) return false;
        if (allowCrawlSpace) return true;
        return w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty();
    }

    public static BlockPos findFlankPosition(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        Vec3d pPos = player.getPos();
        Vec3d toSelf = v.getPos().subtract(pPos);
        double baseAngle = Math.atan2(toSelf.z, toSelf.x);
        double[] offsets = new double[]{Math.PI * 0.55, -Math.PI * 0.55, Math.PI * 0.85, -Math.PI * 0.85};
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (double off : offsets) {
            double ang = baseAngle + off;
            for (double dist : new double[]{5.5, 8.5}) {
                BlockPos cand = BlockPos.ofFloored(pPos.x + Math.cos(ang) * dist, pPos.y, pPos.z + Math.sin(ang) * dist);
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos pos = cand.add(0, dy, 0);
                    if (!isStandable(w, pos, false)) continue;
                    double score = -Vec3d.ofBottomCenter(pos).distanceTo(v.getPos());
                    if (score > bestScore) { bestScore = score; best = pos; }
                }
            }
        }
        return best;
    }

    public static BlockPos findStealthCover(XysDwellerEntity v, PlayerEntity player, double minDist, double maxDist) {
        World w = v.getWorld();
        Vec3d pPos = player.getPos();
        Vec3d pEye = player.getEyePos();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            double ang = (Math.PI * 2.0 * i) / 36.0;
            double dist = minDist + ((i % 4) / 3.0) * (maxDist - minDist);
            BlockPos base = BlockPos.ofFloored(pPos.x + Math.cos(ang) * dist, pPos.y, pPos.z + Math.sin(ang) * dist);
            for (int dy = -3; dy <= 3; dy++) {
                BlockPos pos = base.add(0, dy, 0);
                if (!isStandable(w, pos, true)) continue;
                Vec3d eye = Vec3d.ofBottomCenter(pos).add(0, 1.3, 0);
                if (hasRaycastLOS(w, pEye, eye, v)) continue;
                double score = -Vec3d.ofBottomCenter(pos).distanceTo(v.getPos()) * 0.4;
                if (isTightHeadroom(w, pos)) score += 5.0;
                if (score > bestScore) { bestScore = score; best = pos; }
            }
        }
        return best;
    }

    public static Direction getHorizontalDirectionTo(Vec3d from, Vec3d to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        if (Math.abs(dx) >= Math.abs(dz)) return dx >= 0 ? Direction.EAST : Direction.WEST;
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }
}
