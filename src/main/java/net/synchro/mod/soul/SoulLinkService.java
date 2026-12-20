package net.synchro.mod.soul;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.EntityStatuses;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.stat.Stats;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.network.SoulStatePayload;
import net.synchro.mod.session.SessionManager;
import net.synchro.mod.session.SessionManager.Session;

/** Runs exclusively on the server thread; synchronizing uses setHealth, never damage(). */
public final class SoulLinkService {
    private SoulLinkService() {}

    public static void initialize(Session session) {
        session.first().setHealth(session.health().current());
        session.second().setHealth(session.health().current());
        send(session.first(), session.health().current());
        if (session.second() instanceof ServerPlayerEntity player) send(player, session.health().current());
    }

    /** Restores the shared pool and synchronizes both participants and HUDs. */
    public static void restoreFull(Session session) {
        session.health().heal(session.health().maximum());
        initialize(session);
    }

    /** Called before vanilla death handling, while both inventories are still intact. */
    public static boolean trySharedTotem(LivingEntity actor) {
        if (actor.getWorld().isClient) return false;
        Session session = SessionManager.find(actor.getUuid());
        if (session == null) return false;
        LivingEntity other = session.partner(actor.getUuid());
        if (other.isRemoved() || !other.isAlive()) return false;
        LivingEntity holder = null;
        Hand hand = null;
        for (LivingEntity candidate : new LivingEntity[] {actor, other}) {
            for (Hand candidateHand : Hand.values()) {
                if (candidate.getStackInHand(candidateHand).isOf(Items.TOTEM_OF_UNDYING)) {
                    holder = candidate;
                    hand = candidateHand;
                    break;
                }
            }
            if (holder != null) break;
        }
        if (holder == null) return false;
        ItemStack stack = holder.getStackInHand(hand);
        ItemStack used = stack.copy();
        stack.decrement(1);
        if (holder instanceof ServerPlayerEntity player) {
            player.incrementStat(Stats.USED.getOrCreateStat(Items.TOTEM_OF_UNDYING));
            Criteria.USED_TOTEM.trigger(player, used);
        }
        session.health().damage(session.health().current());
        session.health().heal(1.0f);
        for (LivingEntity participant : new LivingEntity[] {actor, other}) {
            participant.setHealth(session.health().current());
            participant.clearStatusEffects();
            participant.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 900, 1));
            participant.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, 100, 1));
            participant.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 800, 0));
            participant.getWorld().sendEntityStatus(participant, EntityStatuses.USE_TOTEM_OF_UNDYING);
            if (participant instanceof ServerPlayerEntity player) send(player, session.health().current());
        }
        return true;
    }

    public static void afterDamage(LivingEntity actor, float before, DamageSource source) {
        Session session = SessionManager.find(actor.getUuid());
        if (session == null) return;
        float loss = Math.max(0.0f, before - actor.getHealth());
        if (loss == 0.0f) return;
        session.health().damage(loss);
        synchronize(actor, session, source);
    }

    public static void afterHealing(LivingEntity actor, float before) {
        Session session = SessionManager.find(actor.getUuid());
        if (session == null) return;
        float gain = Math.max(0.0f, actor.getHealth() - before);
        if (gain == 0.0f) return;
        session.health().heal(gain);
        synchronize(actor, session, null);
    }

    private static void synchronize(LivingEntity actor, Session session, DamageSource source) {
        LivingEntity partner = session.partner(actor.getUuid());
        if (partner.isRemoved()) {
            SessionManager.unlink(actor.getUuid());
            return;
        }
        float health = session.health().current();
        boolean partnerWasAlive = partner.isAlive();
        actor.setHealth(health);
        partner.setHealth(health);
        if (source != null && partner.getWorld() instanceof ServerWorld world) {
            world.getChunkManager().sendToNearbyPlayers(partner, new EntityDamageS2CPacket(partner, source));
        }
        if (actor instanceof ServerPlayerEntity player) send(player, health);
        if (partner instanceof ServerPlayerEntity player) send(player, health);
        if (health <= 0.0f && source != null) {
            // Remove entries first; callbacks from discarding the dummy cannot recurse.
            SessionManager.unlink(actor.getUuid());
            // A dummy is discarded as part of unlink. Do not award loot or call death on it.
            if (partnerWasAlive && !(partner instanceof SynchroDummyEntity)) partner.onDeath(source);
        }
    }

    public static void disconnect(ServerPlayerEntity player, MinecraftServer server) {
        Session session = SessionManager.find(player.getUuid());
        if (session == null) return;
        LivingEntity partner = session.partner(player.getUuid());
        SessionManager.unlink(player.getUuid());
        if (partner instanceof ServerPlayerEntity other) other.sendMessage(Text.literal("Связь разорвана: напарник отключился."), false);
    }

    private static void send(ServerPlayerEntity player, float health) {
        if (player.networkHandler != null && ServerPlayNetworking.canSend(player, SoulStatePayload.ID)) {
            ServerPlayNetworking.send(player, new SoulStatePayload(health, player.getHungerManager().getFoodLevel()));
        }
    }
}
