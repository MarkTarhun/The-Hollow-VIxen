package com.tarhunyara.xysdweller.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.tarhunyara.xysdweller.Xysdweller;
import com.tarhunyara.xysdweller.entity.XysDwellerEntity;
import com.tarhunyara.xysdweller.entity.XysSocial;
import com.tarhunyara.xysdweller.registry.ModEntities;
import com.tarhunyara.xysdweller.registry.ModItems;
import com.tarhunyara.xysdweller.registry.ModSounds;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;


import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public class CommandXys {
    private static final SuggestionProvider<ServerCommandSource> PHASE_SUGGESTIONS =
            (context, builder) -> CommandSource.suggestMatching(new String[]{
                    "intro", "watching", "moving", "assassinate", "chase",
                    "leap", "flee", "recovery", "breakfast", "blackout"
            }, builder);

    private static final SuggestionProvider<ServerCommandSource> EVENT_SUGGESTIONS =
            (context, builder) -> CommandSource.suggestMatching(new String[]{
                    "breakfast", "sleepover", "blackout"
            }, builder);

    private static final SuggestionProvider<ServerCommandSource> SOUND_SUGGESTIONS =
            (context, builder) -> CommandSource.suggestMatching(new String[]{
                    "shotgun_shot", "whine", "flesh_tear", "heartbeat", "spooky_fox",
                    "leaves_rustle", "fox_bark", "fox_screech", "dog_whine", "industrial_drone",
                    "spawn_ambience", "tense_ambience", "teeth_chatter", "whoosh", "post_kill", "low_drone"
            }, builder);

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(literal("xys")
                .requires(src -> src.hasPermissionLevel(2))
                .then(literal("dev").executes(CommandXys::toggleDev))
                .then(literal("logs").executes(CommandXys::toggleLogs))
                .then(literal("farspawn").executes(CommandXys::farSpawn))
                .then(literal("spawn").executes(CommandXys::spawn))
                .then(literal("give").executes(CommandXys::giveItems))
                .then(literal("play")
                        .then(argument("sound_id", StringArgumentType.word())
                                .suggests(SOUND_SUGGESTIONS)
                                .executes(CommandXys::playSound)))
                .then(literal("phase")
                        .then(argument("state", StringArgumentType.word())
                                .suggests(PHASE_SUGGESTIONS)
                                .executes(CommandXys::setPhase)))
                .then(literal("event")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(EVENT_SUGGESTIONS)
                                .executes(ctx -> triggerEvent(ctx, StringArgumentType.getString(ctx, "name"), 0))
                                .then(argument("count", IntegerArgumentType.integer(1, 10))
                                        .executes(ctx -> triggerEvent(ctx, StringArgumentType.getString(ctx, "name"),
                                                IntegerArgumentType.getInteger(ctx, "count"))))))
                .then(literal("setrep")
                        .then(argument("value", FloatArgumentType.floatArg(0.0f, 150.0f))
                                .executes(CommandXys::setReputation)))
                .then(literal("rep")
                        .then(argument("player", EntityArgumentType.player())
                                .then(argument("value", FloatArgumentType.floatArg(0.0f, 150.0f))
                                        .executes(CommandXys::setReputationFor))))
                .then(literal("glow").executes(CommandXys::toggleGlow))
                .then(literal("multiplerep")
                        .then(argument("value", FloatArgumentType.floatArg(0.1f, 10.0f))
                                .executes(CommandXys::setRepMultiplier)))
                .then(literal("kurt").executes(CommandXys::kurt))
                .then(literal("kill").executes(CommandXys::kill))
                .then(literal("despawn").executes(CommandXys::despawn))
                .then(literal("test").executes(CommandXys::test))
                .then(literal("tp").executes(CommandXys::teleportToMe))
                .then(literal("where").executes(CommandXys::where))
                .then(literal("feed").executes(CommandXys::feed))
                .then(literal("hp")
                        .then(argument("value", FloatArgumentType.floatArg(1.0f, 240.0f))
                                .executes(CommandXys::setHp))));
    }

    private static int kurt(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        if (player.isCreative() || player.isSpectator()) {
            ctx.getSource().sendError(Text.literal("В креативе умереть нельзя"));
            return 0;
        }
        int fled = 0;
        for (Entity e : player.getServerWorld().iterateEntities()) {
            if (e instanceof XysDwellerEntity vixen && vixen.isAlive()) {
                vixen.forceSetStateWithDuration(XysDwellerEntity.State.FLEE, 600);
                fled++;
            }
        }
        for (Hand hand : Hand.values()) {
            if (player.getStackInHand(hand).isOf(Items.TOTEM_OF_UNDYING)) {
                player.setStackInHand(hand, ItemStack.EMPTY);
            }
        }
        player.getWorld().playSound(null, player.getBlockPos(), ModSounds.POST_KILL, SoundCategory.PLAYERS, 1.0F, 1.0F);
        player.damage(player.getDamageSources().genericKill(), Float.MAX_VALUE);
        final int f = fled;
        ctx.getSource().sendFeedback(() -> Text.literal("kurt (сбежало лис: " + f + ")").formatted(Formatting.RED), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int test(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        ServerWorld world = player.getServerWorld();

        int killed = 0;
        for (Entity e : world.iterateEntities()) {
            if (e instanceof XysDwellerEntity vixen && vixen.isAlive()) {
                vixen.kill();
                killed++;
            }
        }

        double angle = world.getRandom().nextDouble() * Math.PI * 2;
        double dist = 40 + world.getRandom().nextDouble() * 20;
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.ofFloored(player.getX() + Math.cos(angle) * dist, player.getY() + 6, player.getZ() + Math.sin(angle) * dist));
        if (!world.getBlockState(top).getFluidState().isEmpty()
                || !world.getBlockState(top.down()).isSolidBlock(world, top.down())) {
            top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                    BlockPos.ofFloored(player.getX() + Math.cos(angle + Math.PI) * dist, player.getY() + 6, player.getZ() + Math.sin(angle + Math.PI) * dist));
        }

        XysDwellerEntity dweller = ModEntities.XYS_DWELLER.create(world);
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Ошибка создания сущности"));
            return 0;
        }
        dweller.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5,
                world.getRandom().nextFloat() * 360f, 0);
        world.spawnEntity(dweller);
        dweller.setGlowEnabled(true);
        XysSocial.setReputation(player, 0.0f);

        final int k = killed;
        final String posStr = top.toShortString();
        ctx.getSource().sendFeedback(() -> Text.literal("test: убито " + k + ", новая на " + posStr
                + ", rep=0, glow ON").formatted(Formatting.GOLD), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int despawn(CommandContext<ServerCommandSource> ctx) {
        int killed = 0;
        for (ServerWorld w : ctx.getSource().getServer().getWorlds()) {
            for (Entity e : w.iterateEntities()) {
                if (e instanceof XysDwellerEntity vixen && vixen.isAlive()) {
                    vixen.kill();
                    killed++;
                }
            }
        }
        final int k = killed;
        ctx.getSource().sendFeedback(() -> Text.literal("Убито лис: " + k).formatted(Formatting.RED), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int teleportToMe(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        XysDwellerEntity dweller = findDweller(player.getServerWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        BlockPos pos = player.getBlockPos();
        dweller.refreshPositionAndAngles(pos.getX() + 2.5, pos.getY(), pos.getZ() + 2.5, 0, 0);
        ctx.getSource().sendFeedback(() -> Text.literal("Vixen телепортирована к тебе").formatted(Formatting.YELLOW), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int where(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        XysDwellerEntity dweller = findDweller(player.getServerWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        double dist = dweller.distanceTo(player);
        float rep = XysSocial.getReputationPublic(player);
        ctx.getSource().sendFeedback(() -> Text.literal("Vixen [" + dweller.getState().name()
                + "] " + dweller.getBlockPos().toShortString()
                + " | дист: " + String.format("%.1f", dist)
                + " | HP: " + (int) dweller.getHealth()
                + " | голод: " + (int) dweller.hunger
                + " | твоя rep: " + String.format("%.1f", rep)).formatted(Formatting.AQUA), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int feed(CommandContext<ServerCommandSource> ctx) {
        XysDwellerEntity dweller = findDweller(ctx.getSource().getWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        dweller.hunger = 100.0f;
        ctx.getSource().sendFeedback(() -> Text.literal("Голод: 100").formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setHp(CommandContext<ServerCommandSource> ctx) {
        XysDwellerEntity dweller = findDweller(ctx.getSource().getWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        float value = FloatArgumentType.getFloat(ctx, "value");
        dweller.setHealth(value);
        ctx.getSource().sendFeedback(() -> Text.literal("HP: " + (int) value).formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int playSound(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        String soundId = StringArgumentType.getString(ctx, "sound_id");
        net.minecraft.sound.SoundEvent sound = switch (soundId) {
            case "shotgun_shot" -> ModSounds.SHOTGUN_SHOT;
            case "whine" -> ModSounds.WHINE;
            case "flesh_tear" -> ModSounds.FLESH_TEAR;
            case "heartbeat" -> ModSounds.HEARTBEAT;
            case "spooky_fox" -> ModSounds.SPOOKY_FOX;
            case "leaves_rustle" -> ModSounds.LEAVES_RUSTLE;
            case "fox_bark" -> ModSounds.FOX_BARK;
            case "fox_screech" -> ModSounds.FOX_SCREECH;
            case "dog_whine" -> ModSounds.DOG_WHINE;
            case "industrial_drone" -> ModSounds.INDUSTRIAL_DRONE;
            case "spawn_ambience" -> ModSounds.SPAWN_AMBIENCE;
            case "tense_ambience" -> ModSounds.TENSE_AMBIENCE;
            case "teeth_chatter" -> ModSounds.TEETH_CHATTER;
            case "whoosh" -> ModSounds.WHOOSH;
            case "post_kill" -> ModSounds.POST_KILL;
            case "low_drone" -> ModSounds.LOW_DRONE;
            default -> null;
        };
        if (sound == null) {
            source.sendError(Text.literal("Неизвестный ID звука: " + soundId));
            return 0;
        }
        Entity entity = source.getEntity();
        BlockPos pos = entity != null ? entity.getBlockPos() : BlockPos.ofFloored(source.getPosition());
        source.getWorld().playSound(null, pos.getX(), pos.getY(), pos.getZ(), sound, SoundCategory.MASTER, 2.0F, 1.0F);
        source.sendFeedback(() -> Text.literal("Воспроизведение: " + soundId).formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int giveItems(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        player.giveItemStack(new ItemStack(ModItems.OLDSHOTGUN));
        player.giveItemStack(new ItemStack(ModItems.SHOTGUN_AMMO, 64));
        ctx.getSource().sendFeedback(() -> Text.literal("Выдано: Ружье + 64 патрона").formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int toggleDev(CommandContext<ServerCommandSource> ctx) {
        Xysdweller.DEV_MODE = !Xysdweller.DEV_MODE;
        Xysdweller.LOGGING_ENABLED = Xysdweller.DEV_MODE;
        final boolean state = Xysdweller.DEV_MODE;
        ctx.getSource().sendFeedback(() -> Text.literal("Dev mode: " + (state ? "§aON" : "§cOFF"))
                .formatted(Formatting.GOLD), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int toggleLogs(CommandContext<ServerCommandSource> ctx) {
        Xysdweller.LOGGING_ENABLED = !Xysdweller.LOGGING_ENABLED;
        final boolean state = Xysdweller.LOGGING_ENABLED;
        ctx.getSource().sendFeedback(() -> Text.literal("Logging: " + (state ? "§aON" : "§cOFF"))
                .formatted(Formatting.YELLOW), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int farSpawn(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        ServerWorld world = player.getServerWorld();
        double angle = world.getRandom().nextDouble() * Math.PI * 2;
        double dist = 55 + world.getRandom().nextDouble() * 10;
        int tx = (int)(player.getX() + Math.cos(angle) * dist);
        int tz = (int)(player.getZ() + Math.sin(angle) * dist);
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(tx, 0, tz));
        if (!world.getBlockState(top).getFluidState().isEmpty() || !world.getBlockState(top.down()).isSolidBlock(world, top.down())) {
            ctx.getSource().sendError(Text.literal("Место спавна в воде или ненадежное."));
            return 0;
        }
        XysDwellerEntity dweller = ModEntities.XYS_DWELLER.create(world);
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Ошибка создания"));
            return 0;
        }
        dweller.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5,
                world.getRandom().nextFloat() * 360f, 0);
        world.spawnEntity(dweller);
        final String posStr = top.toShortString();
        ctx.getSource().sendFeedback(() -> Text.literal("Vixen заспавнена на " + posStr + " (~" + (int)dist + " блоков)")
                .formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int spawn(CommandContext<ServerCommandSource> ctx) {
        ServerWorld world = ctx.getSource().getWorld();
        for (Entity e : world.iterateEntities()) {
            if (e instanceof XysDwellerEntity && e.isAlive()) {
                ctx.getSource().sendError(Text.literal("Vixen уже существует. /xys kill для респавна"));
                return 0;
            }
        }
        BlockPos spawnPos = BlockPos.ofFloored(ctx.getSource().getPosition());
        XysDwellerEntity dweller = ModEntities.XYS_DWELLER.create(world);
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Не удалось создать сущность"));
            return 0;
        }
        dweller.refreshPositionAndAngles(spawnPos, 0, 0);
        world.spawnEntity(dweller);
        final String posStr = spawnPos.toShortString();
        ctx.getSource().sendFeedback(() -> Text.literal("Vixen заспавнена на " + posStr).formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setPhase(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "state").toUpperCase();
        XysDwellerEntity.State state;
        try { state = XysDwellerEntity.State.valueOf(name); }
        catch (IllegalArgumentException e) {
            ctx.getSource().sendError(Text.literal("Неизвестная фаза: " + name));
            return 0;
        }
        XysDwellerEntity dweller = findDweller(ctx.getSource().getWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        dweller.forceSetState(state);
        ctx.getSource().sendFeedback(() -> Text.literal("Фаза: " + state.name()).formatted(Formatting.YELLOW), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int triggerEvent(CommandContext<ServerCommandSource> ctx, String name, int count) {
        ServerCommandSource source = ctx.getSource();
        if (name.equalsIgnoreCase("sleepover")) {
            if (!(source.getEntity() instanceof ServerPlayerEntity player)) {
                source.sendError(Text.literal("sleepover - только от лица игрока"));
                return 0;
            }
            XysSocial.triggerSleepover(player, player.getBlockPos());
            source.sendFeedback(() -> Text.literal("sleepover вызван").formatted(Formatting.GOLD), false);
            return Command.SINGLE_SUCCESS;
        }
        XysDwellerEntity dweller = findDweller(source.getWorld());
        if (dweller == null) {
            source.sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        if (name.equalsIgnoreCase("breakfast")) {
            int animals = count > 0 ? count : 1 + source.getWorld().random.nextInt(3);
            dweller.startBreakfastEvent(animals);
            final int a = animals;
            source.sendFeedback(() -> Text.literal("breakfast (" + a + ")").formatted(Formatting.GOLD), false);
            return Command.SINGLE_SUCCESS;
        }
        if (name.equalsIgnoreCase("blackout")) {
            dweller.startBlackoutEvent();
            source.sendFeedback(() -> Text.literal("blackout вызван").formatted(Formatting.GOLD), false);
            return Command.SINGLE_SUCCESS;
        }
        source.sendError(Text.literal("Неизвестное событие: " + name));
        return 0;
    }

    private static int setReputation(CommandContext<ServerCommandSource> ctx) {
        if (!(ctx.getSource().getEntity() instanceof ServerPlayerEntity player)) {
            ctx.getSource().sendError(Text.literal("Только от лица игрока"));
            return 0;
        }
        float value = FloatArgumentType.getFloat(ctx, "value");
        XysSocial.setReputation(player, value);
        ctx.getSource().sendFeedback(() -> Text.literal("Репутация: " + value).formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setReputationFor(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity target = EntityArgumentType.getPlayer(ctx, "player");
        float value = FloatArgumentType.getFloat(ctx, "value");
        XysSocial.setReputation(target, value);
        final String msg = "Репутация " + target.getName().getString() + ": " + value;
        ctx.getSource().sendFeedback(() -> Text.literal(msg).formatted(Formatting.GREEN), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setRepMultiplier(CommandContext<ServerCommandSource> ctx) {
        float value = FloatArgumentType.getFloat(ctx, "value");
        XysSocial.REP_MULTIPLIER = value;
        ctx.getSource().sendFeedback(() -> Text.literal("Rep multiplier: " + value).formatted(Formatting.GOLD), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int toggleGlow(CommandContext<ServerCommandSource> ctx) {
        XysDwellerEntity dweller = findDweller(ctx.getSource().getWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        boolean newState = !dweller.isGlowEnabled();
        dweller.setGlowEnabled(newState);
        ctx.getSource().sendFeedback(() -> Text.literal("Подсветка: " + (newState ? "ВКЛ" : "ВЫКЛ"))
                .formatted(newState ? Formatting.YELLOW : Formatting.GRAY), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int kill(CommandContext<ServerCommandSource> ctx) {
        XysDwellerEntity dweller = findDweller(ctx.getSource().getWorld());
        if (dweller == null) {
            ctx.getSource().sendError(Text.literal("Vixen не найдена"));
            return 0;
        }
        dweller.discard();
        ctx.getSource().sendFeedback(() -> Text.literal("Vixen удалена").formatted(Formatting.RED), false);
        return Command.SINGLE_SUCCESS;
    }

    private static XysDwellerEntity findDweller(ServerWorld world) {
        for (Entity entity : world.iterateEntities()) {
            if (entity instanceof XysDwellerEntity dweller && dweller.isAlive()) return dweller;
        }
        return null;
    }
}