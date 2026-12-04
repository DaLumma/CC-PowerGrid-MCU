package net.dalumma.ccpowergridmcu.chip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The microcontroller models. There are two packages (DIP-8 and DIP-16), each with a basic and an upgraded part.
 * A chip fits any socket with its pin count.
 * <p>
 * Pin layout: pins are numbered counter-clockwise starting at the top-left. Pin 1 is RST (active low, with an
 * internal pull-up), the last pin of the left row is GND and the very last pin is VCC (the 74xx convention).
 * Every other pin is a general-purpose I/O pin, numbered GPIO 1..n in physical pin order.
 */
public enum McuType {
    T8("t8", "PGM-T8", 8, 16 * 1024, 2.0, 15.0, 20.0, 1000.0, Modem.NONE),
    T8W("t8w", "PGM-T8W", 8, 64 * 1024, 2.0, 15.0, 20.0, 500.0, Modem.WIRELESS),
    S16("s16", "PGM-S16", 16, 64 * 1024, 3.0, 24.0, 30.0, 500.0, Modem.NONE),
    S16E("s16e", "PGM-S16E", 16, 256 * 1024, 3.0, 24.0, 30.0, 250.0, Modem.ENDER);

    public enum Modem {
        NONE, WIRELESS, ENDER
    }

    public final String id;
    public final String model;
    public final int pinCount;
    public final int gpioCount;
    /** Size of the chip's flash (the computer's root drive), in bytes. */
    public final long flashSize;
    /** Below this supply voltage (VCC - GND) the chip is held in reset. */
    public final double minVoltage;
    /** Rated (recommended maximum) supply voltage. */
    public final double ratedVoltage;
    /** Above this supply voltage the chip is destroyed. */
    public final double burnVoltage;
    /** Equivalent resistance between VCC and GND while the chip is installed (its quiescent draw). */
    public final double supplyResistance;
    public final Modem modem;

    private final int[] gpioToPin;

    McuType(String id, String model, int pinCount, long flashSize, double minVoltage, double ratedVoltage,
            double burnVoltage, double supplyResistance, Modem modem) {
        this.id = id;
        this.model = model;
        this.pinCount = pinCount;
        this.gpioCount = pinCount - 3;
        this.flashSize = flashSize;
        this.minVoltage = minVoltage;
        this.ratedVoltage = ratedVoltage;
        this.burnVoltage = burnVoltage;
        this.supplyResistance = supplyResistance;
        this.modem = modem;

        gpioToPin = new int[gpioCount];
        int gpio = 0;
        for (int pin = 1; pin <= pinCount; pin++) {
            if (pin == rstPin() || pin == gndPin() || pin == vccPin()) continue;
            gpioToPin[gpio++] = pin;
        }
    }

    /** Whether a GPIO has an ADC ({@code gpio.analogRead}). */
    public boolean hasAdc(int gpio) {
        return gpio <= (pinCount == 8 ? 2 : 6);
    }

    /** Whether a GPIO has a DAC ({@code gpio.analogWrite}). */
    public boolean hasDac(int gpio) {
        return pinCount == 16 && gpio >= 7 && gpio <= 10;
    }

    /** Physical pin (1-based) of the active-low reset input. */
    public int rstPin() {
        return 1;
    }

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

    /** GPIO number (1-based) of a physical pin, or -1 for RST and the supply pins. */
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

    public List<Integer> dacPins() {
        var list = new ArrayList<Integer>();
        for (int g = 1; g <= gpioCount; g++) if (hasDac(g)) list.add(g);
        return Collections.unmodifiableList(list);
    }

    /** The basic part of a package, used to lay out the socket. */
    public static McuType basePart(int pins) {
        return pins == 8 ? T8 : S16;
    }

    public static final int[] PACKAGES = {8, 16};
}
