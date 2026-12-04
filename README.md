# Power Grid: Microcontrollers

An addon for **Create: Power Grid** that adds microcontrollers programmed with **CC: Tweaked** Lua.

You design a **DIP socket** into a circuit board in the Circuit Design Table and build the board. Then you plug a **microcontroller** into the socket on the finished board. You program a chip the same way as a floppy disk: put it in a ComputerCraft **Disk Drive** and copy your Lua file onto it as `startup.lua`. When the socket gets power, the chip boots and runs your program. Its pins are part of Power Grid's circuit simulation.

Targets Minecraft **1.21.1 / NeoForge**, Create: Power Grid **0.6.2+**, CC: Tweaked **1.120+**.

## The parts

| Item | Package | GPIO | ADC (`analogRead`) | PWM (`pwm`) | Extra | Flash | Supply (runs / burns) |
|---|---|---|---|---|---|---|---|
| **PGM-T8** | DIP-8 | 6 | GPIO 1-2 | none | | 16 KiB | 2-15 V / > 20 V |
| **PGM-S16** | DIP-16 | 14 | GPIO 1-6 | GPIO 7-10 | | 64 KiB | 3-24 V / > 30 V |
| **PGM-M28** | DIP-28 | 26 | all | all | wireless modem on side `back` | 256 KiB | 3-48 V / > 60 V |

Every chip type has its own socket item (**DIP-8 / DIP-16 / DIP-28 Socket**). A chip only fits the socket with the same pin count.

### Pinout

The sockets follow the 74xx logic-chip convention. Pin 1 is top-left. Pins count down the left side and back up the right side. The last pin of the left row is **GND** and the last pin overall is **VCC**. All other pins are GPIOs, numbered in pin order. The Circuit Design Table shows each pad's function when you hover over it.

```
        DIP-8                     DIP-16
     ┌────╮────┐               ┌────╮────┐
 G1 ─┤1       8├─ VCC     G1  ─┤1      16├─ VCC
 G2 ─┤2       7├─ G6      G2  ─┤2      15├─ G14
 G3 ─┤3       6├─ G5      ...   ...      ...
GND ─┤4       5├─ G4      G7  ─┤7      10├─ G9
     └─────────┘          GND ─┤8       9├─ G8
                               └─────────┘
```
DIP-28: GPIO 1-13 on pins 1-13, GND on pin 14, GPIO 14-26 on pins 15-27, VCC on pin 28.

## How to use it

1. **Design the board.** In the Circuit Design Table, place a DIP socket like any other component and route VCC and GND to your supply. Wire the GPIOs to the rest of your circuit. Build the board as usual; the socket item is consumed like any other component.
2. **Flash the chip.** Put a microcontroller in a Disk Drive next to a computer. You can right-click the drive with the chip, or use the drive's slot. The chip mounts as `disk/`, so you can run `cp blink.lua disk/startup.lua` or `edit disk/startup.lua`. `label set` on the drive names the chip. The chip's flash is a normal CraftOS root drive, so it can hold more than one file.
3. **Plug it in.** Right-click the socket on the board while holding the chip.
4. **Power it.** When VCC−GND reaches the chip's minimum voltage, it boots CraftOS and runs `startup.lua`. When the voltage drops below the minimum, it resets.

Interactions with a socket on a built board:

| Action | Result |
|---|---|
| Right-click with a matching chip | Inserts the chip |
| Right-click with an empty hand | Opens the chip's **console**: its CraftOS terminal, for `print` output, errors and a shell |
| Sneak + right-click with an empty hand | Removes the chip |

With Engineer's Goggles you can see which chip is in a socket and whether it is running, halted, unpowered or burnt.

If the board is broken or its schematic replaced while a chip is plugged in, the chip drops as an item.

## Electrical model

The pins are real elements in Power Grid's simulator, powered from the socket's own VCC and GND pins:

* **Supply draw.** An installed chip draws current from VCC to GND (about 1 kΩ for the T8, 500 Ω for the S16 and 250 Ω for the M28).
* **Outputs.** Outputs are push-pull drivers with 25 Ω on-resistance. A high pin sources current from VCC and a low pin sinks to GND, so a heavy load pulls the level down.
* **Pull-ups.** `input_pullup` and `input_pulldown` add a 20 kΩ resistor to VCC or to GND.
* **Inputs.** `input` is high-impedance (10 MΩ). Digital reads go through a Schmitt trigger: a pin reads high above 60 % of VCC and low below 40 %.
* **PWM.** `pwm` outputs the averaged voltage, `duty × VCC`, behind 25 Ω.
* **Unpowered chips.** All pins float while the chip has no power or is halted.
* **Over-voltage.** Above the burn voltage for a few ticks, the chip **burns out**: smoke, a dead chip and a marked item. You can still read the flash of a burnt chip in a Disk Drive.

Reads return the value measured in the last game tick, and writes take effect on the next tick.

## Lua API: `gpio`

The `gpio` API exists only on microcontrollers, as a global. It works alongside the usual CraftOS APIs: `os`, `fs`, `term`, `peripheral`, `rednet` (M28), and so on.

| Function | Description |
|---|---|
| `gpio.count()` | Number of GPIO pins. |
| `gpio.mode(pin, mode)` | `"input"`, `"input_pullup"`, `"input_pulldown"`, `"output"` or `"pwm"`. |
| `gpio.getMode(pin)` | Current mode. |
| `gpio.write(pin, value)` | Drive high/low (`true`/`false` or a number, where non-zero means high). Switches the pin to output. |
| `gpio.toggle(pin)` | Invert an output; returns the new level. |
| `gpio.read(pin)` | Digital level actually on the pin (`true`/`false`), in any mode. |
| `gpio.analogRead(pin)` | Pin voltage relative to GND, in volts (ADC pins only). |
| `gpio.pwm(pin, duty)` | Analog output, duty 0-1 (PWM pins only). Switches the pin to pwm. |
| `gpio.supply()` | Supply voltage VCC−GND. |
| `gpio.info()` | `{ model, pins, gpio, adc = {...}, pwm = {...}, wireless, flash, minVoltage, maxVoltage }` |

**Event:** `"gpio", pin, level` is queued whenever a pin in an input mode changes its digital level, so you don't need to poll:

```lua
gpio.mode(2, "input_pullup")
while true do
  local _, pin, level = os.pullEvent("gpio")
  print("GPIO " .. pin .. " is now " .. tostring(level))
end
```

All pins reset to `input` whenever the chip boots or shuts down.

The [`examples/`](examples) folder has a few complete programs: blink, a button using events, an ADC-driven controller, and rednet remote I/O for the M28.

## Recipes

* **Sockets:** iron nuggets around black dye. One row gives 2× DIP-8, two rows give 2× DIP-16, three rows give 2× DIP-28.
* **PGM-T8:** iron nuggets, redstone, quartz and a floppy disk.
* **PGM-S16:** a T8 surrounded by gold ingots and redstone.
* **PGM-M28:** an S16 with a wireless modem, a diamond, gold ingots and redstone.

## Building

```
./gradlew build                # jar in build/libs/
./gradlew runClient            # dev client with Create, Power Grid and CC: Tweaked
./gradlew runGameTestServer    # in-game tests: boots chips on a real board and checks pin voltages
```

Dependencies come from maven.createmod.net, maven.squiddev.cc, maven.architectury.dev, maven.ithundxr.dev and cursemaven.com. Power Grid is not published to a Maven repository, so it is pulled from CurseForge by file ID (`powergrid_file_id` in `gradle.properties`).

## Notes and limitations

* Each running chip is a full CraftOS computer, sharing the ID space with normal computers. Its flash is `<world>/computercraft/computer/<id>`, and the ID is stored on the item.
* `os.setComputerLabel` on the chip renames the chip item, the same as a disk label.
* The chip is stored by the mod, not in the board's schematic. Copying a schematic or a board never copies chips.
* The chip uses parts of CC: Tweaked that are not public API: its headless computer, menu and wireless modem classes. A future CC: Tweaked version may break it. It was built and tested against 1.120.0.
