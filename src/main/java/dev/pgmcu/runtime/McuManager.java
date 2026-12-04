package dev.pgmcu.runtime;

import dan200.computercraft.shared.ModRegistry;
import dan200.computercraft.shared.computer.inventory.ComputerMenuWithoutInventory;
import dan200.computercraft.shared.network.container.ComputerContainerData;
import dan200.computercraft.shared.platform.PlatformHelper;
import dev.pgmcu.PgMcu;
import dev.pgmcu.socket.SocketComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import org.patryk3211.powergrid.circuits.circuitboard.CircuitBoardBlockEntity;
import org.patryk3211.powergrid.circuits.schematic.PlacedComponent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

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

    private final ServerLevel level;
    private final ChipStorage storage;
    private final Map<SocketKey, McuRuntime> runtimes = new HashMap<>();
    /** Chips that looked orphaned on the last scan; dropped if they still are on the next one. */
    private Set<SocketKey> suspects = new HashSet<>();

    private McuManager(ServerLevel level) {
        this.level = level;
        this.storage = ChipStorage.get(level);
    }

    public static McuManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, McuManager::new);
    }

    public static void closeAll() {
        for (var manager : MANAGERS.values()) {
            manager.runtimes.values().forEach(McuRuntime::close);
            manager.runtimes.clear();
        }
        MANAGERS.clear();
    }

    public static void tickAll(ServerLevel level) {
        var manager = MANAGERS.get(level);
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
        var stack = storage.get(key);
        if (stack.isEmpty()) {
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
            runtime = new McuRuntime(level, key, socket.type, stack, placed.getExactPos());
            runtimes.put(key, runtime);
        }
        runtime.lastSeen = level.getGameTime();
        if (runtime.tick(placed)) storage.setDirty();

        int state;
        if (runtime.isBurnt()) state = SocketComponent.STATE_BURNT;
        else if (runtime.isRunning()) state = SocketComponent.STATE_RUNNING;
        else if (!runtime.isPowered()) state = SocketComponent.STATE_UNPOWERED;
        else state = SocketComponent.STATE_IDLE;
        updateDisplay(placed, state, socket.type.ordinal() + 1);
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

    public void openConsole(ServerPlayer player, PlacedComponent placed, SocketComponent socket) {
        var key = key(placed);
        var runtime = runtimes.get(key);
        if (runtime == null) return;
        var computer = runtime.computer;
        var center = placed.getExactPos();
        PlatformHelper.get().openMenu(player, runtime.stack().getHoverName(),
                (id, inventory, entity) -> new ComputerMenuWithoutInventory(ModRegistry.Menus.COMPUTER.get(), id, inventory,
                        p -> runtimes.get(key) == runtime && p.distanceToSqr(center) < 64, computer),
                new ComputerContainerData(computer, runtime.stack()));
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

        if (now % SCAN_INTERVAL == 0) scanOrphans();
    }

    /** Drop chips whose socket was removed (board broken, schematic replaced, ...). */
    private void scanOrphans() {
        var newSuspects = new HashSet<SocketKey>();
        for (var key : Set.copyOf(storage.all().keySet())) {
            if (!level.isLoaded(key.pos()) || !level.shouldTickBlocksAt(key.pos())) continue;
            if (socketExists(key.pos(), key)) continue;
            if (suspects.contains(key)) {
                var runtime = runtimes.remove(key);
                if (runtime != null) runtime.close();
                var stack = storage.remove(key);
                PgMcu.LOGGER.debug("Dropping chip of removed socket at {}", key.pos());
                Containers.dropItemStack(level, key.pos().getX() + 0.5, key.pos().getY() + 0.5, key.pos().getZ() + 0.5, stack);
            } else {
                newSuspects.add(key);
            }
        }
        suspects = newSuspects;
    }

    private boolean socketExists(BlockPos pos, SocketKey key) {
        if (!(level.getBlockEntity(pos) instanceof CircuitBoardBlockEntity be)) return false;
        return be.getComponentsStream().anyMatch(p -> p.component instanceof SocketComponent && p.getUUID().equals(key.component()));
    }
}
