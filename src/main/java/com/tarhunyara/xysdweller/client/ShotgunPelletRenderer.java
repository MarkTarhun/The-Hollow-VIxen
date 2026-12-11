package com.tarhunyara.xysdweller.client;

import com.tarhunyara.xysdweller.entity.ShotgunPelletEntity;
import com.tarhunyara.xysdweller.registry.ModItems;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

public class ShotgunPelletRenderer extends EntityRenderer<ShotgunPelletEntity> {
    private final ItemRenderer itemRenderer;
    private final ItemStack stack = new ItemStack(ModItems.PELLET);

    public ShotgunPelletRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(ShotgunPelletEntity entity, float yaw, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light) {
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(entity.getYaw()));
        matrices.scale(1.5f, 1.5f, 1.5f);
        this.itemRenderer.renderItem(stack, ModelTransformationMode.GROUND, light, net.minecraft.client.render.OverlayTexture.DEFAULT_UV, matrices, vertexConsumers, entity.getWorld(), entity.getId());
        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    @Override
    public Identifier getTexture(ShotgunPelletEntity entity) {
        return Identifier.of("xysdweller", "textures/item/pellet.png");
    }
}