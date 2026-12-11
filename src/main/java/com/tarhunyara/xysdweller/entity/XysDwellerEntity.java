package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.audio.XysAudio;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.control.MoveControl;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;
import java.util.EnumSet;
import java.util.Objects;

public class XysDwellerEntity extends HostileEntity implements GeoEntity {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public enum State {
        INTRO, WATCHING, MOVING, ASSASSINATE, CHASE, BREACH, LEAP, FLEE, RECOVERY, BREAKFAST, BLACKOUT
    }

    private static final TrackedData<Boolean> DATA_CRAWLING = DataTracker.registerData(XysDwellerEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<String> DATA_STATE = DataTracker.registerData(XysDwellerEntity.class, TrackedDataHandlerRegistry.STRING);

    public State currentState = State.INTRO;
    public int stateTimer = 0;
    public int forcedDuration = 0;
    public float hunger = 0.0f;
    public int eatingTicks = 0;
    public int lastDamageTick = 0;
    public int fleeEndTick = 0;
    public boolean isLeaping = false;
    public int leapCritTicks = 0;
    public int flightTicks = 0;
    public boolean crawlInFlight = false;
    public int forceCrawlTicks = 0;
    public int crawlAttackCooldown = 0;
    public boolean isGlowEnabled = false;
    public float currentYaw = 0f;
    public float smoothedSpeed = 0f;

    public XysBrain brain;
    public XysBody body;
    public XysSocial social;

    public XysDwellerEntity(EntityType<? extends HostileEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.moveControl = new MoveControl(this);
        this.brain = new XysBrain(this);
        this.body = new XysBody(this);
        this.social = new XysSocial(this);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(DATA_CRAWLING, false);
        builder.add(DATA_STATE, State.INTRO.name());
    }

    @Override public void checkDespawn() {}
    public State getState() { return this.currentState; }
    public boolean isCrawling() { return this.dataTracker.get(DATA_CRAWLING); }
    public void setGlowEnabled(boolean glow) { this.isGlowEnabled = glow; this.setGlowing(glow); }
    public boolean isGlowEnabled() { return this.isGlowEnabled; }

    public void setCrawling(boolean crawling) {
        if (this.dataTracker.get(DATA_CRAWLING) != crawling) {
            this.dataTracker.set(DATA_CRAWLING, crawling);
            this.calculateDimensions();
        }
    }

    public void forceSetState(State s) {
        this.forcedDuration = 0;
        setState(s);
    }

    public void forceSetStateWithDuration(State s, int ticks) {
        setState(s);
        this.forcedDuration = ticks;
    }

    public void startBreakfastEvent(int animals) {
        this.eatingTicks = 0;
        forceSetState(State.BREAKFAST);
    }

    public void startBlackoutEvent() {
        forceSetState(State.BLACKOUT);
    }

    public void setState(State newState) {
        if (this.currentState != newState) {
            State prev = this.currentState;
            this.currentState = newState;
            this.dataTracker.set(DATA_STATE, newState.name());
            this.stateTimer = 0;
            this.brain.onStateChanged(prev, newState);
            if (newState == State.FLEE) XysAudio.onFleeStart(this);
            this.log("State: " + prev + " -> " + newState);
        }
    }

    public static DefaultAttributeContainer.Builder createDwellerAttributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 80.0D)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.29D)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0D)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0D)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 0.55D)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.2D);
    }

    @Override protected EntityNavigation createNavigation(World world) { return new XysNavigation(this, world); }

    @Override
    public EntityDimensions getBaseDimensions(EntityPose pose) {
        if (this.isLeaping) return EntityDimensions.changing(0.55f, 0.72f);
        return isCrawling() ? EntityDimensions.changing(0.72f, 0.72f) : EntityDimensions.changing(0.75f, 1.55f);
    }

    @Override
    public void tick() {
        super.tick();
        this.setGlowing(this.isGlowEnabled);
        if (this.getWorld().isClient) return;
        if (this.forcedDuration > 0) this.forcedDuration--;

        PlayerEntity player = getTargetPlayer();
        if (player == null) {
            if (currentState != State.INTRO && currentState != State.BLACKOUT && currentState != State.FLEE) setState(State.WATCHING);
            return;
        }
        float rep = social.getEffectiveReputation(player);
        AggressionTier tier = AggressionTier.resolve(rep, hunger);
        if (!tier.isFearless() && detectExplosionThreat()) triggerFear(player, "Explosion");
        if (player.isDead() && currentState != State.BREAKFAST && currentState != State.BLACKOUT && currentState != State.FLEE) {
            XysAudio.onPlayerDeath(this);
            social.modifyReputation(player, -15.0f);
            setState(State.BREAKFAST);
        }
        if (currentState == State.FLEE && this.forcedDuration <= 0) {
            double dist = this.distanceTo(player);
            if ((dist >= 24.0 && !hasCleanLOS(player)) || dist >= 34.0 || stateTimer >= 90) {
                this.getNavigation().stop();
                setState(State.WATCHING);
                return;
            }
        }
        if (this.hasVehicle() && this.getVehicle() != null) {
            this.getVehicle().kill();
            this.stopRiding();
        }
        if (this.leapCritTicks > 0) this.leapCritTicks--;
        if (this.crawlAttackCooldown > 0) this.crawlAttackCooldown--;
        if (this.isLeaping) this.flightTicks++;
        if (this.isTouchingWater() || this.isSubmergedInWater()) {
            boolean hunting = currentState == State.CHASE || currentState == State.ASSASSINATE || currentState == State.BREACH;
            this.getNavigation().stop();
            XysWaterMovement.tickWater(this, player, hunting);
            if (hunting && this.distanceTo(player) <= 3.15 && tryBiteTarget(player, tier)) {}
            stateTimer++;
            XysAudio.tick(this, player, this.distanceTo(player), rep);
            return;
        }
        this.brain.tick(player, tier);
        this.body.tick(player);
        this.social.tick(player);
        if (Xysdweller.DEV_MODE && player instanceof ServerPlayerEntity sp) sendDevHud(sp, player, rep, tier);
        stateTimer++;
        XysAudio.tick(this, player, this.distanceTo(player), rep);
    }

    private boolean detectExplosionThreat() {
        if (currentState == State.FLEE || currentState == State.BLACKOUT || currentState == State.RECOVERY) return false;
        Box scan = this.getBoundingBox().expand(10.0);
        if (!this.getWorld().getEntitiesByClass(CreeperEntity.class, scan, c -> c.getClientFuseTime(1.0f) > 0.65f).isEmpty()) return true;
        return !this.getWorld().getEntitiesByClass(TntEntity.class, scan, t -> t.getFuse() <= 15).isEmpty();
    }

    public void triggerFear(PlayerEntity player, String reason) {
        AggressionTier tier = player != null ? AggressionTier.resolve(social.getEffectiveReputation(player), hunger) : AggressionTier.YELLOW;
        if (tier.isFearless() && this.getHealth() > this.getMaxHealth() * 0.3f) return;
        this.log("Fear triggered by: " + reason);
        this.brain.clearPlan();
        this.isLeaping = false;
        this.crawlInFlight = false;
        this.setCrawling(false);
        this.fleeEndTick = this.age + 90;
        if (player != null) social.modifyReputation(player, 4.0f);
        setState(State.FLEE);
    }

    public void onSuccessfulBite(PlayerEntity player, AggressionTier tier) {
        XysAudio.onBite(this, player);
        this.hunger = Math.max(0.0f, this.hunger - 12.0f);
        if (tier == AggressionTier.GREEN && currentState == State.ASSASSINATE) {
            social.modifyReputation(player, -6.0f);
            this.brain.clearPlan();
            this.fleeEndTick = this.age + 80;
            setState(State.FLEE);
        }
    }

    public void onShotgunFiredNear(ServerPlayerEntity shooter, double distance) {
        AggressionTier tier = AggressionTier.resolve(social.getEffectiveReputation(shooter), hunger);
        if (tier.isFearless() && this.getHealth() > this.getMaxHealth() * 0.3f) return;
        if (distance <= 28.0) triggerFear(shooter, "Shotgun blast");
    }

    private void sendDevHud(ServerPlayerEntity sp, PlayerEntity player, float rep, AggressionTier tier) {
        int dy = (int) Math.round(player.getY() - this.getY());
        int hd = (int) Math.round(Math.hypot(player.getX() - this.getX(), player.getZ() - this.getZ()));
        String hud = String.format("[%s|%s|%s|d:%d|dy:%d|hd:%d|p:%s|stk:%d|c:%d|h:%d]",
                tier.name(), currentState.name(), hasCleanLOS(player) ? "LOS" : "---",
                (int) this.distanceTo(player), dy, hd, brain.getCurrentPlanLabel(),
                brain.getStuckTicks(), isCrawling() ? 1 : 0, (int) this.getHealth());
        sp.sendMessage(Text.literal(hud), true);
    }

    public PlayerEntity getTargetPlayer() {
        PlayerEntity closest = null;
        double minDist = 80.0;
        for (PlayerEntity p : this.getWorld().getPlayers()) {
            if (p.isCreative() || p.isSpectator()) continue;
            double d = this.distanceTo(p);
            if (d < minDist) { minDist = d; closest = p; }
        }
        return closest;
    }

    public boolean hasCleanLOS(PlayerEntity player) {
        Vec3d start = new Vec3d(this.getX(), this.getEyeY(), this.getZ());
        Vec3d end = new Vec3d(player.getX(), player.getEyeY(), player.getZ());
        return this.getWorld().raycast(new RaycastContext(start, end, RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, this)).getType() == HitResult.Type.MISS;
    }

    public void moveAwayFromPlayer(PlayerEntity player, double speedMod) {
        Vec3d away = this.getPos().subtract(player.getPos());
        if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
        Vec3d goal = this.getPos().add(new Vec3d(away.x, 0, away.z).normalize().multiply(18.0));
        this.getNavigation().startMovingTo(goal.x, goal.y, goal.z, speedMod);
    }

    public void teleportNearPlayerAndFlee(PlayerEntity player) {
        double angle = this.random.nextDouble() * Math.PI * 2.0;
        double dist = 16.0 + this.random.nextDouble() * 8.0;
        BlockPos top = this.getWorld().getTopPosition(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.ofFloored(player.getX() + Math.cos(angle) * dist, 0, player.getZ() + Math.sin(angle) * dist));
        this.teleport(Objects.requireNonNull(this.getServer()).getWorld(this.getWorld().getRegistryKey()),
                top.getX() + 0.5, top.getY(), top.getZ() + 0.5, EnumSet.noneOf(PositionFlag.class), this.getYaw(), this.getPitch());
        this.fleeEndTick = this.age + 70;
        setState(State.FLEE);
    }

    public AnimalEntity findNearestAnimal(double radius) {
        AnimalEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (AnimalEntity a : this.getWorld().getEntitiesByClass(AnimalEntity.class, this.getBoundingBox().expand(radius), Entity::isAlive)) {
            double d = this.distanceTo(a);
            if (d < bestD) { bestD = d; best = a; }
        }
        return best;
    }

    public void performLeap(Vec3d target, boolean crawlInFlight, boolean torpedo) {
        Vec3d vel = XysParkour.computeLaunchVelocity(this.getPos(), target, torpedo);
        if (vel == null) return;
        this.setVelocity(vel);
        this.velocityDirty = true;
        this.isLeaping = true;
        this.flightTicks = 0;
        this.leapCritTicks = 28;
        this.crawlInFlight = crawlInFlight;
        if (crawlInFlight) { this.forceCrawlTicks = 24; this.setCrawling(true); }
        XysAudio.onLeap(this, true);
    }

    public boolean tryBiteTarget(PlayerEntity player, AggressionTier tier) {
        if (!hasCleanLOS(player)) return false;
        double maxReach = (this.isTouchingWater() || this.isSubmergedInWater()) ? 2.75 : 2.25;
        if (this.distanceTo(player) > maxReach) return false;
        boolean crit = this.isLeaping || this.leapCritTicks > 0;
        if (crit) {
            player.damage(this.getDamageSources().mobAttack(this), 10.0f);
            this.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            this.leapCritTicks = 0;
            onSuccessfulBite(player, tier);
            return true;
        }
        this.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        if (isCrawling()) {
            if (this.crawlAttackCooldown > 0) return false;
            this.crawlAttackCooldown = 26;
            if (player.damage(this.getDamageSources().mobAttack(this), 3.0f)) { onSuccessfulBite(player, tier); return true; }
            return false;
        }
        if (this.tryAttack(player)) {
            onSuccessfulBite(player, tier);
            return true;
        }
        return false;
    }

    @Override
    public boolean startRiding(Entity entity, boolean force) {
        if (!this.getWorld().isClient) entity.kill();
        return false;
    }

    @Override
    public void slowMovement(net.minecraft.block.BlockState state, Vec3d multiplier) {}

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean hit = super.damage(source, amount);
        if (hit && source.isIn(net.minecraft.registry.tag.DamageTypeTags.IS_FIRE)) { this.addVelocity((this.random.nextDouble() - 0.5) * 0.75, 0.45, (this.random.nextDouble() - 0.5) * 0.75); this.velocityDirty = true; }
        if (hit && !this.getWorld().isClient) {
            this.lastDamageTick = this.age;
            PlayerEntity player = getTargetPlayer();
            if (source.isOf(DamageTypes.IN_WALL)) return false;
            if (source.isOf(DamageTypes.EXPLOSION) || source.isOf(DamageTypes.PLAYER_EXPLOSION)) { triggerFear(player, "Explosion damage"); return true; }
            if (this.getHealth() <= this.getMaxHealth() * 0.28f) { triggerFear(player, "Critical HP"); return true; }
            if (player != null) {
                AggressionTier tier = AggressionTier.resolve(social.getEffectiveReputation(player), hunger);
                if (!tier.isFearless() && amount >= 10.0f) triggerFear(player, "Heavy hit");
                else if (currentState == State.WATCHING || currentState == State.MOVING || currentState == State.INTRO) setState(State.CHASE);
            }
        }
        return hit;
    }

    @Override
    public boolean handleFallDamage(float fallDistance, float damageMultiplier, DamageSource damageSource) {
        if (fallDistance < 8.0f) return false;
        return super.handleFallDamage(fallDistance - 6.0f, damageMultiplier * 0.5f, damageSource);
    }

    public void log(String msg) { if (Xysdweller.LOGGING_ENABLED) Xysdweller.LOGGER.info("[XysDweller] " + msg); }
    @Override public void writeCustomDataToNbt(NbtCompound nbt) { super.writeCustomDataToNbt(nbt); nbt.putFloat("XysHunger", this.hunger); nbt.putString("XysState", this.currentState.name()); }
    @Override public void readCustomDataFromNbt(NbtCompound nbt) { super.readCustomDataFromNbt(nbt); if (nbt.contains("XysHunger")) this.hunger = nbt.getFloat("XysHunger"); }
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", 4, state -> {
            if (this.isCrawling()) {
                state.setControllerSpeed(state.isMoving() ? 1.15f : 0.65f);
                return state.setAndContinue(RawAnimation.begin().thenLoop("crawl"));
            }
            if (state.isMoving()) {
                boolean fast = this.currentState == State.CHASE || this.currentState == State.FLEE || this.currentState == State.ASSASSINATE;
                state.setControllerSpeed(fast ? 1.35f : 1.0f);
                return state.setAndContinue(RawAnimation.begin().thenLoop("walk"));
            }
            return PlayState.STOP;
        }));
    }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return this.cache; }
}
