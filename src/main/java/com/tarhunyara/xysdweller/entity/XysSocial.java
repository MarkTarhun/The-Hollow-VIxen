package com.tarhunyara.xysdweller.entity;

import com.tarhunyara.xysdweller.registry.ModEntities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class XysSocial {
    private final XysDwellerEntity v;
    private static final Map<UUID, Float> REPUTATION = new HashMap<>();
    public static float REP_MULTIPLIER = 1.0f;

    public XysSocial(XysDwellerEntity v) {
        this.v = v;
    }

    public static float getReputationPublic(PlayerEntity player) {
        return REPUTATION.getOrDefault(player.getUuid(), 85.0f);
    }

    public static void setReputation(PlayerEntity player, float value) {
        REPUTATION.put(player.getUuid(), Math.max(0.0f, Math.min(150.0f, value)));
    }

    public static void modifyStatic(PlayerEntity player, float delta) {
        setReputation(player, getReputationPublic(player) + delta * REP_MULTIPLIER);
    }

    public void modifyReputation(PlayerEntity player, float delta) {
        modifyStatic(player, delta);
    }

    public static void triggerSleepover(ServerPlayerEntity player, BlockPos pos) {
        if (!(player.getWorld() instanceof ServerWorld sw)) return;
        XysDwellerEntity found = null;
        for (var e : sw.iterateEntities()) {
            if (e instanceof XysDwellerEntity d && d.isAlive()) {
                found = d;
                break;
            }
        }
        if (found == null) {
            found = ModEntities.XYS_DWELLER.create(sw);
            if (found != null) {
                found.refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
                sw.spawnEntity(found);
            }
        }
        if (found != null) {
            found.teleportNearPlayerAndFlee(player);
        }
    }

    public float getEffectiveReputation(PlayerEntity player) {
        float base = getReputationPublic(player);
        float threat = 0.0f;

        ItemStack main = player.getMainHandStack();
        if (main.getItem() instanceof SwordItem || main.getItem() instanceof TridentItem) threat += 14.0f;
        else if (main.getItem() instanceof BowItem || main.getItem() instanceof CrossbowItem) threat += 18.0f;
        else if (main.getItem().getTranslationKey().contains("shotgun")) threat += 28.0f;

        threat += player.getArmor() * 1.4f;

        float hpRatio = player.getHealth() / Math.max(1.0f, player.getMaxHealth());
        if (hpRatio < 0.45f) threat -= 26.0f;
        else if (hpRatio < 0.75f) threat -= 10.0f;

        if (player.getHungerManager().getFoodLevel() <= 6) threat -= 12.0f;
        if (v.getHealth() < v.getMaxHealth() * 0.4f) threat += 16.0f;

        return Math.max(0.0f, Math.min(150.0f, base + threat));
    }

    public void tick(PlayerEntity player) {
        if (v.age % 40 != 0) return;
        float current = getReputationPublic(player);
        if (v.hunger >= 60.0f) {
            setReputation(player, current - 0.8f);
        } else if (v.distanceTo(player) > 22.0 && v.hasCleanLOS(player)) {
            setReputation(player, current + 0.35f);
        }
    }
}
