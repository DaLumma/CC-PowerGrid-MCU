package net.dalumma.ccpowergridmcu.registry;

import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Unit;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import com.mojang.serialization.Codec;

public final class ModDataComponents {
    public static final DeferredRegister.DataComponents REGISTER = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, CcPowerGridMcu.MOD_ID);

    /** ID of the chip's flash. The flash lives in {@code <world>/computercraft/computer/<id>}. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> FLASH_ID = REGISTER.registerComponentType("flash_id",
            b -> b.persistent(ExtraCodecs.NON_NEGATIVE_INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    /** Present when the chip was destroyed by over-voltage. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Unit>> BURNT = REGISTER.registerComponentType("burnt",
            b -> b.persistent(Codec.unit(Unit.INSTANCE)).networkSynchronized(net.minecraft.network.codec.StreamCodec.unit(Unit.INSTANCE)));

    private ModDataComponents() {
    }
}
