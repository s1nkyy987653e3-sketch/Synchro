package net.synchro.mod;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;
import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.item.ItemStack;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.synchro.mod.dungeon.DungeonService;
import net.synchro.mod.dungeon.WarpTarget;
import net.synchro.mod.item.SynchroItems;
import net.synchro.mod.gadget.GadgetInteractions;
import net.synchro.mod.gadget.GrappleService;
import net.synchro.mod.gadget.MagnetService;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.ActionResult;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.network.CarryStatePayload;
import net.synchro.mod.network.ThrowRequestPayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.synchro.mod.entity.DummyService;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.entity.SynchroEntities;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.synchro.mod.network.SoulStatePayload;
import net.synchro.mod.session.SessionManager;
import net.synchro.mod.soul.SoulLinkService;

public final class SynchroMod implements ModInitializer {
    @Override
    public void onInitialize() {
        SynchroEntities.register();
        SynchroItems.register();
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof SynchroDummyEntity) SessionManager.unlinkOnUnload(entity.getUuid());
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            GrappleService.clear(player);
            MagnetService.clear(player.getUuid());
            var session = SessionManager.find(player.getUuid());
            if (session != null) {
                SessionManager.unlink(player.getUuid());
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            GrappleService.clear(oldPlayer);
            MagnetService.clear(oldPlayer.getUuid());
            SessionManager.unlink(oldPlayer.getUuid());
        });
        PayloadTypeRegistry.playS2C().register(SoulStatePayload.ID, SoulStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(CarryStatePayload.ID, CarryStatePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ThrowRequestPayload.ID, ThrowRequestPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ThrowRequestPayload.ID,
                (payload, context) -> CarryService.throwPassenger(context.player(), payload));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(DungeonService::allowDamage);
        ServerLivingEntityEvents.ALLOW_DEATH.register(DungeonService::allowDeath);
        ServerTickEvents.END_SERVER_TICK.register(DungeonService::tick);
        ServerTickEvents.END_SERVER_TICK.register(CarryService::tick);
        ServerTickEvents.END_SERVER_TICK.register(GrappleService::tick);
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            ActionResult result = GadgetInteractions.use(player, world, hand);
            if (result != ActionResult.PASS) return result;
            if (player instanceof ServerPlayerEntity serverPlayer && DungeonService.isProtectedLever(serverPlayer,hit.getBlockPos())) return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        EntityTrackingEvents.START_TRACKING.register(CarryService::onTracking);
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            ActionResult gadget = GadgetInteractions.use(player, world, hand);
            if (gadget != ActionResult.PASS) return gadget;
            if (!(entity instanceof LivingEntity target) || hand != net.minecraft.util.Hand.MAIN_HAND || !player.getMainHandStack().isEmpty()) return ActionResult.PASS;
            if (world.isClient) return ActionResult.PASS;
            if (!(player instanceof ServerPlayerEntity serverPlayer)) return ActionResult.PASS;
            var session = SessionManager.find(serverPlayer.getUuid());
            if (session == null || session.partner(serverPlayer.getUuid()) != target) return ActionResult.PASS;
            return CarryService.pickup(serverPlayer, target, hand) ? ActionResult.SUCCESS : ActionResult.FAIL;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> DungeonService.recoverAfterRestart(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            DungeonService.onDisconnect(handler.player);
            GrappleService.clear(handler.player);
            MagnetService.clear(handler.player.getUuid());
            SoulLinkService.disconnect(handler.player, server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(DungeonService::shutdown);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            GrappleService.clearAll();
            MagnetService.clearAll();
            SessionManager.clear();
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(literal("synchro").requires(source -> source.hasPermissionLevel(2))
                        .then(literal("dungeon")
                                .then(literal("start").executes(ctx -> dungeonStart(ctx.getSource())))
                                .then(literal("leave").executes(ctx -> dungeonLeave(ctx.getSource())))
                                .then(literal("warp")
                                        .then(literal("1").executes(ctx -> dungeonWarp(ctx.getSource(),WarpTarget.ROOM_ONE)))
                                        .then(literal("2").executes(ctx -> dungeonWarp(ctx.getSource(),WarpTarget.ROOM_TWO)))
                                        .then(literal("3").executes(ctx -> dungeonWarp(ctx.getSource(),WarpTarget.ROOM_THREE)))
                                        .then(literal("4").executes(ctx -> dungeonWarp(ctx.getSource(),WarpTarget.ROOM_FOUR)))
                                        .then(literal("boss").executes(ctx -> dungeonWarp(ctx.getSource(),WarpTarget.BOSS)))))
                        .then(literal("give_gadgets").executes(ctx -> giveGadgets(ctx.getSource(), ctx.getSource().getPlayerOrThrow())))
                        .then(literal("test_dummy").executes(ctx -> createDummy(ctx.getSource(), ctx.getSource().getPlayerOrThrow())))
                        .then(literal("clear_dummy").executes(ctx -> clearDummy(ctx.getSource(), ctx.getSource().getPlayerOrThrow())))
                        .then(literal("link").then(argument("player1", EntityArgumentType.player())
                                .then(argument("player2", EntityArgumentType.player())
                                        .executes(ctx -> link(ctx.getSource(), EntityArgumentType.getPlayer(ctx, "player1"),
                                                EntityArgumentType.getPlayer(ctx, "player2"))))))
                        .then(literal("unlink")
                                .executes(ctx -> unlink(ctx.getSource(), ctx.getSource().getPlayerOrThrow()))
                                .then(argument("player", EntityArgumentType.player())
                                        .executes(ctx -> unlink(ctx.getSource(), EntityArgumentType.getPlayer(ctx, "player")))))));
    }

    private static int link(ServerCommandSource source, ServerPlayerEntity first, ServerPlayerEntity second) {
        try {
            var session = SessionManager.link(first, second);
            SoulLinkService.initialize(session);
            source.sendFeedback(() -> Text.literal("Связь создана: " + first.getName().getString() + " и " + second.getName().getString()), true);
            return Command.SINGLE_SUCCESS;
        } catch (IllegalArgumentException e) {
            source.sendError(Text.literal(e.getMessage()));
            return 0;
        }
    }

    private static int unlink(ServerCommandSource source, ServerPlayerEntity player) {
        if (SessionManager.unlink(player.getUuid()) == null) {
            source.sendError(Text.literal("Этот игрок не связан."));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Связь разорвана."), true);
        return Command.SINGLE_SUCCESS;
    }
    private static int createDummy(ServerCommandSource source, ServerPlayerEntity player) {
        try {
            DummyService.create(player);
            source.sendFeedback(() -> Text.literal("Тестовый манекен создан и связан с вами."), false);
            return Command.SINGLE_SUCCESS;
        } catch (IllegalArgumentException | IllegalStateException e) {
            source.sendError(Text.literal(e.getMessage()));
            return 0;
        }
    }

    private static int clearDummy(ServerCommandSource source, ServerPlayerEntity player) {
        if (!DummyService.clear(player)) {
            source.sendError(Text.literal("У вас нет связанного тестового манекена."));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Манекен удалён, связь разорвана."), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int giveGadgets(ServerCommandSource source, ServerPlayerEntity player) {
        player.getInventory().offerOrDrop(new ItemStack(SynchroItems.MAGNET));
        player.getInventory().offerOrDrop(new ItemStack(SynchroItems.GRAPPLE));
        source.sendFeedback(() -> Text.translatable("message.synchro.gadgets_given"), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int dungeonStart(ServerCommandSource source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        try {
            DungeonService.start(source.getPlayerOrThrow());
            source.sendFeedback(() -> Text.literal("Храм создан."), false);
            return Command.SINGLE_SUCCESS;
        } catch (IllegalStateException | IllegalArgumentException e) {
            source.sendError(Text.literal(e.getMessage())); return 0;
        }
    }
    private static int dungeonLeave(ServerCommandSource source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        try {
            DungeonService.leave(source.getPlayerOrThrow());
            source.sendFeedback(() -> Text.literal("Испытание завершено."), false);
            return Command.SINGLE_SUCCESS;
        } catch (IllegalStateException e) {
            source.sendError(Text.literal(e.getMessage())); return 0;
        }
    }

    private static int dungeonWarp(ServerCommandSource source, WarpTarget target) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        try {
            boolean moved=DungeonService.warp(source.getPlayerOrThrow(),target);
            source.sendFeedback(() -> Text.literal(moved ? "Участники перемещены к испытанию."
                    : "Испытание подготавливается; переход выполнится после появления манекена."),false);
            return Command.SINGLE_SUCCESS;
        } catch (IllegalStateException | IllegalArgumentException e) {
            source.sendError(Text.literal(e.getMessage())); return 0;
        }
    }

}
