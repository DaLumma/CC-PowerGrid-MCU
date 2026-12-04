package dev.pgmcu.chip;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.filesystem.Mount;
import dan200.computercraft.api.media.IMedia;
import dan200.computercraft.shared.peripheral.diskdrive.DiskDriveBlock;
import dev.pgmcu.registry.ModDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A microcontroller chip. It is a ComputerCraft medium: put it into a Disk Drive and its flash shows up as
 * {@code /disk}, so you can copy a program onto it as {@code startup.lua}. Plugged into a powered socket the chip
 * boots CraftOS with that flash as its root drive.
 */
public class MicrocontrollerItem extends Item implements IMedia {
    public static final String FLASH_DIR = "computer";

    private final McuType type;

    public MicrocontrollerItem(McuType type, Properties properties) {
        super(properties);
        this.type = type;
    }

    public McuType getType() {
        return type;
    }

    public static boolean isBurnt(ItemStack stack) {
        return stack.has(ModDataComponents.BURNT.get());
    }

    /** Get the chip's flash ID, allocating a new one when needed. */
    public static int getOrCreateFlashId(MinecraftServer server, ItemStack stack) {
        var id = stack.get(ModDataComponents.FLASH_ID.get());
        if (id != null) return id;
        int newId = ComputerCraftAPI.createUniqueNumberedSaveDir(server, FLASH_DIR);
        stack.set(ModDataComponents.FLASH_ID.get(), newId);
        return newId;
    }

    @Nullable
    public static String getChipLabel(ItemStack stack) {
        var name = stack.get(DataComponents.CUSTOM_NAME);
        return name == null ? null : name.getString();
    }

    public static void setChipLabel(ItemStack stack, @Nullable String label) {
        if (label == null || label.isEmpty()) stack.remove(DataComponents.CUSTOM_NAME);
        else stack.set(DataComponents.CUSTOM_NAME, Component.literal(label));
    }

    // ---- IMedia ----

    @Override
    public @Nullable String getLabel(HolderLookup.Provider registries, ItemStack stack) {
        return getChipLabel(stack);
    }

    @Override
    public boolean setLabel(ItemStack stack, @Nullable String label) {
        setChipLabel(stack, label);
        return true;
    }

    @Override
    public @Nullable Mount createDataMount(ItemStack stack, ServerLevel level) {
        int id = getOrCreateFlashId(level.getServer(), stack);
        return ComputerCraftAPI.createSaveDirMount(level.getServer(), FLASH_DIR + "/" + id, type.flashSize);
    }

    // ---- Item ----

    @Override
    public InteractionResult useOn(UseOnContext context) {
        // Right-clicking an empty disk drive inserts the chip, the same as a floppy disk.
        return DiskDriveBlock.defaultUseItemOn(context);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (isBurnt(stack)) {
            tooltip.add(Component.translatable("item.pgmcu.mcu.burnt").withStyle(ChatFormatting.RED));
        }
        tooltip.add(Component.translatable("item.pgmcu.mcu.package", type.pinCount, type.gpioCount).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.pgmcu.mcu.supply",
                fmt(type.minVoltage), fmt(type.maxVoltage)).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.pgmcu.mcu.adc", ranges(type.adcPins())).withStyle(ChatFormatting.DARK_GRAY));
        var pwm = type.pwmPins();
        tooltip.add(Component.translatable("item.pgmcu.mcu.pwm",
                pwm.isEmpty() ? Component.translatable("item.pgmcu.mcu.none").getString() : ranges(pwm)).withStyle(ChatFormatting.DARK_GRAY));
        if (type.wireless) tooltip.add(Component.translatable("item.pgmcu.mcu.wireless").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("item.pgmcu.mcu.flash", type.flashSize / 1024).withStyle(ChatFormatting.DARK_GRAY));
        var id = stack.get(ModDataComponents.FLASH_ID.get());
        if (id != null && flag.isAdvanced()) {
            tooltip.add(Component.translatable("item.pgmcu.mcu.flash_id", id).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? Integer.toString((int) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** Formats e.g. [1,2,3,7] as "1-3, 7". */
    static String ranges(List<Integer> values) {
        if (values.isEmpty()) return "-";
        var parts = new java.util.ArrayList<String>();
        int start = values.get(0), prev = start;
        for (int i = 1; i <= values.size(); i++) {
            int cur = i < values.size() ? values.get(i) : Integer.MIN_VALUE;
            if (cur == prev + 1) {
                prev = cur;
                continue;
            }
            parts.add(start == prev ? Integer.toString(start) : start + "-" + prev);
            start = prev = cur;
        }
        return parts.stream().collect(Collectors.joining(", "));
    }
}
