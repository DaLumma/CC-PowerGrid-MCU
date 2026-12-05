package net.dalumma.ccpowergridmcu.lua;

import dan200.computercraft.api.component.ComputerComponent;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import net.dalumma.ccpowergridmcu.CcPowerGridMcu;

import java.util.HashMap;
import java.util.Map;

/**
 * The {@code gpio} API, only present on microcontrollers.
 * <p>
 * Pins are numbered by GPIO number (1..{@code gpio.count()}), not by physical pin. Reads return what was measured
 * on the board during the last game tick, and writes are applied on the next tick.
 *
 * <pre>{@code
 * gpio.mode(1, "output")
 * gpio.write(1, true)
 * local v = gpio.analogRead(2)
 * gpio.analogWrite(7, 3.3)
 * local _, pin, level = os.pullEvent("gpio")
 * }</pre>
 */
public class GpioApi implements ILuaAPI {
    public static final ComputerComponent<GpioState> COMPONENT = ComputerComponent.create(CcPowerGridMcu.MOD_ID, "gpio");

    private final GpioState state;

    public GpioApi(GpioState state) {
        this.state = state;
    }

    @Override
    public String[] getNames() {
        return new String[]{"gpio"};
    }

    @Override
    public void startup() {
        state.reset();
    }

    @Override
    public void shutdown() {
        state.reset();
    }

    private int checkPin(int pin) throws LuaException {
        if (pin < 1 || pin > state.type.gpioCount) {
            throw new LuaException("Pin out of range (expected 1-" + state.type.gpioCount + ", got " + pin + ")");
        }
        return pin;
    }

    /**
     * @return The number of GPIO pins on this chip.
     */
    @LuaFunction
    public final int count() {
        return state.type.gpioCount;
    }

    /**
     * Set the mode of a pin.
     *
     * @param pin  The GPIO number.
     * @param mode One of {@code "input"}, {@code "input_pullup"}, {@code "input_pulldown"}, {@code "output"}
     *             or {@code "analog"}.
     * @throws LuaException On an invalid pin or mode, or {@code "analog"} on a pin without a DAC.
     */
    @LuaFunction
    public final void mode(int pin, String mode) throws LuaException {
        checkPin(pin);
        var parsed = PinMode.fromLua(mode);
        if (parsed == null) {
            throw new LuaException("Unknown pin mode '" + mode + "' (expected input, input_pullup, input_pulldown, output or analog)");
        }
        if (parsed == PinMode.ANALOG && !state.type.hasDac(pin)) throw new LuaException("Pin " + pin + " has no DAC");
        state.setMode(pin, parsed);
    }

    /**
     * @param pin The GPIO number.
     * @return The pin's current mode.
     */
    @LuaFunction
    public final String getMode(int pin) throws LuaException {
        return state.mode(checkPin(pin)).luaName();
    }

    /**
     * Drive a pin high or low. Switches the pin to output mode if it isn't already.
     *
     * @param args The GPIO number, then a boolean or a number (non-zero is high).
     */
    @LuaFunction
    public final void write(IArguments args) throws LuaException {
        int pin = checkPin(args.getInt(0));
        var value = args.get(1);
        boolean high;
        if (value instanceof Boolean b) high = b;
        else if (value instanceof Number n) high = n.doubleValue() != 0;
        else throw new LuaException("Bad argument #2 (expected boolean or number)");
        state.set(pin, PinMode.OUTPUT, high ? 1 : 0);
    }

    /**
     * Invert an output pin.
     *
     * @param pin The GPIO number.
     * @return The new level.
     */
    @LuaFunction
    public final boolean toggle(int pin) throws LuaException {
        checkPin(pin);
        synchronized (state) {
            boolean high = !(state.mode(pin) == PinMode.OUTPUT && state.level(pin) > 0.5);
            state.set(pin, PinMode.OUTPUT, high ? 1 : 0);
            return high;
        }
    }

    /**
     * Read a pin's digital level. Works in every mode; an output pin reads back what is actually on the board.
     * The input is a Schmitt trigger: it goes high above 60% of the supply voltage and low below 40%.
     *
     * @param pin The GPIO number.
     * @return Whether the pin is high.
     */
    @LuaFunction
    public final boolean read(int pin) throws LuaException {
        return state.digital(checkPin(pin));
    }

    /**
     * Measure a pin's voltage relative to the chip's GND pin. Only on pins with an ADC.
     *
     * @param pin The GPIO number.
     * @return The voltage, in volts.
     */
    @LuaFunction
    public final double analogRead(int pin) throws LuaException {
        checkPin(pin);
        if (!state.type.hasAdc(pin)) throw new LuaException("Pin " + pin + " has no ADC");
        return state.voltage(pin);
    }

    /**
     * Output an analog voltage from a DAC pin, relative to GND. The DAC can't go below 0 V or above the supply
     * voltage, and has the same 25 Ω output resistance as a digital output. Switches the pin to analog mode.
     *
     * @param pin   The GPIO number.
     * @param volts The voltage to output.
     */
    @LuaFunction
    public final void analogWrite(int pin, double volts) throws LuaException {
        checkPin(pin);
        if (!state.type.hasDac(pin)) throw new LuaException("Pin " + pin + " has no DAC");
        if (!Double.isFinite(volts)) throw new LuaException("Voltage must be a number");
        state.set(pin, PinMode.ANALOG, Math.max(0, volts));
    }

    /**
     * Whether a pin's output was shut down by overcurrent protection (PGM-T8W / PGM-S16E only). A faulted pin
     * floats until the program writes to it again ({@code write}, {@code toggle}, {@code analogWrite} or
     * {@code mode}). A {@code "gpio_fault", pin} event is queued when it happens.
     *
     * @param pin The GPIO number.
     * @return Whether the pin is shut down.
     */
    @LuaFunction
    public final boolean isFaulted(int pin) throws LuaException {
        return state.faulted(checkPin(pin));
    }

    /**
     * @return The chip's supply voltage (VCC - GND), in volts.
     */
    @LuaFunction
    public final double supply() {
        return state.supply();
    }

    /**
     * Describe this chip.
     *
     * @return A table with {@code model}, {@code pins}, {@code gpio}, {@code adc} (list of GPIOs),
     * {@code dac} (list of GPIOs), {@code modem} ({@code "none"}, {@code "wireless"} or {@code "ender"}),
     * {@code flash} (bytes), {@code minVoltage}, {@code ratedVoltage} and {@code maxVoltage}.
     */
    @LuaFunction
    public final Map<String, Object> info() {
        return describe(state.type);
    }

    public static Map<String, Object> describe(net.dalumma.ccpowergridmcu.chip.McuType type) {
        var info = new HashMap<String, Object>();
        info.put("model", type.model);
        info.put("pins", type.pinCount);
        info.put("gpio", type.gpioCount);
        info.put("resetPin", type.rstPin());
        info.put("adc", type.adcPins());
        info.put("dac", type.dacPins());
        info.put("modem", type.modem.name().toLowerCase(java.util.Locale.ROOT));
        info.put("flash", type.flashSize);
        info.put("minVoltage", type.minVoltage);
        info.put("ratedVoltage", type.ratedVoltage);
        info.put("maxVoltage", type.burnVoltage);
        info.put("outputResistance", type.outputResistance);
        if (type.hasPowerOutputs()) info.put("maxPinCurrent", type.maxPinCurrent);
        return info;
    }
}
