package net.dalumma.ccpowergridmcu.runtime;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.filesystem.WritableMount;
import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.core.computer.ComputerSide;
import dan200.computercraft.shared.computer.core.ComputerFamily;
import dan200.computercraft.shared.computer.core.ServerComputer;
import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.chip.MicrocontrollerItem;
import net.dalumma.ccpowergridmcu.lua.GpioApi;
import net.dalumma.ccpowergridmcu.lua.GpioState;
import net.dalumma.ccpowergridmcu.lua.PinMode;
import net.dalumma.ccpowergridmcu.registry.ModDataComponents;
import net.dalumma.ccpowergridmcu.socket.SocketCircuit;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Set;

/**
 * A running microcontroller: a headless CraftOS computer whose root drive is the chip's flash, plus the glue
 * between its {@code gpio} API and the socket's simulated pins.
 */
public final class McuRuntime {
    /** Internal pull-up / pull-down resistance. */
    public static final double R_PULL = 20_000;
    /** Ticks of overcurrent before a protected output shuts down. */
    private static final int FAULT_TICKS = 3;
    /** Ticks of over-voltage the chip survives. */
    private static final int BURN_TICKS = 5;
    /** File that {@code mcuremote run} leaves for the chip's ROM autorun to execute on the next boot. */
    public static final String RUN_FILE = ".mcuremote/run.lua";

    public enum State {
        UNPOWERED, RESET, HALTED, RUNNING, BURNT;

        public String luaName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    final SocketKey key;
    final McuType type;
    final McuComputer computer;
    final GpioState gpio;
    final dan200.computercraft.core.input.ComputerInput input;

    private final ServerLevel level;
    private final ItemStack stack;
    long lastSeen;

    private boolean powered;
    private boolean halted;
    /** RST pin is pulled low: the chip is held in reset. */
    private boolean inReset;
    /** Power came up or RST was released: start the computer as soon as it is fully off. */
    private boolean startPending;
    private int overVoltageTicks;
    private final int[] overCurrentTicks;
    /** Voltage each DAC is driving (relative to GND), NaN when off. */
    private final double[] dacVolts;
    private boolean burnt;

    McuRuntime(ServerLevel level, SocketKey key, McuType type, ItemStack stack, Vec3 position) {
        this.level = level;
        this.key = key;
        this.type = type;
        this.stack = stack;
        this.burnt = MicrocontrollerItem.isBurnt(stack);
        this.gpio = new GpioState(type);
        this.overCurrentTicks = new int[type.gpioCount];
        this.dacVolts = new double[type.gpioCount];
        java.util.Arrays.fill(dacVolts, Double.NaN);

        int id = MicrocontrollerItem.getOrCreateComputerId(level.getServer(), stack);
        var props = ServerComputer.properties(id, ComputerFamily.NORMAL)
                .label(MicrocontrollerItem.getChipLabel(stack))
                .storageCapacity(type.flashSize)
                .addComponent(GpioApi.COMPONENT, gpio);
        computer = new McuComputer(level, key.pos(), props);
        switch (type.modem) {
            case WIRELESS -> computer.setPeripheral(ComputerSide.BACK, new McuModem(level, position, false));
            case ENDER -> computer.setPeripheral(ComputerSide.BACK, new McuModem(level, position, true));
            case NONE -> {
            }
        }
        computer.register();
        input = computer.createComputerInput();
    }

    public static ILuaAPI createApi(IComputerSystem system) {
        var state = system.getComponent(GpioApi.COMPONENT);
        return state == null ? null : new GpioApi(state);
    }

    public ItemStack stack() {
        return stack;
    }

    public int id() {
        return computer.getID();
    }

    public State state() {
        if (burnt) return State.BURNT;
        if (!powered) return State.UNPOWERED;
        if (inReset) return State.RESET;
        return computer.isOn() ? State.RUNNING : State.HALTED;
    }

    public double supply() {
        return gpio.supply();
    }

    /**
     * Called every tick by the socket. Measures the board, powers the computer up or down, forwards input
     * changes as events and applies the requested outputs to the circuit.
     *
     * @return Whether the chip's item data changed and needs saving.
     */
    boolean tick(PlacedComponent placed) {
        computer.keepAlive();
        boolean dirty = false;

        var circuit = placed.customData instanceof SocketCircuit c ? c : null;
        double gnd = circuit == null ? 0 : circuit.pins[type.gndPin() - 1].getVoltage();
        double vcc = circuit == null ? 0 : circuit.pins[type.vccPin() - 1].getVoltage() - gnd;
        if (!Double.isFinite(vcc)) vcc = 0;
        gpio.setSupply(vcc);

        // Over-voltage destroys the chip.
        if (!burnt) {
            if (Math.abs(vcc) > type.burnVoltage) {
                if (++overVoltageTicks >= BURN_TICKS) {
                    burn(placed);
                    dirty = true;
                }
            } else {
                overVoltageTicks = 0;
            }
        }

        // Brown-out detection, with a little hysteresis.
        boolean wasPowered = powered;
        powered = !burnt && (powered ? vcc >= type.minVoltage * 0.9 : vcc >= type.minVoltage);

        // RST: active low Schmitt input, like the GPIOs. Releasing it reboots the chip (and clears a debugger halt).
        boolean wasInReset = inReset;
        if (circuit != null && powered) {
            double rst = circuit.pins[type.rstPin() - 1].getVoltage() - gnd;
            inReset = inReset ? rst < 0.6 * vcc : rst < 0.4 * vcc;
        } else {
            inReset = false;
        }
        if (wasInReset && !inReset) halted = false;

        boolean shouldRun = powered && !inReset;
        boolean couldRun = wasPowered && !wasInReset;
        if (shouldRun && !couldRun) {
            startPending = !halted;
        } else if (!shouldRun) {
            startPending = false;
            // Also catches a start/reset request from the debug port while held in reset.
            if (computer.isOn()) computer.shutdown();
        }
        // CC ignores turnOn() while a shutdown is still in progress (a short RST pulse), so wait for it.
        if (startPending && !computer.isOn()) {
            computer.turnOn();
            startPending = false;
        }

        // Inputs.
        if (circuit != null) {
            for (int g = 1; g <= type.gpioCount; g++) {
                double v = circuit.pins[type.pinOfGpio(g) - 1].getVoltage() - gnd;
                if (!Double.isFinite(v)) v = 0;
                if (gpio.measure(g, v, powered ? vcc : 0) && computer.isOn() && gpio.mode(g).isInput()) {
                    computer.queueEvent("gpio", new Object[]{g, gpio.digital(g)});
                }
            }
            if (type.hasPowerOutputs()) checkOverCurrent(circuit, gnd);
            apply(circuit, vcc);
        }

        // os.setComputerLabel() on the chip renames the item, the same as for a floppy disk.
        var label = computer.getLabel();
        if (!Objects.equals(label, MicrocontrollerItem.getChipLabel(stack))) {
            MicrocontrollerItem.setChipLabel(stack, label);
            dirty = true;
        }
        return dirty;
    }

    /** Protected outputs shut down after a few ticks above their current rating. */
    private void checkOverCurrent(SocketCircuit circuit, double gnd) {
        for (int g = 1; g <= type.gpioCount; g++) {
            double current = Math.max(Math.abs(circuit.high[g - 1].current()), Math.abs(circuit.low[g - 1].current()));
            if (!Double.isNaN(dacVolts[g - 1])) {
                // DAC: load current = (target - pin voltage) / output resistance.
                double pin = circuit.pins[type.pinOfGpio(g) - 1].getVoltage() - gnd;
                current = Math.max(current, Math.abs(dacVolts[g - 1] - pin) / type.outputResistance);
            }
            if (!Double.isFinite(current) || current <= type.maxPinCurrent || gpio.faulted(g)) {
                overCurrentTicks[g - 1] = 0;
                continue;
            }
            if (++overCurrentTicks[g - 1] >= FAULT_TICKS) {
                overCurrentTicks[g - 1] = 0;
                gpio.fault(g);
                if (computer.isOn()) computer.queueEvent("gpio_fault", new Object[]{g});
            }
        }
    }

    private void apply(SocketCircuit circuit, double vcc) {
        SocketCircuit.set(circuit.supply, burnt ? SocketCircuit.OPEN : type.supplyResistance);
        SocketCircuit.set(circuit.resetPullUp, burnt ? SocketCircuit.OPEN : R_PULL);
        boolean active = powered && !inReset && computer.isOn();
        double rOn = type.outputResistance;
        for (int g = 1; g <= type.gpioCount; g++) {
            double high = SocketCircuit.OPEN, low = SocketCircuit.OPEN, dacOut = Double.NaN;
            boolean faulted;
            PinMode mode;
            double level;
            synchronized (gpio) {
                faulted = gpio.faulted(g);
                mode = gpio.mode(g);
                level = gpio.level(g);
            }
            if (active && !faulted) {
                switch (mode) {
                    case INPUT -> {
                    }
                    case INPUT_PULLUP -> high = R_PULL;
                    case INPUT_PULLDOWN -> low = R_PULL;
                    case OUTPUT -> {
                        if (level > 0.5) high = rOn;
                        else low = rOn;
                    }
                    case ANALOG -> dacOut = Math.max(0, Math.min(level, vcc)); // can't leave the rails
                }
            }
            SocketCircuit.set(circuit.high[g - 1], high);
            SocketCircuit.set(circuit.low[g - 1], low);
            var dac = circuit.dac[g - 1];
            if (dac != null) SocketCircuit.setDac(dac, dacOut, rOn);
            dacVolts[g - 1] = dacOut;
        }
    }

    /** Disconnect all drivers, used when the chip is pulled out. */
    static void release(PlacedComponent placed) {
        if (!(placed.customData instanceof SocketCircuit circuit)) return;
        SocketCircuit.set(circuit.supply, SocketCircuit.OPEN);
        SocketCircuit.set(circuit.resetPullUp, SocketCircuit.OPEN);
        for (var wire : circuit.high) SocketCircuit.set(wire, SocketCircuit.OPEN);
        for (var wire : circuit.low) SocketCircuit.set(wire, SocketCircuit.OPEN);
        for (var dac : circuit.dac) if (dac != null) SocketCircuit.setDac(dac, Double.NaN, 1);
    }

    private void burn(PlacedComponent placed) {
        burnt = true;
        powered = false;
        stack.set(ModDataComponents.BURNT.get(), Unit.INSTANCE);
        computer.shutdown();
        var pos = placed.getExactPos();
        level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.x, pos.y + 0.1, pos.z, 12, 0.08, 0.05, 0.08, 0.01);
        level.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.1, pos.z, 3, 0.05, 0.02, 0.05, 0);
        level.playSound(null, key.pos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8f, 1.6f);
    }

    // ---- Debug interface (used by the debug peripheral, on the server thread) ----

    /** Stop the chip until {@link #start()} or {@link #reset()}. */
    void halt() {
        halted = true;
        computer.shutdown();
    }

    /** @return Whether the chip is now starting (false when unpowered, burnt or held in reset). */
    boolean start() {
        halted = false;
        if (!powered || inReset) return false;
        computer.turnOn();
        return true;
    }

    /** @return Whether the chip is now rebooting (false when unpowered, burnt or held in reset). */
    boolean reset() {
        halted = false;
        if (!powered || inReset) return false;
        if (computer.isOn()) computer.reboot();
        else computer.turnOn();
        return true;
    }

    /** Store a program for the chip's ROM autorun to execute instead of startup.lua, then reboot. */
    boolean run(String code) throws IOException {
        var mount = flash();
        mount.makeDirectory(".mcuremote");
        try (var ch = mount.openFile(RUN_FILE, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ch.write(ByteBuffer.wrap(code.getBytes(StandardCharsets.ISO_8859_1)));
        }
        return reset();
    }

    WritableMount flash() {
        return ComputerCraftAPI.createSaveDirMount(level.getServer(), MicrocontrollerItem.FLASH_DIR + "/" + id(), type.flashSize);
    }

    void close() {
        computer.close();
    }
}
