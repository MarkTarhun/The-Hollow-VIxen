package com.tarhunyara.xysdweller.entity;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class XysSocial {
    public static final float DEFAULT_REP = 100.0f;
    public static float REP_MULTIPLIER = 1.0f;
    private final XysDwellerEntity v;
    private static final Map<UUID, Float> REPUTATION = new HashMap<>();

    public XysSocial(XysDwellerEntity v) {
        this.v = v;
    }

    public static float getReputationPublic(PlayerEntity player) {
        if (player == null) return DEFAULT_REP;
        return REPUTATION.getOrDefault(player.getUuid(), DEFAULT_REP);
    }

    public static void setReputation(PlayerEntity player, float value) {
        if (player == null) return;
        REPUTATION.put(player.getUuid(), Math.max(0.0f, Math.min(200.0f, value)));
    }

    public static void modifyStatic(PlayerEntity player, float delta) {
        if (player == null) return;
        setReputation(player, getReputationPublic(player) + delta * REP_MULTIPLIER);
    }

    public static void triggerSleepover(ServerPlayerEntity player, BlockPos pos) {
        if (player == null) return;
        modifyStatic(player, -25.0f);
    }

    public float getEffectiveReputation(PlayerEntity player) {
        float base = getReputationPublic(player);
        if (player == null) return base;
        float hpRatio = player.getHealth() / Math.max(1.0f, player.getMaxHealth());
        if (hpRatio < 0.5f) base -= (0.5f - hpRatio) * 40.0f;
        if (player.getArmor() <= 4) base -= 10.0f;
        return Math.max(0.0f, Math.min(200.0f, base));
    }

    public void modifyReputation(PlayerEntity player, float delta) {
        modifyStatic(player, delta);
    }

    public double getSpeedModifier(PlayerEntity player, AggressionTier tier) {
        double base = switch (tier) {
            case GREEN -> 1.48;
            case YELLOW -> 1.56;
            case ORANGE -> 1.64;
            case RED -> 1.74;
        };
        return v.isCrawling() ? Math.min(1.25, base * 0.72) : base;
    }

    public void tick(PlayerEntity player) {
        if (player == null || v.age % 40 != 0) return;
        if (v.currentState == XysDwellerEntity.State.WATCHING && v.hasCleanLOS(player) && player.isSneaking()) {
            modifyReputation(player, -0.8f);
        }
    }
}
