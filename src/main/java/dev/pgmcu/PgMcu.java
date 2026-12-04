package dev.pgmcu;

import com.mojang.logging.LogUtils;
import dan200.computercraft.api.ComputerCraftAPI;
import dev.pgmcu.registry.ModComponents;
import dev.pgmcu.registry.ModDataComponents;
import dev.pgmcu.registry.ModItems;
import dev.pgmcu.runtime.McuManager;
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

        NeoForge.EVENT_BUS.addListener(PgMcu::onLevelTick);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> McuManager.closeAll());
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // The gpio API: only created for computers carrying our component, i.e. microcontrollers.
        ComputerCraftAPI.registerAPIFactory(McuRuntime::createApi);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) McuManager.tickAll(level);
    }

    public static ResourceLocation asResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
