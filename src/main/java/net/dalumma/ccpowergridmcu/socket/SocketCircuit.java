package net.dalumma.ccpowergridmcu.socket;

import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.node.CurrentSourceWire;
import org.patryk3211.powergrid.electricity.sim.node.FloatingNode;

/**
 * The simulated parts of a socket, created when the circuit board is baked.
 * <p>
 * Each GPIO has a push-pull driver: one wire from the pin to VCC (high side) and one from the pin to GND
 * (low side). The chip controls the pin by changing those two resistances, so an output really sources and
 * sinks current from the board's own supply, and inputs can be pulled up or down.
 * <p>
 * DAC pins also have a Norton source (a current source in parallel with the output conductance, to GND): the
 * DAC output is a voltage behind the chip's output resistance, without the shoot-through current a resistive
 * divider between the rails would have.
 */
public final class SocketCircuit {
    /** "Open" resistance used for a pin that is not driven. High, but finite to keep the solver happy. */
    public static final double OPEN = 1e7;
    public static final double OPEN_CONDUCTANCE = 1 / OPEN;

    /** Terminal node of each physical pin, index = pin number - 1. */
    public final FloatingNode[] pins;
    /** Quiescent supply draw between VCC and GND. */
    public final ElectricWire supply;
    /** The RST pin's internal pull-up to VCC. */
    public final ElectricWire resetPullUp;
    public final ElectricWire[] high;
    public final ElectricWire[] low;
    /** DAC output stage per GPIO (index = GPIO - 1), null on pins without a DAC. */
    public final @Nullable CurrentSourceWire[] dac;

    public SocketCircuit(FloatingNode[] pins, ElectricWire supply, ElectricWire resetPullUp, ElectricWire[] high, ElectricWire[] low,
                         @Nullable CurrentSourceWire[] dac) {
        this.pins = pins;
        this.supply = supply;
        this.resetPullUp = resetPullUp;
        this.high = high;
        this.low = low;
        this.dac = dac;
    }

    public static void set(ElectricWire wire, double resistance) {
        if (wire.getResistance() != resistance) wire.setResistance(resistance);
    }

    /** Drive a DAC to {@code volts} (relative to GND) behind {@code resistance}, or turn it off with volts = NaN. */
    public static void setDac(CurrentSourceWire dac, double volts, double resistance) {
        double conductance = Double.isNaN(volts) ? OPEN_CONDUCTANCE : 1 / resistance;
        if (dac.conductance() != conductance) dac.setConductance(conductance);
        dac.setCurrent(Double.isNaN(volts) ? 0 : volts * conductance);
    }
}
