package net.synchro.mod.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.render.entity.HuskEntityRenderer;
import net.synchro.mod.entity.SynchroEntities;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.synchro.mod.network.SoulStatePayload;

public final class SynchroClient implements ClientModInitializer {
    private static SoulStatePayload latest;

    public static SoulStatePayload latest() { return latest; }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(SynchroEntities.DUMMY, HuskEntityRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(SoulStatePayload.ID,
                (payload, context) -> context.client().execute(() -> latest = payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> latest = null);
    }
}
