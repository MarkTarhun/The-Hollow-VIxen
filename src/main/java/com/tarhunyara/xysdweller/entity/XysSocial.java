package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.registry.ModSounds;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class XysSocial {
    private final XysDwellerEntity v;

    XysSocial(XysDwellerEntity v) { this.v = v; }

    static final Map<UUID, Float> REPUTATIONS = new HashMap<>();
    static final Map<UUID, Integer> LAST_SEEN_VIXEN = new HashMap<>();

    public static float REP_MULTIPLIER = 1.0f;
    public static final float REP_MAX = 150.0f;
    public static final float DEFAULT_REP = 150.0f;

    static final float SATISFIED = 70.0f;
    static final float HUNGRY = 30.0f;
    static final float STARVING = 15.0f;

    public static float getReputationPublic(PlayerEntity player) {
        return REPUTATIONS.getOrDefault(player.getUuid(), DEFAULT_REP);
    }

    public static void setReputation(PlayerEntity player, float value) {
        REPUTATIONS.put(player.getUuid(), Math.max(0f, Math.min(REP_MAX, value)));
    }

    public static void setReputationForPlayer(PlayerEntity player, float value) {
        setReputation(player, value);
    }

    float getReputation(PlayerEntity player) { return getReputationPublic(player); }

    void markSeen(PlayerEntity player) { LAST_SEEN_VIXEN.put(player.getUuid(), v.age); }

    void modify(PlayerEntity player, float amount, String reason, boolean log) {
        float adj = amount * REP_MULTIPLIER;
        float next = Math.max(0f, Math.min(REP_MAX, getReputation(player) + adj));
        REPUTATIONS.put(player.getUuid(), next);

        if (log && Xysdweller.LOGGING_ENABLED && player instanceof ServerPlayerEntity sp && adj != 0) {
            String arrow = adj > 0 ? "▲" : "▼";
            Formatting fmt = adj > 0 ? Formatting.RED : Formatting.GREEN;
            sp.sendMessage(Text.literal("§7[Xenia] " + fmt + arrow + " "
                    + String.format("%.1f", adj) + " §f| §e" + reason), false);
        }
    }

    public static void modifyStatic(PlayerEntity player, float amount) {
        float adj = amount * REP_MULTIPLIER;
        REPUTATIONS.put(player.getUuid(), Math.max(0f, Math.min(REP_MAX, getReputationPublic(player) + adj)));
    }

    float effectiveRep(PlayerEntity player) {
        float rep = getReputation(player);
        float hpPct = player.getHealth() / player.getMaxHealth();
        if (hpPct < 0.25f) rep -= 60.0f;
        else if (hpPct < 0.5f) rep -= 30.0f;
        else if (hpPct < 0.75f) rep -= 10.0f;
        if (v.hunger < STARVING) rep *= 0.7f;
        return Math.max(0f, Math.min(REP_MAX, rep));
    }

    void updateReputation(PlayerEntity player, double dist, boolean canSee) {
        if (v.age % 20 != 0) return;

        float change = -0.02f;
        String reason = "Фон";
        boolean log = false;

        if (canSee) {
            change -= 0.06f;
            reason = "Наблюдение";
            if (dist < 10.0D) { change -= 0.3f; reason = "Близко"; }
            else if (dist < 20.0D) { change -= 0.1f; reason = "Рядом"; }
        }

        float hp = player.getHealth();
        if (hp < 6.0f) { change -= 0.8f; reason = "Еле жив"; v.weakTicks += 20; }
        else if (hp < 12.0f) { change -= 0.3f; reason = "Ранен"; }

        if (v.weakTicks > 0) {
            v.weakTicks--;
            if (v.weakTicks % 20 == 0) change -= 0.4f;
        }

        if (player.getHungerManager().getFoodLevel() < 6) {
            change *= 1.3f;
            reason = "Голоден";
        }

        float armorMult = getArmorMultiplier(player);
        change *= armorMult;
        if (armorMult < 0.5f) reason = "Сильная броня";

        if (change < 0 && v.hunger < HUNGRY) {
            change *= 1.0f + (HUNGRY - v.hunger) / 25.0f;
        }

        long time = v.getWorld().getTimeOfDay() % 24000L;
        if (time < 4000L) change *= 0.5f;
        else if (time >= 11000L && time < 13000L) change *= 1.3f;

        if (change != 0f) modify(player, change, reason, log);
    }

    private float getArmorMultiplier(PlayerEntity player) {
        float m = 1.0f;
        for (ItemStack stack : player.getInventory().armor) {
            if (stack.isEmpty()) continue;
            if (stack.isOf(Items.NETHERITE_HELMET) || stack.isOf(Items.NETHERITE_CHESTPLATE)
                    || stack.isOf(Items.NETHERITE_LEGGINGS) || stack.isOf(Items.NETHERITE_BOOTS)) m *= 0.1f;
            else if (stack.isOf(Items.DIAMOND_HELMET) || stack.isOf(Items.DIAMOND_CHESTPLATE)
                    || stack.isOf(Items.DIAMOND_LEGGINGS) || stack.isOf(Items.DIAMOND_BOOTS)) m *= 0.5f;
            else if (stack.isOf(Items.IRON_HELMET) || stack.isOf(Items.IRON_CHESTPLATE)
                    || stack.isOf(Items.IRON_LEGGINGS) || stack.isOf(Items.IRON_BOOTS)) m *= 0.6f;
            else if (stack.isOf(Items.CHAINMAIL_HELMET) || stack.isOf(Items.CHAINMAIL_CHESTPLATE)
                    || stack.isOf(Items.CHAINMAIL_LEGGINGS) || stack.isOf(Items.CHAINMAIL_BOOTS)) m *= 0.7f;
            else if (stack.isOf(Items.LEATHER_HELMET) || stack.isOf(Items.LEATHER_CHESTPLATE)
                    || stack.isOf(Items.LEATHER_LEGGINGS) || stack.isOf(Items.LEATHER_BOOTS)) m *= 0.8f;
        }
        return m;
    }

    void tickHunger() {
        v.hunger = Math.max(0f, v.hunger - 0.012f);
    }

    void feed(float amount) {
        v.hunger = Math.min(100f, v.hunger + amount);
    }

    double getSpeedModifier(PlayerEntity player) {
        float rep = getReputation(player);
        double dist = v.distanceTo(player);
        double base;

        switch (v.currentState) {
            case CHASE, ASSASSINATE -> base = rep < 40.0f ? 1.5D : 1.4D;
            case FLEE -> base = 1.5D;
            case MOVING, INTRO -> {
                double radius = rep < 40 ? 25.0 : (rep > 100 ? 65.0 : 45.0);
                if (dist > radius * 1.4) base = 1.15D;
                else if (dist > 50.0) base = 0.9D;
                else base = 0.55D;
            }
            default -> base = 0.9D;
        }

        if (v.isActiveCrawling || v.isCrawling) return base * 0.3D;
        if (v.isCrouching) return base * 0.65D;
        return base;
    }

    void handleSounds(PlayerEntity player, double dist) {
        if (dist < 35.0 && v.age % 8 == 0) {
            float proximity = (float) ((35.0 - dist) / 35.0);
            player.playSound(ModSounds.HEARTBEAT, 0.8f + proximity * 2.5f, 0.8f + proximity * 0.7f);
        }

        if (v.age % 200 == 0
                && (v.currentState == XysDwellerEntity.State.WATCHING
                || v.currentState == XysDwellerEntity.State.MOVING)) {
            float rep = getReputation(player);
            SoundEvent s = rep < 40 ? ModSounds.FOX_SCREECH
                    : (rep > 100 ? ModSounds.SPOOKY_FOX : ModSounds.FOX_BARK);
            v.getWorld().playSound(null, v.getX(), v.getY(), v.getZ(), s, SoundCategory.HOSTILE, 1.5F, 1.0F);
        }

        if (v.age % 80 == 0 && v.currentState == XysDwellerEntity.State.FLEE) {
            v.getWorld().playSound(null, v.getX(), v.getY(), v.getZ(),
                    ModSounds.WHINE, SoundCategory.HOSTILE, 1.0F, 1.0F);
        }

        if (v.age % 80 == 0 && (v.currentState == XysDwellerEntity.State.CHASE
                || v.currentState == XysDwellerEntity.State.LEAP
                || v.currentState == XysDwellerEntity.State.ASSASSINATE)) {
            v.getWorld().playSound(null, v.getX(), v.getY(), v.getZ(),
                    ModSounds.FOX_BARK, SoundCategory.HOSTILE, 2.0F, 1.0F);
        }
    }

    void updateActionBar(PlayerEntity player, float rep, double dist, boolean canSee) {
        PlayerEntity closest = v.getWorld().getClosestPlayer(v, 200.0D);
        if (closest != null && closest != player) return;

        if (!Xysdweller.LOGGING_ENABLED) {
            if (v.currentState == XysDwellerEntity.State.FLEE
                    || v.currentState == XysDwellerEntity.State.RECOVERY) {
                player.sendMessage(Text.literal((int) (v.age % 30) < 15 ? "§a❤" : "§2❤"), true);
            } else if (v.currentState == XysDwellerEntity.State.CHASE
                    || v.currentState == XysDwellerEntity.State.ASSASSINATE || dist < 10.0D) {
                player.sendMessage(Text.literal((int) (v.age % 6) < 3 ? "§c❤" : "§4❤"), true);
            } else if (dist < 30.0D) {
                player.sendMessage(Text.literal((int) (v.age % 14) < 7 ? "§c❤" : "§4❤"), true);
            } else if (dist < 60.0D) {
                player.sendMessage(Text.literal((int) (v.age % 24) < 12 ? "§7❤" : "§8❤"), true);
            }
            return;
        }

        Formatting color = rep > 100 ? Formatting.RED : (rep < 50 ? Formatting.GREEN : Formatting.YELLOW);
        XysBrain.Step step = v.brain.currentStep();
        String plan = step != null ? "|p:" + step.type + (step.block != null ? "" : "") : "";
        player.sendMessage(Text.literal("§f[" + v.currentState.name() + "|" + (canSee ? "LOS" : "no")
                        + "|d:" + (int) dist + "|np:" + v.noProgressTicks + plan + "|h:" + (int) v.hunger + "] §7| §fRep: ")
                .append(Text.literal(String.format("%.1f", rep)).formatted(color)), true);
    }

    void handleCarrion() {
        if (!Xysdweller.LOGGING_ENABLED) return;
        if (v.getWorld().isClient || !(v.getWorld() instanceof ServerWorld sw)) return;

        for (ServerPlayerEntity player : sw.getPlayers()) {
            int lastSeen = LAST_SEEN_VIXEN.getOrDefault(player.getUuid(), 0);
            if (v.age - lastSeen > 1200 && v.getRandomPublic().nextInt(6000) == 0) {
                Vec3d spawnBase = player.getPos().add(
                        (v.getRandomPublic().nextDouble() - 0.5) * 30, 0,
                        (v.getRandomPublic().nextDouble() - 0.5) * 30);
                BlockPos pos = v.getWorld().getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        BlockPos.ofFloored(spawnBase));
                for (int i = 0; i < 3 + v.getRandomPublic().nextInt(3); i++) {
                    ItemStack stack = new ItemStack(v.getRandomPublic().nextBoolean() ? Items.BEEF
                            : (v.getRandomPublic().nextBoolean() ? Items.MUTTON : Items.CHICKEN));
                    v.getWorld().spawnEntity(new net.minecraft.entity.ItemEntity(v.getWorld(),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack));
                }
                player.sendMessage(Text.literal("§7[Xenia] §cОна была здесь. Следы свежие."), false);
                LAST_SEEN_VIXEN.put(player.getUuid(), v.age);
            }
        }
    }

    public static void triggerSleepover(ServerPlayerEntity player, BlockPos bedPos) {
        ServerWorld world = player.getServerWorld();
        java.util.List<net.minecraft.entity.passive.AnimalEntity> pool = world.getEntitiesByClass(
                net.minecraft.entity.passive.AnimalEntity.class,
                new net.minecraft.util.math.Box(bedPos).expand(40.0),
                e -> e.isAlive() && e.distanceTo(player) >= 5.0);
        java.util.Collections.shuffle(pool);
        int count = Math.min(pool.size(), 1 + world.random.nextInt(6));
        for (int i = 0; i < count; i++) pool.get(i).kill();
        if (count > 0) player.sendMessage(Text.literal("§7[Xenia] §4Что-то было здесь, пока ты спал."), false);
        for (Entity e : world.iterateEntities()) {
            if (e instanceof XysDwellerEntity vixen) vixen.forceSetStateWithDuration(XysDwellerEntity.State.FLEE, 400);
        }
    }

    public static void teleportNearPlayerAndFlee(XysDwellerEntity vixen, ServerPlayerEntity player, ServerWorld world) {
        double angle = world.getRandom().nextDouble() * Math.PI * 2;
        double dist = 4 + world.getRandom().nextDouble() * 4;
        BlockPos spawn = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.ofFloored(player.getX() + Math.cos(angle) * dist, player.getY(), player.getZ() + Math.sin(angle) * dist));
        if (!world.getBlockState(spawn).getFluidState().isEmpty()) return;
        if (!world.getBlockState(spawn.down()).isSolidBlock(world, spawn.down())) return;

        vixen.refreshPositionAndAngles(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5,
                world.getRandom().nextFloat() * 360f, 0);
        vixen.forceSetStateWithDuration(XysDwellerEntity.State.FLEE, 400);
        com.tarhunyara.xysdweller.audio.XysAudio.onPlayerDeath(vixen);
        modifyStatic(player, -10.0f);
    }
}