package net.synchro.mod.entity;

import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.synchro.mod.session.SessionManager;
import net.synchro.mod.soul.SoulLinkService;

public final class DummyService {
    private DummyService() {}

    public static void create(ServerPlayerEntity player) {
        if (!player.isAlive()) throw new IllegalArgumentException("Игрок должен быть жив.");
        if (SessionManager.find(player.getUuid()) != null) throw new IllegalArgumentException("Сначала разорвите текущую связь.");
        ServerWorld world = player.getServerWorld();
        SynchroDummyEntity dummy = SynchroEntities.DUMMY.create(world);
        if (dummy == null) throw new IllegalStateException("Не удалось создать манекен.");
        dummy.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(player.getMaxHealth());
        dummy.setHealth(dummy.getMaxHealth());
        dummy.setCustomName(Text.translatable("entity.synchro.dummy"));
        dummy.setCustomNameVisible(true);
        boolean positioned = false;
        double[][] offsets = {{1.5, 0}, {-1.5, 0}, {0, 1.5}, {0, -1.5}};
        for (double[] offset : offsets) {
            dummy.refreshPositionAndAngles(player.getX() + offset[0], player.getY(), player.getZ() + offset[1], player.getYaw(), 0);
            if (world.isChunkLoaded(BlockPos.ofFloored(dummy.getPos())) && world.isSpaceEmpty(dummy)) {
                positioned = true;
                break;
            }
        }
        if (!positioned) throw new IllegalArgumentException("Рядом нет свободного места для манекена.");
        if (!world.spawnEntity(dummy)) throw new IllegalStateException("Мир отклонил создание манекена.");
        try {
            var session = SessionManager.link(player, dummy);
            SoulLinkService.initialize(session);
        } catch (RuntimeException e) {
            SessionManager.unlink(player.getUuid());
            dummy.discard();
            throw e;
        }
    }

    /** Creates and links the dummy at a loaded, entity-ticking destination. */
    public static SynchroDummyEntity createAt(ServerPlayerEntity player, net.minecraft.util.math.Vec3d pos) {
        if (!player.isAlive() || SessionManager.find(player.getUuid()) != null)
            throw new IllegalStateException("Невозможно создать манекен: игрок уже связан или погиб.");
        ServerWorld world=player.getServerWorld();
        if (!world.shouldTickEntity(BlockPos.ofFloored(pos))) throw new IllegalStateException("Чанк манекена ещё не готов.");
        SynchroDummyEntity dummy=SynchroEntities.DUMMY.create(world);
        if (dummy==null) throw new IllegalStateException("Не удалось создать манекен.");
        dummy.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(player.getMaxHealth());
        dummy.setHealth(dummy.getMaxHealth());
        dummy.setCustomName(Text.translatable("entity.synchro.dummy"));
        dummy.setCustomNameVisible(true);
        dummy.refreshPositionAndAngles(pos.x,pos.y,pos.z,player.getYaw(),0);
        if (!world.isSpaceEmpty(dummy)) throw new IllegalStateException("Стартовая позиция манекена занята.");
        if (!world.spawnEntity(dummy)) throw new IllegalStateException("Мир отклонил создание манекена.");
        try {
            var session=SessionManager.link(player,dummy);
            SoulLinkService.initialize(session);
            return dummy;
        } catch (RuntimeException ex) {
            SessionManager.unlink(player.getUuid());
            dummy.discard();
            throw ex;
        }
    }

    public static boolean clear(ServerPlayerEntity player) {
        var session = SessionManager.find(player.getUuid());
        if (session == null || !(session.second() instanceof SynchroDummyEntity)) return false;
        SessionManager.unlink(player.getUuid());
        return true;
    }
}
