package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

class XysBody {
    private final XysDwellerEntity v;
    private int breakProgress = 0;
    private Object breakStepRef = null;

    XysBody(XysDwellerEntity v) { this.v = v; }

    void executeState(PlayerEntity player, double dist, boolean canSee, float rep) {
        if (v.exitingWater) return;
        switch (v.currentState) {
            case INTRO, MOVING -> followTarget(player);
            case WATCHING -> {
                v.getNavigation().stop();
                v.setVelocity(0, v.getVelocity().y, 0);
            }
            case CHASE, ASSASSINATE -> executeHunt(player, dist, rep);
            case LEAP -> steerLeap(player);
            case FLEE -> executeFlee(player);
            case RECOVERY -> executeRecovery();
            case BREAKFAST -> executeBreakfast(player);
            case BLACKOUT -> executeBlackout(player);
        }
    }

    private void followTarget(PlayerEntity player) {
        if (v.targetPosition == null) return;
        handleLadder(player);
        if (v.getNavigation().isIdle()) {
            v.navIdleTicks++;
            if (v.navIdleTicks > 8) {
                v.getNavigation().startMovingTo(v.targetPosition.x, v.targetPosition.y, v.targetPosition.z,
                        v.social.getSpeedModifier(player));
            }
        } else {
            v.navIdleTicks = 0;
        }
    }

    private void executeHunt(PlayerEntity player, double dist, float rep) {
        XysBrain.Step step = v.brain.currentStep();
        if (step == null) {
            v.isActiveCrawling = false;
            handleLadder(player);
            if (v.age % 10 == 0 || v.getNavigation().isIdle()) {
                v.getNavigation().startMovingTo(player, v.social.getSpeedModifier(player));
            }
            tryBite(player, dist, rep);
            return;
        }

        switch (step.type) {
            case MOVE -> execMove(step, player);
            case CRAWL -> execCrawl(step, player);
            case LEAP -> execLeap(step, player);
            case BREAK -> execBreak(step, player);
        }
        tryBite(player, dist, rep);
    }

    private void execMove(XysBrain.Step step, PlayerEntity player) {
        if (!v.isActiveCrawling && crawlGapAhead(step.pos)) {
            Vec3d dir = step.pos.subtract(v.getPos());
            dir = new Vec3d(dir.x, 0, dir.z).normalize();
            BlockPos p = BlockPos.ofFloored(v.getX() + dir.x * 1.5, v.getY() + 0.2, v.getZ() + dir.z * 1.5);
            Vec3d exit = Vec3d.ofCenter(p.add((int) Math.signum(dir.x), -1, (int) Math.signum(dir.z)));
            v.brain.morphCurrentStep(XysBrain.StepType.CRAWL, exit);
            return;
        }

        if (v.isActiveCrawling) {
            if (!crawlGapAhead(step.pos) && v.getWorld().getBlockState(v.getBlockPos().up()).getCollisionShape(v.getWorld(), v.getBlockPos().up()).isEmpty()) {
                v.isActiveCrawling = false;
            } else {
                moveCrawl(step.pos);
                if (v.squaredDistanceTo(step.pos) < 4.0) {
                    v.isActiveCrawling = false;
                    v.brain.notifyStepComplete();
                }
                return;
            }
        }

        handleLadder(player);
        if (v.getNavigation().isIdle()) {
            v.brain.stepRepaths++;
            if (v.brain.stepRepaths > 3) {
                v.brain.notifyStepFailed();
                return;
            }
            v.getNavigation().startMovingTo(step.pos.x, step.pos.y, step.pos.z, v.social.getSpeedModifier(player));
        }
        if (v.squaredDistanceTo(step.pos) < 6.0) v.brain.notifyStepComplete();
    }

    private void moveCrawl(Vec3d target) {
        v.getNavigation().stop();
        Vec3d to = target.subtract(v.getPos());
        to = new Vec3d(to.x, 0, to.z);
        if (to.lengthSquared() < 0.01) return;
        to = to.normalize();
        v.setVelocity(to.x * 0.12, v.getVelocity().y, to.z * 0.12);
        v.velocityModified = true;
    }

    private boolean crawlGapAhead(Vec3d target) {
        Vec3d dir = target.subtract(v.getPos());
        dir = new Vec3d(dir.x, 0, dir.z);
        if (dir.lengthSquared() < 0.04) return false;
        dir = dir.normalize();
        for (double d = 1.0; d <= 2.5; d += 0.75) {
            BlockPos p = BlockPos.ofFloored(v.getX() + dir.x * d, v.getY() + 0.2, v.getZ() + dir.z * d);
            BlockState feet = v.getWorld().getBlockState(p);
            BlockState head = v.getWorld().getBlockState(p.up());
            if (feet.isAir() && !head.getFluidState().isEmpty()) continue;
            boolean feetPass = feet.isAir() || feet.isOf(Blocks.COBWEB) || feet.isIn(BlockTags.CLIMBABLE);
            boolean headBlock = XysBrain.isBlocking(head);
            if (feetPass && headBlock) return true;
        }
        return false;
    }

    private void execCrawl(XysBrain.Step step, PlayerEntity player) {
        v.isActiveCrawling = true;
        moveCrawl(step.pos);
        if (v.squaredDistanceTo(step.pos) < 2.5) {
            v.isActiveCrawling = false;
            v.brain.notifyStepComplete();
        }
    }

    private void execLeap(XysBrain.Step step, PlayerEntity player) {
        if (!canLeap()) {
            v.brain.notifyStepFailed();
            return;
        }
        if (v.brain.stepTicks < 5) {
            v.getNavigation().stop();
            v.getLookControl().lookAt(step.pos);
            return;
        }

        Vec3d pp = player.getPos().add(0, 1, 0);
        boolean aimPlayer = step.pos.squaredDistanceTo(pp) < 4.0;

        double heightDiff = step.pos.y + (aimPlayer ? 0 : 0.5) - v.getY();
        double peak = Math.max(0.5, heightDiff + 1.2);
        double vy = Math.sqrt(2 * 0.08 * peak);
        vy = Math.max(0.55, Math.min(1.35, vy));
        double airtime = 2 * vy / 0.08;
        Vec3d aim = aimPlayer ? predictPlayerPos(player, (int) Math.min(airtime, 15)) : step.pos;

        double dx = aim.x - v.getX();
        double dz = aim.z - v.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz > XysDwellerEntity.MAX_LEAP_DISTANCE) {
            v.brain.notifyStepFailed();
            return;
        }
        if (horiz < 0.4) {
            dx = v.getRandomPublic().nextDouble() - 0.5;
            dz = v.getRandomPublic().nextDouble() - 0.5;
            horiz = Math.max(0.4, Math.sqrt(dx * dx + dz * dz));
        }
        double hspeed = Math.max(0.35, Math.min(2.2, horiz / (airtime * 0.8)));
        if (!v.canLeapTo(v.getPos(), new Vec3d(aim.x, step.pos.y, aim.z)) && horiz > 1.0) {
            v.brain.notifyStepFailed();
            return;
        }

        v.leapDirX = dx / horiz;
        v.leapDirZ = dz / horiz;
        v.leapHSpeed = hspeed;
        v.setVelocity(v.leapDirX * hspeed, vy, v.leapDirZ * hspeed);
        v.velocityModified = true;
        v.leapAimedAtPlayer = aimPlayer;
        v.lastLeapAge = v.age;
        v.leapCooldown = 25;
        v.setState(XysDwellerEntity.State.LEAP);
        v.getNavigation().stop();
        XysAudio.onLeap(v, aimPlayer);
    }

    private void steerLeap(PlayerEntity player) {
        v.getNavigation().stop();
        Vec3d toPlayer = new Vec3d(player.getX() - v.getX(), 0, player.getZ() - v.getZ());
        if (toPlayer.lengthSquared() > 0.25) {
            toPlayer = toPlayer.normalize();
            Vec3d cur = v.getVelocity();
            double blend = 0.15;
            v.setVelocity(cur.x * (1 - blend) + toPlayer.x * v.leapHSpeed * blend,
                    cur.y,
                    cur.z * (1 - blend) + toPlayer.z * v.leapHSpeed * blend);
            v.velocityModified = true;
        }
    }

    boolean canLeap() {
        if (v.isTouchingWater()) return false;
        if (v.isOnFire()) return false;
        if (v.isActiveCrawling) return false;
        return v.age - v.lastLeapAge >= 15;
    }

    private void execBreak(XysBrain.Step step, PlayerEntity player) {
        BlockPos target = step.block;
        BlockState state = v.getWorld().getBlockState(target);
        if (state.isAir() || !isBreakable(state)) {
            v.brain.notifyStepComplete();
            return;
        }

        if (breakStepRef != step) {
            breakStepRef = step;
            breakProgress = 0;
        }

        double sqDist = v.getBlockPos().getSquaredDistance(target);
        if (sqDist > 12.0) {
            if (v.getNavigation().isIdle() || v.age % 20 == 0) {
                v.getNavigation().startMovingTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 1.2);
            }
            if (v.brain.stepTicks > 80) v.brain.notifyStepFailed();
            return;
        }

        v.getNavigation().stop();
        v.getLookControl().lookAt(Vec3d.ofCenter(target));

        breakProgress++;
        int required = isPriorityBlock(state) ? 12
                : Math.max(10, Math.min(60, 6 + (int) (state.getHardness(v.getWorld(), target) * 8)));
        if (breakProgress >= required) {
            v.getWorld().breakBlock(target, true, v);
            v.getWorld().syncWorldEvent(null, 2001, target, Block.getRawIdFromState(state));
            v.brain.notifyStepComplete();
        }
    }

    private void tryBite(PlayerEntity player, double dist, float rep) {
        if (!v.getBoundingBox().expand(0.5).intersects(player.getBoundingBox())) return;
        if (v.ticksUntilNextAttack > 0) return;

        float baseDamage = (float) v.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (v.justLandedTicks > 0) baseDamage *= 2.0f;
        if (v.isActiveCrawling || v.isCrawling) baseDamage *= 0.4f;

        boolean hit = player.damage(v.getDamageSources().mobAttack(v), baseDamage);
        if (hit) {
            v.swingHand(Hand.MAIN_HAND);
            XysAudio.onBite(v, player);
            if (!v.didBiteThisChase) {
                boolean resisted = (v.age - v.lastHitByPlayerAge) < 60;
                v.social.modify(player, resisted ? -3.0f : -8.0f, "Укус", false);
                v.didBiteThisChase = true;
            }
            if (v.currentState == XysDwellerEntity.State.ASSASSINATE
                    || (v.currentState == XysDwellerEntity.State.CHASE && rep >= 100.0f)) {
                v.setState(XysDwellerEntity.State.FLEE);
                v.stateTimer = 120;
            }
        }
        int cooldown = rep < 40 ? 10 : rep < 80 ? 25 : 60;
        if (v.isActiveCrawling || v.isCrawling) cooldown += 40;
        v.ticksUntilNextAttack = cooldown;
    }

    private void executeFlee(PlayerEntity player) {
        if (v.getNavigation().isIdle() || v.age % 20 == 0) {
            Vec3d fleeVec = v.getPos().subtract(player.getPos());
            fleeVec = new Vec3d(fleeVec.x, 0, fleeVec.z);
            if (fleeVec.lengthSquared() < 0.01) fleeVec = new Vec3d(1, 0, 0);
            fleeVec = fleeVec.normalize().multiply(45.0D);
            v.getNavigation().startMovingTo(v.getX() + fleeVec.x, v.getY(), v.getZ() + fleeVec.z, 1.5D);
        }

        if (v.isTouchingWater()) {
            BlockPos shore = findNearestShore(8);
            if (shore != null) {
                Vec3d to = Vec3d.ofCenter(shore).subtract(v.getPos());
                if (to.horizontalLength() < 2.5) {
                    v.setVelocity(to.normalize().x * 0.5, 0.45, to.normalize().z * 0.5);
                    v.velocityModified = true;
                }
            }
        }
    }

    void handleWater(PlayerEntity player) {
        boolean inWater = v.isTouchingWater();
        if (!inWater) {
            v.waterEscapeTicks = 0;
            v.exitingWater = false;
            return;
        }

        boolean combat = v.currentState == XysDwellerEntity.State.CHASE
                || v.currentState == XysDwellerEntity.State.ASSASSINATE
                || v.currentState == XysDwellerEntity.State.LEAP;
        boolean playerInWater = player != null && player.isTouchingWater()
                && !player.isCreative() && !player.isSpectator();

        if (combat && playerInWater) {
            v.exitingWater = false;
            double yDiff = player.getY() - v.getY();
            double vy = yDiff < -1.0 ? -0.15 : (yDiff > 1.0 ? 0.12 : 0);
            v.setVelocity(v.getVelocity().x, vy, v.getVelocity().z);
            return;
        }

        v.exitingWater = true;
        v.waterEscapeTicks++;

        BlockPos shore = findNearestShore(24);
        if (shore != null) {
            Vec3d dir = Vec3d.ofCenter(shore).subtract(v.getPos());
            if (dir.horizontalLength() > 0.3) {
                Vec3d h = new Vec3d(dir.x, 0, dir.z).normalize();
                v.setVelocity(h.x * 0.3, v.getVelocity().y, h.z * 0.3);
                v.velocityModified = true;
            }
            v.getNavigation().startMovingTo(shore.getX() + 0.5, shore.getY(), shore.getZ() + 0.5, 2.5);
        }

        if (v.waterEscapeTicks > 150) {
            teleportToSafestShore(player);
            v.waterEscapeTicks = 0;
        }
    }

    private BlockPos findNearestShore(int maxRadius) {
        BlockPos origin = v.getBlockPos();
        for (int radius = 2; radius <= maxRadius; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                    BlockPos check = origin.add(dx, 0, dz);
                    for (int dy = -2; dy <= 2; dy++) {
                        BlockPos p = check.up(dy);
                        if (!v.getWorld().getBlockState(p).getFluidState().isEmpty()) continue;
                        if (!v.getWorld().getBlockState(p).isAir()) continue;
                        BlockPos below = p.down();
                        if (v.getWorld().getBlockState(below).getFluidState().isEmpty()
                                && v.getWorld().getBlockState(below).isSolidBlock(v.getWorld(), below)) return p;
                    }
                }
            }
        }
        return null;
    }

    private void teleportToSafestShore(PlayerEntity player) {
        BlockPos origin = v.getBlockPos();
        for (int radius = 4; radius <= 32; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                    BlockPos top = v.getWorld().getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, origin.add(dx, 0, dz));
                    if (!v.getWorld().getBlockState(top).getFluidState().isEmpty()) continue;
                    if (!v.getWorld().getBlockState(top.down()).isSolidBlock(v.getWorld(), top.down())) continue;
                    if (player != null) {
                        double d = Math.sqrt(Math.pow(top.getX() - player.getX(), 2) + Math.pow(top.getZ() - player.getZ(), 2));
                        if (d < 20.0) continue;
                    }
                    v.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5, v.getYaw(), 0);
                    v.exitingWater = false;
                    return;
                }
            }
        }
    }

    void executeBreakfast(PlayerEntity player) {
        if (v.breakfastTimer > 0) v.breakfastTimer--;
        if (v.foodTarget == null || !v.foodTarget.isAlive() || v.foodTarget == player
                || !XysBrain.isFood(v.foodTarget)) {
            v.foodTarget = findFood(player);
            if (v.foodTarget == null) {
                v.animalsToHunt = 0;
                return;
            }
        }

        double d = v.distanceTo(v.foodTarget);
        if (d > 2.5D) {
            if (v.getNavigation().isIdle() || v.age % 40 == 0) {
                v.getNavigation().startMovingTo(v.foodTarget, 1.2D);
            }
            v.navIdleTicks++;
            if (v.navIdleTicks > 60) {
                v.foodTarget = null;
                v.navIdleTicks = 0;
            }
        } else {
            v.navIdleTicks = 0;
            boolean cow = v.foodTarget instanceof net.minecraft.entity.passive.CowEntity;
            boolean chicken = v.foodTarget instanceof net.minecraft.entity.passive.ChickenEntity;
            v.foodTarget.kill();
            v.heal(v.getMaxHealth() * 0.20f);
            v.social.feed(35.0f);
            if (player != null) v.social.modify(player, 5.0f, "Сыта", false);
            XysAudio.onEat(v, cow ? "cow" : (chicken ? "chicken" : "other"));
            v.foodTarget = null;
            v.animalsToHunt--;
            if (v.animalsToHunt <= 0) {
                v.setState(XysDwellerEntity.State.WATCHING);
                v.targetPosition = null;
                v.watchHoldTimer = 100;
            }
        }
    }

    void executeRecovery() {
        if (v.getHealth() >= v.getMaxHealth() * 0.9f) {
            v.setState(XysDwellerEntity.State.WATCHING);
            v.targetPosition = null;
            v.watchHoldTimer = 80;
            v.recoveryTicks = 0;
            v.foodTarget = null;
            return;
        }
        if (v.foodTarget == null || !v.foodTarget.isAlive() || v.foodTarget instanceof PlayerEntity
                || !XysBrain.isFood(v.foodTarget)) {
            v.foodTarget = v.getWorld().getClosestEntity(AnimalEntity.class,
                    net.minecraft.entity.ai.TargetPredicate.DEFAULT, v, v.getX(), v.getY(), v.getZ(),
                    v.getBoundingBox().expand(120.0D));
            if (v.foodTarget instanceof TameableEntity) v.foodTarget = null;
        }
        if (v.foodTarget != null && v.foodTarget.isAlive()) {
            double d = v.distanceTo(v.foodTarget);
            if (d > 2.5D) {
                if (v.getNavigation().isIdle() || v.age % 40 == 0) {
                    v.getNavigation().startMovingTo(v.foodTarget, 1.3D);
                }
            } else {
                v.foodTarget.kill();
                v.heal(v.getMaxHealth() * 0.20f);
                v.social.feed(30.0f);
                v.foodTarget = null;
                v.recoveryTicks = 100;
                XysAudio.onEat(v, "other");
            }
        } else {
            if (v.recoveryTicks <= 0) {
                v.setState(XysDwellerEntity.State.WATCHING);
                v.targetPosition = null;
                v.watchHoldTimer = 60;
            }
            if (v.recoveryTicks > 0) v.recoveryTicks--;
        }
    }

    private LivingEntity findFood(PlayerEntity player) {
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : v.getWorld().getEntitiesByClass(LivingEntity.class,
                v.getBoundingBox().expand(120.0D),
                e -> XysBrain.isFood(e) && e.isAlive() && e != player
                        && (player == null || e.distanceTo(player) > 20.0))) {
            double d = v.distanceTo(e);
            if (d < bestDist) { bestDist = d; best = e; }
        }
        return best;
    }

    private void executeBlackout(PlayerEntity player) {
        if (v.blackoutTargets.isEmpty()) {
            BlockPos center = v.getBlockPos();
            for (BlockPos pos : BlockPos.iterate(center.add(-40, -8, -40), center.add(40, 8, 40))) {
                BlockState state = v.getWorld().getBlockState(pos);
                if (isLightSource(state) && Math.abs(pos.getY() - v.getBlockPos().getY()) <= 6) {
                    v.blackoutTargets.add(pos.toImmutable());
                    if (v.blackoutTargets.size() >= 5) break;
                }
            }
            if (v.blackoutTargets.isEmpty()) {
                v.setState(XysDwellerEntity.State.WATCHING);
                v.targetPosition = null;
                v.watchHoldTimer = 80;
                return;
            }
        }

        BlockPos target = v.blackoutTargets.get(0);
        if (!isLightSource(v.getWorld().getBlockState(target)) || target.getY() - v.getBlockPos().getY() > 2) {
            v.blackoutTargets.remove(0);
            return;
        }

        double hDist = Math.sqrt(Math.pow(target.getX() - v.getX(), 2) + Math.pow(target.getZ() - v.getZ(), 2));
        if (hDist < 3.5 && Math.abs(target.getY() - v.getY()) <= 2) {
            v.getWorld().breakBlock(target, true, v);
            v.blackoutTargets.remove(0);
        } else {
            if (v.getNavigation().isIdle() || v.age % 30 == 0) {
                v.getNavigation().startMovingTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 1.2);
            }
            v.navIdleTicks++;
            if (v.navIdleTicks > 80) {
                v.blackoutTargets.remove(0);
                v.navIdleTicks = 0;
            }
        }
    }

    static boolean isLightSource(BlockState s) {
        return s.isOf(Blocks.TORCH) || s.isOf(Blocks.WALL_TORCH) || s.isOf(Blocks.LANTERN)
                || s.isOf(Blocks.SOUL_TORCH) || s.isOf(Blocks.SOUL_LANTERN)
                || s.isOf(Blocks.CAMPFIRE) || s.isOf(Blocks.SOUL_CAMPFIRE);
    }

    void updateHitboxState() {
        if (v.isActiveCrawling || v.currentState == XysDwellerEntity.State.LEAP) {
            v.isCrawling = true;
            v.isCrouching = false;
            v.setPose(EntityPose.SWIMMING);
            return;
        }
        BlockPos pos = v.getBlockPos();
        boolean isAboveSolid = v.getWorld().getBlockState(pos.up()).isSolidBlock(v.getWorld(), pos.up());
        boolean isTwoAboveSolid = v.getWorld().getBlockState(pos.up(2)).isSolidBlock(v.getWorld(), pos.up(2));
        Vec3i offset = new Vec3i(v.getHorizontalFacing().getOffsetX(), 0, v.getHorizontalFacing().getOffsetZ());
        boolean isFacingSolid = v.getWorld().getBlockState(pos.offset(v.getHorizontalFacing())).isSolidBlock(v.getWorld(), pos.offset(v.getHorizontalFacing()));
        if (isFacingSolid) offset = offset.add(0, 1, 0);
        BlockPos offsetPos = pos.add(offset);
        boolean isOffsetFacingSolid = v.getWorld().getBlockState(offsetPos).isSolidBlock(v.getWorld(), offsetPos);
        boolean isOffsetFacingAboveSolid = v.getWorld().getBlockState(offsetPos.up()).isSolidBlock(v.getWorld(), offsetPos.up());
        boolean isOffsetFacingTwoAboveSolid = v.getWorld().getBlockState(offsetPos.up(2)).isSolidBlock(v.getWorld(), offsetPos.up(2));

        boolean shouldCrouch = isTwoAboveSolid || (!isOffsetFacingSolid && !isOffsetFacingAboveSolid
                && (isOffsetFacingTwoAboveSolid || (isFacingSolid
                && v.getWorld().getBlockState(pos.up(3)).isSolidBlock(v.getWorld(), pos.up(3)))));
        boolean shouldCrawl = isAboveSolid || (!isOffsetFacingSolid && isOffsetFacingAboveSolid)
                || (isFacingSolid && isTwoAboveSolid);

        if (shouldCrawl) {
            v.isCrawling = true;
            v.isCrouching = false;
            v.setPose(EntityPose.SWIMMING);
        } else if (shouldCrouch) {
            v.isCrawling = false;
            v.isCrouching = true;
            v.setPose(EntityPose.CROUCHING);
        } else {
            v.isCrawling = false;
            v.isCrouching = false;
            v.setPose(EntityPose.STANDING);
        }
    }

    void handlePredictiveJumping() {
        if (v.currentState == XysDwellerEntity.State.LEAP || !v.isOnGround()
                || v.isActiveCrawling || v.isCrawling) return;
        if (v.getNavigation().getCurrentPath() == null) return;
        Vec3d velocity = v.getVelocity();
        if (velocity.horizontalLengthSquared() < 0.01) return;
        BlockPos ahead = BlockPos.ofFloored(v.getX() + velocity.x * 1.8D, v.getY(), v.getZ() + velocity.z * 1.8D);
        BlockState aheadState = v.getWorld().getBlockState(ahead);
        if (!aheadState.isAir() && aheadState.isSolidBlock(v.getWorld(), ahead)) {
            if (v.getWorld().getBlockState(ahead.up()).isAir() && v.getWorld().getBlockState(ahead.up(2)).isAir()) {
                v.getJumpControl().setActive();
            }
        }
    }

    private void handleLadder(PlayerEntity player) {
        if (v.isActiveCrawling || v.currentState == XysDwellerEntity.State.LEAP) return;
        BlockPos p = v.getBlockPos();
        BlockState here = v.getWorld().getBlockState(p);
        BlockState ahead = v.getWorld().getBlockState(p.offset(v.getHorizontalFacing()));
        boolean onLadder = here.isIn(BlockTags.CLIMBABLE) || ahead.isIn(BlockTags.CLIMBABLE);
        if (!onLadder) return;
        if (player == null) return;
        double targetY = player.getY();
        if (targetY > v.getY() + 0.5) {
            v.setVelocity(v.getVelocity().x, 0.22, v.getVelocity().z);
            v.velocityModified = true;
            v.fallDistance = 0;
        } else if (targetY < v.getY() - 0.5 && !v.isOnGround()) {
            v.setVelocity(v.getVelocity().x, -0.2, v.getVelocity().z);
            v.velocityModified = true;
            v.fallDistance = 0;
        }
    }

    double getPathLengthTo(PlayerEntity player) {
        var path = v.getNavigation().getCurrentPath();
        if (path == null) return -1;
        double len = 0;
        Vec3d prev = v.getPos();
        for (int i = 0; i < path.getLength(); i++) {
            var node = path.getNode(i);
            if (node == null) continue;
            Vec3d cur = new Vec3d(node.x + 0.5, node.y, node.z + 0.5);
            len += prev.distanceTo(cur);
            prev = cur;
        }
        return len + prev.distanceTo(player.getPos());
    }

    private Vec3d predictPlayerPos(PlayerEntity player, int ticksAhead) {
        Vec3d vel = player.getVelocity();
        Vec3d predicted = player.getPos().add(vel.x * ticksAhead, 0, vel.z * ticksAhead);
        if (!player.isOnGround()) predicted = predicted.add(0, vel.y * ticksAhead * 0.5, 0);
        return predicted;
    }

    boolean isBreakable(BlockState s) {
        if (s.isOf(Blocks.OBSIDIAN) || s.isOf(Blocks.CRYING_OBSIDIAN)
                || s.isOf(Blocks.NETHERITE_BLOCK) || s.isOf(Blocks.IRON_BLOCK)
                || s.isOf(Blocks.GOLD_BLOCK) || s.isOf(Blocks.COPPER_BLOCK)
                || s.isOf(Blocks.ANCIENT_DEBRIS) || s.isIn(BlockTags.DRAGON_IMMUNE)) return false;
        float h = s.getHardness(v.getWorld(), BlockPos.ORIGIN);
        return h >= 0 && h < 20.0f;
    }

    private boolean isPriorityBlock(BlockState s) {
        return s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE)
                || s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS)
                || s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.FENCE_GATES)
                || s.isIn(BlockTags.WOOL) || s.isIn(BlockTags.LEAVES);
    }
}