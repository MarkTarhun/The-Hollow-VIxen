package com.tarhunyara.xysdweller;

import com.tarhunyara.xysdweller.command.CommandXys;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import com.tarhunyara.xysdweller.entity.XysSocial;
import com.tarhunyara.xysdweller.audio.XysAudio;
import com.tarhunyara.xysdweller.registry.ModEntities;
import com.tarhunyara.xysdweller.registry.ModItems;
import com.tarhunyara.xysdweller.registry.ModSounds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.FoxEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class Xysdweller implements ModInitializer {
	public static final String MOD_ID = "xysdweller";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static boolean DEV_MODE = false;
	public static boolean LOGGING_ENABLED = false;

	@Override
	public void onInitialize() {
		ModEntities.registerEntities();
		ModItems.registerItems();
		ModSounds.registerSounds();
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> CommandXys.register(dispatcher));

		AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (!world.isClient() && entity instanceof FoxEntity && player instanceof ServerPlayerEntity sp) {
				XysSocial.modifyStatic(sp, -3.0f);
			}
			return ActionResult.PASS;
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (DEV_MODE) return;

			int totalVixens = 0;
			for (ServerWorld w : server.getWorlds()) {
				for (Entity e : w.iterateEntities()) {
					if (e instanceof XysDwellerEntity && e.isAlive()) totalVixens++;
				}
			}
			if (totalVixens >= 1) return;

			for (ServerWorld world : server.getWorlds()) {
				List<ServerPlayerEntity> players = world.getPlayers();
				if (players.isEmpty()) continue;

				long time = world.getTimeOfDay() % 24000L;
				boolean night = time >= 13000L && time < 23000L;

				if (!((time < 7000L) || (time >= 11000L && time < 15000L))) continue;

				ServerPlayerEntity targetPlayer = players.get(world.getRandom().nextInt(players.size()));
				float rep = XysSocial.getReputationPublic(targetPlayer);

				int chance = night ? (rep < 100 ? 250 : 600) : (rep < 100 ? 150 : 400);
				if (world.getRandom().nextInt(chance) != 0) continue;

				BlockPos top = com.tarhunyara.xysdweller.entity.XysParkour.findSafeSpawnPos(world, targetPlayer.getX(), targetPlayer.getZ(), 55.0, 65.0);
				if (top == null || Math.abs(top.getY() - targetPlayer.getY()) > 20) continue;

				XysDwellerEntity entity = ModEntities.XYS_DWELLER.create(world);
				if (entity == null) continue;

				entity.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5, world.getRandom().nextFloat() * 360f, 0);
				world.spawnEntity(entity);
				XysAudio.onSpawn(entity);
				break;
			}
		});
	}
}