package net.dalumma.ccpowergridmcu.chip;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.filesystem.Mount;
import dan200.computercraft.api.media.IMedia;
import dan200.computercraft.shared.ModRegistry;
import dan200.computercraft.shared.peripheral.diskdrive.DiskDriveBlock;
import dan200.computercraft.shared.util.NonNegativeId;
import net.dalumma.ccpowergridmcu.registry.ModDataComponents;
import net.dalumma.ccpowergridmcu.runtime.McuRuntime;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.info.IHaveElectricProperties;
import org.patryk3211.powergrid.electricity.info.Voltage;

import java.util.List;

/**
 * A microcontroller chip. It is a ComputerCraft medium: put it into a Disk Drive and its flash shows up as
 * {@code /disk}, so you can copy a program onto it as {@code startup.lua}. Plugged into a powered socket the chip
 * boots CraftOS with that flash as its root drive.
 */
public class MicrocontrollerItem extends Item implements IMedia, IHaveElectricProperties {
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

    /** The chip's computer ID, or null if it has never been used. Stored in CC's own {@code computercraft:computer_id}. */
    @Nullable
    public static Integer getComputerId(ItemStack stack) {
        migrateLegacyId(stack);
        var id = stack.get(ModRegistry.DataComponents.COMPUTER_ID.get());
        return id == null ? null : id.id();
    }

    /** Get the chip's computer ID (its flash is {@code computer/<id>}), allocating a new one when needed. */
    public static int getOrCreateComputerId(MinecraftServer server, ItemStack stack) {
        var id = getComputerId(stack);
        if (id != null) return id;
        int newId = ComputerCraftAPI.createUniqueNumberedSaveDir(server, FLASH_DIR);
        stack.set(ModRegistry.DataComponents.COMPUTER_ID.get(), NonNegativeId.of(newId));
        return newId;
    }

    /** Chips made with 0.4.0 or earlier stored the ID in ccpowergridmcu:flash_id. */
    @SuppressWarnings("deprecation")
    private static void migrateLegacyId(ItemStack stack) {
        var legacy = stack.remove(ModDataComponents.LEGACY_FLASH_ID.get());
        if (legacy != null && !stack.has(ModRegistry.DataComponents.COMPUTER_ID.get())) {
            stack.set(ModRegistry.DataComponents.COMPUTER_ID.get(), NonNegativeId.of(legacy));
        }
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
        int id = getOrCreateComputerId(level.getServer(), stack);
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
            tooltip.add(Component.translatable("item.ccpowergridmcu.mcu.burnt").withStyle(ChatFormatting.RED));
        }
        // The "Computer ID" line comes from ComputerCraft itself, since the chip carries its computer_id component.
    }

    // ---- Power Grid style stats (shown while holding Shift) ----

    @Override
    public void appendProperties(ItemStack stack, Player player, List<Component> tooltip) {
        Voltage.rated((float) type.ratedVoltage, player, tooltip);
        Voltage.min((float) type.minVoltage, player, tooltip);
        Voltage.max((float) type.burnVoltage, player, tooltip);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.supply_current", Stats.current(type.ratedVoltage / type.supplyResistance), ChatFormatting.DARK_AQUA);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.output_resistance", Stats.resistance(type.outputResistance), ChatFormatting.DARK_AQUA);
        if (type.hasPowerOutputs()) {
            Stats.line(tooltip, "ccpowergridmcu.tooltip.pin_current", Component.translatable("ccpowergridmcu.tooltip.pin_current.value",
                    Stats.current(type.maxPinCurrent)), ChatFormatting.RED);
        }
        Stats.line(tooltip, "ccpowergridmcu.tooltip.pull_resistance", Stats.resistance(McuRuntime.R_PULL), ChatFormatting.DARK_AQUA);

        Stats.line(tooltip, "ccpowergridmcu.tooltip.gpio", Component.translatable("ccpowergridmcu.tooltip.gpio.value", type.gpioCount, type.pinCount), ChatFormatting.GOLD);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.adc", Stats.gpioRanges(type.adcPins()), ChatFormatting.GOLD);
        var dac = Stats.gpioRanges(type.dacPins());
        if (dac != null) Stats.line(tooltip, "ccpowergridmcu.tooltip.dac", dac, ChatFormatting.GOLD);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.flash", (type.flashSize / 1024) + " KiB", ChatFormatting.GOLD);
        if (type.modem != McuType.Modem.NONE) {
            Stats.line(tooltip, "ccpowergridmcu.tooltip.modem",
                    Component.translatable("ccpowergridmcu.tooltip.modem." + type.modem.name().toLowerCase(java.util.Locale.ROOT)), ChatFormatting.GOLD);
        }
    }
}
