package dev.pgmcu.socket;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** The socket item; only used as the circuit component's item in the Circuit Design Table. */
public class SocketItem extends Item {
    private final int pins;

    public SocketItem(int pins, Properties properties) {
        super(properties);
        this.pins = pins;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.pgmcu.socket.tooltip", pins).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.pgmcu.socket.tooltip.pinout", pins / 2, pins).withStyle(ChatFormatting.DARK_GRAY));
    }
}
