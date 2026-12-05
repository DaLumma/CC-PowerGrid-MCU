package net.dalumma.ccpowergridmcu.lua;

import net.dalumma.ccpowergridmcu.chip.McuType;

/**
 * The pin state shared between the Lua side (computer threads) and the circuit simulation (server thread).
 * Lua writes the requested modes/levels; the server applies them to the circuit once per tick and stores
 * what it measured. All access is synchronized.
 */
public final class GpioState {
    public final McuType type;

    private final PinMode[] modes;
    /** Output level: 0/1 for OUTPUT, the requested voltage for ANALOG. */
    private final double[] levels;
    private final double[] voltages;
    private final boolean[] digital;
    /** Output shut down by overcurrent protection, until the program writes to the pin again. */
    private final boolean[] faulted;
    private double supply;

    public GpioState(McuType type) {
        this.type = type;
        modes = new PinMode[type.gpioCount];
        levels = new double[type.gpioCount];
        voltages = new double[type.gpioCount];
        digital = new boolean[type.gpioCount];
        faulted = new boolean[type.gpioCount];
        reset();
    }

    /** All pins back to floating inputs, as after a reset. */
    public synchronized void reset() {
        java.util.Arrays.fill(modes, PinMode.INPUT);
        java.util.Arrays.fill(levels, 0);
        java.util.Arrays.fill(faulted, false);
    }

    public synchronized PinMode mode(int gpio) {
        return modes[gpio - 1];
    }

    public synchronized double level(int gpio) {
        return levels[gpio - 1];
    }

    public synchronized void set(int gpio, PinMode mode, double level) {
        modes[gpio - 1] = mode;
        levels[gpio - 1] = level;
        faulted[gpio - 1] = false;
    }

    public synchronized void setMode(int gpio, PinMode mode) {
        faulted[gpio - 1] = false;
        if (modes[gpio - 1] != mode) {
            modes[gpio - 1] = mode;
            levels[gpio - 1] = 0;
        }
    }

    public synchronized boolean faulted(int gpio) {
        return faulted[gpio - 1];
    }

    public synchronized void fault(int gpio) {
        faulted[gpio - 1] = true;
    }

    public synchronized double voltage(int gpio) {
        return voltages[gpio - 1];
    }

    public synchronized boolean digital(int gpio) {
        return digital[gpio - 1];
    }

    public synchronized double supply() {
        return supply;
    }

    /**
     * Server side: store a new measurement.
     *
     * @return Whether the digital level changed.
     */
    public synchronized boolean measure(int gpio, double voltage, double vcc) {
        voltages[gpio - 1] = voltage;
        boolean old = digital[gpio - 1];
        // Schmitt trigger input: rises above 60% of VCC, falls below 40% of VCC.
        boolean now = vcc > 0 && (old ? voltage > 0.4 * vcc : voltage > 0.6 * vcc);
        digital[gpio - 1] = now;
        return now != old;
    }

    public synchronized void setSupply(double supply) {
        this.supply = supply;
    }
}
