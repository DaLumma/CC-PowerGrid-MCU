-- Blink an LED (or a relay coil) on GPIO 1 once per second.
-- Flash it: put the chip in a Disk Drive next to a computer and run
--   cp blink.lua disk/startup.lua
gpio.mode(1, "output")
while true do
  gpio.toggle(1)
  sleep(0.5)
end
