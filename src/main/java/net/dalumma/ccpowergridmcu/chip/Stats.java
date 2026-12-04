package net.dalumma.ccpowergridmcu.chip;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Tooltip lines in Power Grid's style: a grey label line followed by an indented, coloured value line. */
public final class Stats {
    private Stats() {
    }

    public static void line(List<Component> tooltip, String labelKey, Component value, ChatFormatting color) {
        tooltip.add(Component.translatable(labelKey).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal(" ").append(value).withStyle(color));
    }

    public static void line(List<Component> tooltip, String labelKey, String value, ChatFormatting color) {
        line(tooltip, labelKey, Component.literal(value), color);
    }

    public static String number(double v) {
        if (v == Math.rint(v)) return Long.toString((long) v);
        return String.format(Locale.ROOT, "%.1f", v);
    }

    public static String resistance(double ohms) {
        if (ohms >= 1000) return number(ohms / 1000) + " kΩ";
        return number(ohms) + " Ω";
    }

    public static String current(double amps) {
        if (amps < 1) return number(amps * 1000) + " mA";
        return number(amps) + " A";
    }

    /** Formats e.g. [1,2,3,7] as "GPIO 1-3, 7", or null when empty. */
    public static String gpioRanges(List<Integer> values) {
        if (values.isEmpty()) return null;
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
        return "GPIO " + parts.stream().collect(Collectors.joining(", "));
    }
}
