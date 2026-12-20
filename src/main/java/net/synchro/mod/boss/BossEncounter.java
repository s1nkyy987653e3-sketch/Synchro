package net.synchro.mod.boss;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.dungeon.DungeonService;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.entity.SynchroEntities;
import net.synchro.mod.entity.TwoFacedBossEntity;
import net.synchro.mod.gadget.GadgetRaycast;
import net.synchro.mod.gadget.MagnetService;
import net.minecraft.world.RaycastContext;

/** One encounter per run; every method is called on the server thread. */
public final class BossEncounter {
    private static final Map<UUID,BossEncounter> ACTIVE=new HashMap<>();
    public static final double ATTACK_RADIUS=2.5;
    public static final int TELEGRAPH_POINTS=32;
    public static Vec3d telegraphPoint(Vec3d center,int index) {
        double angle=index*2*Math.PI/TELEGRAPH_POINTS;
        return center.add(Math.cos(angle)*ATTACK_RADIUS,0,Math.sin(angle)*ATTACK_RADIUS);
    }
    public final DungeonService.Run run;
    public final TwoFacedBossEntity boss;
    private BossCombatCycle cycle=new BossCombatCycle();
    private BossVisuals visuals;
    private long dummyThrowUntil;
    private final ServerBossBar bar=new ServerBossBar(Text.literal("Двуликий — ядро 3/3"),BossBar.Color.PURPLE,BossBar.Style.NOTCHED_6);
    private boolean won;
    private int targetCounter;
    private BossEncounter(DungeonService.Run run,TwoFacedBossEntity boss) { this.run=run; this.boss=boss; }
    public static BossEncounter start(DungeonService.Run run) {
        var s=run.structure;
        TwoFacedBossEntity entity=SynchroEntities.TWO_FACED.create(s.world);
        if (entity==null) return null;
        Vec3d center=s.point(51.5,1,8.5);
        entity.refreshPositionAndAngles(center.x,center.y,center.z,90,0);
        entity.setYaw(90); entity.headYaw=90; entity.bodyYaw=90;
        entity.setCustomName(Text.literal("Двуликий"));
        if (!s.world.spawnEntity(entity)) return null;
        BossEncounter fight=new BossEncounter(run,entity);
        try { fight.visuals=BossVisuals.spawn(s.world,entity); }
        catch (RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger("synchro").error("Cannot create boss displays",failure);
            entity.discard(); return null;
        }
        if (fight.visuals==null) { entity.discard(); return null; }
        ACTIVE.put(entity.getUuid(),fight);
        fight.bar.addPlayer(run.session.first());
        if (run.session.second() instanceof ServerPlayerEntity second) fight.bar.addPlayer(second);
        return fight;
    }
    public static BossEncounter forBoss(TwoFacedBossEntity boss) { return ACTIVE.get(boss.getUuid()); }
    public static boolean pull(ServerPlayerEntity player) {
        var run=DungeonService.find(player);
        if (run==null || run.boss==null || run.boss.won || !player.isAlive() || player.isSpectator()) return false;
        BossEncounter fight=run.boss;
        var ray=GadgetRaycast.castMagnet(player,MagnetService.RANGE,RaycastContext.ShapeType.COLLIDER);
        if (ray==null || !fight.front(player.getPos())) return false;
        var shieldHit=fight.visuals.shieldBounds().raycast(ray.start(),ray.end());
        boolean hitsShield=shieldHit.isPresent() && (ray.blockHit().getType()==net.minecraft.util.hit.HitResult.Type.MISS
                || ray.start().squaredDistanceTo(shieldHit.get())<ray.start().squaredDistanceTo(ray.blockHit().getPos()));
        if (!hitsShield && !GadgetRaycast.hitsBeforeBlock(ray,fight.boss)) return false;
        fight.cycle.holdShield(player.getUuid(),player.getServerWorld().getTime());
        player.getServerWorld().spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                fight.boss.getX(),fight.boss.getY()+1.8,fight.boss.getZ(),2,.15,.15,.15,0);
        return true;
    }
    public static boolean grapple(ServerPlayerEntity player) {
        var run=DungeonService.find(player);
        if (run==null || run.boss==null || run.boss.won) return false;
        var ray=GadgetRaycast.cast(player,net.synchro.mod.gadget.GrappleService.RANGE,RaycastContext.ShapeType.COLLIDER);
        if (!GadgetRaycast.hitsBeforeBlock(ray,run.boss.boss)) return false;
        run.boss.strike(player);
        return true;
    }
    public static void thrown(ServerPlayerEntity player, LivingEntity entity) {
        var run=DungeonService.find(player);
        if (run!=null && run.boss!=null && entity==run.session.second() && entity instanceof SynchroDummyEntity)
            run.boss.dummyThrowUntil=player.getServerWorld().getTime()+40;
    }
    private boolean front(Vec3d position) {
        Vec3d f=boss.getRotationVec(1); Vec3d offset=position.subtract(boss.getPos());
        return f.x*offset.x+f.z*offset.z>0;
    }
    public boolean strike(Entity attacker) {
        if (won || !(attacker instanceof ServerPlayerEntity player) || DungeonService.find(player)!=run
                || front(player.getPos())) return false;
        boolean solo=run.session.second() instanceof SynchroDummyEntity;
        if (!cycle.strikeCore(player.getUuid(),run.structure.world.getTime(),solo)) return false;
        updateHit();
        return true;
    }
    private void updateHit() {
        var w=run.structure.world;
        int phases=BossCombatCycle.REQUIRED_HITS-cycle.hits();
        bar.setPercent(phases/(float)BossCombatCycle.REQUIRED_HITS);
        bar.setName(Text.literal("Двуликий — ядро "+phases+"/3"));
        w.playSound(null,boss.getBlockPos(),SoundEvents.ENTITY_IRON_GOLEM_DAMAGE,SoundCategory.HOSTILE,1,1.3f);
        w.spawnParticles(ParticleTypes.CRIT,boss.getX(),boss.getY()+1.5,boss.getZ(),30,.5,.8,.5,.1);
        if (cycle.defeated()) {
            won=true; bar.clearPlayers(); ACTIVE.remove(boss.getUuid()); visuals.close();
            // Send the vanilla living-entity death animation without running loot
            // drops; rewards are delivered separately after the portal returns players.
            boss.setHealth(0);
            w.sendEntityStatus(boss,(byte)3);
            w.playSound(null,run.structure.pos(51,1,8),SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,SoundCategory.PLAYERS,1,1);
            w.spawnParticles(ParticleTypes.FIREWORK,run.structure.origin.getX()+51.5,run.structure.origin.getY()+2,run.structure.origin.getZ()+8.5,80,2,1,2,.15);
        }
    }
    public boolean won() { return won; }
    public BossVisuals visuals() { return visuals; }
    public void tick() {
        var w=run.structure.world; long now=w.getTime();
        if (won) {
            var portal=run.structure.point(51.5,1,8.5);
            if (now%5==0) w.spawnParticles(ParticleTypes.PORTAL,portal.x,portal.y+1,portal.z,25,.7,.5,.7,.2);
            run.structure.openArenaDoor();
            for (LivingEntity e:new LivingEntity[]{run.session.first(),run.session.second()})
                if (e instanceof ServerPlayerEntity && e.getPos().squaredDistanceTo(portal)<2.25) { DungeonService.finish(run); return; }
            return;
        }
        if (boss.isRemoved()) { DungeonService.abortEncounter(run); return; }
        cycle.tick(now);
        if (!visuals.tick(cycle.holder()!=null || cycle.coreExposed(now))) { DungeonService.abortEncounter(run); return; }
        if (run.session.second() instanceof SynchroDummyEntity dummy && now<=dummyThrowUntil && !dummy.hasVehicle()
                && dummy.getBoundingBox().intersects(boss.getBoundingBox().expand(.2)) && !front(dummy.getPos())
                && cycle.strikeCore(run.session.first().getUuid(),now,true)) {
            dummyThrowUntil=0; dummy.setVelocity(Vec3d.ZERO); updateHit();
            if (won) return;
        }
        boss.setVelocity(Vec3d.ZERO);
        if (cycle.coreExposed(now) && now%4==0) {
            Vec3d front=boss.getRotationVec(1);
            w.spawnParticles(ParticleTypes.CRIT,boss.getX()-front.x*.8,boss.getY()+1.65,boss.getZ()-front.z*.8,8,.15,.15,.15,.05);
        }
        LivingEntity a=run.session.first(), b=run.session.second();
        LivingEntity target=(targetCounter++/160)%2==0 ? a : b;
        cycle.beginTelegraph(new Vec3d(target.getX(),run.structure.origin.getY()+1.05,target.getZ()),now);
        Vec3d warning=cycle.telegraphTarget();
        if (warning!=null && now%2==0) {
            for (int i=0;i<TELEGRAPH_POINTS;i++) {
                Vec3d point=telegraphPoint(warning,i);
                w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME,point.x,point.y,point.z,1,0,0,0,0);
            }
        }
        Vec3d impact=cycle.takeImpact(now);
        if (impact!=null) {
            w.spawnParticles(ParticleTypes.FLAME,impact.x,impact.y+.2,impact.z,40,1,.2,1,.05);
            // Damage one participant at most: the soul link mirrors that loss to the other.
            for (LivingEntity e:new LivingEntity[]{a,b}) if (e.squaredDistanceTo(impact)<ATTACK_RADIUS*ATTACK_RADIUS) { e.damage(w.getDamageSources().mobAttack(boss),6); break; }
        }
    }
    public void reset() {
        if (!won) { cycle=new BossCombatCycle(); dummyThrowUntil=0; bar.setPercent(1); bar.setName(Text.literal("Двуликий — ядро 3/3")); }
    }
    public void close() { ACTIVE.remove(boss.getUuid()); bar.clearPlayers(); if (visuals!=null) visuals.close(); if (!boss.isRemoved()) boss.discard(); }
}
