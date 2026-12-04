package net.dalumma.ccpowergridmcu.registry;

import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.chip.MicrocontrollerItem;
import net.dalumma.ccpowergridmcu.socket.SocketItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.Map;

public final class ModItems {
    public static final DeferredRegister.Items REGISTER = DeferredRegister.createItems(CcPowerGridMcu.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CcPowerGridMcu.MOD_ID);

    public static final Map<McuType, DeferredItem<MicrocontrollerItem>> CHIPS = new EnumMap<>(McuType.class);
    /** Socket items by pin count. */
    public static final Map<Integer, DeferredItem<SocketItem>> SOCKETS = new java.util.LinkedHashMap<>();

    static {
        for (int pins : McuType.PACKAGES) {
            SOCKETS.put(pins, REGISTER.register("dip" + pins + "_socket", () -> new SocketItem(pins, new Item.Properties())));
        }
        for (var type : McuType.values()) {
            CHIPS.put(type, REGISTER.register("mcu_" + type.id,
                    () -> new MicrocontrollerItem(type, new Item.Properties().stacksTo(1))));
        }
    }

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + CcPowerGridMcu.MOD_ID))
            .icon(() -> new ItemStack(CHIPS.get(McuType.S16).get()))
            .displayItems((params, output) -> {
                for (var socket : SOCKETS.values()) output.accept(socket.get());
                for (var type : McuType.values()) output.accept(CHIPS.get(type).get());
            })
            .build());

    private ModItems() {
    }
}
