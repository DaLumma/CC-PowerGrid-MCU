package dev.pgmcu.runtime;

import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.shared.peripheral.modem.ModemState;
import dan200.computercraft.shared.peripheral.modem.wireless.WirelessModemPeripheral;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The built-in wireless modem of the M28, attached as the computer's "back" peripheral. */
public class McuModem extends WirelessModemPeripheral {
    private final Level level;
    private final Vec3 position;

    public McuModem(Level level, Vec3 position) {
        super(new ModemState(), false);
        this.level = level;
        this.position = position;
    }

    @Override
    public Level getLevel() {
        return level;
    }

    @Override
    public Vec3 getPosition() {
        return position;
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other == this;
    }
}
