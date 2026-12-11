package com.tarhunyara.xysdweller.entity;

import net.minecraft.block.*;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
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

    public static boolean isOneBlockGap(World w, BlockPos pos) {
        BlockState lower = w.getBlockState(pos);
        BlockState upper = w.getBlockState(pos.up());
        return (lower.getCollisionShape(w, pos).isEmpty() || isIgnorableFoliage(lower))
                && !upper.getCollisionShape(w, pos.up()).isEmpty()
                && !isIgnorableFoliage(upper);
    }

    public static boolean hasDirectWalkablePath(XysDwellerEntity v, PlayerEntity player) {
        if (Math.abs(player.getY() - v.getY()) >= 1.6) return false;
        Path path = v.getNavigation().findPathTo(player, 1);
        if (path == null || !path.reachesTarget()) return false;
        double straight = v.distanceTo(player);
        return path.getLength() <= straight + 4.5;
    }

    public static boolean shouldCrawlNow(XysDwellerEntity v) {
        World w = v.getWorld();
        Box upper = new Box(v.getX() - 0.36, v.getY() + 0.76, v.getZ() - 0.36, v.getX() + 0.36, v.getY() + 1.56, v.getZ() + 0.36);
        if (!w.isSpaceEmpty(v, upper)) return true;

        Vec3d vel = v.getVelocity();
        Vec3d look = Math.hypot(vel.x, vel.z) > 0.03
                ? new Vec3d(vel.x, 0, vel.z).normalize()
                : Vec3d.fromPolar(0, v.getYaw()).normalize();

        for (double dist : new double[]{0.55, 1.05}) {
            BlockPos front = BlockPos.ofFloored(v.getX() + look.x * dist, v.getY() + 0.15, v.getZ() + look.z * dist);
            if (!w.getBlockState(front).getCollisionShape(w, front).isEmpty()) return false;
            if (isOneBlockGap(w, front)) return true;
        }
        return false;
    }

    public static BlockPos findCrawlEntranceBetween(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        BlockPos self = v.getBlockPos();
        Vec3d selfPos = v.getPos();
        Vec3d pVec = player.getPos();
        double curDist = selfPos.distanceTo(pVec);
        BlockPos best = null;
        double bestCost = Double.MAX_VALUE;

        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos pos = self.add(dx, dy, dz);
                    if (w.getBlockState(pos.down()).getCollisionShape(w, pos.down()).isEmpty()) continue;
                    if (!isOneBlockGap(w, pos)) continue;

                    for (Direction dir : Direction.Type.HORIZONTAL) {
                        BlockPos out = pos.offset(dir);
                        BlockPos inside = pos.offset(dir.getOpposite());
                        if (!w.getBlockState(out).getCollisionShape(w, out).isEmpty()) continue;
                        if (w.getBlockState(out.down()).getCollisionShape(w, out.down()).isEmpty()) continue;
                        if (!w.getBlockState(inside).getCollisionShape(w, inside).isEmpty()) continue;

                        Vec3d insideVec = Vec3d.ofBottomCenter(inside);
                        Vec3d outVec = Vec3d.ofBottomCenter(out);
                        if (insideVec.distanceTo(pVec) >= outVec.distanceTo(pVec) - 0.25) continue;
                        if (insideVec.distanceTo(pVec) >= curDist - 0.5) continue;

                        double cost = outVec.distanceTo(selfPos) + insideVec.distanceTo(pVec) * 1.4;
                        if (cost < bestCost) {
                            bestCost = cost;
                            best = pos;
                        }
                    }
                }
            }
        }
        return best;
    }

    public static BlockPos findWeakBarrierOnWay(XysDwellerEntity v, PlayerEntity player, double maxRange) {
        World w = v.getWorld();
        Vec3d start = v.getPos().add(0, 0.7, 0);
        Vec3d diff = player.getPos().add(0, 0.7, 0).subtract(start);
        double len = diff.length();
        if (len < 0.5) return null;
        Vec3d dir = diff.normalize();
        double limit = Math.min(len, maxRange);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (double t = 0.5; t <= limit; t += 0.5) {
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

    public static List<BlockPos> planUnstuckBreak(XysDwellerEntity v, PlayerEntity player) {
        World w = v.getWorld();
        List<BlockPos> targets = new ArrayList<>();
        Vec3d look = new Vec3d(player.getX() - v.getX(), 0, player.getZ() - v.getZ());
        if (look.lengthSquared() < 0.01) look = Vec3d.fromPolar(0, v.getYaw());
        look = look.normalize();

        BlockPos frontFeet = BlockPos.ofFloored(v.getX() + look.x * 1.1, v.getY() + 0.2, v.getZ() + look.z * 1.1);
        for (BlockPos bp : new BlockPos[]{frontFeet, frontFeet.up(), v.getBlockPos().up(), v.getBlockPos().up(2)}) {
            if (targets.contains(bp)) continue;
            BlockState st = w.getBlockState(bp);
            if (st.isAir() || isIgnorableFoliage(st)) continue;
            if (!isUnbreakable(w, bp, st)) targets.add(bp);
            if (targets.size() >= 3) break;
        }
        return targets;
    }
}
