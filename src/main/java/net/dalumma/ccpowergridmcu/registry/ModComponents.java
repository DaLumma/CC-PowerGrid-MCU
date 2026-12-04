package net.dalumma.ccpowergridmcu.registry;

import net.dalumma.ccpowergridmcu.CcPowerGridMcu;
import net.dalumma.ccpowergridmcu.chip.McuType;
import net.dalumma.ccpowergridmcu.socket.SocketComponent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.patryk3211.powergrid.circuits.components.ComponentRegistry;

import java.util.HashMap;
import java.util.Map;

/** Registers our circuit board components into Power Grid's component registry. */
public final class ModComponents {
    /** Sockets by pin count. */
    public static final Map<Integer, SocketComponent> SOCKETS = new HashMap<>();

    public static void onRegister(RegisterEvent event) {
        if (!event.getRegistryKey().equals(ComponentRegistry.REGISTRY_KEY)) return;
        for (int pins : McuType.PACKAGES) {
            var socket = new SocketComponent(SocketComponent.buildFootprint(pins), pins);
            SOCKETS.put(pins, socket);
            event.register(ComponentRegistry.REGISTRY_KEY, CcPowerGridMcu.asResource("dip" + pins + "_socket"), () -> socket);
        }
    }

    private ModComponents() {
    }
}
