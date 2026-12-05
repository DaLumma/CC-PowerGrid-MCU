package net.dalumma.ccpowergridmcu.test;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dan200.computercraft.api.filesystem.WritableMount;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.ObjectArguments;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.chip.MicrocontrollerItem;
import net.dalumma.ccpowergridmcu.registry.ModComponents;
import net.dalumma.ccpowergridmcu.registry.ModDataComponents;
import net.dalumma.ccpowergridmcu.registry.ModItems;
import net.dalumma.ccpowergridmcu.runtime.McuDebugPeripheral;
import net.dalumma.ccpowergridmcu.runtime.McuManager;
import net.dalumma.ccpowergridmcu.socket.SocketCircuit;
import net.dalumma.ccpowergridmcu.socket.SocketComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlockEntity;
import org.patryk3211.powergrid.circuits.schematic.CircuitSchematic;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;
import org.patryk3211.powergrid.collections.ModdedBlocks;
import org.patryk3211.powergrid.electricity.GlobalElectricNetworks;
import org.patryk3211.powergrid.electricity.base.ElectricBehaviour;
import org.patryk3211.powergrid.electricity.sim.ElectricalNetwork;
import org.patryk3211.powergrid.electricity.sim.node.VoltageSourceCoupling;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.Set;

@GameTestHolder(CcPowerGridMcu.MOD_ID)
@PrefixGameTestTemplate(false)
public class McuGameTests {
    private static final String GPIO_PROGRAM = """
            assert(gpio, "no gpio api")
            gpio.write(1, true)              -- GPIO1: output high
            gpio.mode(2, "input_pullup")     -- GPIO2: pulled up, nothing else on it
            gpio.write(3, false)             -- GPIO3: output low
            while true do
              local h = fs.open("status.txt", "w")
              h.write(textutils.serialize({ read4 = gpio.read(4), model = gpio.info().model }))
              h.close()
              os.pullEvent()
            end
            """;

    record Setup(CircuitBoardBlockEntity be, PlacedComponent placed, ItemStack chip, McuType type) {
        /** The board re-bakes (new nodes and wires) when it initializes, so always fetch the current circuit. */
        SocketCircuit circuit() {
            return (SocketCircuit) placed.customData;
        }

        double v(int pin) {
            var c = circuit();
            return c.pins[pin - 1].getVoltage() - c.pins[type.gndPin() - 1].getVoltage();
        }
    }

    private static final BlockPos BOARD = new BlockPos(2, 1, 2);

    private static Setup build(GameTestHelper helper, McuType type, String program) throws IOException {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(BOARD);
        level.setBlockAndUpdate(pos, ModdedBlocks.CIRCUIT_BOARD.getDefaultState());
        var be = (CircuitBoardBlockEntity) level.getBlockEntity(pos);

        var schematic = new CircuitSchematic();
        schematic.placeComponent(new PlacedComponent(ModComponents.SOCKETS.get(type.pinCount), 0, 0, null), 4, 0);
        be.setSchematic(schematic);
        var placed = be.getComponents(SocketComponent.class).iterator().next();

        var chip = new ItemStack(ModItems.CHIPS.get(type).get());
        if (program != null) {
            // "Flash" the chip the same way a disk drive does: through its IMedia mount.
            var mount = (WritableMount) ((MicrocontrollerItem) chip.getItem()).createDataMount(chip, level);
            try (var ch = mount.openFile("startup.lua", Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
                ch.write(ByteBuffer.wrap(program.getBytes(StandardCharsets.UTF_8)));
            }
        }
        McuManager.get(level).insertChip(placed, (SocketComponent) placed.component, chip);
        return new Setup(be, placed, chip, type);
    }

    /**
     * Power Grid traces networks outward from a board's external terminals (its wire connections). This bare
     * test board has none, so seed a network from VCC the same way a wire connection would, and put a supply on it.
     */
    private static boolean powerUp(GameTestHelper helper, Setup s, float volts) {
        var c = s.circuit();
        var vcc = c.pins[s.type().vccPin() - 1];
        if (vcc.getNetwork() != null) return false;
        var behaviour = BlockEntityBehaviour.get(s.be(), ElectricBehaviour.TYPE);
        helper.assertTrue(!behaviour.isPaused(), "board not initialized yet");
        ElectricalNetwork network = GlobalElectricNetworks.getWorldNetworks(helper.getLevel()).newNetwork();
        behaviour.tracedAdd(network, vcc);
        network.addNode(new VoltageSourceCoupling(vcc, c.pins[s.type().gndPin() - 1], 0.01f, volts));
        return true;
    }

    private static String readFile(GameTestHelper helper, ItemStack chip, String path) {
        try {
            var mount = ((MicrocontrollerItem) chip.getItem()).createDataMount(chip, helper.getLevel());
            if (!mount.exists(path)) return null;
            try (var ch = mount.openForRead(path)) {
                var buf = ByteBuffer.allocate((int) ch.size());
                ch.read(buf);
                return new String(buf.array(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static McuDebugPeripheral debugPort(GameTestHelper helper, Setup s) {
        var side = ((SocketComponent) s.placed().component).facing(s.placed(), s.be().getBlockState());
        var peripheral = helper.getLevel().getCapability(PeripheralCapability.get(), s.be().getBlockPos(), side);
        helper.assertTrue(peripheral instanceof McuDebugPeripheral, "no debug peripheral on the arrow face " + side + ": " + peripheral);
        return (McuDebugPeripheral) peripheral;
    }

    private static String screen(McuDebugPeripheral port) throws LuaException {
        @SuppressWarnings("unchecked")
        var lines = (java.util.List<String>) port.getTerminal().get("text");
        return String.join("\n", lines);
    }

    /** Power the chip, flash a program, and check its outputs on the board and its view of the inputs. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void gpioDrivesTheBoard(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, GPIO_PROGRAM);
        var t = s.type();
        helper.succeedWhen(() -> {
            if (powerUp(helper, s, 12f)) {
                // 12 V through 1 kΩ onto GPIO4 (physical pin 5).
                var c = s.circuit();
                c.pins[0].getNetwork().addNode(new VoltageSourceCoupling(c.pins[t.pinOfGpio(4) - 1], c.pins[t.gndPin() - 1], 1000f, 12f));
            }
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING,
                    "chip is not running (state " + s.placed().get(SocketComponent.STATE) + ")");
            var status = readFile(helper, s.chip(), "status.txt");
            helper.assertTrue(status != null, "program has not written status.txt yet");
            helper.assertTrue(status.contains("read4 = true"), "GPIO4 should read high: " + status);
            helper.assertTrue(status.contains("PGM-T8"), "wrong model: " + status);

            double g1 = s.v(t.pinOfGpio(1)), g2 = s.v(t.pinOfGpio(2)), g3 = s.v(t.pinOfGpio(3));
            CcPowerGridMcu.LOGGER.info("GPIO1={} GPIO2={} GPIO3={} VCC={}", g1, g2, g3, s.v(t.vccPin()));
            helper.assertTrue(g1 > 11.5, "GPIO1 should be driven high, is " + g1);
            helper.assertTrue(g2 > 11.0, "GPIO2 should be pulled up, is " + g2);
            helper.assertTrue(Math.abs(g3) < 0.5, "GPIO3 should be driven low, is " + g3);
        });
    }

    /**
     * Logic-level vs industrial outputs: a 9 V relay coil (67.5 ohm, pulls in at 133 mA) on a 12 V board.
     * The T8's 25 ohm pin can't pull it in; the T8W's 1 ohm output can.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void outputStrengthByTier(GameTestHelper helper) throws IOException {
        var weak = build(helper, McuType.T8, "gpio.write(1, true) while true do os.pullEvent() end");
        helper.succeedWhen(() -> {
            if (powerUp(helper, weak, 12f)) {
                var c = weak.circuit();
                var pin = c.pins[weak.type().pinOfGpio(1) - 1];
                pin.getNetwork().addWire(new org.patryk3211.powergrid.electricity.sim.ElectricWire(67.5, pin, c.pins[weak.type().gndPin() - 1]));
            }
            helper.assertTrue(weak.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING, "chip not running");
            double i = weak.v(weak.type().pinOfGpio(1)) / 67.5;
            helper.assertTrue(i > 0.1, "pin not driven yet: " + i);
            CcPowerGridMcu.LOGGER.info("T8 into 67.5 ohm: {} A", i);
            helper.assertTrue(i < 0.133, "a T8 logic pin should not reach the relay's 133 mA, got " + i);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void industrialOutputDrivesRelayCoil(GameTestHelper helper) throws IOException {
        var strong = build(helper, McuType.T8W, "gpio.write(1, true) while true do os.pullEvent() end");
        helper.succeedWhen(() -> {
            if (powerUp(helper, strong, 12f)) {
                var c = strong.circuit();
                var pin = c.pins[strong.type().pinOfGpio(1) - 1];
                pin.getNetwork().addWire(new org.patryk3211.powergrid.electricity.sim.ElectricWire(67.5, pin, c.pins[strong.type().gndPin() - 1]));
            }
            helper.assertTrue(strong.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING, "chip not running");
            double i = strong.v(strong.type().pinOfGpio(1)) / 67.5;
            CcPowerGridMcu.LOGGER.info("T8W into 67.5 ohm: {} A", i);
            helper.assertTrue(i > 0.17, "a T8W output should drive ~175 mA, got " + i);
        });
    }

    /** A shorted industrial output shuts off, reports a fault, and comes back when the program writes it again. */
    @GameTest(template = "empty", timeoutTicks = 200_000)
    public static void overCurrentShutsPinOff(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.S16E, """
                gpio.write(1, true)
                local _, pin = os.pullEvent("gpio_fault")
                print("fault on " .. pin .. " " .. tostring(gpio.isFaulted(pin)))
                while true do os.pullEvent() end
                """);
        var shorted = new boolean[1];
        helper.succeedWhen(() -> {
            if (powerUp(helper, s, 24f)) shorted[0] = false;
            var c = s.circuit();
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING, "chip not running");
            if (!shorted[0]) {
                helper.assertTrue(s.v(s.type().pinOfGpio(1)) > 23, "GPIO1 not high yet");
                var pin = c.pins[s.type().pinOfGpio(1) - 1];
                // 1 ohm to GND: 12 A, way over the S16E's 1 A rating.
                pin.getNetwork().addWire(new org.patryk3211.powergrid.electricity.sim.ElectricWire(1.0, pin, c.pins[s.type().gndPin() - 1]));
                shorted[0] = true;
                helper.fail("shorted");
            }
            helper.assertTrue(c.high[0].getResistance() == SocketCircuit.OPEN, "faulted output still driven");
            try {
                var text = screen(debugPort(helper, s));
                helper.assertTrue(text.contains("fault on 1 true"), "no gpio_fault event:\n" + text);
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /**
     * An S16E DAC output holds its voltage without tripping its overcurrent protection, and doesn't burn
     * current from VCC to GND inside the chip: the supply only sees the chip's own draw.
     */
    @GameTest(template = "empty", timeoutTicks = 200_000)
    public static void dacHasNoShootThrough(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.S16E, """
                for pin = 7, 10 do gpio.analogWrite(pin, 6 + pin) end
                while true do sleep(0.05) for pin = 7, 10 do gpio.analogWrite(pin, 6 + pin) end end
                """);
        var source = new VoltageSourceCoupling[1];
        var start = new long[1];
        helper.succeedWhen(() -> {
            var c = s.circuit();
            var vcc = c.pins[s.type().vccPin() - 1];
            if (vcc.getNetwork() == null) {
                powerUp(helper, s, 24f);
                source[0] = (VoltageSourceCoupling) vcc.getNetwork().getNodes().stream()
                        .filter(n -> n instanceof VoltageSourceCoupling).findFirst().orElseThrow();
            }
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING, "chip not running");
            for (int g = 7; g <= 10; g++) {
                double v = s.v(s.type().pinOfGpio(g));
                helper.assertTrue(Math.abs(v - (6 + g)) < 0.05, "GPIO" + g + " should be at " + (6 + g) + " V, is " + v);
            }
            if (start[0] == 0) start[0] = System.currentTimeMillis();
            helper.assertTrue(System.currentTimeMillis() - start[0] > 1000, "watching for a while");
            for (int g = 7; g <= 10; g++) {
                helper.assertTrue(s.v(s.type().pinOfGpio(g)) > 1, "GPIO" + g + " dropped out (overcurrent trip?)");
            }
            double supplyCurrent = Math.abs(source[0].getCurrent());
            CcPowerGridMcu.LOGGER.info("S16E with 4 DAC outputs draws {} A from VCC", supplyCurrent);
            helper.assertTrue(supplyCurrent < 0.2, "chip draws " + supplyCurrent + " A from VCC with unloaded DAC outputs");
        });
    }

    /**
     * The real examples/crt_draw.lua on an S16E, driving two 40 ohm deflection coils (like the CRT's) from its
     * X/Y/Common DAC pins. Every tick the beam must sit on one of the star's corners: never back at the centre
     * (which is what an output tripping its overcurrent protection looks like).
     */
    @GameTest(template = "empty", timeoutTicks = 200_000)
    public static void crtExampleDrawsCleanly(GameTestHelper helper) throws IOException {
        var script = java.nio.file.Files.readString(java.nio.file.Path.of(System.getProperty("user.dir")).getParent()
                .resolve("examples/crt_draw.lua"));
        var s = build(helper, McuType.S16E, "shell.run(\"crt_draw.lua\", \"star\")");
        var mount = (WritableMount) ((MicrocontrollerItem) s.chip().getItem()).createDataMount(s.chip(), helper.getLevel());
        try (var ch = mount.openFile("crt_draw.lua", Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ch.write(ByteBuffer.wrap(script.getBytes(StandardCharsets.UTF_8)));
        }
        var t = s.type();
        var samples = new java.util.ArrayList<double[]>();
        helper.onEachTick(() -> {
            var c = s.circuit();
            if (c == null || c.pins[0].getNetwork() == null || s.placed().get(SocketComponent.STATE) != SocketComponent.STATE_RUNNING) return;
            double vx = s.v(t.pinOfGpio(7)), vy = s.v(t.pinOfGpio(8)), vc = s.v(t.pinOfGpio(9));
            if (vx == 0 && vy == 0 && vc == 0) return; // script not started yet
            samples.add(new double[]{(vx - vc) / 40 / 0.5, (vy - vc) / 40 / 0.5});
        });
        helper.succeedWhen(() -> {
            var c = s.circuit();
            if (c.pins[0].getNetwork() == null) {
                powerUp(helper, s, 24f);
                var common = c.pins[t.pinOfGpio(9) - 1];
                var network = c.pins[0].getNetwork();
                network.addWire(new org.patryk3211.powergrid.electricity.sim.ElectricWire(40, c.pins[t.pinOfGpio(7) - 1], common));
                network.addWire(new org.patryk3211.powergrid.electricity.sim.ElectricWire(40, c.pins[t.pinOfGpio(8) - 1], common));
            }
            helper.assertTrue(samples.size() > 150, "collecting beam positions: " + samples.size());
            // Skip the first ticks while the script starts and the supply settles.
            var steady = samples.subList(20, samples.size());
            double minR = Double.MAX_VALUE, maxR = 0;
            for (var p : steady) {
                double r = Math.hypot(p[0], p[1]);
                minR = Math.min(minR, r);
                maxR = Math.max(maxR, r);
            }
            CcPowerGridMcu.LOGGER.info("CRT star: {} samples, beam radius {} .. {}", steady.size(), minR, maxR);
            // Star corners are all at the same radius (~0.556 of the screen at 24 V on an S16E).
            helper.assertTrue(minR > 0.5 && maxR < 0.6, "beam left the star's corners: radius " + minR + " .. " + maxR);
        });
    }

    /** The S16's DAC outputs the requested voltage. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void dacOutputsVoltage(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.S16, """
                gpio.analogWrite(7, 5)
                assert(not pcall(gpio.analogWrite, 1, 5), "GPIO1 has no DAC")
                while true do os.pullEvent() end
                """);
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RUNNING, "chip is not running");
            double v = s.v(s.type().pinOfGpio(7));
            CcPowerGridMcu.LOGGER.info("DAC GPIO7={}", v);
            helper.assertTrue(Math.abs(v - 5) < 0.1, "GPIO7 should be at 5 V, is " + v);
        });
    }

    /** The debug port appears on the arrow face only, can flash the chip, reboot it and mirror its screen. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void debugPortFlashesAndShowsConsole(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, null);
        var step = new int[1];
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            var port = debugPort(helper, s);
            try {
                var opposite = helper.getLevel().getCapability(PeripheralCapability.get(), s.be().getBlockPos(), port.side().getOpposite());
                helper.assertTrue(opposite == null, "debug port also on the opposite face");
                if (step[0] == 0) {
                    helper.assertTrue(port.getState().equals("running"), "chip not running yet: " + port.getState());
                    port.write(new ObjectArguments("startup.lua", "print('hello from flash ' .. gpio.count())"));
                    helper.assertTrue(port.list(Optional.empty()).contains("startup.lua"), "file not written");
                    helper.assertTrue(port.reset(), "reset refused");
                    step[0] = 1;
                }
                helper.assertTrue(screen(port).contains("hello from flash 5"), "console does not show the program's output:\n" + screen(port));
                helper.assertTrue(port.getInfo().get("model").equals("PGM-T8"), "wrong info");
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** run() executes code once, instead of startup.lua. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void debugPortRunsCodeOnce(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, "print('startup ran')");
        var step = new int[1];
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            var port = debugPort(helper, s);
            try {
                if (step[0] == 0) {
                    helper.assertTrue(screen(port).contains("startup ran"), "startup.lua did not run at boot");
                    helper.assertTrue(port.run(new ObjectArguments("print('exec says ' .. (1 + 2))")), "run refused");
                    step[0] = 1;
                }
                var text = screen(port);
                helper.assertTrue(text.contains("exec says 3"), "run() code did not run:\n" + text);
                helper.assertTrue(!text.contains("startup ran"), "startup.lua ran as well:\n" + text);
                helper.assertTrue(port.read(".mcuremote/run.lua") == null, "run file not consumed");
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** A real CC computer at the debug face runs the mcuremote program against the chip. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void mcuremoteProgramWorks(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, null);
        var level = helper.getLevel();
        var side = ((SocketComponent) s.placed().component).facing(s.placed(), s.be().getBlockState());
        var computerPos = s.be().getBlockPos().relative(side);
        level.setBlockAndUpdate(computerPos, dan200.computercraft.shared.ModRegistry.Blocks.COMPUTER_NORMAL.get().defaultBlockState());
        var computerBe = (dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity) level.getBlockEntity(computerPos);
        var computer = computerBe.createServerComputer();
        var disk = dan200.computercraft.api.ComputerCraftAPI.createSaveDirMount(level.getServer(), "computer/" + computer.getID(), 1_000_000);
        try (var ch = disk.openFile("startup.lua", Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ch.write(ByteBuffer.wrap("""
                    while not peripheral.find("microcontroller") or peripheral.find("microcontroller").getState() ~= "running" do sleep(0.1) end
                    local log = fs.open("log.txt", "w")
                    local function step(...)
                      local ok = shell.run("mcuremote", ...)
                      log.writeLine(table.concat({ ... }, " ") .. " -> " .. tostring(ok))
                    end
                    local f = fs.open("prog.lua", "w") f.write("print('flashed by mcuremote')") f.close()
                    step("cp", "prog.lua", ":startup.lua")
                    step("info")
                    step("ls")
                    step("cat", ":startup.lua")
                    step("cp", ":startup.lua", "back.lua")
                    step("label", "blinky")
                    step("reset")
                    step("rm", ":missing.lua")
                    log.writeLine("back=" .. tostring(fs.exists("back.lua")))
                    log.writeLine("DONE")
                    log.close()
                    """.getBytes(StandardCharsets.UTF_8)));
        }
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            if (!computer.isOn()) computer.turnOn();
            computer.keepAlive();
            String log;
            try (var ch = disk.exists("log.txt") ? disk.openForRead("log.txt") : null) {
                helper.assertTrue(ch != null, "computer has not written its log yet");
                var buf = ByteBuffer.allocate((int) ch.size());
                ch.read(buf);
                log = new String(buf.array(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            helper.assertTrue(log.contains("DONE"), "computer script not finished:\n" + log);
            CcPowerGridMcu.LOGGER.info("mcuremote log:\n{}", log);
            for (var command : new String[]{"cp prog.lua :startup.lua", "info", "ls", "cat :startup.lua", "cp :startup.lua back.lua", "label blinky", "reset"}) {
                helper.assertTrue(log.contains(command + " -> true"), "'mcuremote " + command + "' failed:\n" + log);
            }
            helper.assertTrue(log.contains("rm :missing.lua -> false") || log.contains("rm :missing.lua -> true"), "rm did not run:\n" + log);
            helper.assertTrue(log.contains("back=true"), "copy back failed:\n" + log);
            try {
                var text = screen(debugPort(helper, s));
                helper.assertTrue(text.contains("flashed by mcuremote"), "chip did not run the flashed program:\n" + text);
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
            helper.assertTrue("blinky".equals(MicrocontrollerItem.getChipLabel(s.chip())), "label did not reach the item");
        });
    }

    /** The mcuremote console is interactive: keystrokes typed on the computer reach the chip's shell. */
    @GameTest(template = "empty", timeoutTicks = 200_000) // the test server ticks much faster than real time
    public static void mcuremoteConsoleIsInteractive(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, null);
        var level = helper.getLevel();
        var side = ((SocketComponent) s.placed().component).facing(s.placed(), s.be().getBlockState());
        var computerPos = s.be().getBlockPos().relative(side);
        level.setBlockAndUpdate(computerPos, dan200.computercraft.shared.ModRegistry.Blocks.COMPUTER_NORMAL.get().defaultBlockState());
        var computerBe = (dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity) level.getBlockEntity(computerPos);
        var computer = computerBe.createServerComputer();
        var disk = dan200.computercraft.api.ComputerCraftAPI.createSaveDirMount(level.getServer(), "computer/" + computer.getID(), 1_000_000);
        try (var ch = disk.openFile("startup.lua", Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ch.write(ByteBuffer.wrap("""
                    while not peripheral.find("microcontroller") or peripheral.find("microcontroller").getState() ~= "running" do sleep(0.1) end
                    sleep(0.5) -- let the chip reach its shell prompt
                    local f = fs.open("ready", "w") f.close()
                    shell.run("mcuremote")
                    """.getBytes(StandardCharsets.UTF_8)));
        }
        var typed = new boolean[1];
        var readyAt = new long[1];
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            if (!computer.isOn()) computer.turnOn();
            computer.keepAlive();
            boolean ready;
            try {
                ready = disk.exists("ready");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            helper.assertTrue(ready, "computer not in mcuremote yet");
            // Give mcuremote a moment (real time: CC runs Lua on its own threads) to open the console, then type.
            if (readyAt[0] == 0) readyAt[0] = System.currentTimeMillis();
            helper.assertTrue(System.currentTimeMillis() - readyAt[0] > 1500, "waiting for the console to open");
            if (!typed[0]) {
                // Type "id" + Enter on the *computer*, as a player would: key and char events, back to back.
                for (char c : "id".toCharArray()) {
                    computer.queueEvent("key", new Object[]{(int) Character.toUpperCase(c), false});
                    computer.queueEvent("char", new Object[]{String.valueOf(c)});
                    computer.queueEvent("key_up", new Object[]{(int) Character.toUpperCase(c)});
                }
                computer.queueEvent("key", new Object[]{257, false}); // keys.enter
                computer.queueEvent("key_up", new Object[]{257});
                typed[0] = true;
            }
            try {
                var text = screen(debugPort(helper, s));
                helper.assertTrue(text.contains("This is computer #"), "typed command did not run on the chip:\n" + text);
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The T8W has a wireless modem on its back. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void t8wHasWirelessModem(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8W, """
                local m = peripheral.wrap("back")
                print("modem=" .. tostring(m and peripheral.getType("back")) .. " wireless=" .. tostring(m and m.isWireless()))
                """);
        helper.succeedWhen(() -> {
            powerUp(helper, s, 12f);
            try {
                var text = screen(debugPort(helper, s));
                helper.assertTrue(text.contains("modem=modem wireless=true"), "no wireless modem:\n" + text);
            } catch (LuaException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** Pulling RST low holds the chip in reset with its pins floating; releasing it reboots the chip. */
    @GameTest(template = "empty", timeoutTicks = 200_000)
    public static void resetPinHoldsAndReboots(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, """
                local n = 0
                if fs.exists("boots") then local h = fs.open("boots", "r") n = tonumber(h.readAll()) h.close() end
                local h = fs.open("boots", "w") h.write(tostring(n + 1)) h.close()
                gpio.write(1, true)
                while true do os.pullEvent() end
                """);
        var t = s.type();
        var rst = new VoltageSourceCoupling[1];
        var step = new int[1];
        helper.succeedWhen(() -> {
            if (powerUp(helper, s, 12f)) {
                // RST tied to GND through 1 Ω: switched "off" later by raising the resistance.
                var c = s.circuit();
                rst[0] = new VoltageSourceCoupling(c.pins[t.rstPin() - 1], c.pins[t.gndPin() - 1], 1e7f, 0f);
                c.pins[0].getNetwork().addNode(rst[0]);
            }
            var boots = readFile(helper, s.chip(), "boots");
            switch (step[0]) {
                case 0 -> {
                    // Running normally: RST floats high on its internal pull-up.
                    helper.assertTrue("1".equals(boots), "chip has not booted once yet: " + boots);
                    helper.assertTrue(s.v(t.rstPin()) > 11, "RST not pulled up: " + s.v(t.rstPin()));
                    helper.assertTrue(s.v(t.pinOfGpio(1)) > 11, "GPIO1 not high");
                    rst[0].setResistance(1f); // press reset
                    step[0] = 1;
                    helper.fail("pressed reset");
                }
                case 1 -> {
                    helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_RESET,
                            "chip not held in reset, state " + s.placed().get(SocketComponent.STATE));
                    helper.assertTrue(s.circuit().high[0].getResistance() == SocketCircuit.OPEN, "GPIO1 still driven in reset");
                    rst[0].setResistance(1e7f); // release reset
                    step[0] = 2;
                    helper.fail("released reset");
                }
                default -> helper.assertTrue("2".equals(boots), "chip did not reboot after reset: " + boots);
            }
        });
    }

    /** Without power the chip must stay off and leave its pins floating. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void unpoweredChipStaysOff(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, GPIO_PROGRAM);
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
        var s = build(helper, McuType.T8, GPIO_PROGRAM);
        helper.succeedWhen(() -> {
            powerUp(helper, s, 50f);
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_BURNT, "chip did not burn");
            helper.assertTrue(MicrocontrollerItem.isBurnt(s.chip()), "item not marked burnt");
        });
    }

    /** Pulling the chip out returns the same item (flash ID intact) and frees the socket. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void chipCanBeRemoved(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, GPIO_PROGRAM);
        helper.runAfterDelay(10, () -> {
            var manager = McuManager.get(helper.getLevel());
            var removed = manager.removeChip(s.placed(), (SocketComponent) s.placed().component);
            helper.assertTrue(!removed.isEmpty() && removed.is(ModItems.CHIPS.get(McuType.T8).get()), "did not get the chip back");
            helper.assertTrue(removed.has(dan200.computercraft.shared.ModRegistry.DataComponents.COMPUTER_ID.get()), "computer id lost");
            helper.assertTrue(!manager.hasChip(s.placed()), "socket still occupied");
            helper.assertTrue(s.placed().get(SocketComponent.STATE) == SocketComponent.STATE_EMPTY, "display state not reset");
            helper.succeed();
        });
    }

    /** A chip from 0.4.0 (ID in ccpowergridmcu:flash_id) keeps its ID, now in computercraft:computer_id. */
    @SuppressWarnings("deprecation")
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void legacyFlashIdIsMigrated(GameTestHelper helper) {
        var chip = new ItemStack(ModItems.CHIPS.get(McuType.T8).get());
        chip.set(ModDataComponents.LEGACY_FLASH_ID.get(), 42);
        helper.assertTrue(Integer.valueOf(42).equals(MicrocontrollerItem.getComputerId(chip)), "id not migrated");
        helper.assertTrue(!chip.has(ModDataComponents.LEGACY_FLASH_ID.get()), "legacy component not removed");
        var id = chip.get(dan200.computercraft.shared.ModRegistry.DataComponents.COMPUTER_ID.get());
        helper.assertTrue(id != null && id.id() == 42, "computercraft:computer_id not set");
        helper.succeed();
    }

    /** Breaking the board drops the chip. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void breakingBoardDropsChip(GameTestHelper helper) throws IOException {
        var s = build(helper, McuType.T8, GPIO_PROGRAM);
        helper.runAfterDelay(5, () -> helper.getLevel().removeBlock(s.be().getBlockPos(), false));
        helper.succeedWhen(() -> helper.assertItemEntityPresent(ModItems.CHIPS.get(McuType.T8).get(), BOARD, 2));
    }
}
