-- Blink an LED (or a relay coil) on GPIO 1 once per second.
-- Flash it from a computer at the socket's debug port:   mcuremote cp blink.lua :startup.lua
-- or with the chip in a Disk Drive:                       cp blink.lua disk/startup.lua
gpio.mode(1, "output")
while true do
  gpio.toggle(1)
  sleep(0.5)
end
