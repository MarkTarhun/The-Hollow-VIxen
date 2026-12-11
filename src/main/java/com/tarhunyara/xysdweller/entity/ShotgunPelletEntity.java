package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class ShotgunPelletEntity extends ProjectileEntity {
    private final Set<UUID> pierced = new HashSet<>();

    public ShotgunPelletEntity(EntityType<? extends ShotgunPelletEntity> type, World world) {
        super(type, world);
    }

    public ShotgunPelletEntity(World world, LivingEntity owner) {
        super(com.tarhunyara.xysdweller.registry.ModEntities.SHOTGUN_PELLET, world);
        this.setOwner(owner);
        this.setPosition(owner.getX(), owner.getEyeY() - 0.1, owner.getZ());
    }

    @Override
    protected void initDataTracker(net.minecraft.entity.data.DataTracker.Builder builder) {}

    @Override
    public void tick() {
        super.tick();
        Vec3d v = this.getVelocity();
        HitResult hit = ProjectileUtil.getCollision(this, this::canHit);
        if (hit.getType() != HitResult.Type.MISS) this.onCollision(hit);
        if (this.isRemoved()) return;

        this.setPosition(this.getX() + v.x, this.getY() + v.y, this.getZ() + v.z);
        this.setVelocity(v.x, v.y - 0.03D, v.z);
        this.setVelocity(this.getVelocity().multiply(0.99D));

        if (this.getWorld().isClient && this.age % 2 == 0) {
            this.getWorld().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    this.getX() + (this.random.nextDouble() - 0.5) * 0.15,
                    this.getY() + (this.random.nextDouble() - 0.5) * 0.15,
                    this.getZ() + (this.random.nextDouble() - 0.5) * 0.15,
                    0, 0, 0);
        }

        // УБРАН spam-вызов scareNearbyFoxes() каждые 8 тиков.
        // Он накидывал репутацию и заставлял лису бегать.

        if (this.age > 40) {
            giveReputationNearby();
            this.discard();
        }
    }

    private void giveReputationNearby() {
        if (this.getWorld().isClient || !(this.getOwner() instanceof PlayerEntity player)) return;
        var foxes = this.getWorld().getEntitiesByClass(XysDwellerEntity.class,
                this.getBoundingBox().expand(6.0), Entity::isAlive);
        for (XysDwellerEntity fox : foxes) {
            XysSocial.modifyStatic(player, 20.0f);
            fox.forceSetState(XysDwellerEntity.State.FLEE);
        }
    }

    @Override
    protected void onEntityHit(EntityHitResult entityHitResult) {
        super.onEntityHit(entityHitResult);
        if (this.getWorld().isClient) return;
        if (!(entityHitResult.getEntity() instanceof LivingEntity living)) return;
        if (pierced.contains(living.getUuid())) return;

        living.hurtTime = 0;
        living.maxHurtTime = 0;

        if (living instanceof XysDwellerEntity vixen) {
            vixen.damage(this.getDamageSources().thrown(this, this.getOwner()), 45.0f);
            this.getWorld().playSound(null, vixen.getX(), vixen.getY(), vixen.getZ(),
                    ModSounds.FLESH_TEAR, SoundCategory.HOSTILE, 1.0F, 1.0F);
            this.discard();
            return;
        }

        living.damage(this.getDamageSources().thrown(this, this.getOwner()), 30.0f);
        pierced.add(living.getUuid());
        if (pierced.size() >= 3) this.discard();
    }

    @Override
    protected void onCollision(HitResult hitResult) {
        super.onCollision(hitResult);
        if (hitResult.getType() != HitResult.Type.BLOCK) return;
        if (!(hitResult instanceof BlockHitResult bhr)) return;

        BlockPos pos = bhr.getBlockPos();
        BlockState state = this.getWorld().getBlockState(pos);

        if (state.isOf(Blocks.GLASS) || state.isOf(Blocks.GLASS_PANE)) {
            this.getWorld().breakBlock(pos, true, this);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos n = pos.add(dx, dy, dz);
                        BlockState ns = this.getWorld().getBlockState(n);
                        if ((ns.isOf(Blocks.GLASS) || ns.isOf(Blocks.GLASS_PANE))
                                && this.getWorld().random.nextFloat() < 0.5f) {
                            this.getWorld().breakBlock(n, true, this);
                        }
                    }
                }
            }
            return;
        }

        if (!this.getWorld().isClient) giveReputationNearby();
        this.discard();
    }

    @Override
    protected boolean canHit(Entity entity) {
        if (entity instanceof LivingEntity living && pierced.contains(living.getUuid())) return false;
        return super.canHit(entity) && !entity.noClip;
    }
}