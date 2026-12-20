package net.synchro.mod.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.render.entity.HuskEntityRenderer;
import net.synchro.mod.entity.SynchroEntities;
import net.synchro.mod.network.CarryStatePayload;
import net.synchro.mod.network.SoulStatePayload;
import net.synchro.mod.network.ThrowRequestPayload;

public final class SynchroClient implements ClientModInitializer {
    private static SoulStatePayload latest;
    public static SoulStatePayload latest() { return latest; }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(SynchroEntities.DUMMY, HuskEntityRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(SoulStatePayload.ID,
                (payload, context) -> context.client().execute(() -> latest = payload));
        ClientPlayNetworking.registerGlobalReceiver(CarryStatePayload.ID,
                (payload, context) -> context.client().execute(() -> ClientCarryState.apply(payload)));
        ClientPreAttackCallback.EVENT.register((client, player, clickCount) -> {
            var state = ClientCarryState.get(player.getId());
            if (state == null || player.getFirstPassenger() == null || player.getFirstPassenger().getId() != state.passengerId()) return false;
            if (clickCount > 0 && ClientPlayNetworking.canSend(ThrowRequestPayload.ID)) {
                ClientPlayNetworking.send(new ThrowRequestPayload(state.passengerId(), state.token()));
            }
            return true;
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, world) -> ClientCarryState.forget(entity.getId()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            latest = null;
            ClientCarryState.clear();
        });
    }
}
