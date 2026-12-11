package com.tarhunyara.xysdweller.registry;

import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.entity.ShotgunPelletEntity;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class ModEntities {
    public static final EntityType<XysDwellerEntity> XYS_DWELLER = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(Xysdweller.MOD_ID, "xysdweller"),
            EntityType.Builder.create(XysDwellerEntity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6f, 1.95f)
                    .build("xysdweller")
    );

    public static final EntityType<ShotgunPelletEntity> SHOTGUN_PELLET = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(Xysdweller.MOD_ID, "shotgun_pellet"),
            EntityType.Builder.<ShotgunPelletEntity>create(ShotgunPelletEntity::new, SpawnGroup.MISC)
                    .dimensions(0.25f, 0.25f)
                    .build("shotgun_pellet")
    );

    public static void registerEntities() {
        FabricDefaultAttributeRegistry.register(XYS_DWELLER, XysDwellerEntity.createDwellerAttributes());
    }
}