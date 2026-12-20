package net.synchro.mod.soul;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.synchro.mod.network.SoulStatePayload;
import net.synchro.mod.session.SessionManager;
import net.synchro.mod.session.SessionManager.Session;

/** Runs exclusively on the server thread; synchronizing uses setHealth, never damage(). */
public final class SoulLinkService {
    private SoulLinkService() {}

    public static void initialize(Session session, ServerPlayerEntity first, ServerPlayerEntity second) {
        first.setHealth(session.health().current());
        second.setHealth(session.health().current());
        send(first, session.health().current());
        send(second, session.health().current());
    }

    public static void afterDamage(ServerPlayerEntity actor, float before, DamageSource source) {
        Session session = SessionManager.find(actor.getUuid());
        if (session == null) return;
        float loss = Math.max(0.0f, before - actor.getHealth());
        if (loss == 0.0f) return;
        session.health().damage(loss);
        synchronize(actor, session, source);
    }

    public static void afterHealing(ServerPlayerEntity actor, float before) {
        Session session = SessionManager.find(actor.getUuid());
        if (session == null) return;
        float gain = Math.max(0.0f, actor.getHealth() - before);
        if (gain == 0.0f) return;
        session.health().heal(gain);
        synchronize(actor, session, null);
    }

    private static void synchronize(ServerPlayerEntity actor, Session session, DamageSource source) {
        MinecraftServer server = actor.getServer();
        if (server == null) return;
        ServerPlayerEntity partner = server.getPlayerManager().getPlayer(session.partner(actor.getUuid()));
        if (partner == null) {
            SessionManager.unlink(actor.getUuid());
            return;
        }
        float health = session.health().current();
        boolean partnerWasAlive = partner.isAlive();
        actor.setHealth(health);
        partner.setHealth(health);
        send(actor, health);
        send(partner, health);
        if (health <= 0.0f && source != null) {
            // Break the link before invoking death callbacks, which may invoke arbitrary mod code.
            SessionManager.unlink(actor.getUuid());
            if (partnerWasAlive) {
                partner.onDeath(source);
            }
        }
    }

    public static void disconnect(ServerPlayerEntity player, MinecraftServer server) {
        Session session = SessionManager.unlink(player.getUuid());
        if (session == null) return;
        ServerPlayerEntity partner = server.getPlayerManager().getPlayer(session.partner(player.getUuid()));
        if (partner != null) partner.sendMessage(Text.literal("Связь разорвана: напарник отключился."), false);
    }

    private static void send(ServerPlayerEntity player, float health) {
        if (ServerPlayNetworking.canSend(player, SoulStatePayload.ID)) {
            ServerPlayNetworking.send(player, new SoulStatePayload(health, player.getHungerManager().getFoodLevel()));
        }
    }
}
