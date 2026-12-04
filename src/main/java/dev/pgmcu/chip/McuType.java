package dev.pgmcu.chip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The microcontroller models. Each one only fits the DIP socket with the same pin count.
 * <p>
 * Pin layout follows the classic 74xx convention: pins are numbered counter-clockwise starting at the
 * top-left, the last pin before the halfway point is GND and the very last pin is VCC.
 * Every other pin is a general-purpose I/O pin, numbered GPIO 1..n in physical pin order.
 */
public enum McuType {
    /** Tiny 8-pin part: digital I/O, two ADC channels. */
    T8("t8", 8, 16 * 1024, 2.0, 15.0, 20.0, 1000.0, false) {
        @Override public boolean hasAdc(int gpio) { return gpio <= 2; }
        @Override public boolean hasPwm(int gpio) { return false; }
    },
    /** Standard 16-pin part: six ADC channels, four PWM/analog outputs. */
    S16("s16", 16, 64 * 1024, 3.0, 24.0, 30.0, 500.0, false) {
        @Override public boolean hasAdc(int gpio) { return gpio <= 6; }
        @Override public boolean hasPwm(int gpio) { return gpio >= 7 && gpio <= 10; }
    },
    /** Big 28-pin part: every pin is ADC + PWM capable and it has a built-in wireless modem. */
    M28("m28", 28, 256 * 1024, 3.0, 48.0, 60.0, 250.0, true) {
        @Override public boolean hasAdc(int gpio) { return true; }
        @Override public boolean hasPwm(int gpio) { return true; }
    };

    public final String id;
    public final int pinCount;
    public final int gpioCount;
    /** Size of the chip's flash (the computer's root drive), in bytes. */
    public final long flashSize;
    /** Below this supply voltage (VCC - GND) the chip is held in reset. */
    public final double minVoltage;
    /** Recommended maximum, only shown in tooltips. */
    public final double maxVoltage;
    /** Above this supply voltage the chip is destroyed. */
    public final double burnVoltage;
    /** Equivalent resistance between VCC and GND while the chip is installed (its quiescent draw). */
    public final double supplyResistance;
    public final boolean wireless;

    private final int[] gpioToPin;

    McuType(String id, int pinCount, long flashSize, double minVoltage, double maxVoltage, double burnVoltage,
            double supplyResistance, boolean wireless) {
        this.id = id;
        this.pinCount = pinCount;
        this.gpioCount = pinCount - 2;
        this.flashSize = flashSize;
        this.minVoltage = minVoltage;
        this.maxVoltage = maxVoltage;
        this.burnVoltage = burnVoltage;
        this.supplyResistance = supplyResistance;
        this.wireless = wireless;

        gpioToPin = new int[gpioCount];
        int gpio = 0;
        for (int pin = 1; pin <= pinCount; pin++) {
            if (pin == gndPin() || pin == vccPin()) continue;
            gpioToPin[gpio++] = pin;
        }
    }

    public abstract boolean hasAdc(int gpio);

    public abstract boolean hasPwm(int gpio);

    /** Physical pin (1-based) that is ground. */
    public int gndPin() {
        return pinCount / 2;
    }

    /** Physical pin (1-based) that is the positive supply. */
    public int vccPin() {
        return pinCount;
    }

    /** Physical pin (1-based) of a GPIO (1-based). */
    public int pinOfGpio(int gpio) {
        return gpioToPin[gpio - 1];
    }

    /** GPIO number (1-based) of a physical pin, or -1 when the pin is a supply pin. */
    public int gpioOfPin(int pin) {
        for (int i = 0; i < gpioToPin.length; i++) {
            if (gpioToPin[i] == pin) return i + 1;
        }
        return -1;
    }

    public List<Integer> adcPins() {
        var list = new ArrayList<Integer>();
        for (int g = 1; g <= gpioCount; g++) if (hasAdc(g)) list.add(g);
        return Collections.unmodifiableList(list);
    }

    public List<Integer> pwmPins() {
        var list = new ArrayList<Integer>();
        for (int g = 1; g <= gpioCount; g++) if (hasPwm(g)) list.add(g);
        return Collections.unmodifiableList(list);
    }

    public String displayModel() {
        return "PGM-" + id.toUpperCase(Locale.ROOT);
    }

    public static McuType forPinCount(int pins) {
        for (var type : values()) if (type.pinCount == pins) return type;
        return null;
    }
}
