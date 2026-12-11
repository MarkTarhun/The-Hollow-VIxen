package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.*;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.ArrayList;
import java.util.List;

public final class XysPathfinder {
    private XysPathfinder() {}

    public static boolean isWeakBarrier(BlockState state) {
        Block b = state.getBlock();
        return b instanceof DoorBlock || b instanceof TrapdoorBlock || b instanceof FenceGateBlock
                || b instanceof FenceBlock || b instanceof PaneBlock || b instanceof StainedGlassBlock
                || b instanceof TransparentBlock || state.isIn(BlockTags.DOORS)
                || state.isIn(BlockTags.TRAPDOORS) || state.isIn(BlockTags.FENCE_GATES) || state.isIn(BlockTags.FENCES);
    }

    public static boolean isIgnorableFoliage(BlockState state) {
        return state.isIn(BlockTags.LEAVES) || state.isIn(BlockTags.REPLACEABLE)
                || state.isIn(BlockTags.FLOWERS) || state.isIn(BlockTags.SAPLINGS) || state.getBlock() instanceof PlantBlock;
    }

    public static boolean isUnbreakable(World w, BlockPos pos, BlockState state) {
        if (state.isAir() || isIgnorableFoliage(state) || !state.getFluidState().isEmpty()) return true;
        float h = state.getHardness(w, pos);
        return h < 0.0f || h >= 45.0f;
    }

    public static boolean shouldCrawlNow(XysDwellerEntity v) {
        World w = v.getWorld();
        BlockPos feet = v.getBlockPos();
        if (!w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty()) return true;
        Vec3d vel = v.getVelocity();
        Vec3d look = Math.hypot(vel.x, vel.z) > 0.04
                ? new Vec3d(vel.x, 0, vel.z).normalize()
                : Vec3d.fromPolar(0, v.getYaw()).normalize();
        for (double dist : new double[]{0.75, 1.35, 1.95}) {
            BlockPos front = BlockPos.ofFloored(v.getX() + look.x * dist, v.getY() + 0.1, v.getZ() + look.z * dist);
            if (w.getBlockState(front).getCollisionShape(w, front).isEmpty()
                    && !w.getBlockState(front.up()).getCollisionShape(w, front.up()).isEmpty()) {
                return verifyTunnelLength(w, front, look, 6);
            }
        }
        return false;
    }

    private static boolean verifyTunnelLength(World w, BlockPos start, Vec3d dir, int maxLen) {
        for (int i = 1; i <= maxLen; i++) {
            BlockPos step = BlockPos.ofFloored(start.getX() + 0.5 + dir.x * i, start.getY(), start.getZ() + 0.5 + dir.z * i);
            if (!w.getBlockState(step).getCollisionShape(w, step).isEmpty()) return false;
            if (w.getBlockState(step.up()).getCollisionShape(w, step.up()).isEmpty()) return true;
        }
        return false;
    }

    public static BlockPos findCrawlEntranceNearPlayer(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos pPos = player.getBlockPos();
        Vec3d selfPos = v.getPos();
        BlockPos best = null;
        double bestCost = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos pos = pPos.add(dx, dy, dz);
                    if (!w.getBlockState(pos.down()).isSolidBlock(w, pos.down())) continue;
                    if (!w.getBlockState(pos).getCollisionShape(w, pos).isEmpty()) continue;
                    if (w.getBlockState(pos.up()).getCollisionShape(w, pos.up()).isEmpty()) continue;
                    for (Direction dir : Direction.Type.HORIZONTAL) {
                        BlockPos out = pos.offset(dir);
                        if (w.getBlockState(out).getCollisionShape(w, out).isEmpty()
                                && w.getBlockState(out.up()).getCollisionShape(w, out.up()).isEmpty()
                                && w.getBlockState(out.down()).isSolidBlock(w, out.down())) {
                            double penalty = pos.getSquaredDistance(pPos) * 2.5;
                            if (penalty > 36.0) continue;
                            double cost = Vec3d.ofBottomCenter(out).distanceTo(selfPos) + penalty;
                            if (cost < bestCost) {
                                bestCost = cost;
                                best = out;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    public static BlockPos findWeakBarrierOnWay(XysDwellerEntity v, PlayerEntity player, double maxRange) {
        World w = v.getWorld();
        Vec3d start = v.getPos().add(0, 0.8, 0);
        Vec3d diff = player.getPos().add(0, 0.8, 0).subtract(start);
        double len = diff.length();
        if (len < 0.5) return null;
        Vec3d dir = diff.normalize();
        double limit = Math.min(len, maxRange);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (double t = 0.6; t <= limit; t += 0.5) {
            BlockPos bp = BlockPos.ofFloored(start.add(dir.multiply(t)));
            for (BlockPos check : new BlockPos[]{bp, bp.up(), bp.down()}) {
                if (isWeakBarrier(w.getBlockState(check))) {
                    double d = Vec3d.ofCenter(check).distanceTo(v.getPos());
                    if (d < bestDist) {
                        bestDist = d;
                        best = check;
                    }
                }
            }
        }
        return best;
    }

    public static List<BlockPos> planBreachCorridor(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        Vec3d start = v.getPos().add(0, 0.6, 0);
        Vec3d diff = player.getPos().add(0, 0.6, 0).subtract(start);
        double totalDist = diff.length();
        List<BlockPos> corridor = new ArrayList<>();
        if (totalDist < 0.8) return corridor;
        Vec3d dir = diff.normalize();
        double scanDist = Math.min(totalDist, 12.0);
        for (double t = 0.7; t <= scanDist; t += 0.55) {
            BlockPos base = BlockPos.ofFloored(start.add(dir.multiply(t)));
            for (BlockPos candidate : new BlockPos[]{base, base.up()}) {
                if (corridor.contains(candidate)) continue;
                BlockState st = w.getBlockState(candidate);
                if (st.isAir() || isIgnorableFoliage(st)) continue;
                if (isUnbreakable(w, candidate, st)) return corridor;
                corridor.add(candidate);
                if (corridor.size() >= 10) return corridor;
            }
        }
        return corridor;
    }
}
