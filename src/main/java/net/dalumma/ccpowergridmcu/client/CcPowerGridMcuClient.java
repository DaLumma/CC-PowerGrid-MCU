package net.dalumma.ccpowergridmcu.client;

import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.TooltipModifier;
import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.registry.ModItems;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.patryk3211.powergrid.forge.ElectricProperties;

@EventBusSubscriber(modid = CcPowerGridMcu.MOD_ID, value = Dist.CLIENT)
public final class CcPowerGridMcuClient {
    private CcPowerGridMcuClient() {
    }

    @SubscribeEvent
    public static void clientSetup(FMLClientSetupEvent event) {
        // The same tooltips as Create and Power Grid items: "Hold [Shift] for Summary", then the item's
        // description and its electrical properties.
        event.enqueueWork(() -> {
            ModItems.CHIPS.values().forEach(item -> register(item.get()));
            ModItems.SOCKETS.values().forEach(item -> register(item.get()));
        });
    }

    private static void register(Item item) {
        TooltipModifier.REGISTRY.register(item, new ItemDescription.Modifier(item, FontHelper.Palette.STANDARD_CREATE)
                .andThen(TooltipModifier.mapNull(ElectricProperties.create(item))));
    }
}
