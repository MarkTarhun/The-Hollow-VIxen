package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.FoxEntity;
import net.minecraft.entity.passive.GolemEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;

class XysBrain {
    private final XysDwellerEntity v;

    enum StepType { MOVE, CRAWL, LEAP, BREAK }

    static class Step {
        StepType type;
        Vec3d pos;
        BlockPos block;

        Step(StepType type, Vec3d pos) { this.type = type; this.pos = pos; }
        Step(StepType type, BlockPos block) { this.type = type; this.block = block; }
    }

    private List<Step> plan = new ArrayList<>();
    private int planIndex = 0;
    private int planEscalation = 0;
    private int rebuildCooldown = 0;
    private long lastTargetPickAge = -100;

    int stepTicks = 0;
    Vec3d stepStartPos = null;
    int stepRepaths = 0;

    XysBrain(XysDwellerEntity v) { this.v = v; }

    Step currentStep() { return planIndex < plan.size() ? plan.get(planIndex) : null; }

    void clearPlan() {
        plan.clear();
        planIndex = 0;
        planEscalation = 0;
        stepTicks = 0;
        stepStartPos = null;
        stepRepaths = 0;
    }

    void notifyStepComplete() {
        planIndex++;
        stepTicks = 0;
        stepStartPos = null;
        stepRepaths = 0;
        if (planIndex >= plan.size()) planEscalation = 0;
    }

    void notifyStepFailed() {
        planEscalation = Math.min(2, planEscalation + 1);
        planIndex++;
        stepTicks = 0;
        stepStartPos = null;
        stepRepaths = 0;
    }

    void morphCurrentStep(StepType type, Vec3d pos) {
        Step s = currentStep();
        if (s == null) return;
        s.type = type;
        s.pos = pos;
        s.block = null;
        stepTicks = 0;
    }

    void evaluate(PlayerEntity player, double dist, boolean canSee, boolean inFov, float rep) {
        if (rebuildCooldown > 0) rebuildCooldown--;
        checkProgress(dist);

        if (v.exitingWater) return;

        boolean canTrans = v.canTransition();

        switch (v.currentState) {
            case BLACKOUT -> {
                if (v.blackoutTimer <= 0 || v.blackoutTargets.isEmpty()) toWatching(80);
                else if (dist < 15.0D && v.getRandomPublic().nextFloat() < 0.3f) flee(300);
                return;
            }
            case BREAKFAST -> {
                if (v.animalsToHunt <= 0 || v.breakfastTimer <= 0 || v.foodTarget == player) toWatching(80);
                else if (dist < 15.0D && canTrans) { v.foodTarget = null; flee(200); }
                return;
            }
            case RECOVERY -> {
                if (dist < 15.0D && canTrans) { v.foodTarget = null; flee(200); return; }
                if (v.getHealth() > v.getMaxHealth() * 0.9f) toWatching(60);
                return;
            }
            case FLEE -> {
                if (v.stateTimer <= 0) {
                    v.foodTarget = null;
                    if (v.getHealth() < v.getMaxHealth() * 0.9f || v.hunger < XysSocial.SATISFIED) {
                        v.setState(XysDwellerEntity.State.RECOVERY);
                    } else {
                        v.setState(XysDwellerEntity.State.WATCHING);
                    }
                    v.targetPosition = null;
                    v.watchHoldTimer = 60;
                }
                return;
            }
            case LEAP -> { return; }
            case ASSASSINATE -> {
                if (v.stateTimer <= 0 || dist > 15.0D) flee(120);
                return;
            }
        }

        float effRep = v.social.effectiveRep(player);

        if (v.hunger < XysSocial.HUNGRY && v.currentState != XysDwellerEntity.State.CHASE
                && v.currentState != XysDwellerEntity.State.LEAP) {
            if (hasFoodNear(player)) {
                v.startBreakfastEvent(1 + v.getRandomPublic().nextInt(2));
            } else if (effRep <= 90.0f && canTrans) {
                startChase(player, effRep);
            } else if (canTrans) {
                v.setState(XysDwellerEntity.State.RECOVERY);
            }
            return;
        }

        if (v.getHealth() < v.getMaxHealth() * 0.9f
                && v.currentState != XysDwellerEntity.State.CHASE
                && v.currentState != XysDwellerEntity.State.LEAP
                && canTrans && hasFoodAnywhere()) {
            v.setState(XysDwellerEntity.State.RECOVERY);
            return;
        }

        if (effRep >= 120.0f && (v.currentState == XysDwellerEntity.State.WATCHING
                || v.currentState == XysDwellerEntity.State.MOVING) && canTrans) {
            flee(300);
            return;
        }

        if (effRep <= 40.0f && (v.currentState == XysDwellerEntity.State.WATCHING
                || v.currentState == XysDwellerEntity.State.MOVING) && canTrans) {
            startChase(player, effRep);
            return;
        }

        if (v.currentState == XysDwellerEntity.State.INTRO) {
            if (v.targetPosition == null) v.targetPosition = selectObservationPoint(player, rep, true);
            if (v.targetPosition == null || v.squaredDistanceTo(v.targetPosition) < 16.0D || v.stateTimer <= 0) {
                toWatching(100);
            }
            return;
        }

        if (v.currentState == XysDwellerEntity.State.CHASE) {
            evaluateChase(player, dist, canSee, effRep);
            return;
        }

        if (v.currentState == XysDwellerEntity.State.WATCHING
                || v.currentState == XysDwellerEntity.State.MOVING) {
            evaluateWatch(player, dist, canSee, inFov, rep, effRep, canTrans);
        }
    }

    private void evaluateChase(PlayerEntity player, double dist, boolean canSee, float effRep) {
        Step s = currentStep();

        if (s != null && s.type == StepType.LEAP) {
            if (v.currentState == XysDwellerEntity.State.CHASE && v.isOnGround()
                    && v.age - v.lastLeapAge > 4) {
                if (s.pos.squaredDistanceTo(v.getPos()) < 20.0) notifyStepComplete();
                else notifyStepFailed();
            }
            return;
        }

        if (v.stateTimer <= 0) { flee(120); return; }

        if (dist > 60.0D && !canSee) {
            v.chaseLostSightTicks++;
            if (v.chaseLostSightTicks > 100) { toWatching(80); return; }
        } else {
            v.chaseLostSightTicks = 0;
        }

        if (v.noProgressTicks > 50) { flee(200); return; }

        if (s == null) {
            if (rebuildCooldown == 0) {
                buildPlan(player);
                rebuildCooldown = 15;
            }
            return;
        }

        if (s.type != StepType.LEAP && v.age % 10 == 0) {
            if (stepStartPos != null && v.squaredDistanceTo(stepStartPos) > 1.0) {
                stepStartPos = v.getPos();
                stepTicks = 0;
            }
            if (stepStartPos == null) stepStartPos = v.getPos();
        }
        stepTicks++;
        int limit = s.type == StepType.BREAK ? 220 : s.type == StepType.CRAWL ? 140 : 110;
        if (stepTicks > limit) notifyStepFailed();
    }

    private void buildPlan(PlayerEntity player) {
        plan.clear();
        planIndex = 0;
        stepTicks = 0;
        stepStartPos = null;
        stepRepaths = 0;

        double dist = v.distanceTo(player);
        Vec3d pp = player.getPos();
        boolean hasLOS = v.hasCleanLOS(player);
        double hDist = Math.sqrt((pp.x - v.getX()) * (pp.x - v.getX()) + (pp.z - v.getZ()) * (pp.z - v.getZ()));

        CrawlGap gap = findCrawlGap(player);
        if (gap != null) {
            plan.add(new Step(StepType.MOVE, gap.entry));
            plan.add(new Step(StepType.CRAWL, gap.exit));
            plan.add(new Step(StepType.MOVE, pp));
            return;
        }

        List<BlockPos> priority = findPriorityBlocks(player, 6.0, 3);
        if (!priority.isEmpty()) {
            for (BlockPos b : priority) plan.add(new Step(StepType.BREAK, b));
            plan.add(new Step(StepType.MOVE, pp));
            return;
        }

        if (hasLOS && dist >= 3.5 && dist <= XysDwellerEntity.MAX_LEAP_DISTANCE
                && v.leapCooldown <= 0 && v.canLeapTo(v.getPos(), pp.add(0, 1, 0))) {
            plan.add(new Step(StepType.LEAP, pp.add(0, 1, 0)));
            return;
        }

        if (v.getY() > pp.y + 2.0 && hDist < 7.0) {
            List<BlockPos> down = findLineBlocks(player, 2);
            if (!down.isEmpty()) {
                for (BlockPos b : down) plan.add(new Step(StepType.BREAK, b));
                plan.add(new Step(StepType.LEAP, pp.add(0, 1, 0)));
                return;
            }
        }

        Platform plat = findLeapPlatform(player);
        if (plat != null) {
            if (v.squaredDistanceTo(plat.takeoff) > 4.0) plan.add(new Step(StepType.MOVE, plat.takeoff));
            plan.add(new Step(StepType.LEAP, plat.landing));
            for (BlockPos b : plat.dig) plan.add(new Step(StepType.BREAK, b));
            plan.add(new Step(StepType.MOVE, pp));
            return;
        }

        List<BlockPos> line = findLineBlocks(player, planEscalation >= 1 ? 6 : 3);
        if (!line.isEmpty()) {
            for (BlockPos b : line) plan.add(new Step(StepType.BREAK, b));
            plan.add(new Step(StepType.MOVE, pp));
            return;
        }

        if (planEscalation >= 2) {
            List<BlockPos> any = findBlocksAroundPath(player);
            if (!any.isEmpty()) {
                for (BlockPos b : any) plan.add(new Step(StepType.BREAK, b));
                plan.add(new Step(StepType.MOVE, pp));
                return;
            }
        }

        plan.add(new Step(StepType.MOVE, pp));
    }

    static class CrawlGap {
        Vec3d entry, exit;
        CrawlGap(Vec3d e, Vec3d x) { entry = e; exit = x; }
    }

    private CrawlGap findCrawlGap(PlayerEntity player) {
        Vec3d dir = player.getPos().subtract(v.getPos());
        dir = new Vec3d(dir.x, 0, dir.z);
        if (dir.lengthSquared() < 4.0) return null;
        dir = dir.normalize();
        for (double d = 1.0; d <= 6.0; d += 0.5) {
            BlockPos p = BlockPos.ofFloored(v.getX() + dir.x * d, v.getY() + 0.2, v.getZ() + dir.z * d);
            if (!isCrawlGap(p)) continue;
            BlockPos beyond = p.add((int) Math.signum(dir.x), 0, (int) Math.signum(dir.z));
            if (!v.getWorld().getBlockState(beyond).getFluidState().isEmpty()) continue;
            Vec3d entry = Vec3d.ofCenter(p.add((int) -Math.signum(dir.x), -1, (int) -Math.signum(dir.z)));
            Vec3d exit = Vec3d.ofCenter(p.add((int) Math.signum(dir.x), -1, (int) Math.signum(dir.z)));
            return new CrawlGap(entry, exit);
        }
        return null;
    }

    private boolean isCrawlGap(BlockPos p) {
        BlockState feet = v.getWorld().getBlockState(p);
        BlockState head = v.getWorld().getBlockState(p.up());
        if (!feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) return false;
        boolean feetPass = feet.isAir() || feet.isOf(Blocks.COBWEB) || feet.isIn(BlockTags.CLIMBABLE);
        boolean headBlock = isBlocking(head);
        return feetPass && headBlock;
    }

    static boolean isBlocking(BlockState s) {
        return s.isSolidBlock(null, null) || s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.FENCE_GATES)
                || s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE) || s.isIn(BlockTags.WALLS);
    }

    private List<BlockPos> findPriorityBlocks(PlayerEntity player, double maxDist, int maxCount) {
        List<BlockPos> blocks = new ArrayList<>();
        Vec3d from = v.getEyePos();
        Vec3d to = player.getEyePos();
        Vec3d dir = to.subtract(from);
        double len = dir.length();
        if (len < 0.5) return blocks;
        dir = dir.normalize();
        for (double d = 0.5; d < Math.min(len, maxDist); d += 0.4) {
            BlockPos p = BlockPos.ofFloored(from.add(dir.multiply(d)));
            BlockState s = v.getWorld().getBlockState(p);
            if (blocks.contains(p)) continue;
            if (isPriorityBlock(s) && v.body.isBreakable(s)) {
                blocks.add(p);
                if (blocks.size() >= maxCount) break;
            }
        }
        return blocks;
    }

    private List<BlockPos> findLineBlocks(PlayerEntity player, int maxCount) {
        List<BlockPos> blocks = new ArrayList<>();
        Vec3d from = new Vec3d(v.getX(), v.getEyeY(), v.getZ());
        Vec3d to = player.getEyePos();
        Vec3d dir = to.subtract(from);
        double len = dir.length();
        if (len < 0.5) return blocks;
        dir = dir.normalize();
        for (double d = 0.5; d < len; d += 0.4) {
            BlockPos p = BlockPos.ofFloored(from.add(dir.multiply(d)));
            BlockState s = v.getWorld().getBlockState(p);
            if (blocks.contains(p) || !isBlocking(s)) continue;
            if (v.body.isBreakable(s)) {
                blocks.add(p);
                if (blocks.size() >= maxCount) break;
            } else {
                break;
            }
        }
        return blocks;
    }

    private List<BlockPos> findBlocksAroundPath(PlayerEntity player) {
        List<BlockPos> blocks = new ArrayList<>();
        var path = v.getNavigation().getCurrentPath();
        if (path == null) return blocks;
        for (int i = 0; i < path.getLength() && blocks.size() < 3; i++) {
            var node = path.getNode(i);
            if (node == null) continue;
            BlockPos p = new BlockPos(node.x, node.y + 1, node.z);
            BlockState s = v.getWorld().getBlockState(p);
            if (isBlocking(s) && v.body.isBreakable(s)) blocks.add(p);
        }
        return blocks;
    }

    static class Platform {
        Vec3d takeoff, landing;
        List<BlockPos> dig = new ArrayList<>();
    }

    private Platform findLeapPlatform(PlayerEntity player) {
        Vec3d pp = player.getPos();
        Platform best = null;
        double bestScore = -1e9;

        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                BlockPos top = v.getWorld().getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        BlockPos.ofFloored(pp.x + dx, pp.y + 4, pp.z + dz));
                double hDistToPlayer = Math.sqrt(Math.pow(top.getX() + 0.5 - pp.x, 2) + Math.pow(top.getZ() + 0.5 - pp.z, 2));
                if (hDistToPlayer > 7.0) continue;
                double heightDiff = top.getY() - pp.y;
                if (heightDiff < 1.0 || heightDiff > 7.0) continue;
                if (!v.getWorld().getBlockState(top).isAir() && !v.getWorld().getBlockState(top).isIn(BlockTags.LEAVES)) continue;
                if (!v.getWorld().getBlockState(top.up()).isAir()) continue;
                if (v.getWorld().getBlockState(top).getFluidState().isEmpty() == false) continue;
                if (!v.getWorld().getBlockState(top.down()).isSolidBlock(v.getWorld(), top.down())) continue;

                Vec3d landing = new Vec3d(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
                if (!v.canLeapTo(landing, pp.add(0, 1, 0)) && heightDiff <= 2.0) continue;

                List<BlockPos> dig = new ArrayList<>();
                if (heightDiff > 2.0) {
                    BlockPos above = BlockPos.ofFloored(pp).up(2);
                    BlockPos above2 = BlockPos.ofFloored(pp).up(3);
                    BlockState s1 = v.getWorld().getBlockState(above);
                    BlockState s2 = v.getWorld().getBlockState(above2);
                    if (isBlocking(s1) && v.body.isBreakable(s1)) dig.add(above);
                    if (isBlocking(s2) && v.body.isBreakable(s2)) dig.add(above2);
                }

                Vec3d takeoff = findTakeoff(landing, pp);
                if (takeoff == null) continue;

                double score = heightDiff * 6.0 - hDistToPlayer * 2.0 - landing.distanceTo(v.getPos()) * 0.8 + dig.size() * 5.0;
                if (score > bestScore) {
                    bestScore = score;
                    best = new Platform();
                    best.takeoff = takeoff;
                    best.landing = landing;
                    best.dig = dig;
                }
            }
        }
        return best;
    }

    private Vec3d findTakeoff(Vec3d landing, Vec3d pp) {
        Vec3d away = landing.subtract(pp);
        away = new Vec3d(away.x, 0, away.z);
        if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
        away = away.normalize();

        for (double r = 3.0; r <= 11.0; r += 1.5) {
            double tx = landing.x + away.x * r;
            double tz = landing.z + away.z * r;
            for (int dy = -2; dy <= 3; dy++) {
                BlockPos top = v.getWorld().getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        BlockPos.ofFloored(tx, landing.y + dy, tz));
                if (Math.abs(top.getY() - landing.y) > 3) continue;
                if (!v.getWorld().getBlockState(top).getFluidState().isEmpty()) continue;
                if (!v.getWorld().getBlockState(top.down()).isSolidBlock(v.getWorld(), top.down())) continue;
                if (!v.getWorld().getBlockState(top).isAir()) continue;
                if (!v.getWorld().getBlockState(top.up()).isAir()) continue;
                Vec3d t = new Vec3d(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
                if (v.canLeapTo(t, landing.add(0, 0.5, 0))) return t;
            }
        }
        return null;
    }

    private void evaluateWatch(PlayerEntity player, double dist, boolean canSee, boolean inFov,
                               float rep, float effRep, boolean canTrans) {
        double radius = observationRadius(rep);

        if (canTrans && v.gazeCooldown <= 0
                && (dist < 10.0D || (inFov && canSee && dist < gazeRadius(rep)))) {
            if (effRep >= 120.0f) {
                fleeAndNausea(player, 200);
                return;
            }
            if (effRep >= 70.0f) {
                if (v.getRandomPublic().nextBoolean()) fleeAndNausea(player, 200);
                else aggroStatue(player);
                return;
            }
            aggroStatue(player);
            return;
        }

        if (canTrans && tryBlackout(player, dist, rep)) return;

        if (dist < radius * 0.45 && canTrans) {
            if (rep >= 100.0f || effRep >= 110.0f) { flee(200); return; }
            v.targetPosition = selectObservationPoint(player, rep, false);
            if (v.targetPosition != null) v.setState(XysDwellerEntity.State.MOVING);
            return;
        }

        if (dist > radius * 1.5 && canTrans) {
            v.targetPosition = selectObservationPoint(player, rep, false);
            if (v.targetPosition != null) v.setState(XysDwellerEntity.State.MOVING);
            return;
        }

        if (v.currentState == XysDwellerEntity.State.WATCHING) {
            if (!canSee) {
                v.losBlockedTicks++;
                if (v.losBlockedTicks > 40 && canTrans) {
                    v.targetPosition = selectObservationPoint(player, rep, false);
                    v.losBlockedTicks = 0;
                    if (v.targetPosition != null) v.setState(XysDwellerEntity.State.MOVING);
                }
            } else {
                v.losBlockedTicks = 0;
            }

            boolean playerSeesMe = v.getWorld().raycast(new RaycastContext(player.getEyePos(),
                    new Vec3d(v.getX(), v.getEyeY(), v.getZ()), RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, player)).getType() == HitResult.Type.MISS;
            if (!playerSeesMe) v.hiddenFromPlayerTicks++;
            else v.hiddenFromPlayerTicks = 0;

            if (v.hiddenFromPlayerTicks > 100 && canTrans) {
                v.targetPosition = selectObservationPoint(player, rep, false);
                v.hiddenFromPlayerTicks = 0;
                if (v.targetPosition != null) v.setState(XysDwellerEntity.State.MOVING);
            }

            if (canTrans && effRep < 90.0f && dist < 12.0D && canSee
                    && v.getRandomPublic().nextFloat() < 0.3f && hasEscapeRoute(player)) {
                v.setState(XysDwellerEntity.State.ASSASSINATE);
                v.stateTimer = 150;
                v.didBiteThisChase = false;
                v.gazeCooldown = 200;
                return;
            }

            if (v.watchHoldTimer <= 0 && canTrans) {
                if (v.getRandomPublic().nextFloat() < 0.4f) {
                    v.targetPosition = selectObservationPoint(player, rep, false);
                    if (v.targetPosition != null) {
                        v.setState(XysDwellerEntity.State.MOVING);
                        return;
                    }
                }
                v.watchHoldTimer = 150 + v.getRandomPublic().nextInt(100);
            }
        } else {
            if (v.targetPosition == null) { toWatching(60); return; }
            if (v.squaredDistanceTo(v.targetPosition) < 9.0) {
                toWatching(100 + v.getRandomPublic().nextInt(60));
                return;
            }
            if (dist > 80.0D && v.navIdleTicks > 60) toWatching(40);
        }
    }

    private boolean hasEscapeRoute(PlayerEntity player) {
        if (v.hasCleanLOS(player)) return true;
        double pathLen = v.body.getPathLengthTo(player);
        return pathLen > 0 && pathLen < v.distanceTo(player) * 2.0;
    }

    private boolean tryBlackout(PlayerEntity player, double dist, float rep) {
        if (rep < 80.0f) return false;
        if (dist < 30.0D || dist > 80.0D) return false;
        long time = v.getWorld().getTimeOfDay() % 24000L;
        boolean night = time >= 13000L && time < 23000L;
        if (night && v.getRandomPublic().nextInt(120) == 0) {
            v.startBlackoutEvent();
            return true;
        }
        return false;
    }

    Vec3d selectObservationPoint(PlayerEntity player, float rep, boolean initial) {
        double radius = observationRadius(rep);
        Vec3d pp = player.getPos();
        List<Vec3d> candidates = new ArrayList<>();

        double baseAngle = initial ? v.getRandomPublic().nextDouble() * Math.PI * 2
                : Math.atan2(v.getZ() - pp.z, v.getX() - pp.x);
        for (int i = 0; i < 24; i++) {
            double angle = baseAngle + (i * Math.PI * 2) / 24.0;
            for (double r = Math.max(16.0, radius - 10.0); r <= radius + 10.0; r += 4.0) {
                Vec3d c = standableTop(pp.x + Math.cos(angle) * r, pp.z + Math.sin(angle) * r, pp.y);
                if (c == null) continue;
                double d = c.distanceTo(pp);
                if (d < 15.0 || d > 80.0) continue;
                if (!twoWayLOS(c.add(0, 1.6, 0), player)) continue;
                candidates.add(c);
            }
            if (candidates.size() >= 6) break;
        }

        if (candidates.isEmpty()) return null;

        Vec3d nearest = null;
        double nearestScore = 1e9;
        for (Vec3d c : candidates) {
            double d = c.distanceTo(pp);
            double score = Math.abs(d - radius) + c.distanceTo(v.getPos()) * 0.3;
            if (score < nearestScore) { nearestScore = score; nearest = c; }
        }
        return refine(nearest, player, radius);
    }

    private Vec3d refine(Vec3d base, PlayerEntity player, double radius) {
        BlockPos bp = BlockPos.ofFloored(base);
        Vec3d best = base;
        double bestScore = -1e9;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                Vec3d c = standableTop(bp.getX() + dx + 0.5, bp.getZ() + dz + 0.5, bp.getY());
                if (c == null) continue;
                double d = c.distanceTo(player.getPos());
                if (d < 12.0 || d > 85.0) continue;
                if (!twoWayLOS(c.add(0, 1.6, 0), player)) continue;
                double score = -Math.abs(d - radius) * 1.5;
                score -= c.distanceTo(v.getPos()) * 0.7;
                int heightDiff = (int) (c.y - player.getY());
                score += Math.max(-5, Math.min(8, heightDiff)) * 6;
                for (int dy = 1; dy <= 3; dy++) {
                    if (v.getWorld().getBlockState(BlockPos.ofFloored(c).up(dy)).isIn(BlockTags.LEAVES)) {
                        score += 25;
                        break;
                    }
                }
                if (score > bestScore) { bestScore = score; best = c; }
            }
        }
        return best;
    }

    private Vec3d standableTop(double x, double z, double refY) {
        BlockPos top = v.getWorld().getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.ofFloored(x, refY + 6, z));
        if (v.getWorld().getBlockState(top).getFluidState().isEmpty() == false) return null;
        if (v.getWorld().getBlockState(top.down()).getFluidState().isEmpty() == false) return null;
        if (!v.getWorld().getBlockState(top.down()).isSolidBlock(v.getWorld(), top.down())) return null;
        return new Vec3d(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
    }

    private boolean twoWayLOS(Vec3d eye, PlayerEntity player) {
        RaycastContext a = new RaycastContext(eye, player.getEyePos(), RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, v);
        if (v.getWorld().raycast(a).getType() != HitResult.Type.MISS) return false;
        RaycastContext b = new RaycastContext(player.getEyePos(), eye, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, player);
        return v.getWorld().raycast(b).getType() == HitResult.Type.MISS;
    }

    boolean isPlayerAccessible(PlayerEntity player) {
        if (v.distanceTo(player) < 8.0) return true;
        if (v.hasCleanLOS(player)) return true;
        if (v.canLeapTo(v.getPos(), player.getPos().add(0, 1, 0))) return true;
        double pathLen = v.body.getPathLengthTo(player);
        return pathLen > 0 && pathLen < v.distanceTo(player) * 2.5;
    }

    PlayerEntity selectBestTarget() {
        if (v.getWorld().isClient()) return null;
        if (v.currentTarget != null && v.currentTarget.isAlive()
                && !v.currentTarget.isCreative() && !v.currentTarget.isSpectator()
                && v.age - lastTargetPickAge < 100) {
            return v.currentTarget;
        }
        ServerWorld sw = (ServerWorld) v.getWorld();
        List<ServerPlayerEntity> players = sw.getPlayers();
        if (players.isEmpty()) return null;
        PlayerEntity best = null;
        double bestScore = -1e9;
        for (ServerPlayerEntity p : players) {
            if (p.isCreative() || p.isSpectator() || p.isDead()) continue;
            float rep = v.social.getReputation(p);
            double dist = v.distanceTo(p);
            double score = (150.0 - rep) * 1.5 + (dist < 50.0 ? 80.0 : 0.0) + (isPlayerAccessible(p) ? 40.0 : 0.0);
            if (score > bestScore) { bestScore = score; best = p; }
        }
        lastTargetPickAge = v.age;
        return best;
    }

    boolean shouldLookAtPlayer() {
        if (v.getNavigation().isIdle()) return true;
        return v.currentState == XysDwellerEntity.State.CHASE
                || v.currentState == XysDwellerEntity.State.ASSASSINATE
                || v.currentState == XysDwellerEntity.State.LEAP;
    }

    private void checkProgress(double dist) {
        if (v.age % 20 != 0) return;
        if (v.lastProgressDist < 0) { v.lastProgressDist = dist; return; }
        if (dist < v.lastProgressDist - 2.0) v.noProgressTicks = 0;
        else v.noProgressTicks++;
        v.lastProgressDist = dist;
    }

    private void startChase(PlayerEntity player, float effRep) {
        v.setState(XysDwellerEntity.State.CHASE);
        v.didBiteThisChase = false;
        v.chaseLostSightTicks = 0;
        v.noProgressTicks = 0;
        v.stateTimer = effRep < 40.0f ? 1200 : 600;
        clearPlan();
    }

    private void flee(int duration) {
        v.setState(XysDwellerEntity.State.FLEE);
        v.stateTimer = duration;
        v.foodTarget = null;
    }

    private void fleeAndNausea(PlayerEntity player, int duration) {
        flee(duration);
        v.gazeCooldown = 300;
        if (player instanceof ServerPlayerEntity sp) {
            sp.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 100, 0));
        }
        XysAudio.onGazeFlee(v);
    }

    private void aggroStatue(PlayerEntity player) {
        startChase(player, v.social.effectiveRep(player));
        v.statueLock = true;
        v.gazeCooldown = 300;
        XysAudio.onGazeAggro(v);
    }

    private void toWatching(int hold) {
        v.setState(XysDwellerEntity.State.WATCHING);
        v.targetPosition = null;
        v.watchHoldTimer = hold;
        v.navIdleTicks = 0;
    }

    private double observationRadius(float rep) {
        if (rep < 40.0) return 25.0;
        if (rep > 100.0) return 65.0;
        return 45.0;
    }

    private double gazeRadius(float rep) {
        if (rep < 40.0) return 20.0;
        if (rep > 100.0) return 40.0;
        return 30.0;
    }

    private boolean hasFoodNear(PlayerEntity player) {
        return !v.getWorld().getEntitiesByClass(LivingEntity.class, v.getBoundingBox().expand(100.0D),
                e -> isFood(e) && e.distanceTo(player) > 25.0).isEmpty();
    }

    private boolean hasFoodAnywhere() {
        return !v.getWorld().getEntitiesByClass(LivingEntity.class, v.getBoundingBox().expand(140.0D),
                XysBrain::isFood).isEmpty();
    }

    static boolean isFood(net.minecraft.entity.Entity e) {
        return (e instanceof AnimalEntity && !(e instanceof TameableEntity) && !(e instanceof FoxEntity))
                || e instanceof VillagerEntity || e instanceof GolemEntity;
    }

    private boolean isPriorityBlock(BlockState s) {
        return s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE)
                || s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS)
                || s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.FENCE_GATES)
                || s.isIn(BlockTags.WOOL) || s.isIn(BlockTags.LEAVES);
    }
}