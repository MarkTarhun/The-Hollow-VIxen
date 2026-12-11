package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.block.BlockState;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.ArrayList;
import java.util.List;

public class XysBrain {
    private final XysDwellerEntity v;
    private final List<BlockPos> breachQueue = new ArrayList<>();
    private BlockPos activeBreakTarget = null;
    private int breakTicks = 0;

    private XysTactics.LeapPlan pendingLeap = null;
    private int leapPrepTicks = 0;
    private int leapCooldown = 0;

    private int stuckTicks = 0;
    private Vec3d lastPos = Vec3d.ZERO;
    private int attackCooldown = 0;
    private int decisionLockTicks = 0;
    private BlockPos lockedCrawlGoal = null;

    public XysBrain(XysDwellerEntity v) {
        this.v = v;
    }

    public void clearPlan() {
        breachQueue.clear();
        activeBreakTarget = null;
        breakTicks = 0;
        pendingLeap = null;
        leapPrepTicks = 0;
        lockedCrawlGoal = null;
        decisionLockTicks = 0;
    }

    public void onStateChanged(XysDwellerEntity.State prev, XysDwellerEntity.State next) {
        if (next != XysDwellerEntity.State.BREACH) {
            breachQueue.clear();
            activeBreakTarget = null;
            breakTicks = 0;
        }
        if (next != XysDwellerEntity.State.LEAP) {
            pendingLeap = null;
            leapPrepTicks = 0;
        }
    }

    public String getCurrentPlanLabel() {
        if (v.currentState == XysDwellerEntity.State.BREACH) return "BREACH(" + breachQueue.size() + ")";
        if (pendingLeap != null) return pendingLeap.torpedo ? "TORPEDO" : (pendingLeap.crawlInFlight ? "LEAP_CRAWL" : "LEAP");
        if (activeBreakTarget != null) return "SMASH";
        if (lockedCrawlGoal != null || v.isCrawling()) return "CRAWL";
        return "HUNT";
    }

    public void tick(PlayerEntity player, AggressionTier tier) {
        if (leapCooldown > 0) leapCooldown--;
        if (attackCooldown > 0) attackCooldown--;
        if (decisionLockTicks > 0) decisionLockTicks--;
        updateStuckDetector();

        switch (v.currentState) {
            case INTRO -> tickIntro(player, tier);
            case WATCHING -> tickWatching(player, tier);
            case MOVING -> tickMoving(player, tier);
            case ASSASSINATE -> tickAssassinate(player, tier);
            case CHASE -> tickChase(player, tier);
            case BREACH -> tickBreach(player, tier);
            case LEAP -> tickLeap(player, tier);
            case FLEE -> tickFlee(player);
            case RECOVERY -> tickRecovery(player);
            case BREAKFAST -> tickBreakfast();
            case BLACKOUT -> tickBlackout();
        }
    }

    private void updateStuckDetector() {
        if (v.age % 10 == 0) {
            double moved = v.getPos().distanceTo(lastPos);
            if (moved < 0.22 && !v.isLeaping && activeBreakTarget == null) stuckTicks += 10;
            else stuckTicks = Math.max(0, stuckTicks - 10);
            lastPos = v.getPos();
        }
    }

    private Vec3d predictPlayerPos(PlayerEntity player, double maxLeadTicks) {
        Vec3d vel = player.getVelocity();
        double speed = Math.hypot(vel.x, vel.z);
        if (speed < 0.05) return player.getPos();
        double dist = v.distanceTo(player);
        double lead = Math.min(maxLeadTicks, dist * 0.45);
        return player.getPos().add(vel.x * lead, 0.0, vel.z * lead);
    }

    private void tickIntro(PlayerEntity player, AggressionTier tier) {
        double dist = v.distanceTo(player);
        if (dist < 26.0 || v.hasCleanLOS(player) || v.stateTimer > 140) {
            v.setState(tier == AggressionTier.GREEN ? XysDwellerEntity.State.WATCHING : XysDwellerEntity.State.MOVING);
        }
    }

    private void tickWatching(PlayerEntity player, AggressionTier tier) {
        v.getNavigation().stop();
        v.getLookControl().lookAt(player, 35.0f, 35.0f);
        float rep = v.social.getEffectiveReputation(player);
        double idealDist = tier.preferredStalkDistance(rep);
        double dist = v.distanceTo(player);

        if (dist > idealDist + 5.0 || !v.hasCleanLOS(player)) {
            v.setState(XysDwellerEntity.State.MOVING);
            return;
        }
        if (dist < 9.5) {
            v.setState(tier == AggressionTier.GREEN ? XysDwellerEntity.State.ASSASSINATE : XysDwellerEntity.State.CHASE);
            return;
        }
        int patience = switch (tier) {
            case GREEN -> 130;
            case YELLOW -> 75;
            case ORANGE -> 45;
            case RED -> 18;
        };
        if (v.stateTimer >= patience) {
            v.setState(tier == AggressionTier.GREEN ? XysDwellerEntity.State.ASSASSINATE : XysDwellerEntity.State.CHASE);
        }
    }

    private void tickMoving(PlayerEntity player, AggressionTier tier) {
        float rep = v.social.getEffectiveReputation(player);
        double idealDist = tier.preferredStalkDistance(rep);
        double dist = v.distanceTo(player);

        if (dist <= idealDist && v.hasCleanLOS(player)) {
            v.getNavigation().stop();
            v.setState(XysDwellerEntity.State.WATCHING);
            return;
        }
        Vec3d predicted = predictPlayerPos(player, 10.0);
        double playerHorizSpeed = Math.hypot(player.getVelocity().x, player.getVelocity().z);
        double catchupSpeed = (dist > idealDist + 12.0 || playerHorizSpeed > 0.22) ? 1.75 : 1.48;
        v.getNavigation().startMovingTo(predicted.x, predicted.y, predicted.z, catchupSpeed);

        if (dist <= 11.0 || v.stateTimer > 150) {
            v.setState(tier == AggressionTier.GREEN ? XysDwellerEntity.State.ASSASSINATE : XysDwellerEntity.State.CHASE);
        }
    }

    private void tickAssassinate(PlayerEntity player, AggressionTier tier) {
        if (tier != AggressionTier.GREEN) {
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }
        double dist = v.distanceTo(player);
        Vec3d predicted = predictPlayerPos(player, 6.0);
        double speed = v.hasCleanLOS(player) && !isPlayerLookingAtFox(player) ? 1.62 : 1.42;
        v.getNavigation().startMovingTo(predicted.x, predicted.y, predicted.z, speed);

        if (dist <= 2.4 && attackCooldown == 0) {
            attackCooldown = 14;
            v.swingHand(Hand.MAIN_HAND);
            if (v.tryAttack(player)) {
                v.onSuccessfulBite(player, tier);
                return;
            }
        }
        if (v.stateTimer > 220 || stuckTicks >= 40) {
            v.setState(XysDwellerEntity.State.WATCHING);
        }
    }

    private void tickChase(PlayerEntity player, AggressionTier tier) {
        double dist = v.distanceTo(player);
        double speed = v.social.getSpeedModifier(player, tier);

        if (dist <= 2.45 && Math.abs(player.getY() - v.getY()) <= 1.8) {
            v.getNavigation().startMovingTo(player, speed);
            if (attackCooldown == 0) {
                attackCooldown = 12;
                v.swingHand(Hand.MAIN_HAND);
                if (v.tryAttack(player)) v.onSuccessfulBite(player, tier);
            }
            return;
        }

        if (leapCooldown == 0 && !v.isLeaping && decisionLockTicks == 0) {
            XysTactics.LeapPlan plan = XysTactics.evaluateLeap(v, player);
            if (plan != null) {
                this.pendingLeap = plan;
                this.leapPrepTicks = 0;
                this.lockedCrawlGoal = null;
                v.setState(XysDwellerEntity.State.LEAP);
                return;
            }
        }

        if (lockedCrawlGoal != null) {
            if (v.getPos().distanceTo(Vec3d.ofCenter(lockedCrawlGoal)) < 1.2 || stuckTicks >= 25 || decisionLockTicks == 0) {
                lockedCrawlGoal = null;
            } else {
                v.getNavigation().startMovingTo(lockedCrawlGoal.getX() + 0.5, lockedCrawlGoal.getY(), lockedCrawlGoal.getZ() + 0.5, speed);
                return;
            }
        }

        BlockPos crawlEntrance = XysPathfinder.findCrawlEntranceNearPlayer(v, player);
        if (crawlEntrance != null && dist > 3.0 && stuckTicks < 25) {
            lockedCrawlGoal = crawlEntrance;
            decisionLockTicks = 24;
            v.getNavigation().startMovingTo(crawlEntrance.getX() + 0.5, crawlEntrance.getY(), crawlEntrance.getZ() + 0.5, speed);
            return;
        }

        if (tier.canBreakWeakBarriers()) {
            BlockPos weak = XysPathfinder.findWeakBarrierOnWay(v, player, 4.5);
            if (weak != null) {
                handleWeakBarrierSmash(weak, speed);
                return;
            }
        }

        boolean pathBlocked = v.getNavigation().isIdle() || stuckTicks >= 25;
        if (pathBlocked && dist > 3.2) {
            if (tier.canBreachWalls()) {
                List<BlockPos> corridor = XysPathfinder.planBreachCorridor(v, player);
                if (!corridor.isEmpty()) {
                    breachQueue.clear();
                    breachQueue.addAll(corridor);
                    stuckTicks = 0;
                    v.setState(XysDwellerEntity.State.BREACH);
                    return;
                }
            } else if (tier == AggressionTier.YELLOW && stuckTicks >= 50) {
                stuckTicks = 0;
                v.setState(XysDwellerEntity.State.WATCHING);
                return;
            }
        }

        activeBreakTarget = null;
        breakTicks = 0;
        Vec3d predicted = predictPlayerPos(player, 8.0);
        v.getNavigation().startMovingTo(predicted.x, predicted.y, predicted.z, speed);
    }

    private void handleWeakBarrierSmash(BlockPos target, double moveSpeed) {
        double d = Vec3d.ofCenter(target).distanceTo(v.getPos());
        if (d > 2.35) {
            v.getNavigation().startMovingTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, moveSpeed);
            return;
        }
        v.getNavigation().stop();
        v.getLookControl().lookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5);
        if (activeBreakTarget == null || !activeBreakTarget.equals(target)) {
            activeBreakTarget = target;
            breakTicks = 0;
        }
        breakTicks++;
        if (breakTicks % 4 == 0) v.swingHand(Hand.MAIN_HAND);
        if (breakTicks >= 7) {
            v.getWorld().breakBlock(target, true, v);
                        activeBreakTarget = null;
            breakTicks = 0;
            stuckTicks = 0;
        }
    }

    private void tickBreach(PlayerEntity player, AggressionTier tier) {
        if (!tier.canBreachWalls()) { v.setState(XysDwellerEntity.State.CHASE); return; }
        World w = v.getWorld();
        breachQueue.removeIf(pos -> {
            BlockState st = w.getBlockState(pos);
            return st.isAir() || XysPathfinder.isIgnorableFoliage(st) || XysPathfinder.isUnbreakable(w, pos, st);
        });
        if (breachQueue.isEmpty() || (v.distanceTo(player) <= 2.4 && v.hasCleanLOS(player))) {
            v.setState(XysDwellerEntity.State.CHASE);
            return;
        }
        BlockPos currentBlock = breachQueue.get(0);
        double distToBlock = Vec3d.ofCenter(currentBlock).distanceTo(v.getPos());
        if (distToBlock > 2.4) {
            v.getNavigation().startMovingTo(currentBlock.getX() + 0.5, currentBlock.getY(), currentBlock.getZ() + 0.5, 1.5);
            if (stuckTicks >= 35) { stuckTicks = 0; breachQueue.clear(); v.setState(XysDwellerEntity.State.CHASE); }
            return;
        }
        v.getNavigation().stop();
        v.getLookControl().lookAt(currentBlock.getX() + 0.5, currentBlock.getY() + 0.5, currentBlock.getZ() + 0.5);
        if (activeBreakTarget == null || !activeBreakTarget.equals(currentBlock)) { activeBreakTarget = currentBlock; breakTicks = 0; }
        breakTicks++;
        if (breakTicks % 5 == 0) v.swingHand(Hand.MAIN_HAND);
        float hardness = Math.max(0.4f, w.getBlockState(currentBlock).getHardness(w, currentBlock));
        int requiredTicks = Math.max(8, Math.min(36, (int) (hardness * (tier == AggressionTier.RED ? 7.0f : 11.0f))));
        if (breakTicks >= requiredTicks) {
            w.breakBlock(currentBlock, true, v);
                        breachQueue.remove(0);
            activeBreakTarget = null;
            breakTicks = 0;
            stuckTicks = 0;
        }
    }

    private void tickLeap(PlayerEntity player, AggressionTier tier) {
        if (pendingLeap == null) { v.setState(XysDwellerEntity.State.CHASE); return; }
        if (!v.isLeaping) {
            double distToTakeoff = v.getPos().distanceTo(pendingLeap.takeoffPos);
            if (distToTakeoff > 1.15 && leapPrepTicks < 28) {
                leapPrepTicks++;
                v.getNavigation().startMovingTo(pendingLeap.takeoffPos.x, pendingLeap.takeoffPos.y, pendingLeap.takeoffPos.z, 1.6);
                return;
            }
            v.getNavigation().stop();
            v.getLookControl().lookAt(pendingLeap.targetPos.x, pendingLeap.targetPos.y, pendingLeap.targetPos.z);
            v.performLeap(pendingLeap.targetPos, pendingLeap.crawlInFlight, pendingLeap.torpedo);
            leapCooldown = 36;
            return;
        }
        if (v.distanceTo(player) <= 2.45 && attackCooldown == 0) {
            attackCooldown = 12;
            v.swingHand(Hand.MAIN_HAND);
            if (v.tryAttack(player)) v.onSuccessfulBite(player, tier);
        }
        if ((v.isOnGround() && v.stateTimer > 5) || v.stateTimer > 45) {
            v.isLeaping = false;
            v.crawlInFlight = false;
            pendingLeap = null;
            v.setState(XysDwellerEntity.State.CHASE);
        }
    }

    private void tickFlee(PlayerEntity player) {
        if (v.age % 8 == 0 || v.getNavigation().isIdle()) v.moveAwayFromPlayer(player, 1.65);
    }

    private void tickRecovery(PlayerEntity player) {
        v.getNavigation().stop();
        if (v.stateTimer > 40 || v.distanceTo(player) < 8.0) v.setState(XysDwellerEntity.State.WATCHING);
    }

    private void tickBreakfast() {
        v.getNavigation().stop();
        v.eatingTicks++;
        v.hunger = Math.max(0.0f, v.hunger - 0.6f);
        if (v.eatingTicks >= 45 || v.stateTimer >= 50) {
            v.eatingTicks = 0;
            v.fleeEndTick = v.age + 70;
            v.setState(XysDwellerEntity.State.FLEE);
        }
    }

    private void tickBlackout() {
        v.getNavigation().stop();
        if (v.stateTimer > 120) v.setState(XysDwellerEntity.State.WATCHING);
    }

    private boolean isPlayerLookingAtFox(PlayerEntity player) {
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d toFox = v.getPos().subtract(player.getPos()).normalize();
        return look.dotProduct(toFox) > 0.72;
    }

    public AnimalEntity findFood() { return v.findNearestAnimal(24.0); }
}
