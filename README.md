# Power Grid: Microcontrollers

An addon for **Create: Power Grid** that adds microcontrollers programmed with **CC: Tweaked** Lua.

You design a **DIP socket** into a circuit board in the Circuit Design Table and build the board. Then you plug a **microcontroller** into the socket on the finished board. When the socket gets power, the chip runs your Lua program, and its pins are part of Power Grid's circuit simulation.

There are two ways to program and debug a chip:

* **Debug port.** The socket has an arrow, like the redstone relay. A computer placed against the board face the arrow points at sees the chip as a peripheral. The `mcuremote` program, modelled on MicroPython's `mpremote`, uses it to flash files, reset the chip and open its console.
* **Disk drive.** A chip in a Disk Drive mounts as `disk/`, like a floppy, so you can copy `startup.lua` onto it.

Targets Minecraft **1.21.1 / NeoForge**, Create: Power Grid **0.6.2+**, CC: Tweaked **1.120+**.

## The parts

| Chip | Package | GPIO | Outputs | ADC (`analogRead`) | DAC (`analogWrite`) | Modem | Flash | Supply (min / rated / burns above) |
|---|---|---|---|---|---|---|---|---|
| **PGM-T8** | DIP-8 | 5 | logic, 25 Ω | GPIO 1-2 | none | none | 16 KiB | 2 / 15 / 20 V |
| **PGM-T8W** | DIP-8 | 5 | **industrial, 1 Ω, 0.5 A** | GPIO 1-2 | none | **Wireless** | 64 KiB | 2 / 15 / 20 V |
| **PGM-S16** | DIP-16 | 13 | logic, 25 Ω | GPIO 1-6 | GPIO 7-10 | none | 64 KiB | 3 / 24 / 30 V |
| **PGM-S16E** | DIP-16 | 13 | **industrial, 1 Ω, 1 A** | GPIO 1-6 | GPIO 7-10 | **Ender** | 256 KiB | 3 / 24 / 30 V |

**Logic vs industrial outputs:**

* **Basic chips (T8, S16):** logic-level pins with about 25 Ω output resistance, like an AVR (the chip in an Arduino). They can switch a transistor, a high-impedance input or a neon bulb. Most Power Grid loads (relay coils, lamps, CRT coils) need a driver transistor in between.
* **Upgraded chips (T8W, S16E):** industrial outputs like a PLC's, at about 1 Ω, rated 0.5 A (T8W) or 1 A (S16E) per pin. They drive relay coils and lamps directly. Above the rating for 3 ticks, a pin shuts itself off (see [`gpio.isFaulted`](#gpioisfaultedpin)).

Power Grid relays pull in at their full rated voltage, so set a relay's threshold a little below your supply voltage, for example a 9 V relay on a 12 V board.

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

The debug port is also a normal peripheral of type **`microcontroller`**, so your own programs can use it. See [Debug port peripheral](#debug-port-peripheral-microcontroller) below.

## Electrical model

The pins are real elements in Power Grid's simulator, powered from the socket's own VCC and GND pins:

* **Supply draw.** An installed chip draws current from VCC to GND. The tooltip shows the current at rated voltage.
* **Outputs.** Digital outputs are push-pull drivers: 25 Ω on the T8/S16, 1 Ω on the T8W/S16E. A high pin sources current from VCC and a low pin sinks to GND, so a heavy load pulls the level down.
* **Overcurrent (T8W/S16E).** An output above its rating (0.5 A / 1 A) for 3 ticks shuts down and floats until the program writes to it again.
* **Pull-ups.** `input_pullup` and `input_pulldown` add a 20 kΩ resistor to VCC or to GND.
* **Inputs.** `input` is high-impedance (10 MΩ). Digital reads go through a Schmitt trigger: a pin reads high above 60 % of VCC and low below 40 %.
* **DAC outputs.** They drive the requested voltage, limited to 0 V…VCC, behind the chip's output resistance. A DAC pin is a voltage source referenced to GND, so it has no internal path from VCC to GND (no shoot-through current). The current it sources isn't taken from VCC.
* **Unpowered chips.** All pins float while the chip is unpowered, halted or held in reset.

Reads return the value measured in the last game tick, and writes take effect on the next tick.

There is no PWM. Power Grid's simulation steps once per game tick, so a switched PWM signal could only reach 10 Hz. The DAC gives you the voltage you'd get from filtering a PWM signal.

## Lua API

A chip runs ordinary CraftOS, so `os`, `fs`, `term`, `textutils`, `peripheral` and the rest are all there. On a T8W or S16E, `rednet` reaches the built-in modem on side `"back"`. On top of that, the mod adds two things:

* the **`gpio`** API, which exists only on microcontrollers
* the **`microcontroller`** peripheral (the debug port), which computers next to the board use to control a chip

### `gpio` (on the chip)

Pins are given by **GPIO number** (`1` … `gpio.count()`), not physical pin number. See [Pinout](#pinout). All functions throw an error for a pin number out of range.

#### `gpio.count()`
Returns the number of GPIO pins: `5` on the T8 and T8W, `13` on the S16 and S16E.

#### `gpio.mode(pin, mode)`
Sets a pin's mode. `mode` is one of:

| Mode | Pin behaviour |
|---|---|
| `"input"` | High-impedance input (the default) |
| `"input_pullup"` | Input with a 20 kΩ resistor to VCC |
| `"input_pulldown"` | Input with a 20 kΩ resistor to GND |
| `"output"` | Push-pull digital output. It starts low. |
| `"analog"` | DAC output, DAC pins only. It starts at 0 V. |

Errors on an unknown mode, or on `"analog"` for a pin without a DAC. Setting the mode a pin already has changes nothing. Switching to a different mode resets the output level.

#### `gpio.getMode(pin)`
Returns the pin's current mode as one of the strings above.

#### `gpio.write(pin, value)`
Drives the pin high or low and switches it to `"output"`. `value` is a boolean or a number, where any non-zero number means high. A high pin is connected to VCC and a low one to GND, through the chip's output resistance (25 Ω or 1 Ω).

#### `gpio.toggle(pin)`
Inverts an output pin and returns the new level (`true` = high). A pin that isn't an output becomes an output driven high.

#### `gpio.read(pin)`
Returns the digital level actually on the pin (`true` = high). It works in any mode, so an output pin read back shows whether a load is pulling it down. The input is a Schmitt trigger: it switches to high above 60 % of the supply voltage and back to low below 40 %.

#### `gpio.analogRead(pin)`
Returns the pin's voltage relative to the chip's GND pin, in volts. Only on pins with an ADC: GPIO 1–2 on the T8/T8W, GPIO 1–6 on the S16/S16E. Errors on other pins.

#### `gpio.analogWrite(pin, volts)`
Outputs a voltage from the pin's DAC and switches the pin to `"analog"`. Only on pins with a DAC: GPIO 7–10 on the S16/S16E (the T8 and T8W have none). The output is limited to 0 V … supply voltage, behind the chip's output resistance. Errors on other pins or on a value that isn't a number.

#### `gpio.isFaulted(pin)`
Returns `true` if the pin's output was shut down by overcurrent protection. This only happens on the T8W and S16E. A faulted pin floats until the program writes to it again with `write`, `toggle`, `analogWrite` or `mode`, which also clears the fault. If the overload is still there, the pin trips again.

#### `gpio.supply()`
Returns the chip's supply voltage (VCC − GND), in volts.

#### `gpio.info()`
Returns a table describing the chip:

```lua
{
  model = "PGM-S16", pins = 16, gpio = 13, resetPin = 1,
  adc = { 1, 2, 3, 4, 5, 6 }, dac = { 7, 8, 9, 10 },
  modem = "none",            -- "none", "wireless" or "ender"
  flash = 65536,             -- bytes
  minVoltage = 3, ratedVoltage = 24, maxVoltage = 30,
  outputResistance = 25,     -- ohms (1 on the T8W/S16E)
  maxPinCurrent = nil,       -- amps; 0.5 / 1 on the T8W/S16E, nil when unprotected
}
```

#### Event: `gpio`
`"gpio", pin, level` is queued when a pin in an **input mode** changes its digital level. `level` is a boolean.

```lua
gpio.mode(2, "input_pullup")
while true do
  local _, pin, level = os.pullEvent("gpio")
  print("GPIO " .. pin .. " is now " .. (level and "high" or "low"))
end
```

#### Event: `gpio_fault`
`"gpio_fault", pin` is queued when an industrial output (T8W/S16E) shuts down from overcurrent.

#### Timing and reset
* **Reads** return what was measured during the last game tick.
* **Writes** reach the circuit on the next game tick.
* **Boot and shutdown:** all pins go back to `"input"` whenever the chip boots or shuts down. That covers power loss, the RST pin, `os.reboot()` and `mcuremote reset`.

### Debug port peripheral (`microcontroller`)

A computer touching the circuit board face that a socket's arrow points at sees a `microcontroller` peripheral. A wired modem on that face works too. Every computer also has the `mcuremote` program, which is a front-end for this peripheral.

```lua
local mcu = peripheral.find("microcontroller")
mcu.write("startup.lua", "gpio.write(1, true)")
mcu.reset()
```

Methods error with `"No microcontroller in the socket"` when the socket is empty. Methods that only need status, such as `getState()` and `hasChip()`, work on an empty socket.

#### Status

| Method | Returns |
|---|---|
| `hasChip()` | `true` if a chip is plugged in |
| `getState()` | `"empty"`, `"unpowered"`, `"reset"` (RST held low), `"halted"`, `"running"` or `"burnt"` |
| `getInfo()` | `gpio.info()`'s table, plus `id`, `label`, `state` and `supply` |
| `getID()` | The chip's computer ID |
| `getLabel()` | The chip's label, or `nil` |
| `setLabel([label])` | Sets the label, which is also the item's name. `nil` or `""` clears it. |
| `getSupply()` | Supply voltage in volts |

#### Control

| Method | Effect |
|---|---|
| `reset()` | Reboots the chip, or starts it if halted. Returns `false` if it can't run (no power, burnt, or RST held low). |
| `halt()` | Stops the chip until `start()`, `reset()` or the RST pin is released |
| `start()` | Starts a halted chip. Returns `false` if it can't run. |
| `terminate()` | Sends `terminate` (Ctrl+T) to the chip's program |
| `run(code)` | Reboots the chip and runs `code` once instead of `startup.lua`, then leaves the chip at its shell prompt. Returns `false` if it can't run. |

#### Console

| Method | Effect |
|---|---|
| `getTerminal()` | Returns the chip's screen: `{ width, height, cursorX, cursorY, cursorBlink, text = {...}, textColour = {...}, backgroundColour = {...} }`. Each list holds one string per line, ready for `term.blit`. |
| `keyDown(key [, repeat])` | Presses a key (a `keys.*` code) on the chip |
| `keyUp(key)` | Releases a key |
| `charTyped(text)` | Types characters |
| `paste(text)` | Pastes text |

#### Flash files

Paths are relative to the chip's root drive and can't leave it.

| Method | Effect |
|---|---|
| `list([dir])` | Sorted names in a directory |
| `exists(path)`, `isDir(path)` | Booleans |
| `read(path)` | File contents as a string, or `nil` if there is no such file |
| `write(path, data)` | Writes a file, creating parent directories |
| `delete(path)`, `makeDir(path)` | Deletes a file or directory, or creates a directory |
| `getFreeSpace()`, `getCapacity()` | Bytes free, and the flash size in bytes |

#### Events (on the attached computer)

| Event | When |
|---|---|
| `"mcu_terminal", name` | The chip's screen changed |
| `"mcu_state", name, state` | The chip's state changed (same values as `getState()`) |

`name` is the peripheral's name, for example `"left"` or `"microcontroller_0"`.

See [`examples/`](examples) for complete programs.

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

* Each chip runs a headless CraftOS computer, sharing the ID space with normal computers. Its flash is `<world>/computercraft/computer/<id>`, and the ID is stored on the item in ComputerCraft's own `computercraft:computer_id` component, the same as on a computer. Chips from 0.4.0 used `ccpowergridmcu:flash_id`; they are converted automatically the first time they are used.
* `mcuremote run` sets `shell.allow_startup` to false for that one boot, without saving it. A program that calls `settings.save()` during that boot saves the false value too.
* The chip is stored by the mod, not in the board's schematic. Copying a schematic or a board never copies chips. A chip whose board is broken drops as an item.
* The chip uses parts of CC: Tweaked that are not public API: its headless computer and its terminal (read by reflection). A future CC: Tweaked version may break it. It was built and tested against 1.120.0.
