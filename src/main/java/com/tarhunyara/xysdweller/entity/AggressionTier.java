package com.tarhunyara.xysdweller.entity;

public enum AggressionTier {
    GREEN,
    YELLOW,
    ORANGE,
    RED;

    public static AggressionTier resolve(float effectiveRep, float hunger) {
        if (effectiveRep < 20.0f || hunger >= 85.0f) return RED;
        if (effectiveRep < 55.0f || hunger >= 65.0f) return ORANGE;
        if (effectiveRep < 100.0f || hunger >= 40.0f) return YELLOW;
        return GREEN;
    }

    public boolean canBreakWeakBarriers() {
        return this != GREEN;
    }

    public boolean canBreachWalls() {
        return this == ORANGE || this == RED;
    }

    public boolean isFearless() {
        return this == RED;
    }

    public double preferredStalkDistance(float effectiveRep) {
        if (this == RED) return 12.0;
        if (this == ORANGE) return 16.0;
        if (this == YELLOW) return 22.0;
        return Math.max(24.0, Math.min(34.0, 22.0 + (effectiveRep - 100.0) * 0.12));
    }
}
