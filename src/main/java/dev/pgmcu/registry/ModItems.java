package dev.pgmcu.registry;

import dev.pgmcu.PgMcu;
import dev.pgmcu.chip.McuType;
import dev.pgmcu.chip.MicrocontrollerItem;
import dev.pgmcu.socket.SocketItem;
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
    public static final DeferredRegister.Items REGISTER = DeferredRegister.createItems(PgMcu.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, PgMcu.MOD_ID);

    public static final Map<McuType, DeferredItem<MicrocontrollerItem>> CHIPS = new EnumMap<>(McuType.class);
    public static final Map<McuType, DeferredItem<SocketItem>> SOCKETS = new EnumMap<>(McuType.class);

    static {
        for (var type : McuType.values()) {
            CHIPS.put(type, REGISTER.register("mcu_" + type.id,
                    () -> new MicrocontrollerItem(type, new Item.Properties().stacksTo(1))));
            SOCKETS.put(type, REGISTER.register("dip" + type.pinCount + "_socket",
                    () -> new SocketItem(type.pinCount, new Item.Properties())));
        }
    }

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + PgMcu.MOD_ID))
            .icon(() -> new ItemStack(CHIPS.get(McuType.S16).get()))
            .displayItems((params, output) -> {
                for (var type : McuType.values()) output.accept(SOCKETS.get(type).get());
                for (var type : McuType.values()) output.accept(CHIPS.get(type).get());
            })
            .build());

    private ModItems() {
    }
}
