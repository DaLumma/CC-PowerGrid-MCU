package net.dalumma.ccpowergridmcu.runtime;

import dan200.computercraft.core.terminal.Terminal;
import dan200.computercraft.shared.computer.core.ServerComputer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The headless computer inside a microcontroller. Its terminal is never shown in a GUI; the debug peripheral
 * mirrors it to an adjacent computer instead.
 */
final class McuComputer extends ServerComputer {
    private static final Field TERMINAL;

    static {
        try {
            TERMINAL = ServerComputer.class.getDeclaredField("terminal");
            TERMINAL.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsupported CC: Tweaked version: cannot access the computer terminal", e);
        }
    }

    private final AtomicBoolean terminalDirty = new AtomicBoolean(true);

    McuComputer(ServerLevel level, BlockPos position, Properties properties) {
        super(level, position, properties);
    }

    @Override
    protected void onTerminalChanged() {
        super.onTerminalChanged();
        terminalDirty.set(true);
    }

    /** Whether the terminal changed since the last call. */
    boolean pollTerminalChanged() {
        return terminalDirty.getAndSet(false);
    }

    Terminal terminal() {
        try {
            return (Terminal) TERMINAL.get(this);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
