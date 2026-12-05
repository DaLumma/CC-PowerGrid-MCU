package net.dalumma.ccpowergridmcu.socket;

import com.google.common.collect.ImmutableCollection;
import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.chip.MicrocontrollerItem;
import net.dalumma.ccpowergridmcu.runtime.McuManager;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlock;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlockEntity;
import org.patryk3211.powergrid.circuits.circuitboard.ComponentCircuitBuilder;
import org.patryk3211.powergrid.circuits.components.IComponentGoggleInformation;
import org.patryk3211.powergrid.circuits.components.IInteractableComponent;
import org.patryk3211.powergrid.circuits.components.OrientableComponent;
import org.patryk3211.powergrid.circuits.components.properties.ComponentProperty;
import org.patryk3211.powergrid.circuits.components.properties.IntProperty;
import org.patryk3211.powergrid.circuits.components.properties.Orientation;
import org.patryk3211.powergrid.circuits.schematic.ComponentFootprint;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;
import org.patryk3211.powergrid.circuits.thermal.ThermalBuilder;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.node.CurrentSourceWire;
import org.patryk3211.powergrid.electricity.sim.node.FloatingNode;

import java.util.Collection;
import java.util.List;

/**
 * A DIP socket placed on a circuit board. Microcontrollers are plugged in and pulled out on the finished board.
 * <p>
 * The arrow (shown in the Circuit Design Table, rotate the socket to turn it) points at the board face where the
 * socket's debug port is: a computer touching that face sees a {@code microcontroller} peripheral.
 * <p>
 * The chip itself is not stored in the schematic (so it can't be copied along with a schematic, or edited by the
 * client): it lives in {@link net.dalumma.ccpowergridmcu.runtime.ChipStorage}. The schematic only carries a display state.
 */
public class SocketComponent extends OrientableComponent implements IInteractableComponent, IComponentGoggleInformation {
    public static final int STATE_EMPTY = 0;
    public static final int STATE_IDLE = 1;
    public static final int STATE_RUNNING = 2;
    public static final int STATE_BURNT = 3;
    public static final int STATE_UNPOWERED = 4;
    public static final int STATE_RESET = 5;

    /** Display-only state; the server corrects it every tick. */
    public static final IntProperty STATE = new IntProperty(CcPowerGridMcu.MOD_ID, "socket_state", STATE_EMPTY, 0, 5).hidden().unsafe().cast();
    /** Display-only: which chip is plugged in (index into {@link McuType#values()} + 1). */
    public static final IntProperty CHIP = new IntProperty(CcPowerGridMcu.MOD_ID, "socket_chip", 0, 0, 16).hidden().unsafe().cast();

    /** The debug-port arrow of the unrotated footprint: towards pin 1's end of the socket. */
    private static final Orientation BASE_ARROW = Orientation.UP;

    public final int pins;
    /** Pin layout of this package (shared by every chip in it). */
    public final McuType layout;

    public SocketComponent(ComponentFootprint footprint, int pins) {
        super(footprint);
        this.pins = pins;
        this.layout = McuType.basePart(pins);
    }

    /**
     * DIP footprint: two rows of pads, 3 cells apart. Pin 1 is the top-left pad, numbering runs down the left
     * side and back up the right side.
     */
    public static ComponentFootprint buildFootprint(int pins) {
        var type = McuType.basePart(pins);
        int half = pins / 2;
        var b = new ComponentFootprint.Builder(4, half);
        for (int pin = 1; pin <= pins; pin++) {
            int x, y;
            if (pin <= half) {
                x = 0;
                y = pin - 1;
            } else {
                x = 3;
                y = pins - pin;
            }
            String name, shortName;
            if (pin == type.rstPin()) {
                name = "Pin " + pin + ": RST (active low)";
                shortName = "R";
            } else if (pin == type.gndPin()) {
                name = "Pin " + pin + ": GND";
                shortName = "G";
            } else if (pin == type.vccPin()) {
                name = "Pin " + pin + ": VCC";
                shortName = "V";
            } else {
                int gpio = type.gpioOfPin(pin);
                name = "Pin " + pin + ": GPIO " + gpio;
                shortName = Integer.toString(gpio);
            }
            b.addPad(x, y, pin - 1, Component.literal(name), Component.literal(shortName));
        }
        return b.withItem().withOutline().withArrow(BASE_ARROW).build();
    }

    /** The board face that this socket's debug port is on. */
    public Direction facing(PlacedComponent placed, BlockState boardState) {
        return CircuitBoardBlock.getDirection(boardState, BASE_ARROW.rotate(placed.get(ORIENTATION)));
    }

    public boolean accepts(McuType chip) {
        return chip.pinCount == pins;
    }

    @Override
    protected void addProperties(ImmutableCollection.Builder<ComponentProperty<?>> properties) {
        super.addProperties(properties);
        properties.add(STATE, CHIP, LABEL);
    }

    @Override
    public void bake(@NotNull PlacedComponent placed, @NotNull ComponentCircuitBuilder builder, @NotNull ThermalBuilder.IEmitter thermals) {
        var nodes = new FloatingNode[pins];
        for (int i = 0; i < pins; i++) nodes[i] = builder.terminalNode(i);
        var vcc = nodes[layout.vccPin() - 1];
        var gnd = nodes[layout.gndPin() - 1];

        var supply = builder.connect((float) SocketCircuit.OPEN, vcc, gnd);
        placed.add(supply);
        var resetPullUp = builder.connect((float) SocketCircuit.OPEN, nodes[layout.rstPin() - 1], vcc);
        placed.add(resetPullUp);
        var high = new ElectricWire[layout.gpioCount];
        var low = new ElectricWire[layout.gpioCount];
        var dac = new CurrentSourceWire[layout.gpioCount];
        for (int g = 1; g <= layout.gpioCount; g++) {
            var pin = nodes[layout.pinOfGpio(g) - 1];
            high[g - 1] = builder.connect((float) SocketCircuit.OPEN, pin, vcc);
            low[g - 1] = builder.connect((float) SocketCircuit.OPEN, pin, gnd);
            placed.add(high[g - 1]);
            placed.add(low[g - 1]);
            if (layout.hasDac(g)) {
                dac[g - 1] = new CurrentSourceWire(pin, gnd, SocketCircuit.OPEN_CONDUCTANCE);
                builder.add(dac[g - 1]);
                placed.add(dac[g - 1]);
            }
        }
        placed.customData = new SocketCircuit(nodes, supply, resetPullUp, high, low, dac);
    }

    @Override
    public boolean tick(@NotNull PlacedComponent placed) {
        if (placed.getWorld() instanceof ServerLevel level) {
            McuManager.get(level).tickSocket(placed, this);
        }
        return true;
    }

    @Override
    public void stateUpdated(@NotNull PlacedComponent placed) {
        super.stateUpdated(placed);
        placed.onClientWorld(() -> world -> modelChanged(placed.getPos()));
    }

    // ---- Interaction: insert and remove chips only ----

    @Override
    public VoxelShape getShape(@NotNull PlacedComponent placed) {
        return IInteractableComponent.extrudedFootprint(placed, 2.5f / 16f);
    }

    @Override
    public InteractionResult use(CircuitBoardBlockEntity be, PlacedComponent placed, Player player) {
        var stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        boolean hasChip = placed.get(STATE) != STATE_EMPTY;
        boolean removing = stack.isEmpty() && player.isShiftKeyDown();

        if (!(be.getLevel() instanceof ServerLevel level)) {
            // Client: predict whether the server will do something, so the hand swings.
            if (stack.getItem() instanceof MicrocontrollerItem) return hasChip ? InteractionResult.FAIL : InteractionResult.SUCCESS;
            return removing && hasChip ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }

        var manager = McuManager.get(level);
        if (stack.getItem() instanceof MicrocontrollerItem chip) {
            if (manager.hasChip(placed)) {
                player.displayClientMessage(Component.translatable("ccpowergridmcu.message.socket_occupied").withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            if (!accepts(chip.getType())) {
                player.displayClientMessage(Component.translatable("ccpowergridmcu.message.wrong_socket",
                        chip.getType().model, chip.getType().pinCount, pins).withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
            var inserted = player.isCreative() ? stack.copyWithCount(1) : stack.split(1);
            manager.insertChip(placed, this, inserted);
            level.playSound(null, be.getBlockPos(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.6f, 1.6f);
            be.setChanged();
            return InteractionResult.SUCCESS;
        }

        if (removing && manager.hasChip(placed)) {
            var removed = manager.removeChip(placed, this);
            if (!removed.isEmpty() && !player.getInventory().add(removed)) player.drop(removed, false);
            level.playSound(null, be.getBlockPos(), SoundEvents.STONE_BUTTON_CLICK_OFF, SoundSource.BLOCKS, 0.6f, 1.2f);
            be.setChanged();
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    // ---- Display ----

    @Override
    public boolean addToGoggleTooltip(PlacedComponent placed, List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(Component.translatable("ccpowergridmcu.goggles.socket", pins)).withStyle(ChatFormatting.WHITE));
        int state = placed.get(STATE);
        int chip = placed.get(CHIP);
        if (state == STATE_EMPTY || chip <= 0 || chip > McuType.values().length) {
            tooltip.add(indent(Component.translatable("ccpowergridmcu.goggles.empty").withStyle(ChatFormatting.GRAY)));
            return true;
        }
        var chipType = McuType.values()[chip - 1];
        tooltip.add(indent(Component.literal(chipType.model).withStyle(ChatFormatting.AQUA)));
        var status = switch (state) {
            case STATE_RUNNING -> Component.translatable("ccpowergridmcu.goggles.running").withStyle(ChatFormatting.GREEN);
            case STATE_BURNT -> Component.translatable("ccpowergridmcu.goggles.burnt").withStyle(ChatFormatting.RED);
            case STATE_UNPOWERED -> Component.translatable("ccpowergridmcu.goggles.unpowered", chipType.minVoltage).withStyle(ChatFormatting.GOLD);
            case STATE_RESET -> Component.translatable("ccpowergridmcu.goggles.reset").withStyle(ChatFormatting.GOLD);
            default -> Component.translatable("ccpowergridmcu.goggles.idle").withStyle(ChatFormatting.GRAY);
        };
        tooltip.add(indent(status));
        if (isPlayerSneaking) {
            tooltip.add(indent(Component.translatable("ccpowergridmcu.goggles.hint").withStyle(ChatFormatting.DARK_GRAY)));
        }
        return true;
    }

    private static Component indent(Component c) {
        return Component.literal("    ").append(c);
    }

    private String baseModel() {
        return "dip" + pins + "_socket";
    }

    @Override
    public @NotNull ResourceLocation getModelId(@NotNull PlacedComponent placed) {
        return switch (placed.get(STATE)) {
            case STATE_EMPTY -> CcPowerGridMcu.asResource(baseModel());
            case STATE_BURNT -> CcPowerGridMcu.asResource(baseModel() + "_burnt");
            case STATE_RUNNING -> CcPowerGridMcu.asResource(baseModel() + "_running");
            default -> CcPowerGridMcu.asResource(baseModel() + "_chip");
        };
    }

    @Override
    public @NotNull Collection<ResourceLocation> requestedModels() {
        return List.of(
                CcPowerGridMcu.asResource(baseModel()),
                CcPowerGridMcu.asResource(baseModel() + "_chip"),
                CcPowerGridMcu.asResource(baseModel() + "_running"),
                CcPowerGridMcu.asResource(baseModel() + "_burnt"));
    }
}
