package com.tarhunyara.xysdweller.item;

import com.tarhunyara.xysdweller.audio.XysAudio;
import com.tarhunyara.xysdweller.entity.ShotgunPelletEntity;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import com.tarhunyara.xysdweller.registry.ModItems;
import com.tarhunyara.xysdweller.registry.ModSounds;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ShotgunItem extends Item {
    private static final int CLICKS_REQUIRED = 3;
    private static final float ZONE_MIN = 0.40f;
    private static final float ZONE_MAX = 0.60f;
    private static final float BAR_SPEED = 0.035f;
    private static final int SHOT_LOCK_TICKS = 6;
    private static final double MOVE_CANCEL_DIST_SQ = 0.02;

    private static final Map<UUID, ReloadSession> SESSIONS = new HashMap<>();

    private static final class ReloadSession {
        ItemStack stack;
        int clicksMade = 0;
        float barPos = 0f;
        float barSpeed = BAR_SPEED;
        float lastHealth = -1f;
        double lastX, lastZ;
        boolean posInit = false;
    }

    public ShotgunItem(Settings settings) {
        super(settings);
    }

    public static boolean isLoaded(ItemStack stack) {
        return Boolean.TRUE.equals(stack.get(ModItems.LOADED));
    }

    public static void setLoaded(ItemStack stack, boolean loaded) {
        if (loaded) stack.set(ModItems.LOADED, Boolean.TRUE);
        else stack.remove(ModItems.LOADED);
    }

    private static boolean hasOtherShotgun(PlayerEntity player, ItemStack currentStack) {
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s == currentStack || s.isEmpty()) continue;
            if (s.getItem() instanceof ShotgunItem) return true;
        }
        return false;
    }

    private static boolean hasOtherLoadedShotgun(PlayerEntity player, ItemStack currentStack) {
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s == currentStack || s.isEmpty()) continue;
            if (s.getItem() instanceof ShotgunItem && isLoaded(s)) return true;
        }
        return false;
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);

        if (!isLoaded(stack)) {
            if (!world.isClient) {
                if (user.isSneaking()) {
                    ReloadSession session = SESSIONS.get(user.getUuid());
                    if (session != null && session.stack == stack) {
                        handleReloadClick(user, session);
                    } else {
                        tryStartReloadMiniGame(user, stack);
                    }
                }
            }
            return TypedActionResult.success(stack);
        }

        if (user.getItemCooldownManager().isCoolingDown(this)) return TypedActionResult.pass(stack);

        world.playSound(null, user.getX(), user.getY(), user.getZ(),
                ModSounds.SHOTGUN_SHOT, SoundCategory.PLAYERS, 3.0F, 1.0F);

        if (!world.isClient) {
            ShotgunPelletEntity slug = new ShotgunPelletEntity(world, user);
            float spread;
            if (user.isSneaking()) spread = 2.0f;
            else if (user.isSprinting() || !user.isOnGround()) spread = 12.0f;
            else spread = 8.0f;

            slug.setVelocity(user, user.getPitch() + (world.random.nextFloat() - 0.5f) * spread,
                    user.getYaw() + (world.random.nextFloat() - 0.5f) * spread, 0.0F, 4.0F, 0.0F);
            world.spawnEntity(slug);

            Vec3d look = user.getRotationVec(1.0F);
            Vec3d right = new Vec3d(look.z, 0, -look.x).normalize();
            Vec3d up = right.crossProduct(look).normalize();
            Vec3d origin = user.getEyePos().add(look.multiply(0.9)).add(right.multiply(0.35)).add(up.multiply(-0.20));

            if (world instanceof ServerWorld sw) {
                for (int i = 0; i < 22; i++) {
                    double fwd = 0.15 + world.random.nextDouble() * 0.10;
                    double lat = (world.random.nextDouble() - 0.5) * 0.25;
                    double vert = (world.random.nextDouble() - 0.5) * 0.15;
                    sw.spawnParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, origin.x, origin.y, origin.z, 1,
                            look.x * fwd + right.x * lat + up.x * vert,
                            look.y * fwd + right.y * lat + up.y * vert + 0.03,
                            look.z * fwd + right.z * lat + up.z * vert, 0.08);
                }
                for (int i = 0; i < 6; i++) {
                    sw.spawnParticles(ParticleTypes.CRIT, origin.x, origin.y, origin.z, 1,
                            look.x * 0.4 + (world.random.nextDouble() - 0.5) * 0.3,
                            look.y * 0.4 + (world.random.nextDouble() - 0.5) * 0.3,
                            look.z * 0.4 + (world.random.nextDouble() - 0.5) * 0.3, 0.1);
                }
            }
        }

        setLoaded(stack, false);
        SESSIONS.remove(user.getUuid());
        user.incrementStat(Stats.USED.getOrCreateStat(this));
        return TypedActionResult.success(stack);
    }

    private static void tryStartReloadMiniGame(PlayerEntity player, ItemStack stack) {
        if (hasOtherShotgun(player, stack)) {
            XysAudio.noNoNo(player);
            player.sendMessage(Text.literal("§cno no no, mister fish"), true);
            SESSIONS.remove(player.getUuid());
            return;
        }

        int ammoSlot = -1;
        for (int i = 0; i < player.getInventory().size(); i++) {
            if (player.getInventory().getStack(i).isOf(ModItems.SHOTGUN_AMMO)) {
                ammoSlot = i;
                break;
            }
        }

        if (ammoSlot == -1) {
            player.sendMessage(Text.literal("§cНет патронов"), true);
            return;
        }

        ReloadSession session = new ReloadSession();
        session.stack = stack;
        session.clicksMade = 0;
        session.barPos = 0f;
        session.barSpeed = BAR_SPEED;
        session.lastHealth = player.getHealth();
        session.lastX = player.getX();
        session.lastZ = player.getZ();
        session.posInit = true;

        SESSIONS.put(player.getUuid(), session);
        player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.PLAYERS, 0.4f, 1.5f);
    }

    private static void handleReloadClick(PlayerEntity player, ReloadSession session) {
        if (session.barPos >= ZONE_MIN && session.barPos <= ZONE_MAX) {
            session.clicksMade++;
            player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BLOCK_NOTE_BLOCK_BIT, SoundCategory.PLAYERS, 1.0f, 1.2f + session.clicksMade * 0.2f);

            if (session.clicksMade >= CLICKS_REQUIRED) {
                int ammoSlot = -1;
                for (int i = 0; i < player.getInventory().size(); i++) {
                    if (player.getInventory().getStack(i).isOf(ModItems.SHOTGUN_AMMO)) {
                        ammoSlot = i;
                        break;
                    }
                }
                if (ammoSlot != -1) {
                    player.getInventory().getStack(ammoSlot).decrement(1);
                }
                setLoaded(session.stack, true);
                SESSIONS.remove(player.getUuid());
                player.getItemCooldownManager().set(session.stack.getItem(), SHOT_LOCK_TICKS);
                player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BLOCK_IRON_TRAPDOOR_OPEN, SoundCategory.PLAYERS, 0.8f, 1.4f);
            }
        } else {
            failReload(player, session);
        }
    }

    private static void failReload(PlayerEntity player, ReloadSession session) {
        SESSIONS.remove(player.getUuid());
        player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLOCK_IRON_TRAPDOOR_CLOSE, SoundCategory.PLAYERS, 1.2f, 0.8f);

        if (player.getWorld().random.nextFloat() < 0.70f) {
            int ammoSlot = -1;
            for (int i = 0; i < player.getInventory().size(); i++) {
                if (player.getInventory().getStack(i).isOf(ModItems.SHOTGUN_AMMO)) {
                    ammoSlot = i;
                    break;
                }
            }
            if (ammoSlot != -1) {
                player.getInventory().getStack(ammoSlot).decrement(1);
                ItemEntity drop = new ItemEntity(player.getWorld(),
                        player.getX(), player.getY() + 1.0, player.getZ(),
                        new ItemStack(ModItems.SHOTGUN_AMMO, 1));
                drop.setVelocity((player.getWorld().random.nextDouble() - 0.5) * 0.2, 0.15,
                        (player.getWorld().random.nextDouble() - 0.5) * 0.2);
                player.getWorld().spawnEntity(drop);
                player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.ENTITY_ITEM_BREAK, SoundCategory.PLAYERS, 0.6f, 1.3f);
            }
        }
    }

    @Override
    public void inventoryTick(ItemStack stack, World world, Entity entity, int slot, boolean selected) {
        if (world.isClient) return;
        if (!(entity instanceof PlayerEntity player)) return;

        if (isLoaded(stack) && hasOtherLoadedShotgun(player, stack)) {
            setLoaded(stack, false);
            SESSIONS.remove(player.getUuid());
            XysAudio.noNoNo(player);
            return;
        }

        if (!selected) {
            ReloadSession session = SESSIONS.get(player.getUuid());
            if (session != null && session.stack != stack && session.stack != null) {
                SESSIONS.remove(player.getUuid());
            }
            return;
        }

        tickReloadSession(player, stack);
    }

    private static void tickReloadSession(PlayerEntity player, ItemStack stack) {
        ReloadSession session = SESSIONS.get(player.getUuid());
        if (session == null) return;

        if (session.stack != stack) {
            failReload(player, session);
            return;
        }

        if (!player.isSneaking() || isLoaded(stack)) {
            failReload(player, session);
            return;
        }

        float health = player.getHealth();
        if (session.lastHealth > 0 && health < session.lastHealth - 0.1f) {
            failReload(player, session);
            return;
        }
        session.lastHealth = health;

        if (!session.posInit) {
            session.lastX = player.getX();
            session.lastZ = player.getZ();
            session.posInit = true;
        }

        double dx = player.getX() - session.lastX;
        double dz = player.getZ() - session.lastZ;
        session.lastX = player.getX();
        session.lastZ = player.getZ();

        if (dx * dx + dz * dz > MOVE_CANCEL_DIST_SQ) {
            failReload(player, session);
            return;
        }

        if (!player.isOnGround() && !player.isTouchingWater()) {
            failReload(player, session);
            return;
        }

        session.barPos += session.barSpeed;
        if (session.barPos >= 1.0f) {
            session.barPos = 1.0f;
            session.barSpeed = -Math.abs(session.barSpeed);
        } else if (session.barPos <= 0.0f) {
            session.barPos = 0.0f;
            session.barSpeed = Math.abs(session.barSpeed);
        }

        player.sendMessage(Text.literal(renderBar(session.barPos, session.clicksMade)), true);
    }

    public static void suicide(PlayerEntity player) {
        ItemStack stack = player.getMainHandStack();
        if (!(stack.getItem() instanceof ShotgunItem) || !isLoaded(stack)) {
            player.sendMessage(Text.literal("§cРужье не заряжено"), true);
            return;
        }

        World world = player.getWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.SHOTGUN_SHOT, SoundCategory.PLAYERS, 3.0F, 1.0F);

        if (!world.isClient) {
            ShotgunPelletEntity slug = new ShotgunPelletEntity(world, player);
            slug.setPosition(player.getX(), player.getEyeY(), player.getZ());
            slug.setVelocity(0, -0.5, 0);
            world.spawnEntity(slug);

            Vec3d origin = player.getEyePos();
            if (world instanceof ServerWorld sw) {
                for (int i = 0; i < 15; i++) {
                    sw.spawnParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, origin.x, origin.y, origin.z, 1,
                            (world.random.nextDouble() - 0.5) * 0.2,
                            -0.1 - world.random.nextDouble() * 0.2,
                            (world.random.nextDouble() - 0.5) * 0.2, 0.08);
                }
            }
        }

        setLoaded(stack, false);
        SESSIONS.remove(player.getUuid());
    }

    private static String renderBar(float pos, int clicks) {
        StringBuilder sb = new StringBuilder("§7[");
        int barLen = 20;
        int posIndex = (int) (pos * barLen);
        int zoneMinIdx = (int) (ZONE_MIN * barLen);
        int zoneMaxIdx = (int) (ZONE_MAX * barLen);

        for (int i = 0; i < barLen; i++) {
            boolean inZone = i >= zoneMinIdx && i <= zoneMaxIdx;
            boolean isCursor = i == posIndex;

            if (isCursor) {
                sb.append(inZone ? "§a█" : "§c█");
            } else if (inZone) {
                sb.append("§2░");
            } else {
                sb.append("§8░");
            }
        }
        sb.append("§7] §e").append(clicks).append("/").append(CLICKS_REQUIRED);
        return sb.toString();
    }
}