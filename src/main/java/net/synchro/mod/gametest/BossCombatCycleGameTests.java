package net.synchro.mod.gametest;

import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.boss.BossCombatCycle;

public final class BossCombatCycleGameTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void continuousShieldAndThreeCycles(TestContext c) {
        BossCombatCycle fight = new BossCombatCycle();
        UUID magnet = UUID.randomUUID(), partner = UUID.randomUUID();
        for (int t=0;t<9;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(!fight.coreExposed(8), "shield opened before continuous hold");
        fight.tick(9);
        fight.holdShield(magnet,10); fight.tick(10);
        c.assertTrue(!fight.coreExposed(10), "interrupted hold did not reset");
        for (int t=11;t<=19;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(fight.coreExposed(19), "continuous hold did not expose core");
        c.assertTrue(!fight.strikeCore(magnet,19,false), "magnet holder struck as second participant");
        c.assertTrue(fight.strikeCore(partner,19,false), "partner could not strike exposed core");
        c.assertTrue(!fight.strikeCore(partner,19,false), "multiple hits in one cycle");
        for (int t=20;t<=32;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(!fight.coreExposed(32), "continuous hold restarted a cycle without release");
        fight.tick(33);
        for (int t=34;t<=43;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        fight.tick(44);
        c.assertTrue(fight.coreExposed(143), "core closed before five-second grace expired");
        c.assertTrue(fight.strikeCore(magnet,143,true), "validated solo tool could not strike in grace");
        fight.tick(144);
        for (int t=145;t<=154;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(fight.strikeCore(partner,154,false) && fight.defeated() && fight.hits()==3, "third cycle did not defeat boss");
        c.assertTrue(!fight.strikeCore(partner,154,false), "defeated boss accepted another hit");
        BossCombatCycle expiry = new BossCombatCycle();
        for (int t=0;t<10;t++) { expiry.holdShield(magnet,t); expiry.tick(t); }
        expiry.tick(10);
        c.assertTrue(expiry.coreExposed(109) && !expiry.coreExposed(110), "core grace duration incorrect");
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void telegraphWaitsAndImpactIsSingle(TestContext c) {
        BossCombatCycle fight = new BossCombatCycle();
        Vec3d target = new Vec3d(1,2,3);
        c.assertTrue(fight.beginTelegraph(target,100), "telegraph did not start");
        c.assertTrue(!fight.beginTelegraph(Vec3d.ZERO,101), "overlapping telegraph accepted");
        c.assertTrue(fight.takeImpact(129)==null && target.equals(fight.telegraphTarget()), "attack happened before warning elapsed");
        c.assertTrue(target.equals(fight.takeImpact(130)) && fight.takeImpact(130)==null, "impact was not fixed and single");
        c.assertTrue(!fight.beginTelegraph(target,209) && fight.beginTelegraph(target,210), "attack cooldown incorrect");
        c.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void attackWarningRingMatchesDamageRadius(TestContext c) {
        var center=new Vec3d(3,4,5);
        var points=new java.util.HashSet<Vec3d>();
        for (int i=0;i<net.synchro.mod.boss.BossEncounter.TELEGRAPH_POINTS;i++) {
            var point=net.synchro.mod.boss.BossEncounter.telegraphPoint(center,i);
            c.assertTrue(Math.abs(point.distanceTo(center)-2.5)<1e-8 && point.y==center.y,"warning ring radius incorrect");
            points.add(point);
        }
        c.assertTrue(points.size()==32 && net.synchro.mod.boss.BossEncounter.ATTACK_RADIUS==2.5,"warning density or damage radius incorrect");
        c.complete();
    }

}
