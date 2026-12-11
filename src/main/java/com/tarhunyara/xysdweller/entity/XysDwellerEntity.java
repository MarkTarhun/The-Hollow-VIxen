package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.List;

public class XysDwellerEntity extends PathAwareEntity implements Monster, GeoEntity {
    public enum State { INTRO, WATCHING, MOVING, ASSASSINATE, CHASE, LEAP, FLEE, RECOVERY, BREAKFAST, BLACKOUT }

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    public final XysBrain brain;
    public final XysBody body;
    public final XysSocial social;

    State currentState = State.INTRO;
    int lastStateChangeAge = 0;
    int stateTimer = 200;
    int forcedStateTimer = 0;
    int ticksUntilNextAttack = 0;
    int leapCooldown = 0;
    int watchHoldTimer = 0;
    int losBlockedTicks = 0;
    int navIdleTicks = 0;
    int lastHitByPlayerAge = -1000;
    int justLandedTicks = 0;
    int recoveryTicks = 0;
    int breakfastTimer = 0;
    int animalsToHunt = 0;
    int weakTicks = 0;
    int chaseLostSightTicks = 0;
    int hiddenFromPlayerTicks = 0;
    int gazeCooldown = 0;
    int waterEscapeTicks = 0;
    int noProgressTicks = 0;
    double lastProgressDist = -1;
    boolean playerDeathHandled = false;
    int lastLeapAge = -1000;
    int lastFailedLeapAge = -1000;
    double leapDirX = 0, leapDirZ = 0, leapHSpeed = 0;
    boolean leapAimedAtPlayer = false;
    boolean wasOnGround = true;
    boolean didBiteThisChase = false;
    boolean isGlowEnabled = false;
    boolean statueLock = false;
    boolean exitingWater = false;
    LivingEntity foodTarget = null;
    Vec3d targetPosition = null;
    public boolean isCrawling = false;
    public boolean isCrouching = false;
    public boolean isActiveCrawling = false;
    public float hunger = 70.0f;
    int blackoutTimer = 0;
    List<BlockPos> blackoutTargets = new ArrayList<>();
    PlayerEntity currentTarget = null;
    PlayerEntity lastTrackedPlayer = null;

    public XysDwellerEntity(EntityType<? extends PathAwareEntity> entityType, World world) {
        super(entityType, world);
        this.setPersistent();
        this.setCustomNameVisible(false);
        this.brain = new XysBrain(this);
        this.body = new XysBody(this);
        this.social = new XysSocial(this);
    }

    public net.minecraft.util.math.random.Random getRandomPublic() { return this.random; }
    @Override public void checkDespawn() {}
    public State getState() { return this.currentState; }

    public static DefaultAttributeContainer.Builder createDwellerAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 240.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.35)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 12.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 200.0)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.0)
                .add(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY, 1.0);
    }

    @Override protected void initGoals() { this.goalSelector.add(1, new SwimGoal(this)); }
    @Override protected EntityNavigation createNavigation(World world) { return new XysNavigation(this, world); }
    public void setGlowEnabled(boolean glow) { this.isGlowEnabled = glow; }
    public boolean isGlowEnabled() { return this.isGlowEnabled; }

    void setState(State s) {
        if (this.currentState == s) return;
        this.currentState = s;
        this.lastStateChangeAge = this.age;
        if (s != State.CHASE && s != State.ASSASSINATE && s != State.LEAP) this.brain.clearPlan();
        if (s != State.LEAP) this.isActiveCrawling = false;
    }

    boolean canTransition() { return (this.age - this.lastStateChangeAge) >= 10; }

    @Override
    public void tick() {
        super.tick();
        this.setGlowing(this.isGlowEnabled);
        tickTimers();

        PlayerEntity player = this.brain.selectBestTarget();
        if (player != null) this.lastTrackedPlayer = player;
        this.currentTarget = player;

        if (!this.getWorld().isClient) this.body.updateHitboxState();
        if (this.getWorld().isClient) return;

        this.social.tickHunger();

        PlayerEntity tracked = (player != null) ? player : this.lastTrackedPlayer;
        if (tracked != null && tracked.isDead() && !this.playerDeathHandled) {
            XysAudio.onPlayerDeath(this);
            XysSocial.setReputation(tracked, XysSocial.DEFAULT_REP);
            this.playerDeathHandled = true;
            this.startBreakfastEvent(1);
        }
        if (player != null && !player.isDead() && this.playerDeathHandled) this.playerDeathHandled = false;

        if (player == null || player.isCreative() || player.isSpectator()) {
            if (this.currentState == State.RECOVERY) this.body.executeRecovery();
            if (this.currentState == State.BREAKFAST) this.body.executeBreakfast(null);
            this.body.handleWater(null);
            this.social.handleCarrion();
            return;
        }

        this.social.markSeen(player);
        this.body.handleWater(player);

        boolean nowGround = this.isOnGround();
        if (!this.wasOnGround && nowGround && this.currentState == State.LEAP) {
            this.justLandedTicks = 6;
            this.setState(State.CHASE);
            this.leapDirX = 0; this.leapDirZ = 0; this.leapHSpeed = 0;
            if (this.leapAimedAtPlayer && this.distanceTo(player) > 4.0) this.lastFailedLeapAge = this.age;
        }
        this.wasOnGround = nowGround;

        float rep = this.social.getReputation(player);
        double dist = this.distanceTo(player);
        boolean canSee = this.canSee(player);
        boolean inFov = this.isLookingAtMe(player, true);

        if (this.statueLock) {
            if (inFov && canSee) {
                this.getNavigation().stop();
                this.setVelocity(0, this.getVelocity().y, 0);
                return;
            }
            this.statueLock = false;
        }

        if ((this.currentState != State.WATCHING || this.hasCleanLOS(player)) && this.brain.shouldLookAtPlayer()) {
            this.getLookControl().lookAt(player, 60.0F, 60.0F);
        }

        if (this.forcedStateTimer <= 0) this.brain.evaluate(player, dist, canSee, inFov, rep);
        this.body.executeState(player, dist, canSee, rep);
        this.social.updateReputation(player, dist, canSee);
        this.social.handleSounds(player, dist);
        if (this.age % 10 == 0) this.social.updateActionBar(player, rep, dist, canSee);
    }

    void tickTimers() {
        if (this.stateTimer > 0) this.stateTimer--;
        if (this.forcedStateTimer > 0) this.forcedStateTimer--;
        if (this.ticksUntilNextAttack > 0) this.ticksUntilNextAttack--;
        if (this.leapCooldown > 0) this.leapCooldown--;
        if (this.watchHoldTimer > 0) this.watchHoldTimer--;
        if (this.justLandedTicks > 0) this.justLandedTicks--;
        if (this.gazeCooldown > 0) this.gazeCooldown--;
        if (this.breakfastTimer > 0) this.breakfastTimer--;
        if (this.blackoutTimer > 0) this.blackoutTimer--;
    }

    public boolean hasCleanLOS(PlayerEntity player) {
        Vec3d from = new Vec3d(this.getX(), this.getEyeY(), this.getZ());
        Vec3d to = player.getEyePos();
        Vec3d dir = to.subtract(from);
        double dist = dir.length();
        if (dist < 0.1) return true;
        dir = dir.normalize();
        for (double d = 0.4; d < dist; d += 0.4) {
            BlockState s = this.getWorld().getBlockState(BlockPos.ofFloored(from.add(dir.multiply(d))));
            if (s.isAir() || s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE) ||
                    s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.FENCE_GATES) ||
                    s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS) ||
                    s.isOf(Blocks.COBWEB) || !s.isOpaque()) continue;
            return false;
        }
        return true;
    }

    public boolean isLookingAtMe(PlayerEntity player, boolean directlyLooking) {
        if (player.isSpectator() || player.isCreative()) return false;
        Vec3d viewVector = player.getRotationVec(1.0F).normalize();
        Vec3d difference = new Vec3d(this.getX() - player.getX(), this.getEyeY() - player.getEyeY(), this.getZ() - player.getZ()).normalize();
        double dot = viewVector.dotProduct(difference);
        return directlyLooking ? (dot > 0.985D && hasCleanLOS(player)) : dot > 0.4D;
    }

    public boolean isLeapPassable(BlockState s) {
        if (s.isAir() || s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE) ||
                s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.FENCE_GATES) ||
                s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS) ||
                s.isIn(BlockTags.LEAVES) || s.isOf(Blocks.COBWEB)) return true;
        return !s.isOpaque();
    }

    public static final double MAX_LEAP_DISTANCE = 16.0;

    public boolean canLeapTo(Vec3d start, Vec3d target) {
        double horiz = Math.sqrt((target.x - start.x) * (target.x - start.x) + (target.z - start.z) * (target.z - start.z));
        if (horiz > MAX_LEAP_DISTANCE) return false;
        if (horiz < 0.5) return true;
        double heightDiff = target.y - start.y;
        double vy = Math.sqrt(0.16 * Math.max(0.5, heightDiff + 1.5));
        vy = Math.max(0.55, Math.min(1.35, vy));
        return simulateArc(start, target, vy);
    }

    private boolean simulateArc(Vec3d start, Vec3d target, double vy) {
        double dx = target.x - start.x, dz = target.z - start.z;
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        if (horizDist < 0.5) return true;
        double airtime = 2 * vy / 0.08;
        double hspeed = horizDist / (airtime * 0.85);
        double dirX = dx / horizDist, dirZ = dz / horizDist;
        double x = start.x, y = start.y + 0.5, z = start.z, vyCur = vy;
        int maxTicks = (int) airtime + 3;
        for (int t = 0; t < maxTicks; t++) {
            x += dirX * hspeed; z += dirZ * hspeed; y += vyCur; vyCur -= 0.08;
            if (!isLeapPassable(this.getWorld().getBlockState(BlockPos.ofFloored(x, y, z)))) return false;
        }
        return true;
    }

    public void startBreakfastEvent(int animals) {
        this.setState(State.BREAKFAST);
        this.forcedStateTimer = 0;
        this.animalsToHunt = Math.max(1, Math.min(10, animals));
        this.breakfastTimer = 1200;
        this.foodTarget = null;
        this.targetPosition = null;
        this.navIdleTicks = 0;
        this.blackoutTargets = new ArrayList<>();
        this.blackoutTimer = 0;
    }

    public void startBlackoutEvent() {
        this.setState(State.BLACKOUT);
        this.forcedStateTimer = 0;
        this.blackoutTimer = 600;
        this.blackoutTargets = new ArrayList<>();
        this.targetPosition = null;
        this.navIdleTicks = 0;
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean flag = super.damage(source, amount);
        if (!flag) return false;

        if (source.getSource() instanceof ShotgunPelletEntity && source.getAttacker() instanceof PlayerEntity player) {
            this.social.modify(player, 25.0f, "Выстрел", true);
            float hpPct = this.getHealth() / this.getMaxHealth();
            boolean accessible = this.brain.isPlayerAccessible(player);
            if (hpPct < 0.35f && accessible) {
                this.setState(State.CHASE);
                this.statueLock = false;
                this.stateTimer = 800;
            } else {
                float rep = this.social.getReputation(player);
                boolean flee = true;
                if (rep < 30f) flee = this.getRandomPublic().nextFloat() < 0.2f;
                else if (rep < 60f) flee = this.getRandomPublic().nextFloat() < 0.5f;
                if (flee) {
                    this.setState(State.FLEE);
                    this.stateTimer = 400;
                    this.getNavigation().stop();
                } else {
                    this.setState(State.CHASE);
                    this.statueLock = false;
                    this.stateTimer = 600;
                }
            }
            XysAudio.onShotgunDamage(this, accessible && hpPct < 0.35f);
        } else if (source.getAttacker() instanceof PlayerEntity player) {
            this.lastHitByPlayerAge = this.age;
            this.weakTicks = 0;
            this.social.modify(player, Math.min(8.0f, amount * 0.5f), "Урон", false);
            if (this.currentState != State.FLEE) {
                float hpPct = this.getHealth() / this.getMaxHealth();
                boolean accessible = this.brain.isPlayerAccessible(player);
                if (hpPct < 0.3f && !accessible) {
                    this.setState(State.FLEE); this.stateTimer = 200;
                } else if (hpPct < 0.6f && !accessible) {
                    this.setState(State.FLEE); this.stateTimer = 160;
                } else {
                    this.setState(State.CHASE);
                    this.didBiteThisChase = false;
                    this.stateTimer = 500;
                }
            }
        } else if (source.getAttacker() instanceof XysDwellerEntity && source.getAttacker() != this) {
            PlayerEntity nearestPlayer = this.getWorld().getClosestPlayer(this, 50.0D);
            if (nearestPlayer != null) this.social.modify(nearestPlayer, -5.0f, "Агрессия лис", false);
        }
        return true;
    }

    public void forceSetState(State state) { forceSetStateWithDuration(state, 200); }

    public void forceSetStateWithDuration(State state, int lockTicks) {
        this.setState(state);
        this.targetPosition = null;
        this.forcedStateTimer = lockTicks;
        this.didBiteThisChase = false;
        this.leapCooldown = 0;
        this.recoveryTicks = 0;
        this.foodTarget = null;
        this.navIdleTicks = 0;
        this.animalsToHunt = 0; this.breakfastTimer = 0;
        this.noProgressTicks = 0;
        this.leapDirX = 0; this.leapDirZ = 0; this.leapHSpeed = 0;
        this.stateTimer = 200; this.watchHoldTimer = 0;
        this.chaseLostSightTicks = 0; this.hiddenFromPlayerTicks = 0;
        this.losBlockedTicks = 0;
        this.statueLock = false; this.waterEscapeTicks = 0; this.exitingWater = false;
        this.blackoutTargets = new ArrayList<>(); this.blackoutTimer = 0;
    }

    @Override public void remove(Entity.RemovalReason reason) { XysAudio.cleanup(this); super.remove(reason); }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5, this::animationPredicate));
        controllers.add(new AnimationController<>(this, "combat", 0, state -> PlayState.STOP)
                .triggerableAnim("attack", RawAnimation.begin().thenPlay("attack"))
                .triggerableAnim("hurt", RawAnimation.begin().thenPlay("hurt")));
    }

    private PlayState animationPredicate(AnimationState<XysDwellerEntity> state) {
        String anim;
        if (this.isActiveCrawling || this.isCrawling) anim = "crawl";
        else if (this.isCrouching) anim = "crouch";
        else anim = switch (this.currentState) {
                case CHASE, ASSASSINATE, FLEE -> "run";
                case LEAP -> "leap";
                case WATCHING, INTRO -> "idle";
                case MOVING -> "walk";
                case BREAKFAST, RECOVERY -> "eat";
                case BLACKOUT -> "walk";
            };
        return state.setAndContinue(RawAnimation.begin().thenLoop(anim));
    }

    public void triggerAttackAnim() { triggerAnim("combat", "attack"); }
    public void triggerHurtAnim() { triggerAnim("combat", "hurt"); }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return this.cache; }
}