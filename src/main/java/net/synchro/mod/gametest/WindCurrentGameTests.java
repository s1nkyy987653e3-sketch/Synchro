package net.synchro.mod.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.synchro.mod.carry.CarryService;
import net.synchro.mod.dungeon.trial.WindCurrent;
import net.synchro.mod.entity.SynchroDummyEntity;
import net.synchro.mod.network.ThrowRequestPayload;
import net.synchro.mod.session.SessionManager;

public final class WindCurrentGameTests implements FabricGameTest {
    @GameTest(templateName=EMPTY_STRUCTURE, tickLimit=100)
    public void liftArrestsFallsAndOnlyAffectsParticipantsInside(TestContext c) {
        var player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY()+4,p.getZ()+.5,0,0);
        Box column=new Box(p.getX(),p.getY(),p.getZ(),p.getX()+2,p.getY()+12,p.getZ()+2);
        player.setVelocity(.2,-1,.3); player.fallDistance=9;
        c.assertTrue(WindCurrent.apply(c.getWorld(),column,player),"participant inside column ignored");
        c.assertTrue(player.getVelocity().y>=0 && player.getVelocity().x==.2 && player.getVelocity().z==.3
                && player.fallDistance==0,"fall not arrested or horizontal velocity changed");
        for (int i=0;i<20;i++) WindCurrent.apply(c.getWorld(),column,player);
        c.assertTrue(player.getVelocity().y<=WindCurrent.MAX_UPWARD_SPEED && player.getVelocity().y>0,"lift speed not bounded");
        player.setVelocity(0,1,0);
        WindCurrent.apply(c.getWorld(),column,player);
        c.assertTrue(player.getVelocity().y==1,"current slowed a stronger upward impulse");
        Vec3d previous=player.getVelocity(); player.fallDistance=5;
        Box elsewhere=column.offset(20,0,0);
        c.assertTrue(!WindCurrent.apply(c.getWorld(),elsewhere,player) && player.getVelocity().equals(previous)
                && player.fallDistance==5,"current affected a participant outside the column");
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE, tickLimit=100)
    public void liftRespectsCarryAndThrownDummy(TestContext c) {
        for (int x=0;x<7;x++) for (int z=0;z<7;z++) c.setBlockState(x,1,z,Blocks.STONE);
        var player=c.createMockCreativeServerPlayerInWorld();
        BlockPos p=c.getAbsolutePos(new BlockPos(2,2,2));
        player.refreshPositionAndAngles(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        player.getServer().getCommandManager().executeWithPrefix(player.getCommandSource().withLevel(2).withSilent(),"synchro test_dummy");
        var session=SessionManager.find(player.getUuid());
        c.assertTrue(session!=null && session.second() instanceof SynchroDummyEntity,"dummy session missing");
        var dummy=(SynchroDummyEntity)session.second();
        c.assertTrue(CarryService.pickup(player,dummy,Hand.MAIN_HAND),"could not carry dummy");
        Box column=new Box(p.getX()-2,p.getY()-1,p.getZ()-2,p.getX()+5,p.getY()+12,p.getZ()+5);
        dummy.fallDistance=7; player.setVelocity(0,-.5,0);
        c.assertTrue(WindCurrent.apply(c.getWorld(),column,player),"carrier not lifted");
        c.assertTrue(dummy.fallDistance==0 && !WindCurrent.apply(c.getWorld(),column,dummy)
                && dummy.getVehicle()==player,"passenger received separate lift or lost carry");
        var carry=CarryService.find(player);
        c.assertTrue(CarryService.throwPassenger(player,new ThrowRequestPayload(dummy.getId(),carry.token())),"throw failed");
        dummy.setVelocity(0,-.8,0); dummy.fallDistance=8;
        c.assertTrue(WindCurrent.apply(c.getWorld(),column,dummy) && dummy.getVelocity().y>=0
                && dummy.fallDistance==0 && dummy.getVehicle()==null,"thrown dummy did not receive lift");
        SessionManager.unlink(player.getUuid());
        c.complete();
    }
}
