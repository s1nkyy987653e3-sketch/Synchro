package net.synchro.mod.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ThrowRequestPayload(int passengerId, long token) implements CustomPayload {
    public static final Id<ThrowRequestPayload> ID = new Id<>(Identifier.of("synchro", "throw_request"));
    public static final PacketCodec<RegistryByteBuf, ThrowRequestPayload> CODEC = CustomPayload.codecOf(ThrowRequestPayload::write, ThrowRequestPayload::new);
    private ThrowRequestPayload(RegistryByteBuf buf) { this(buf.readVarInt(), buf.readLong()); }
    private void write(RegistryByteBuf buf) { buf.writeVarInt(passengerId); buf.writeLong(token); }
    @Override public Id<? extends CustomPayload> getId() { return ID; }
}
