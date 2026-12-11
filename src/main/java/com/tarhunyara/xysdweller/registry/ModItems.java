package com.tarhunyara.xysdweller.registry;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.item.ShotgunAmmoItem;
import com.tarhunyara.xysdweller.item.ShotgunItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import com.mojang.serialization.Codec;
import net.minecraft.component.ComponentType;
import net.minecraft.network.codec.PacketCodecs;

public class ModItems {
    public static final Item OLDSHOTGUN = new ShotgunItem(new Item.Settings().maxCount(1));
    public static final Item SHOTGUN_AMMO = new ShotgunAmmoItem(new Item.Settings().maxCount(64));
    public static final Item PELLET = new Item(new Item.Settings());

    public static final ComponentType<Boolean> LOADED = Registry.register(
            Registries.DATA_COMPONENT_TYPE,
            Identifier.of(Xysdweller.MOD_ID, "loaded"),
            ComponentType.<Boolean>builder()
                    .codec(Codec.BOOL)
                    .packetCodec(PacketCodecs.BOOL)
                    .build()
    );
    public static void registerItems() {
        Registry.register(Registries.ITEM, Identifier.of(Xysdweller.MOD_ID, "oldshotgun"), OLDSHOTGUN);
        Registry.register(Registries.ITEM, Identifier.of(Xysdweller.MOD_ID, "shotgun_ammo"), SHOTGUN_AMMO);
        Registry.register(Registries.ITEM, Identifier.of(Xysdweller.MOD_ID, "pellet"), PELLET);

        Xysdweller.LOGGER.info(">>> ITEMS REGISTERED SUCCESSFULLY <<<");
    }
}