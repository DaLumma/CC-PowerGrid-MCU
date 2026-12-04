package dev.pgmcu.lua;

import java.util.Locale;

public enum PinMode {
    /** High impedance input. */
    INPUT,
    /** Input with a ~20 kΩ resistor to VCC. */
    INPUT_PULLUP,
    /** Input with a ~20 kΩ resistor to GND. */
    INPUT_PULLDOWN,
    /** Push-pull digital output. */
    OUTPUT,
    /** Analog output: the averaged voltage of a PWM signal with the given duty cycle. */
    PWM;

    public String luaName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean isInput() {
        return this == INPUT || this == INPUT_PULLUP || this == INPUT_PULLDOWN;
    }

    public static PinMode fromLua(String name) {
        for (var mode : values()) {
            if (mode.luaName().equals(name)) return mode;
        }
        return null;
    }
}
