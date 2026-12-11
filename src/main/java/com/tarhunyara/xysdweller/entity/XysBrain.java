package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.block.BlockState;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import java.util.*;

public class XysBrain {
    private final XysDwellerEntity v;

    private String planLabel = "IDLE";
    private Vec3d lockedGoal = null;
    private Vec3d leapAimPos = null;
    private boolean leapCrawlPending = false;
    private boolean leapGapDivePending = false;
    private boolean leapTargetsPlayer = false;
    private boolean leapInAir = false;
    private int leapPrepareTicks = 0;

    private BlockPos lockedCrawlGoal = null;
    private int crawlLockTicks = 0;
    private int leapCooldown = 0;
    private int retreatCooldown = 0;
    private int planHoldTicks = 0;

    private final List<BlockPos> breachCorridor = new ArrayList<>();
    private BlockPos activeBreakPos = null;
    private float breakProgress = 0f;

    private Vec3d lastProgressPos = Vec3d.ZERO;
    private int stuckTicks = 0;
    private int repathTicks = 0;
    private final Map<BlockPos, Integer> failedTakeoffs = new HashMap<>();

    public XysBrain(XysDwellerEntity v) {
        this.v = v;
    }

    public String getCurrentPlanLabel() { return planLabel; }
    public int getStuckTicks() { return stuckTicks; }

    public void clearPlan() {
        lockedGoal = null;
        leapAimPos = null;
        leapCrawlPending = false;
        leapGapDivePending = false;
        leapTargetsPlayer = false;
        leapInAir = false;
        leapPrepareTicks = 0;
        lockedCrawlGoal = null;
        crawlLockTicks = 0;
        planHoldTicks = 0;
        breachCorridor.clear();
        activeBreakPos = null;
        breakProgress = 0f;
        planLabel = "IDLE";
    }

    public void onStateChanged(XysDwellerEntity.State prev, XysDwellerEntity.State next) {
        clearPlan();
        stuckTicks = 0;
        repathTicks = 0;
        if (next == XysDwellerEntity.State.CHASE) planLabel = "HUNT";
        else if (next == XysDwellerEntity.State.BREACH) planLabel = "BREACH";
        else if (next == XysDwellerEntity.State.LEAP) planLabel = "LEAP";
        else planLabel = next.name();
    }

    public void tick(PlayerEntity player, AggressionTier tier) {
        if (leapCooldown > 0) leapCooldown--;
        if (retreatCooldown > 0) retreatCooldown--;
        if (crawlLockTicks > 0) crawlLockTicks--;
        if (planHoldTicks > 0) planHoldTicks--;
        if (v.age % 240 == 0) failedTakeoffs.clear();

        if (XysParkour.isHazard(v.getWorld(), v.getBlockPos())) {
            v.addVelocity((v.getRandom().nextDouble() - 0.5) * 0.65, 0.45, (v.getRandom().nextDouble() - 0.5) * 0.65);
            v.velocityDirty = true;
        }

        updateStuckTracker();

        switch (v.currentState) {
            case INTRO -> tickIntro(player);
            case WATCHING -> tickWatching(player, tier);
            case MOVING -> tickMoving(player, tier);
            case ASSASSINATE -> tickAssassinate(player, tier);
            case CHASE -> tickChase(player, tier);
            case BREACH -> tickBreach(player, tier);
            case LEAP -> tickLeap(player, tier);
            case FLEE -> tickFlee(player);
            case RECOVERY -> tickRecovery(player);
            case BREAKFAST -> tickBreakfast(player);
            case BLACKOUT -> tickBlackout(player);
        }
    }

    private void updateStuckTracker() {
        if (v.currentState == XysDwellerEntity.State.WATCHING || v.currentState == XysDwellerEntity.State.INTRO
                || v.currentState == XysDwellerEntity.State.BLACKOUT || v.currentState == XysDwellerEntity.State.RECOVERY) {
            stuckTicks = 0;
            lastProgressPos = v.getPos();
            return;
        }
        if (v.getPos().squaredDistanceTo(lastProgressPos) > 0.14) {
            stuckTicks = Math.max(0, stuckTicks - 2);
            lastProgressPos = v.getPos();
        } else {
            stuckTicks++;
        }
    }

    private void tickIntro(PlayerEntity player) {
        planLabel = "INTRO";
        v.getLookControl().lookAt(player, 25f, 25f);
        if (v.stateTimer >= 35) v.setState(XysDwellerEntity.State.WATCHING);
    }

    private void tickWatching(PlayerEntity player, AggressionTier tier) {
        planLabel = "STALK";
        v.getNavigation().stop();
        v.getLookControl().lookAt(player, 30f, 30f);
        double dist = v.distanceTo(player);
        if (v.forcedDuration > 0) return;

        if (tier == AggressionTier.RED && dist <= 48.0) {
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }
        if (tier == AggressionTier.ORANGE && dist <= 22.0 && !isPlayerLookingAtMe(player)) {
            v.setState(XysDwellerEntity.State.ASSASSINATE);
            return;
        }
        if (v.stateTimer > 45 && (dist > 36.0 || !v.hasCleanLOS(player) || v.stateTimer > 95)) {
            v.setState(XysDwellerEntity.State.MOVING);
        }
    }

    private void tickMoving(PlayerEntity player, AggressionTier tier) {
        double dist = v.distanceTo(player);
        if (v.forcedDuration <= 0 && tier == AggressionTier.RED && dist <= 44.0) {
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }
        if (v.forcedDuration <= 0 && (tier == AggressionTier.ORANGE || tier == AggressionTier.RED)
                && dist <= 20.0 && !isPlayerLookingAtMe(player)) {
            v.setState(XysDwellerEntity.State.ASSASSINATE);
            return;
        }
        if (lockedGoal == null || v.getPos().distanceTo(lockedGoal) < 1.8 || repathTicks++ >= 40) {
            repathTicks = 0;
            BlockPos cover = XysTactics.findStealthCover(v, player, 10.0, 22.0);
            if (cover == null) cover = XysTactics.findFlankPosition(v, player);
            if (cover != null) {
                lockedGoal = Vec3d.ofBottomCenter(cover);
                planLabel = "REPOS";
                v.getNavigation().startMovingTo(lockedGoal.x, lockedGoal.y, lockedGoal.z, 1.18);
            } else {
                if (v.stateTimer > 30) v.setState(XysDwellerEntity.State.WATCHING);
                return;
            }
        }
        if (v.hasCleanLOS(player) && dist >= 11.0 && dist <= 24.0 && v.stateTimer > 50) {
            v.setState(XysDwellerEntity.State.WATCHING);
        }
    }

    private void tickAssassinate(PlayerEntity player, AggressionTier tier) {
        planLabel = "SNEAK";
        double dist = v.distanceTo(player);
        if (dist <= 2.35 && v.tryBiteTarget(player, tier)) return;
        if (isPlayerLookingAtMe(player) && dist > 6.5) {
            if (tier == AggressionTier.YELLOW) {
                v.setState(XysDwellerEntity.State.MOVING);
            } else {
                v.setState(XysDwellerEntity.State.CHASE);
            }
            return;
        }
        if (repathTicks++ >= 10) {
            repathTicks = 0;
            v.getNavigation().startMovingTo(player, 1.38);
        }
    }

    private void tickChase(PlayerEntity player, AggressionTier tier) {
        double dist = v.distanceTo(player);
        double dy = player.getY() - v.getY();
        double hDist = Math.hypot(player.getX() - v.getX(), player.getZ() - v.getZ());

        if (dist <= 2.45 && v.tryBiteTarget(player, tier)) return;

        if ("RETREAT_JUMP".equals(planLabel) && lockedGoal != null) {
            v.getLookControl().lookAt(player, 40f, 40f);
            if (v.getPos().distanceTo(lockedGoal) <= 1.35 || stuckTicks >= 22) {
                lockedGoal = null;
                leapCooldown = 0;
                XysParkour.JumpPlan retry = XysParkour.planParkour(v, player, tier, failedTakeoffs);
                if (retry != null) {
                    startLeapPlan(retry);
                    return;
                }
                planLabel = "HUNT:NO_SPOT";
            } else {
                if (repathTicks++ >= 6) {
                    repathTicks = 0;
                    v.getNavigation().startMovingTo(lockedGoal.x, lockedGoal.y, lockedGoal.z, 1.45);
                }
                return;
            }
        }

        if (leapCooldown <= 0 && planHoldTicks <= 0) {
            XysParkour.JumpPlan plan = XysParkour.planParkour(v, player, tier, failedTakeoffs);
            if (plan != null) {
                startLeapPlan(plan);
                return;
            }

            if (dy >= 1.5 && hDist < 2.8 && retreatCooldown <= 0) {
                Vec3d spot = XysParkour.findAntiUnderPlayerSpot(v, player);
                if (spot != null) {
                    lockedGoal = spot;
                    planLabel = "RETREAT_JUMP";
                    retreatCooldown = 40;
                    planHoldTicks = 18;
                    stuckTicks = 0;
                    v.getNavigation().startMovingTo(spot.x, spot.y, spot.z, 1.45);
                    return;
                }
            }
        }

        if (lockedCrawlGoal != null && crawlLockTicks > 0) {
            planLabel = "CRAWL_GAP";
            v.forceCrawlTicks = 10;
            v.setCrawling(true);
            Vec3d gapCenter = Vec3d.ofBottomCenter(lockedCrawlGoal);
            if (v.getPos().distanceTo(gapCenter) < 0.85) {
                lockedCrawlGoal = null;
                crawlLockTicks = 0;
            } else {
                v.getMoveControl().moveTo(gapCenter.x, gapCenter.y, gapCenter.z, 1.25);
                if (stuckTicks >= 14 && v.isOnGround()) {
                    Vec3d dir = gapCenter.subtract(v.getPos()).normalize();
                    v.setVelocity(dir.x * 0.48, 0.36, dir.z * 0.48);
                    v.velocityDirty = true;
                }
                if (repathTicks++ >= 8) {
                    repathTicks = 0;
                    v.getNavigation().startMovingTo(gapCenter.x, gapCenter.y, gapCenter.z, 1.25);
                }
                return;
            }
        }

        BlockPos weak = XysPathfinder.findWeakBarrierOnWay(v, player, 2.5);
        if (weak != null && tier.canBreakWeakBarriers()) {
            breakBlockInstant(weak);
            planLabel = "SMASH";
            return;
        }

        boolean directWalk = XysPathfinder.hasDirectWalkablePath(v, player);
        if (!directWalk && (v.getNavigation().isIdle() || stuckTicks >= 28)) {
            if (crawlLockTicks <= 0) {
                BlockPos crawl = XysPathfinder.findCrawlEntranceBetween(v, player);
                if (crawl != null) {
                    lockedCrawlGoal = crawl;
                    crawlLockTicks = 85;
                    v.forceCrawlTicks = 14;
                    v.setCrawling(true);
                    planLabel = "CRAWL_GAP";
                    v.getNavigation().startMovingTo(crawl.getX() + 0.5, crawl.getY(), crawl.getZ() + 0.5, 1.25);
                    return;
                }
            }
        }

        if (stuckTicks >= 38 && tier.canBreakWeakBarriers()) {
            List<BlockPos> unstuck = XysPathfinder.planUnstuckBreak(v, player);
            if (!unstuck.isEmpty()) {
                breachCorridor.clear();
                breachCorridor.addAll(unstuck);
                v.setState(XysDwellerEntity.State.BREACH);
                return;
            }
        }

        planLabel = "HUNT:" + XysParkour.lastReason;
        if (repathTicks++ >= 7) {
            repathTicks = 0;
            double chaseSpeed = (dist >= 6.5 && dist <= 24.0) ? 1.54 : 1.40;
            v.getNavigation().startMovingTo(player, chaseSpeed);
        }
    }

    private void startLeapPlan(XysParkour.JumpPlan plan) {
        v.setState(XysDwellerEntity.State.LEAP);
        lockedGoal = plan.takeoffPos;
        leapAimPos = plan.aimPos;
        leapCrawlPending = plan.crawlHitbox;
        leapGapDivePending = plan.gapDive;
        leapTargetsPlayer = plan.targetsPlayer;
        leapInAir = false;
        leapPrepareTicks = 0;
        planLabel = plan.label;
    }

    private void tickLeap(PlayerEntity player, AggressionTier tier) {
        if (leapAimPos == null) {
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }

        if (!leapInAir) {
            double distToTakeoff = lockedGoal != null ? v.getPos().distanceTo(lockedGoal) : 0.0;
            if (lockedGoal != null && distToTakeoff > 1.25) {
                planLabel = "LEAP_RUN";
                v.getNavigation().startMovingTo(lockedGoal.x, lockedGoal.y, lockedGoal.z, 1.45);
                if (v.stateTimer > 80 || stuckTicks > 24) {
                    failedTakeoffs.merge(BlockPos.ofFloored(lockedGoal), 1, Integer::sum);
                    leapCooldown = 16;
                    v.setState(XysDwellerEntity.State.CHASE);
                }
                return;
            }

            planLabel = "LEAP_AIM";
            v.getNavigation().stop();
            Vec3d liveAim = (leapTargetsPlayer && player.getY() - v.getY() >= 0.8 && v.distanceTo(player) <= 10.5)
                    ? player.getPos().add(0, 0.35, 0)
                    : leapAimPos;

            double dx = liveAim.x - v.getX();
            double dz = liveAim.z - v.getZ();
            float desiredYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
            v.currentYaw = MathHelper.lerpAngleDegrees(0.45f, v.currentYaw, desiredYaw);
            v.setYaw(v.currentYaw);
            v.bodyYaw = v.currentYaw;
            v.headYaw = v.currentYaw;
            v.getLookControl().lookAt(liveAim.x, liveAim.y, liveAim.z, 80f, 80f);

            if (leapCrawlPending) {
                v.forceCrawlTicks = 14;
                v.setCrawling(true);
            }

            leapPrepareTicks++;
            float yawError = Math.abs(MathHelper.wrapDegrees(desiredYaw - v.currentYaw));
            if (leapPrepareTicks < 5 || yawError > 18.0f) {
                if (leapPrepareTicks > 18) {
                    leapCooldown = 12;
                    v.setState(XysDwellerEntity.State.CHASE);
                }
                return;
            }

            v.performLeap(liveAim, leapCrawlPending, leapGapDivePending);
            if (!v.isLeaping) {
                leapCooldown = 16;
                v.setState(XysDwellerEntity.State.CHASE);
                return;
            }
            leapInAir = true;
            planLabel = leapGapDivePending ? "DIVE_AIR" : "AIRBORNE";
            return;
        }

        if (v.distanceTo(player) <= 2.65 && v.tryBiteTarget(player, tier)) {
            finishLeap(14);
            return;
        }

        Vec3d steerTarget = (leapTargetsPlayer && v.distanceTo(player) <= 9.0) ? player.getPos().add(0, 0.3, 0) : leapAimPos;
        Vec3d diff = steerTarget.subtract(v.getPos());
        double horiz = Math.hypot(diff.x, diff.z);
        if (horiz > 0.25 && v.flightTicks <= 20) {
            Vec3d dir = new Vec3d(diff.x, 0, diff.z).normalize();
            Vec3d cur = v.getVelocity();
            double speed = Math.max(0.34, Math.hypot(cur.x, cur.z));
            v.setVelocity(cur.x * 0.72 + dir.x * speed * 0.28, cur.y, cur.z * 0.72 + dir.z * speed * 0.28);
            v.velocityDirty = true;
        }

        if ((v.isOnGround() && v.flightTicks > 3) || v.flightTicks > 42) {
            if (lockedGoal != null && v.getPos().distanceTo(leapAimPos) > 2.2) {
                failedTakeoffs.merge(BlockPos.ofFloored(lockedGoal), 1, Integer::sum);
            }
            finishLeap(14);
        }
    }

    private void finishLeap(int cooldown) {
        v.isLeaping = false;
        v.crawlInFlight = false;
        v.flightTicks = 0;
        leapInAir = false;
        leapCooldown = cooldown;
        v.setState(XysDwellerEntity.State.CHASE);
    }

    private void tickBreach(PlayerEntity player, AggressionTier tier) {
        planLabel = "UNSTUCK";
        if (v.distanceTo(player) <= 2.4 && v.tryBiteTarget(player, tier)) return;

        if (breachCorridor.isEmpty()) {
            breachCorridor.addAll(XysPathfinder.planUnstuckBreak(v, player));
            if (breachCorridor.isEmpty()) {
                v.setState(XysDwellerEntity.State.CHASE);
                return;
            }
        }

        BlockPos targetBlock = breachCorridor.get(0);
        BlockState state = v.getWorld().getBlockState(targetBlock);
        if (state.isAir() || XysPathfinder.isIgnorableFoliage(state)) {
            breachCorridor.remove(0);
            activeBreakPos = null;
            breakProgress = 0f;
            return;
        }

        if (XysPathfinder.isUnbreakable(v.getWorld(), targetBlock, state)) {
            breachCorridor.clear();
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }

        double distToBlock = Vec3d.ofCenter(targetBlock).distanceTo(v.getPos());
        if (distToBlock > 2.85) {
            v.getNavigation().startMovingTo(targetBlock.getX() + 0.5, targetBlock.getY(), targetBlock.getZ() + 0.5, 1.25);
            if (stuckTicks > 85) v.setState(XysDwellerEntity.State.CHASE);
            return;
        }

        v.getNavigation().stop();
        v.getLookControl().lookAt(targetBlock.getX() + 0.5, targetBlock.getY() + 0.5, targetBlock.getZ() + 0.5, 45f, 45f);
        if (!targetBlock.equals(activeBreakPos)) {
            activeBreakPos = targetBlock;
            breakProgress = 0f;
        }

        float hardness = Math.max(0.2f, state.getHardness(v.getWorld(), targetBlock));
        float step = XysPathfinder.isWeakBarrier(state) ? 1.0f : (0.34f / hardness);
        breakProgress += step;

        if (v.age % 4 == 0 && v.getWorld() instanceof ServerWorld sw) {
            v.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            sw.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                    targetBlock.getX() + 0.5, targetBlock.getY() + 0.5, targetBlock.getZ() + 0.5, 6, 0.25, 0.25, 0.25, 0.05);
            sw.playSound(null, targetBlock, state.getSoundGroup().getHitSound(), SoundCategory.HOSTILE, 0.8f, 0.9f);
        }

        if (breakProgress >= 1.0f) {
            v.getWorld().breakBlock(targetBlock, true, v);
            breachCorridor.remove(0);
            activeBreakPos = null;
            breakProgress = 0f;
            stuckTicks = 0;
            if (breachCorridor.isEmpty()) v.setState(XysDwellerEntity.State.CHASE);
        }
    }

    private void breakBlockInstant(BlockPos pos) {
        v.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        v.getWorld().breakBlock(pos, true, v);
    }

    private void tickFlee(PlayerEntity player) {
        planLabel = "FLEE";
        if (repathTicks++ >= 10) {
            repathTicks = 0;
            v.moveAwayFromPlayer(player, 1.48);
        }
    }

    private void tickRecovery(PlayerEntity player) {
        planLabel = "RECOVER";
        v.getNavigation().stop();
        if (v.stateTimer >= 30) v.setState(XysDwellerEntity.State.CHASE);
    }

    private void tickBreakfast(PlayerEntity player) {
        planLabel = "FEED";
        AnimalEntity prey = v.findNearestAnimal(24.0);
        if (prey == null) {
            v.setState(XysDwellerEntity.State.WATCHING);
            return;
        }
        if (v.distanceTo(prey) <= 2.2) {
            v.getNavigation().stop();
            v.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            prey.damage(v.getDamageSources().mobAttack(v), 20.0f);
            v.hunger = Math.max(0.0f, v.hunger - 25.0f);
            XysAudio.onBite(v, player);
            v.setState(XysDwellerEntity.State.WATCHING);
        } else if (repathTicks++ >= 10) {
            repathTicks = 0;
            v.getNavigation().startMovingTo(prey, 1.3);
        }
    }

    private void tickBlackout(PlayerEntity player) {
        planLabel = "BLACKOUT";
        v.getNavigation().stop();
        if (v.forcedDuration <= 0 && v.stateTimer >= 80) {
            v.setState(XysDwellerEntity.State.WATCHING);
        }
    }

    private boolean isPlayerLookingAtMe(PlayerEntity player) {
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d toMe = v.getEyePos().subtract(player.getEyePos()).normalize();
        return look.dotProduct(toMe) > 0.78;
    }
}
