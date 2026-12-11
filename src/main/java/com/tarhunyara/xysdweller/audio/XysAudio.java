package com.tarhunyara.xysdweller.audio;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import com.tarhunyara.xysdweller.registry.ModSounds;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;

import java.util.Map;
import java.util.WeakHashMap;

public final class XysAudio {
    private static final Map<XysDwellerEntity, State> STATES = new WeakHashMap<>();

    private static final class State {
        int bark, whine, screech, heartbeat, ambience, breath;
        void dec() {
            if (bark > 0) bark--;
            if (whine > 0) whine--;
            if (screech > 0) screech--;
            if (heartbeat > 0) heartbeat--;
            if (ambience > 0) ambience--;
            if (breath > 0) breath--;
        }
    }

    public static void tick(XysDwellerEntity fox, PlayerEntity player, double dist, float rep) {
        State s = STATES.computeIfAbsent(fox, k -> new State());
        s.dec();
        heartbeat(player, dist, s);
        ambient(fox, player, rep, s);
        whine(fox, s);
        combatBark(fox, s);
        breath(fox, dist, s);
    }

    private static void heartbeat(PlayerEntity player, double dist, State s) {
        if (dist >= 35.0 || s.heartbeat > 0) return;
        float proximity = (float)((35.0 - dist) / 35.0);
        float pitch = 0.8f + proximity * 0.7f;
        float volume = 0.8f + proximity * 2.5f;
        player.playSound(ModSounds.HEARTBEAT, volume, pitch);
        s.heartbeat = Math.max(2, (int)(10 - proximity * 6));
    }

    private static void ambient(XysDwellerEntity fox, PlayerEntity player, float rep, State s) {
        if (s.ambience > 0) return;
        XysDwellerEntity.State st = fox.getState();
        if (st != XysDwellerEntity.State.WATCHING && st != XysDwellerEntity.State.MOVING) return;
        if (fox.getRandom().nextInt(200) != 0) return;
        SoundEvent ev = rep < 30 ? ModSounds.FOX_SCREECH : (rep > 60 ? ModSounds.SPOOKY_FOX : ModSounds.FOX_BARK);
        play(fox, ev, 1.5f, 1.0f);
        s.ambience = 140 + fox.getRandom().nextInt(120);
    }

    private static void whine(XysDwellerEntity fox, State s) {
        if (s.whine > 0 || fox.getState() != XysDwellerEntity.State.FLEE) return;
        if (fox.getRandom().nextInt(80) != 0) return;
        play(fox, ModSounds.WHINE, 1.0f, 1.0f);
        s.whine = 100;
    }

    private static void combatBark(XysDwellerEntity fox, State s) {
        if (s.bark > 0) return;
        XysDwellerEntity.State st = fox.getState();
        if (st != XysDwellerEntity.State.CHASE && st != XysDwellerEntity.State.LEAP) return;
        if (fox.getRandom().nextInt(80) != 0) return;
        play(fox, ModSounds.FOX_BARK, 2.0f, 1.0f);
        s.bark = 80;
    }

    private static void breath(XysDwellerEntity fox, double dist, State s) {
        if (s.breath > 0 || dist > 12) return;
        if (fox.getRandom().nextInt(60) != 0) return;
        play(fox, ModSounds.TEETH_CHATTER, 1.0f, 1.0f);
        s.breath = 60;
    }

    public static void onBite(XysDwellerEntity fox, PlayerEntity player) {
        play(fox, ModSounds.FLESH_TEAR, 2.0f, 1.0f);
    }

    public static void onLeap(XysDwellerEntity fox, boolean atPlayer) {
        play(fox, ModSounds.WHOOSH, 1.2f, 1.0f);
        if (atPlayer) broadcastLog(fox, "лови");
    }

    public static void onGazeFlee(XysDwellerEntity fox) {
        play(fox, ModSounds.SPOOKY_FOX, 1.5f, 1.0f);
    }

    public static void onGazeAggro(XysDwellerEntity fox) {
        play(fox, ModSounds.FOX_BARK, 2.0f, 1.0f);
    }

    public static void onShotgunDamage(XysDwellerEntity fox, boolean cornered) {
        play(fox, cornered ? ModSounds.FOX_SCREECH : ModSounds.WHINE, 2.0f, 1.0f);
    }

    public static void onPlayerDeath(XysDwellerEntity fox) {
        play(fox, ModSounds.POST_KILL, 2.0f, 1.0f);
        play(fox, ModSounds.LOW_DRONE, 1.5f, 1.0f);
    }

    public static void onEat(XysDwellerEntity fox, String food) {
        play(fox, ModSounds.FLESH_TEAR, 3.0f, 1.0f);
        if (!Xysdweller.LOGGING_ENABLED) return;
        if (fox.getWorld().isClient() || !(fox.getWorld() instanceof ServerWorld sw)) return;
        String msg = switch (food) {
            case "cow" -> "§7[Xenia] §aСочная корова...";
            case "chicken" -> "§7[Xenia] §aВкусная курица...";
            default -> "§7[Xenia] §aСвежая дичь...";
        };
        for (ServerPlayerEntity p : sw.getPlayers()) {
            if (p.squaredDistanceTo(fox) < 900) p.sendMessage(Text.literal(msg), true);
        }
    }

    public static void onFleeStart(XysDwellerEntity fox) {
        if (fox.getRandom().nextBoolean()) play(fox, ModSounds.WHINE, 1.0f, 1.0f);
    }

    public static void onSpawn(XysDwellerEntity fox) {
        if (fox.getWorld().isClient()) return;
        fox.getWorld().playSound(null, fox.getX(), fox.getY(), fox.getZ(),
                ModSounds.SPAWN_AMBIENCE, SoundCategory.AMBIENT, 1.0f, 1.0f);
    }

    public static void cleanup(XysDwellerEntity fox) { STATES.remove(fox); }

    private static void play(XysDwellerEntity fox, SoundEvent event, float volume, float pitch) {
        if (fox.getWorld().isClient()) return;
        fox.getWorld().playSound(null, fox.getX(), fox.getY(), fox.getZ(),
                event, SoundCategory.HOSTILE, volume, pitch);
    }

    public static void noNoNo(PlayerEntity player) {
        player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                com.tarhunyara.xysdweller.registry.ModSounds.NO_NO_NO,
                net.minecraft.sound.SoundCategory.PLAYERS, 1.5f, 1.0f);
    }

    private static void broadcastLog(XysDwellerEntity fox, String msg) {
        if (!Xysdweller.LOGGING_ENABLED) return;
        if (fox.getWorld().isClient() || !(fox.getWorld() instanceof ServerWorld sw)) return;
        for (ServerPlayerEntity p : sw.getPlayers()) {
            if (p.squaredDistanceTo(fox) < 6400) p.sendMessage(Text.literal("§7[Xenia] §e" + msg), true);
        }
    }
}