package dev.pgmcu.registry;

import dev.pgmcu.PgMcu;
import dev.pgmcu.chip.McuType;
import dev.pgmcu.socket.SocketComponent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.patryk3211.powergrid.circuits.components.ComponentRegistry;

import java.util.EnumMap;
import java.util.Map;

/** Registers our circuit board components into Power Grid's component registry. */
public final class ModComponents {
    public static final Map<McuType, SocketComponent> SOCKETS = new EnumMap<>(McuType.class);

    public static void onRegister(RegisterEvent event) {
        if (!event.getRegistryKey().equals(ComponentRegistry.REGISTRY_KEY)) return;
        for (var type : McuType.values()) {
            var socket = new SocketComponent(SocketComponent.buildFootprint(type), type);
            SOCKETS.put(type, socket);
            event.register(ComponentRegistry.REGISTRY_KEY, PgMcu.asResource("dip" + type.pinCount + "_socket"), () -> socket);
        }
    }

    private ModComponents() {
    }
}
