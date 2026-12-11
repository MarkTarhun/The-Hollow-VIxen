package com.tarhunyara.xysdweller.client;

import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class XysDwellerRenderer extends GeoEntityRenderer<XysDwellerEntity> {
    public XysDwellerRenderer(EntityRendererFactory.Context renderManager) {
        super(renderManager, new XysDwellerModel());
    }
}