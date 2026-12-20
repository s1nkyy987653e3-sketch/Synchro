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
        fight.holdShield(magnet,20); fight.tick(20);
        for (int t=21;t<=30;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(fight.strikeCore(magnet,30,true), "validated solo tool could not strike");
        fight.tick(31);
        for (int t=32;t<=41;t++) { fight.holdShield(magnet,t); fight.tick(t); }
        c.assertTrue(fight.strikeCore(partner,41,false) && fight.defeated() && fight.hits()==3, "third cycle did not defeat boss");
        c.assertTrue(!fight.strikeCore(partner,41,false), "defeated boss accepted another hit");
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
}
