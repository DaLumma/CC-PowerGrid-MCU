package dev.pgmcu;

import com.mojang.logging.LogUtils;
import dan200.computercraft.api.ComputerCraftAPI;
import dev.pgmcu.registry.ModComponents;
import dev.pgmcu.registry.ModDataComponents;
import dev.pgmcu.registry.ModItems;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import dev.pgmcu.runtime.McuDebugPeripheral;
import dev.pgmcu.runtime.McuManager;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.patryk3211.powergrid.collections.ModdedBlockEntities;
import dev.pgmcu.runtime.McuRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

@Mod(PgMcu.MOD_ID)
public final class PgMcu {
    public static final String MOD_ID = "pgmcu";
    public static final Logger LOGGER = LogUtils.getLogger();

    public PgMcu(IEventBus modBus) {
        ModDataComponents.REGISTER.register(modBus);
        ModItems.REGISTER.register(modBus);
        ModItems.TABS.register(modBus);
        modBus.addListener(ModComponents::onRegister);
        modBus.addListener(this::commonSetup);
        modBus.addListener(PgMcu::registerCapabilities);

        NeoForge.EVENT_BUS.addListener(PgMcu::onLevelTick);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> McuManager.closeAll());
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // The gpio API: only created for computers carrying our component, i.e. microcontrollers.
        ComputerCraftAPI.registerAPIFactory(McuRuntime::createApi);
    }

    /** The debug port: the circuit board face a socket's arrow points at exposes a peripheral. */
    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(PeripheralCapability.get(), ModdedBlockEntities.CIRCUIT_BOARD.get(), (be, side) -> {
            if (side == null || !(be.getLevel() instanceof ServerLevel level)) return null;
            if (McuManager.get(level).findSocket(be.getBlockPos(), side) == null) return null;
            return new McuDebugPeripheral(level, be.getBlockPos(), side);
        });
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) McuManager.tickAll(level);
    }

    public static ResourceLocation asResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
