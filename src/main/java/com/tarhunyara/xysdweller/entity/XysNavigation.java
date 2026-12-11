package com.tarhunyara.xysdweller.entity;

import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.ai.pathing.PathNodeMaker;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.world.World;

public class XysNavigation extends MobNavigation {
    public XysNavigation(XysDwellerEntity entity, World world) {
        super(entity, world);
        this.setCanSwim(true);
        PathNodeMaker maker = this.getNodeMaker();
        if (maker != null) {
            maker.setCanOpenDoors(true);
            maker.setCanEnterOpenDoors(true);
        }
        entity.setPathfindingPenalty(PathNodeType.DAMAGE_FIRE, -1.0F);
        entity.setPathfindingPenalty(PathNodeType.DANGER_FIRE, -1.0F);
        entity.setPathfindingPenalty(PathNodeType.LAVA, -1.0F);
        entity.setPathfindingPenalty(PathNodeType.LEAVES, 0.0F);
        entity.setPathfindingPenalty(PathNodeType.WALKABLE, 0.0F);
    }
}
