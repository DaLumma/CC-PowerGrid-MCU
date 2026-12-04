package net.dalumma.ccpowergridmcu.runtime;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;

/** Identifies one socket: the circuit board's position plus the placed component's UUID. */
public record SocketKey(BlockPos pos, UUID component) {
    public static final Codec<SocketKey> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(SocketKey::pos),
            UUIDUtil.CODEC.fieldOf("component").forGetter(SocketKey::component)
    ).apply(i, SocketKey::new));

    public SocketKey {
        pos = pos.immutable();
    }
}
