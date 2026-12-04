# Power Grid: Microcontrollers

An addon for **Create: Power Grid** that adds microcontrollers programmed with **CC: Tweaked** Lua.

You design a **DIP socket** into a circuit board in the Circuit Design Table and build the board. Then you plug a **microcontroller** into the socket on the finished board. When the socket gets power, the chip runs your Lua program, and its pins are part of Power Grid's circuit simulation.

There are two ways to program and debug a chip:

* **Debug port.** The socket has an arrow, like the redstone relay. A computer placed against the board face the arrow points at sees the chip as a peripheral. The `mcuremote` program, modelled on MicroPython's `mpremote`, uses it to flash files, reset the chip and open its console.
* **Disk drive.** A chip in a Disk Drive mounts as `disk/`, like a floppy, so you can copy `startup.lua` onto it.

Targets Minecraft **1.21.1 / NeoForge**, Create: Power Grid **0.6.2+**, CC: Tweaked **1.120+**.

## The parts

| Chip | Package | GPIO | ADC (`analogRead`) | DAC (`analogWrite`) | Modem | Flash | Supply (min / rated / burns above) |
|---|---|---|---|---|---|---|---|
| **PGM-T8** | DIP-8 | 5 | GPIO 1-2 | none | none | 16 KiB | 2 / 15 / 20 V |
| **PGM-T8W** | DIP-8 | 5 | GPIO 1-2 | none | **Wireless** | 64 KiB | 2 / 15 / 20 V |
| **PGM-S16** | DIP-16 | 13 | GPIO 1-6 | GPIO 7-10 | none | 64 KiB | 3 / 24 / 30 V |
| **PGM-S16E** | DIP-16 | 13 | GPIO 1-6 | GPIO 7-10 | **Ender** | 256 KiB | 3 / 24 / 30 V |

The sockets are **DIP-8 Socket** and **DIP-16 Socket**, and both chips of a package fit its socket. The built-in modem is the chip's `back` peripheral, so `rednet.open("back")` works.

Item tooltips follow Create and Power Grid: *Hold [Shift]* shows a summary plus the electrical characteristics (rated, minimum and maximum voltage, supply current, output and pull resistance) and the chip's features (GPIO, ADC, DAC, flash, modem). Like ComputerCraft computers, chips show their **Computer ID** when unlabelled, or with advanced tooltips (F3+H).

### Pinout

Pins are numbered counter-clockwise from the top-left, as on a real DIP chip:

* **Pin 1** is **RST**.
* The last pin of the left row is **GND**.
* The last pin overall is **VCC**.
* All other pins are GPIOs, numbered in pin order.

The Circuit Design Table shows each pad's function when you hover over it.

```
        DIP-8                      DIP-16
     ┌────╮────┐               ┌────╮────┐
RST ─┤1       8├─ VCC     RST ─┤1      16├─ VCC
 G1 ─┤2       7├─ G5      G1  ─┤2      15├─ G13
 G2 ─┤3       6├─ G4      ...   ...      ...
GND ─┤4       5├─ G3      G6  ─┤7      10├─ G8
     └─────────┘          GND ─┤8       9├─ G7
                               └─────────┘
```

**RST** is an active-low reset input with an internal 20 kΩ pull-up, so it can be left unconnected:

* **Pulled low** (below 40 % of VCC): the chip is held in reset and all its pins float.
* **Released:** the chip reboots. Releasing RST also starts a chip stopped with `mcuremote halt`.

Wire a button to GND for a reset button, or drive RST from another circuit as a watchdog.

## How to use it

1. **Design the board.** Place a DIP socket in the Circuit Design Table and route VCC and GND to your supply. Wire the GPIOs to your circuit. The socket's **arrow** marks its debug port; rotate the socket to point it at the board edge you want. Build the board as usual.
2. **Plug in a chip.** Use a chip on the socket. To remove it, sneak and use the socket with an empty hand. A socket has no GUI.
3. **Power it.** When VCC−GND reaches the chip's minimum voltage, it boots and runs `startup.lua`. When the voltage drops, it resets. Over the maximum voltage, it burns out.
4. **Program and debug it.** Put a computer against the face the arrow points at (or a wired modem, to reach it over a network) and run `mcuremote`.

### `mcuremote`

`mcuremote` is installed on every computer, the same way the built-in programs are (`help mcuremote`). Prefix chip paths with `:`.

| Command | |
|---|---|
| `mcuremote` | Open the chip's console: its screen is mirrored and your keyboard goes to it. **Ctrl+T** terminates the chip's program; **Ctrl+X** or **Ctrl+]** exits. |
| `mcuremote cp blink.lua :startup.lua` | Flash a file (also `cp :file local`) |
| `mcuremote run test.lua` | Reboot the chip and run a local file once, instead of `startup.lua`, then open the console |
| `mcuremote exec "gpio.write(1, true)"` | Same, for a line of Lua |
| `mcuremote ls`, `cat :f`, `rm :f`, `mkdir :d`, `edit :f` | Files on the chip |
| `mcuremote reset` / `halt` / `start` | Reboot, stop, or start the chip |
| `mcuremote info` | Model, state, supply voltage, free flash |
| `mcuremote label [name]` | Show or set the label (the chip item's name) |
| `mcuremote -s <side> ...` | Pick a port when several are attached |

The debug port is a normal peripheral of type **`microcontroller`**, so your own programs can use it too. Its methods:

* **Status:** `getState()`, `getInfo()`, `getID()`, `getLabel()`, `setLabel()`, `getSupply()`, `hasChip()`
* **Control:** `reset()`, `halt()`, `start()`, `terminate()`, `run(code)`
* **Console:** `getTerminal()`, which returns blit lines; `keyDown()`, `keyUp()`, `charTyped()`, `paste()`
* **Flash files:** `list()`, `read()`, `write()`, `delete()`, `makeDir()`, `exists()`, `isDir()`, `getFreeSpace()`, `getCapacity()`

It also queues two events: `mcu_terminal` and `mcu_state`.

## Electrical model

The pins are real elements in Power Grid's simulator, powered from the socket's own VCC and GND pins:

* **Supply draw.** An installed chip draws current from VCC to GND. The tooltip shows the current at rated voltage.
* **Outputs.** Digital outputs are push-pull drivers with 25 Ω on-resistance. A high pin sources current from VCC and a low pin sinks to GND, so a heavy load pulls the level down.
* **Pull-ups.** `input_pullup` and `input_pulldown` add a 20 kΩ resistor to VCC or to GND.
* **Inputs.** `input` is high-impedance (10 MΩ). Digital reads go through a Schmitt trigger: a pin reads high above 60 % of VCC and low below 40 %.
* **DAC outputs.** They drive the requested voltage, limited to 0 V…VCC, behind 25 Ω.
* **Unpowered chips.** All pins float while the chip is unpowered, halted or held in reset.

Reads return the value measured in the last game tick, and writes take effect on the next tick.

There is no PWM. Power Grid's simulation steps once per game tick, so a switched PWM signal could only reach 10 Hz. The DAC gives you the voltage you'd get from filtering a PWM signal.

## Lua API: `gpio`

The `gpio` API exists only on microcontrollers, as a global.

| Function | Description |
|---|---|
| `gpio.count()` | Number of GPIO pins. |
| `gpio.mode(pin, mode)` | `"input"`, `"input_pullup"`, `"input_pulldown"`, `"output"` or `"analog"` (DAC pins). |
| `gpio.getMode(pin)` | Current mode. |
| `gpio.write(pin, value)` | Drive high/low (`true`/`false` or a number, where non-zero means high). Switches the pin to output. |
| `gpio.toggle(pin)` | Invert an output; returns the new level. |
| `gpio.read(pin)` | Digital level actually on the pin, in any mode. |
| `gpio.analogRead(pin)` | Pin voltage relative to GND, in volts (ADC pins). |
| `gpio.analogWrite(pin, volts)` | Output a voltage (DAC pins). Switches the pin to analog. |
| `gpio.supply()` | Supply voltage VCC−GND. |
| `gpio.info()` | `{ model, pins, gpio, resetPin, adc = {...}, dac = {...}, modem, flash, minVoltage, ratedVoltage, maxVoltage }` |

**Event:** `"gpio", pin, level` is queued whenever a pin in an input mode changes its digital level.

All pins reset to `input` whenever the chip boots or shuts down. See [`examples/`](examples).

## Recipes

* **Sockets:** iron nuggets around black dye. One row gives 2× DIP-8 and two rows give 2× DIP-16.
* **PGM-T8:** iron nuggets, redstone, quartz and a floppy disk.
* **PGM-T8W:** a T8 with a wireless modem and gold.
* **PGM-S16:** a T8 surrounded by gold ingots and redstone.
* **PGM-S16E:** an S16 with an ender modem and diamonds.

## Building

Mod ID `ccpowergridmcu`, Java package `net.dalumma.ccpowergridmcu`. For example, `/give @s ccpowergridmcu:mcu_t8`.

```
./gradlew build                # build/libs/cc-powergrid-mcu-<version>.jar
./gradlew runClient            # dev client with Create, Power Grid and CC: Tweaked
./gradlew runGameTestServer    # in-game tests on real circuit boards
```

`tools/gen_assets.py` regenerates the placeholder textures and component models.

## Notes and limitations

* Each chip runs a headless CraftOS computer, sharing the ID space with normal computers. Its flash is `<world>/computercraft/computer/<id>`, and the ID is stored on the item.
* `mcuremote run` sets `shell.allow_startup` to false for that one boot, without saving it. A program that calls `settings.save()` during that boot saves the false value too.
* The chip is stored by the mod, not in the board's schematic. Copying a schematic or a board never copies chips. A chip whose board is broken drops as an item.
* The chip uses parts of CC: Tweaked that are not public API: its headless computer and its terminal (read by reflection). A future CC: Tweaked version may break it. It was built and tested against 1.120.0.
