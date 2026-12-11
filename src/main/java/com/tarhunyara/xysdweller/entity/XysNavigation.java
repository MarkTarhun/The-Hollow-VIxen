package com.tarhunyara.xysdweller.entity;

import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.ai.pathing.PathNodeNavigator;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.world.World;

public class XysNavigation extends MobNavigation {
    public XysNavigation(MobEntity entity, World world) {
        super(entity, world);
        this.setCanWalkOverFences(true);
        this.setCanEnterOpenDoors(true);
    }

    @Override
    protected PathNodeNavigator createPathNodeNavigator(int range) {
        return super.createPathNodeNavigator(128);
    }
}