-- Simple bang-bang controller for the PGM-S16:
-- GPIO 1 (ADC) reads a voltage divider (e.g. a thermistor or the board's own bus voltage),
-- GPIO 7 drives a relay coil through a transistor, GPIO 8 (DAC) sets a status lamp's brightness.
local SETPOINT = 6.0   -- volts on the sense pin
local HYST = 0.3

gpio.mode(7, "output")

local on = false
while true do
  local v = gpio.analogRead(1)
  if not on and v < SETPOINT - HYST then on = true
  elseif on and v > SETPOINT + HYST then on = false end
  gpio.write(7, on)
  gpio.analogWrite(8, on and gpio.supply() or 1.0)
  sleep(0.1)
end
