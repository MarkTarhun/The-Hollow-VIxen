package com.tarhunyara.xysdweller.registry;

import com.tarhunyara.xysdweller.Xysdweller;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

public class ModSounds {
    public static final SoundEvent SHOTGUN_SHOT = register("shotgun_shot");
    public static final SoundEvent WHINE = register("whine");
    public static final SoundEvent FLESH_TEAR = register("flesh_tear");
    public static final SoundEvent HEARTBEAT = register("heartbeat");
    public static final SoundEvent SPOOKY_FOX = register("spooky_fox");
    public static final SoundEvent LEAVES_RUSTLE = register("leaves_rustle");
    public static final SoundEvent FOX_BARK = register("fox_bark");
    public static final SoundEvent FOX_SCREECH = register("fox_screech");
    public static final SoundEvent DOG_WHINE = register("dog_whine");
    public static final SoundEvent INDUSTRIAL_DRONE = register("industrial_drone");
    public static final SoundEvent SPAWN_AMBIENCE = register("spawn_ambience");
    public static final SoundEvent TENSE_AMBIENCE = register("tense_ambience");
    public static final SoundEvent TEETH_CHATTER = register("teeth_chatter");
    public static final SoundEvent WHOOSH = register("whoosh");
    public static final SoundEvent POST_KILL = register("post_kill");
    public static final SoundEvent LOW_DRONE = register("low_drone");
    public static final SoundEvent NO_NO_NO = register("no_no_no");

    private static SoundEvent register(String name) {
        Identifier id = Identifier.of(Xysdweller.MOD_ID, name);
        return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
    }

    public static void registerSounds() {
    }
}