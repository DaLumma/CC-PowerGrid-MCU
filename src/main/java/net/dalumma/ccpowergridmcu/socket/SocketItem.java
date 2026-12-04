package net.dalumma.ccpowergridmcu.socket;

import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.chip.Stats;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.patryk3211.powergrid.electricity.info.IHaveElectricProperties;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** The socket item; used as the circuit component's item in the Circuit Design Table. */
public class SocketItem extends Item implements IHaveElectricProperties {
    private final int pins;

    public SocketItem(int pins, Properties properties) {
        super(properties);
        this.pins = pins;
    }

    @Override
    public void appendProperties(ItemStack stack, Player player, List<Component> tooltip) {
        var layout = McuType.basePart(pins);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.pinout",
                Component.translatable("ccpowergridmcu.tooltip.pinout.value", layout.rstPin(), layout.gndPin(), layout.vccPin()), ChatFormatting.DARK_AQUA);
        Stats.line(tooltip, "ccpowergridmcu.tooltip.fits", Arrays.stream(McuType.values())
                .filter(t -> t.pinCount == pins).map(t -> t.model).collect(Collectors.joining(", ")), ChatFormatting.GOLD);
    }
}
