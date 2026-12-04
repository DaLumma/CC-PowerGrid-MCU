package net.dalumma.ccpowergridmcu.socket;

import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.node.FloatingNode;

/**
 * The simulated parts of a socket, created when the circuit board is baked.
 * <p>
 * Each GPIO has a push-pull driver: one wire from the pin to VCC (high side) and one from the pin to GND
 * (low side). The chip controls the pin by changing those two resistances, so an output really sources and
 * sinks current from the board's own supply, inputs can be pulled up or down, and an analog (PWM-averaged)
 * output is a resistive divider.
 */
public final class SocketCircuit {
    /** "Open" resistance used for a pin that is not driven. High, but finite to keep the solver happy. */
    public static final double OPEN = 1e7;

    /** Terminal node of each physical pin, index = pin number - 1. */
    public final FloatingNode[] pins;
    /** Quiescent supply draw between VCC and GND. */
    public final ElectricWire supply;
    /** The RST pin's internal pull-up to VCC. */
    public final ElectricWire resetPullUp;
    public final ElectricWire[] high;
    public final ElectricWire[] low;

    public SocketCircuit(FloatingNode[] pins, ElectricWire supply, ElectricWire resetPullUp, ElectricWire[] high, ElectricWire[] low) {
        this.pins = pins;
        this.supply = supply;
        this.resetPullUp = resetPullUp;
        this.high = high;
        this.low = low;
    }

    public static void set(ElectricWire wire, double resistance) {
        if (wire.getResistance() != resistance) wire.setResistance(resistance);
    }
}
