package net.dalumma.ccpowergridmcu;

import com.mojang.logging.LogUtils;
import dan200.computercraft.api.ComputerCraftAPI;
import net.dalumma.ccpowergridmcu.registry.ModComponents;
import net.dalumma.ccpowergridmcu.registry.ModDataComponents;
import net.dalumma.ccpowergridmcu.registry.ModItems;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.dalumma.ccpowergridmcu.runtime.McuDebugPeripheral;
import net.dalumma.ccpowergridmcu.runtime.McuManager;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.patryk3211.powergrid.collections.ModdedBlockEntities;
import net.dalumma.ccpowergridmcu.runtime.McuRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

@Mod(CcPowerGridMcu.MOD_ID)
public final class CcPowerGridMcu {
    public static final String MOD_ID = "ccpowergridmcu";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CcPowerGridMcu(IEventBus modBus) {
        ModDataComponents.REGISTER.register(modBus);
        ModItems.REGISTER.register(modBus);
        ModItems.TABS.register(modBus);
        modBus.addListener(ModComponents::onRegister);
        modBus.addListener(this::commonSetup);
        modBus.addListener(CcPowerGridMcu::registerCapabilities);

        NeoForge.EVENT_BUS.addListener(CcPowerGridMcu::onLevelTick);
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
