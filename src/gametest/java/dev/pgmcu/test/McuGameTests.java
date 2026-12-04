package dev.pgmcu.test;

import dev.pgmcu.PgMcu;
import dev.pgmcu.chip.McuType;
import dev.pgmcu.registry.ModComponents;
import dev.pgmcu.registry.ModItems;
import dev.pgmcu.runtime.McuManager;
import dev.pgmcu.socket.SocketCircuit;
import dev.pgmcu.socket.SocketComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlockEntity;
import org.patryk3211.powergrid.circuits.schematic.CircuitSchematic;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;
import org.patryk3211.powergrid.collections.ModdedBlocks;
import org.patryk3211.powergrid.electricity.sim.node.VoltageSourceCoupling;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.Set;

@GameTestHolder(PgMcu.MOD_ID)
@PrefixGameTestTemplate(false)
public class McuGameTests {
    private static final String PROGRAM = """
            assert(gpio, "no gpio api")
            gpio.write(1, true)              -- GPIO1: output high
            gpio.mode(2, "input_pullup")     -- GPIO2: pulled up, nothing else on it
            gpio.write(3, false)             -- GPIO3: output low
            local events = 0
            while true do
              local h = fs.open("status.txt", "w")
              h.write(textutils.serialize({
                read4 = gpio.read(4), supply = gpio.supply(), a1 = gpio.analogRead(1),
                model = gpio.info().model, events = events,
              }))
              h.close()
              local ev = { os.pullEvent() }
              if ev[1] == "gpio" then events = events + 1 end
            end
            """;

    record Setup(CircuitBoardBlockEntity be, PlacedComponent placed, ItemStack chip) {
        /** The board re-bakes (new nodes and wires) when it initializes, so always fetch the current circuit. */
        SocketCircuit circuit() {
            return (SocketCircuit) placed.customData;
        }
    }

    private static Setup build(GameTestHelper helper, String program) throws IOException {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(pos, ModdedBlocks.CIRCUIT_BOARD.getDefaultState());
        var be = (CircuitBoardBlockEntity) level.getBlockEntity(pos);

        var schematic = new CircuitSchematic();
        schematic.placeComponent(new PlacedComponent(ModComponents.SOCKETS.get(McuType.T8), 0, 0, null), 4, 4);
        be.setSchematic(schematic);
        var placed = be.getComponents(SocketComponent.class).iterator().next();
        var circuit = (SocketCircuit) placed.customData;
        helper.assertTrue(circuit != null, "socket was not baked");

        // "Flash" the chip the same way a disk drive does: through its IMedia mount.
        var chip = new ItemStack(ModItems.CHIPS.get(McuType.T8).get());
        var mount = (dan200.computercraft.api.filesystem.WritableMount) ((dev.pgmcu.chip.MicrocontrollerItem) chip.getItem()).createDataMount(chip, level);
        try (var ch = mount.openFile("startup.lua", Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ch.write(ByteBuffer.wrap(program.getBytes(StandardCharsets.UTF_8)));
        }
        try {
            if (mount.exists("status.txt")) mount.delete("status.txt");
        } catch (IOException ignored) {
        }
        McuManager.get(level).insertChip(placed, (SocketComponent) placed.component, chip);
        return new Setup(be, placed, chip);
    }

    /**
     * Power Grid traces networks outward from a board's external terminals (its wire connections). This bare
     * test board has none, so seed a network from VCC the same way a wire connection would.
     */
    private static org.patryk3211.powergrid.electricity.sim.ElectricalNetwork network(GameTestHelper helper, Setup s) {
        var vcc = s.circuit().pins[McuType.T8.vccPin() - 1];
        if (vcc.getNetwork() != null) return vcc.getNetwork();
        var behaviour = com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour.get(s.be(),
                org.patryk3211.powergrid.electricity.base.ElectricBehaviour.TYPE);
        helper.assertTrue(!behaviour.isPaused(), "board not initialized yet");
        var network = org.patryk3211.powergrid.electricity.GlobalElectricNetworks.getWorldNetworks(helper.getLevel()).newNetwork();
        behaviour.tracedAdd(network, vcc);
        return network;
    }

    private static double v(SocketCircuit c, int pin) {
        return c.pins[pin - 1].getVoltage() - c.pins[McuType.T8.gndPin() - 1].getVoltage();
    }

    private static String readStatus(GameTestHelper helper, ItemStack chip) {
        try {
            var mount = ((dev.pgmcu.chip.MicrocontrollerItem) chip.getItem()).createDataMount(chip, helper.getLevel());
            if (!mount.exists("status.txt")) return null;
            try (var ch = mount.openForRead("status.txt")) {
                var buf = ByteBuffer.allocate((int) ch.size());
                ch.read(buf);
                return new String(buf.array(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            return null;
        }
    }

    /** Power the chip, flash a program, and check its outputs on the board and its view of the inputs. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void gpioDrivesTheBoard(GameTestHelper helper) throws IOException {
        var s = build(helper, PROGRAM);
        var t = McuType.T8;
        var powered = new boolean[1];
        helper.succeedWhen(() -> {
            var c = s.circuit();
            if (!powered[0] || c.pins[McuType.T8.vccPin() - 1].getNetwork() == null) {
                var network = network(helper, s);
                // 12 V supply between VCC and GND, and 12 V through 1 kΩ onto GPIO4 (physical pin 5).
                network.addNode(new VoltageSourceCoupling(c.pins[t.vccPin() - 1], c.pins[t.gndPin() - 1], 0.01f, 12f));
                network.addNode(new VoltageSourceCoupling(c.pins[t.pinOfGpio(4) - 1], c.pins[t.gndPin() - 1], 1000f, 12f));
                powered[0] = true;
            }
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING,
                    "chip is not running (state " + s.placed().get(SocketComponent.STATE) + ")");
            var status = readStatus(helper, s.chip());
            helper.assertTrue(status != null, "program has not written status.txt yet");
            helper.assertTrue(status.contains("read4 = true"), "GPIO4 should read high: " + status);
            helper.assertTrue(status.contains("PGM-T8"), "wrong model: " + status);

            double g1 = v(c, t.pinOfGpio(1)), g2 = v(c, t.pinOfGpio(2)), g3 = v(c, t.pinOfGpio(3));
            PgMcu.LOGGER.info("GPIO1={} GPIO2={} GPIO3={} VCC={} status={}", g1, g2, g3, v(c, t.vccPin()), status);
            helper.assertTrue(g1 > 11.5, "GPIO1 should be driven high, is " + g1);
            helper.assertTrue(g2 > 11.0, "GPIO2 should be pulled up, is " + g2);
            helper.assertTrue(Math.abs(g3) < 0.5, "GPIO3 should be driven low, is " + g3);
        });
    }

    /** Without power the chip must stay off and leave its pins floating. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void unpoweredChipStaysOff(GameTestHelper helper) throws IOException {
        var s = build(helper, PROGRAM);
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_UNPOWERED,
                    "expected unpowered state, got " + s.placed().get(SocketComponent.STATE));
            helper.assertTrue(s.circuit().high[0].getResistance() == SocketCircuit.OPEN, "pin driven without power");
            helper.succeed();
        });
    }

    /** Over-voltage destroys the chip. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void overVoltageBurnsChip(GameTestHelper helper) throws IOException {
        var s = build(helper, PROGRAM);
        var t = McuType.T8;
        var powered = new boolean[1];
        helper.succeedWhen(() -> {
            var c = s.circuit();
            if (!powered[0] || c.pins[McuType.T8.vccPin() - 1].getNetwork() == null) {
                var network = network(helper, s);
                network.addNode(new VoltageSourceCoupling(c.pins[t.vccPin() - 1], c.pins[t.gndPin() - 1], 0.01f, 50f));
                powered[0] = true;
            }
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_BURNT, "chip did not burn");
            helper.assertTrue(dev.pgmcu.chip.MicrocontrollerItem.isBurnt(s.chip()), "item not marked burnt");
        });
    }

    /** Pulling the chip out returns the same item (flash ID intact) and frees the socket. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void chipCanBeRemoved(GameTestHelper helper) throws IOException {
        var s = build(helper, PROGRAM);
        helper.runAfterDelay(10, () -> {
            var manager = McuManager.get(helper.getLevel());
            var removed = manager.removeChip(s.placed(), (SocketComponent) s.placed().component);
            helper.assertTrue(!removed.isEmpty() && removed.is(ModItems.CHIPS.get(McuType.T8).get()), "did not get the chip back");
            helper.assertTrue(removed.has(dev.pgmcu.registry.ModDataComponents.FLASH_ID.get()), "flash id lost");
            helper.assertTrue(!manager.hasChip(s.placed()), "socket still occupied");
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_EMPTY, "display state not reset");
            helper.succeed();
        });
    }

    /** Breaking the board drops the chip. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void breakingBoardDropsChip(GameTestHelper helper) throws IOException {
        var s = build(helper, PROGRAM);
        helper.runAfterDelay(5, () -> helper.getLevel().removeBlock(s.be().getBlockPos(), false));
        helper.succeedWhen(() -> helper.assertItemEntityPresent(ModItems.CHIPS.get(McuType.T8).get(), new BlockPos(2, 1, 2), 2));
    }
}
