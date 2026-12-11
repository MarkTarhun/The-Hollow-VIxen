package com.tarhunyara.xysdweller.client;

import com.tarhunyara.xysdweller.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public class XysdwellerClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.XYS_DWELLER, XysDwellerRenderer::new);
        EntityRendererRegistry.register(ModEntities.SHOTGUN_PELLET, ShotgunPelletRenderer::new);
    }
}