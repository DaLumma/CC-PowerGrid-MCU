package net.dalumma.ccpowergridmcu.runtime;

import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.chip.MicrocontrollerItem;
import net.dalumma.ccpowergridmcu.socket.SocketComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlockEntity;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the running microcontrollers of one dimension.
 * <p>
 * Sockets call {@link #tickSocket} every tick while their circuit board is loaded. A runtime that stops being
 * ticked (board broken, chunk unloaded) is shut down after a short timeout, and a stored chip whose socket no
 * longer exists is dropped as an item.
 */
public final class McuManager {
    private static final Map<ServerLevel, McuManager> MANAGERS = new WeakHashMap<>();

    /** Ticks without a socket tick after which a runtime is shut down. */
    private static final int TIMEOUT = 20;
    /** Interval of the orphaned-chip scan. */
    private static final int SCAN_INTERVAL = 40;

    /** A socket on a board, with its chip's runtime if one is plugged in. */
    public record Socket(PlacedComponent placed, SocketComponent component, @Nullable McuRuntime runtime) {
    }

    private record SeenSocket(Direction facing, long lastSeen) {
    }

    private final ServerLevel level;
    private final ChipStorage storage;
    private final Map<SocketKey, McuRuntime> runtimes = new HashMap<>();
    /** Every socket ticked recently, with the board face its debug port is on. */
    private final Map<SocketKey, SeenSocket> sockets = new HashMap<>();
    private final Map<SocketKey, McuRuntime.State> reportedStates = new HashMap<>();
    private final Set<McuDebugPeripheral> peripherals = ConcurrentHashMap.newKeySet();
    /** Chips that looked orphaned on the last scan; dropped if they still are on the next one. */
    private Set<SocketKey> suspects = new HashSet<>();

    private McuManager(ServerLevel level) {
        this.level = level;
        this.storage = ChipStorage.get(level);
    }

    public static McuManager get(ServerLevel level) {
        synchronized (MANAGERS) {
            return MANAGERS.computeIfAbsent(level, McuManager::new);
        }
    }

    public static void closeAll() {
        synchronized (MANAGERS) {
            for (var manager : MANAGERS.values()) {
                manager.runtimes.values().forEach(McuRuntime::close);
                manager.runtimes.clear();
            }
            MANAGERS.clear();
        }
    }

    public static void tickAll(ServerLevel level) {
        McuManager manager;
        synchronized (MANAGERS) {
            manager = MANAGERS.get(level);
        }
        if (manager != null) manager.tick();
    }

    private static SocketKey key(PlacedComponent placed) {
        return new SocketKey(placed.getPos(), placed.getUUID());
    }

    public boolean hasChip(PlacedComponent placed) {
        return storage.has(key(placed));
    }

    public void insertChip(PlacedComponent placed, SocketComponent socket, ItemStack chip) {
        storage.put(key(placed), chip);
        tickSocket(placed, socket);
    }

    public ItemStack removeChip(PlacedComponent placed, SocketComponent socket) {
        var key = key(placed);
        var runtime = runtimes.remove(key);
        if (runtime != null) runtime.close();
        McuRuntime.release(placed);
        var stack = storage.remove(key);
        updateDisplay(placed, SocketComponent.STATE_EMPTY, 0);
        return stack;
    }

    public void tickSocket(PlacedComponent placed, SocketComponent socket) {
        var key = key(placed);

        // Keep the board's peripheral capability in step with where the socket's debug port points.
        var facing = socket.facing(placed, level.getBlockState(key.pos()));
        var seen = sockets.put(key, new SeenSocket(facing, level.getGameTime()));
        if (seen == null || seen.facing() != facing) level.invalidateCapabilities(key.pos());

        var stack = storage.get(key);
        if (stack.isEmpty() || !(stack.getItem() instanceof MicrocontrollerItem chip)) {
            var runtime = runtimes.remove(key);
            if (runtime != null) {
                runtime.close();
                McuRuntime.release(placed);
            }
            updateDisplay(placed, SocketComponent.STATE_EMPTY, 0);
            return;
        }

        var runtime = runtimes.get(key);
        if (runtime == null || runtime.stack() != stack) {
            if (runtime != null) runtime.close();
            runtime = new McuRuntime(level, key, chip.getType(), stack, placed.getExactPos());
            runtimes.put(key, runtime);
        }
        runtime.lastSeen = level.getGameTime();
        if (runtime.tick(placed)) storage.setDirty();

        int state = switch (runtime.state()) {
            case BURNT -> SocketComponent.STATE_BURNT;
            case RUNNING -> SocketComponent.STATE_RUNNING;
            case UNPOWERED -> SocketComponent.STATE_UNPOWERED;
            case RESET -> SocketComponent.STATE_RESET;
            case HALTED -> SocketComponent.STATE_IDLE;
        };
        updateDisplay(placed, state, chip.getType().ordinal() + 1);
    }

    private void updateDisplay(PlacedComponent placed, int state, int chip) {
        boolean changed = false;
        if (placed.get(SocketComponent.STATE) != state) {
            placed.set(SocketComponent.STATE, state);
            placed.notifyClients(SocketComponent.STATE);
            changed = true;
        }
        if (placed.get(SocketComponent.CHIP) != chip) {
            placed.set(SocketComponent.CHIP, chip);
            placed.notifyClients(SocketComponent.CHIP);
            changed = true;
        }
        if (changed && level.getBlockEntity(placed.getPos()) instanceof CircuitBoardBlockEntity be) be.setChanged();
    }

    // ---- Debug port ----

    /** Find the socket on the board at {@code pos} whose debug port is on face {@code side}. */
    @Nullable
    public Socket findSocket(BlockPos pos, Direction side) {
        if (!(level.getBlockEntity(pos) instanceof CircuitBoardBlockEntity be)) return null;
        var state = be.getBlockState();
        for (var placed : be.getComponents(SocketComponent.class)) {
            var socket = (SocketComponent) placed.component;
            if (socket.facing(placed, state) == side) return new Socket(placed, socket, runtimes.get(key(placed)));
        }
        return null;
    }

    void peripheralAttached(McuDebugPeripheral peripheral) {
        peripherals.add(peripheral);
    }

    /** Refresh the chip that each attached debug port talks to. */
    private void refreshPeripherals() {
        for (var peripheral : peripherals) {
            var socket = findSocket(peripheral.pos, peripheral.side);
            peripheral.socketPresent = socket != null;
            peripheral.current = socket == null ? null : socket.runtime();
        }
    }

    void peripheralDetached(McuDebugPeripheral peripheral) {
        peripherals.remove(peripheral);
    }

    /** Forward terminal and state changes of chips to the computers attached to their debug ports. */
    private void notifyPeripherals() {
        var terminalChanged = new HashSet<SocketKey>();
        for (var runtime : runtimes.values()) {
            if (runtime.computer.pollTerminalChanged()) terminalChanged.add(runtime.key);
        }
        var stateChanged = new HashMap<SocketKey, McuRuntime.State>();
        for (var runtime : runtimes.values()) {
            var state = runtime.state();
            if (reportedStates.put(runtime.key, state) != state) stateChanged.put(runtime.key, state);
        }
        reportedStates.keySet().retainAll(runtimes.keySet());
        if (peripherals.isEmpty()) return;

        for (var peripheral : peripherals) {
            var socket = findSocket(peripheral.pos, peripheral.side);
            if (socket == null || socket.runtime() == null) continue;
            var key = socket.runtime().key;
            if (terminalChanged.contains(key)) peripheral.queue("mcu_terminal");
            var state = stateChanged.get(key);
            if (state != null) peripheral.queue("mcu_state", state.luaName());
        }
    }

    private void tick() {
        long now = level.getGameTime();
        var it = runtimes.values().iterator();
        while (it.hasNext()) {
            var runtime = it.next();
            if (now - runtime.lastSeen > TIMEOUT) {
                runtime.close();
                it.remove();
            }
        }
        var socketIt = sockets.entrySet().iterator();
        while (socketIt.hasNext()) {
            var entry = socketIt.next();
            if (now - entry.getValue().lastSeen() > TIMEOUT) {
                socketIt.remove();
                if (level.isLoaded(entry.getKey().pos())) level.invalidateCapabilities(entry.getKey().pos());
            }
        }

        refreshPeripherals();
        notifyPeripherals();
        if (now % SCAN_INTERVAL == 0) scanOrphans();
    }

    /** Drop chips whose socket was removed (board broken, schematic replaced, ...). */
    private void scanOrphans() {
        var newSuspects = new HashSet<SocketKey>();
        for (var key : Set.copyOf(storage.all().keySet())) {
            if (!level.isLoaded(key.pos()) || !level.shouldTickBlocksAt(key.pos())) continue;
            if (socketExists(key)) continue;
            if (suspects.contains(key)) {
                var runtime = runtimes.remove(key);
                if (runtime != null) runtime.close();
                var stack = storage.remove(key);
                CcPowerGridMcu.LOGGER.debug("Dropping chip of removed socket at {}", key.pos());
                Containers.dropItemStack(level, key.pos().getX() + 0.5, key.pos().getY() + 0.5, key.pos().getZ() + 0.5, stack);
            } else {
                newSuspects.add(key);
            }
        }
        suspects = newSuspects;
    }

    private boolean socketExists(SocketKey key) {
        if (!(level.getBlockEntity(key.pos()) instanceof CircuitBoardBlockEntity be)) return false;
        return be.getComponentsStream().anyMatch(p -> p.component instanceof SocketComponent && p.getUUID().equals(key.component()));
    }
}
