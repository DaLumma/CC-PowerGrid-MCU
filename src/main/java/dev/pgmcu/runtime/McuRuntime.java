package dev.pgmcu.runtime;

import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.core.computer.ComputerSide;
import dan200.computercraft.shared.computer.core.ComputerFamily;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.pgmcu.chip.McuType;
import dev.pgmcu.chip.MicrocontrollerItem;
import dev.pgmcu.lua.GpioApi;
import dev.pgmcu.lua.GpioState;
import dev.pgmcu.lua.PinMode;
import dev.pgmcu.registry.ModDataComponents;
import dev.pgmcu.socket.SocketCircuit;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;

import java.util.Objects;

/**
 * A running microcontroller: a headless CraftOS computer whose root drive is the chip's flash, plus the glue
 * between its {@code gpio} API and the socket's simulated pins.
 */
public final class McuRuntime {
    /** Output driver on-resistance. */
    public static final double R_ON = 25;
    /** Internal pull-up / pull-down resistance. */
    public static final double R_PULL = 20_000;
    /** Ticks of over-voltage the chip survives. */
    private static final int BURN_TICKS = 5;

    final SocketKey key;
    final McuType type;
    final ServerComputer computer;
    final GpioState gpio;

    private final ServerLevel level;
    private final ItemStack stack;
    long lastSeen;

    private boolean powered;
    private int overVoltageTicks;
    private boolean burnt;

    McuRuntime(ServerLevel level, SocketKey key, McuType type, ItemStack stack, Vec3 position) {
        this.level = level;
        this.key = key;
        this.type = type;
        this.stack = stack;
        this.burnt = MicrocontrollerItem.isBurnt(stack);
        this.gpio = new GpioState(type);

        int id = MicrocontrollerItem.getOrCreateFlashId(level.getServer(), stack);
        var props = ServerComputer.properties(id, ComputerFamily.NORMAL)
                .label(MicrocontrollerItem.getChipLabel(stack))
                .storageCapacity(type.flashSize)
                .addComponent(GpioApi.COMPONENT, gpio);
        computer = new ServerComputer(level, key.pos(), props);
        if (type.wireless) computer.setPeripheral(ComputerSide.BACK, new McuModem(level, position));
        computer.register();
    }

    public static ILuaAPI createApi(dan200.computercraft.api.lua.IComputerSystem system) {
        var state = system.getComponent(GpioApi.COMPONENT);
        return state == null ? null : new GpioApi(state);
    }

    public ItemStack stack() {
        return stack;
    }

    public boolean isBurnt() {
        return burnt;
    }

    public boolean isPowered() {
        return powered;
    }

    public boolean isRunning() {
        return computer.isOn();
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
        if (powered && !wasPowered) {
            computer.turnOn();
        } else if (!powered && computer.isOn()) {
            // Also catches someone pressing Ctrl+R/T in the console of an unpowered chip.
            computer.shutdown();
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
        }

        // Outputs.
        if (circuit != null) apply(circuit);

        // os.setComputerLabel() on the chip renames the item, the same as for a floppy disk.
        var label = computer.getLabel();
        if (!Objects.equals(label, MicrocontrollerItem.getChipLabel(stack))) {
            MicrocontrollerItem.setChipLabel(stack, label);
            dirty = true;
        }
        return dirty;
    }

    private void apply(SocketCircuit circuit) {
        SocketCircuit.set(circuit.supply, burnt ? SocketCircuit.OPEN : type.supplyResistance);
        boolean active = powered && computer.isOn();
        for (int g = 1; g <= type.gpioCount; g++) {
            double high = SocketCircuit.OPEN, low = SocketCircuit.OPEN;
            if (active) {
                PinMode mode;
                double level;
                synchronized (gpio) {
                    mode = gpio.mode(g);
                    level = gpio.level(g);
                }
                switch (mode) {
                    case INPUT -> {
                    }
                    case INPUT_PULLUP -> high = R_PULL;
                    case INPUT_PULLDOWN -> low = R_PULL;
                    case OUTPUT -> {
                        if (level > 0.5) high = R_ON;
                        else low = R_ON;
                    }
                    case PWM -> {
                        // Thevenin equivalent: duty * VCC behind R_ON.
                        high = level <= 0 ? SocketCircuit.OPEN : Math.min(SocketCircuit.OPEN, R_ON / level);
                        low = level >= 1 ? SocketCircuit.OPEN : Math.min(SocketCircuit.OPEN, R_ON / (1 - level));
                    }
                }
            }
            SocketCircuit.set(circuit.high[g - 1], high);
            SocketCircuit.set(circuit.low[g - 1], low);
        }
    }

    /** Disconnect all drivers, used when the chip is pulled out. */
    static void release(PlacedComponent placed) {
        if (!(placed.customData instanceof SocketCircuit circuit)) return;
        SocketCircuit.set(circuit.supply, SocketCircuit.OPEN);
        for (var wire : circuit.high) SocketCircuit.set(wire, SocketCircuit.OPEN);
        for (var wire : circuit.low) SocketCircuit.set(wire, SocketCircuit.OPEN);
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

    void close() {
        computer.close();
    }
}
