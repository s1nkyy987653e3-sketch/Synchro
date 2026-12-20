package net.synchro.mod.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** passengerId is -1 when this carrier is no longer carrying anyone. */
public record CarryStatePayload(int carrierId, int passengerId, long token) implements CustomPayload {
    public static final Id<CarryStatePayload> ID = new Id<>(Identifier.of("synchro", "carry_state"));
    public static final PacketCodec<RegistryByteBuf, CarryStatePayload> CODEC = CustomPayload.codecOf(CarryStatePayload::write, CarryStatePayload::new);
    private CarryStatePayload(RegistryByteBuf buf) { this(buf.readVarInt(), buf.readVarInt(), buf.readLong()); }
    private void write(RegistryByteBuf buf) { buf.writeVarInt(carrierId); buf.writeVarInt(passengerId); buf.writeLong(token); }
    @Override public Id<? extends CustomPayload> getId() { return ID; }
}
