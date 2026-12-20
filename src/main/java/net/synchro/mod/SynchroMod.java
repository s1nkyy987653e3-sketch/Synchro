package net.synchro.mod;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;
import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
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
        PayloadTypeRegistry.playS2C().register(SoulStatePayload.ID, SoulStatePayload.CODEC);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> SoulLinkService.disconnect(handler.player, server));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SessionManager.clear());
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(literal("synchro").requires(source -> source.hasPermissionLevel(2))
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
            SoulLinkService.initialize(session, first, second);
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
}
