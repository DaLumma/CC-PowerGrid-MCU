package net.dalumma.ccpowergridmcu.runtime;

import dan200.computercraft.api.filesystem.WritableMount;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IPeripheral;
import net.dalumma.ccpowergridmcu.lua.GpioApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The debug port of a microcontroller socket, exposed on the circuit board face that the socket's arrow points at.
 * Peripheral type {@code "microcontroller"}; the {@code mcuremote} program is a front-end for it.
 * <p>
 * Events queued on attached computers: {@code "mcu_terminal", side} when the chip's terminal changes, and
 * {@code "mcu_state", side, state} when the chip starts, halts, loses power or burns out.
 */
public final class McuDebugPeripheral implements IPeripheral {
    public static final String TYPE = "microcontroller";

    final ServerLevel level;
    final BlockPos pos;
    final Direction side;

    public Direction side() {
        return side;
    }
    final Set<IComputerAccess> computers = new CopyOnWriteArraySet<>();

    /**
     * The chip behind this port, refreshed by the server every tick. The console methods use it so they can run
     * straight on the computer thread: a main-thread call makes the caller wait a tick, and CC drops the events
     * (keystrokes!) that arrive meanwhile.
     */
    volatile @Nullable McuRuntime current;
    volatile boolean socketPresent = true;

    public McuDebugPeripheral(ServerLevel level, BlockPos pos, Direction side) {
        this.level = level;
        this.pos = pos.immutable();
        this.side = side;
    }

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof McuDebugPeripheral o && o.level == level && o.pos.equals(pos) && o.side == side;
    }

    @Override
    public void attach(IComputerAccess computer) {
        computers.add(computer);
        McuManager.get(level).peripheralAttached(this);
    }

    @Override
    public void detach(IComputerAccess computer) {
        computers.remove(computer);
        if (computers.isEmpty()) McuManager.get(level).peripheralDetached(this);
    }

    void queue(String event, Object... args) {
        for (var computer : computers) {
            var full = new Object[args.length + 1];
            full[0] = computer.getAttachmentName();
            System.arraycopy(args, 0, full, 1, args.length);
            computer.queueEvent(event, full);
        }
    }

    /** The chip, for methods that run on the computer thread. */
    private McuRuntime cachedRuntime() throws LuaException {
        // On the server thread (or before the first refresh) we can simply look it up.
        if (level.getServer().isSameThread()) return runtime();
        if (!socketPresent) throw new LuaException("No microcontroller socket points at this side any more");
        var runtime = current;
        if (runtime == null) throw new LuaException("No microcontroller in the socket");
        return runtime;
    }

    private McuManager.Socket socket() throws LuaException {
        var socket = McuManager.get(level).findSocket(pos, side);
        if (socket == null) throw new LuaException("No microcontroller socket points at this side any more");
        return socket;
    }

    private McuRuntime runtime() throws LuaException {
        var runtime = socket().runtime();
        if (runtime == null) throw new LuaException("No microcontroller in the socket");
        return runtime;
    }

    // ---- Status ----

    /**
     * @return Whether a chip is plugged into the socket.
     */
    @LuaFunction(mainThread = true)
    public final boolean hasChip() throws LuaException {
        return socket().runtime() != null;
    }

    /**
     * @return {@code "empty"}, {@code "unpowered"}, {@code "reset"} (RST held low), {@code "halted"}, {@code "running"} or {@code "burnt"}.
     */
    @LuaFunction
    public final String getState() throws LuaException {
        if (level.getServer().isSameThread()) {
            var runtime = socket().runtime();
            return runtime == null ? "empty" : runtime.state().luaName();
        }
        if (!socketPresent) throw new LuaException("No microcontroller socket points at this side any more");
        var runtime = current;
        return runtime == null ? "empty" : runtime.state().luaName();
    }

    /**
     * @return The chip's model and features (like {@code gpio.info()}), plus {@code id}, {@code label},
     * {@code state} and {@code supply}.
     */
    @LuaFunction(mainThread = true)
    public final Map<String, Object> getInfo() throws LuaException {
        var runtime = runtime();
        var info = GpioApi.describe(runtime.type);
        info.put("id", runtime.id());
        var label = runtime.computer.getLabel();
        if (label != null) info.put("label", label);
        info.put("state", runtime.state().luaName());
        info.put("supply", runtime.supply());
        return info;
    }

    /** @return The chip's computer ID. */
    @LuaFunction(mainThread = true)
    public final int getID() throws LuaException {
        return runtime().id();
    }

    /** @return The chip's label, or nil. */
    @LuaFunction(mainThread = true)
    public final @Nullable String getLabel() throws LuaException {
        return runtime().computer.getLabel();
    }

    /** Set or clear the chip's label (and item name). */
    @LuaFunction(mainThread = true)
    public final void setLabel(java.util.Optional<String> label) throws LuaException {
        runtime().computer.setLabel(label.filter(s -> !s.isEmpty()).orElse(null));
    }

    /** @return The chip's supply voltage. */
    @LuaFunction(mainThread = true)
    public final double getSupply() throws LuaException {
        return runtime().supply();
    }

    // ---- Control ----

    /** Reboot the chip (or start it if halted). @return false if it has no power. */
    @LuaFunction(mainThread = true)
    public final boolean reset() throws LuaException {
        return runtime().reset();
    }

    /** Stop the chip until start() or reset(). */
    @LuaFunction(mainThread = true)
    public final void halt() throws LuaException {
        runtime().halt();
    }

    /** Start a halted chip. @return false if it has no power. */
    @LuaFunction(mainThread = true)
    public final boolean start() throws LuaException {
        return runtime().start();
    }

    /** Send a terminate event (Ctrl+T) to the running program. */
    @LuaFunction
    public final void terminate() throws LuaException {
        cachedRuntime().computer.queueEvent("terminate");
    }

    /**
     * Reboot the chip and run the given code instead of startup.lua, once. Afterwards the chip stays at its shell
     * prompt. @return false if it has no power.
     */
    @LuaFunction(mainThread = true)
    public final boolean run(IArguments args) throws LuaException {
        var code = args.getBytes(0);
        try {
            return runtime().run(StandardCharsets.ISO_8859_1.decode(code).toString());
        } catch (IOException e) {
            throw new LuaException("Cannot write to the chip: " + e.getMessage());
        }
    }

    // ---- Console ----

    /**
     * @return The chip's screen: {@code width}, {@code height}, {@code cursorX}, {@code cursorY},
     * {@code cursorBlink}, and per line {@code text}, {@code textColour} and {@code backgroundColour}
     * (blit strings, ready for {@code term.blit}).
     */
    @LuaFunction
    public final Map<String, Object> getTerminal() throws LuaException {
        var terminal = cachedRuntime().computer.terminal();
        var result = new HashMap<String, Object>();
        synchronized (terminal) {
            int height = terminal.getHeight();
            var text = new ArrayList<String>(height);
            var fg = new ArrayList<String>(height);
            var bg = new ArrayList<String>(height);
            for (int y = 0; y < height; y++) {
                text.add(terminal.getLine(y).toString());
                fg.add(terminal.getTextColourLine(y).toString());
                bg.add(terminal.getBackgroundColourLine(y).toString());
            }
            result.put("width", terminal.getWidth());
            result.put("height", height);
            result.put("cursorX", terminal.getCursorX() + 1);
            result.put("cursorY", terminal.getCursorY() + 1);
            result.put("cursorBlink", terminal.getCursorBlink());
            result.put("text", text);
            result.put("textColour", fg);
            result.put("backgroundColour", bg);
        }
        return result;
    }

    /** Press a key on the chip (a {@code keys.*} code). */
    @LuaFunction
    public final void keyDown(int key, java.util.Optional<Boolean> repeat) throws LuaException {
        var input = cachedRuntime().input;
        synchronized (input) {
            input.keyDown(key, repeat.orElse(false));
        }
    }

    /** Release a key on the chip. */
    @LuaFunction
    public final void keyUp(int key) throws LuaException {
        var input = cachedRuntime().input;
        synchronized (input) {
            input.keyUp(key);
        }
    }

    /** Type a character (or string of characters) on the chip. */
    @LuaFunction
    public final void charTyped(IArguments args) throws LuaException {
        var input = cachedRuntime().input;
        var bytes = args.getBytes(0);
        synchronized (input) {
            while (bytes.hasRemaining()) input.charTyped(bytes.get());
        }
    }

    /** Paste text into the chip. */
    @LuaFunction
    public final void paste(IArguments args) throws LuaException {
        var input = cachedRuntime().input;
        synchronized (input) {
            input.paste(args.getBytes(0));
        }
    }

    // ---- Flash filesystem ----

    private static String path(String path) throws LuaException {
        var parts = new ArrayList<String>();
        for (var part : path.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (parts.isEmpty()) throw new LuaException("Path escapes the chip's flash: " + path);
                parts.remove(parts.size() - 1);
                continue;
            }
            parts.add(part);
        }
        return String.join("/", parts);
    }

    private WritableMount flash() throws LuaException {
        return runtime().flash();
    }

    /** @return The names in a directory of the chip's flash. */
    @LuaFunction(mainThread = true)
    public final List<String> list(java.util.Optional<String> dir) throws LuaException {
        var p = path(dir.orElse(""));
        try {
            var mount = flash();
            if (!mount.isDirectory(p)) throw new LuaException("Not a directory: /" + p);
            var out = new ArrayList<String>();
            mount.list(p, out);
            out.sort(null);
            return out;
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final boolean exists(String path) throws LuaException {
        try {
            return flash().exists(path(path));
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final boolean isDir(String path) throws LuaException {
        try {
            var mount = flash();
            var p = path(path);
            return mount.exists(p) && mount.isDirectory(p);
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    /** @return The contents of a file on the chip's flash, or nil if it doesn't exist. */
    @LuaFunction(mainThread = true)
    public final @Nullable ByteBuffer read(String path) throws LuaException {
        var p = path(path);
        try {
            var mount = flash();
            if (!mount.exists(p) || mount.isDirectory(p)) return null;
            try (var ch = mount.openForRead(p)) {
                var buf = ByteBuffer.allocate((int) ch.size());
                while (buf.hasRemaining() && ch.read(buf) >= 0) ;
                return buf.flip();
            }
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    /** Write a file on the chip's flash, creating parent directories. */
    @LuaFunction(mainThread = true)
    public final void write(IArguments args) throws LuaException {
        var p = path(args.getString(0));
        var data = args.getBytes(1);
        if (p.isEmpty()) throw new LuaException("Cannot write to /");
        try {
            var mount = flash();
            int slash = p.lastIndexOf('/');
            if (slash > 0) mount.makeDirectory(p.substring(0, slash));
            try (var ch = mount.openFile(p, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
                while (data.hasRemaining()) ch.write(data);
            }
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final void delete(String path) throws LuaException {
        var p = path(path);
        if (p.isEmpty()) throw new LuaException("Cannot delete /");
        try {
            flash().delete(p);
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final void makeDir(String path) throws LuaException {
        try {
            flash().makeDirectory(path(path));
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    /** @return Bytes free on the chip's flash. */
    @LuaFunction(mainThread = true)
    public final long getFreeSpace() throws LuaException {
        try {
            return flash().getRemainingSpace();
        } catch (IOException e) {
            throw new LuaException(e.getMessage());
        }
    }

    /** @return Total size of the chip's flash. */
    @LuaFunction(mainThread = true)
    public final long getCapacity() throws LuaException {
        return runtime().type.flashSize;
    }

    @Override
    public int hashCode() {
        return Objects.hash(pos, side);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof IPeripheral p && equals(p);
    }
}
