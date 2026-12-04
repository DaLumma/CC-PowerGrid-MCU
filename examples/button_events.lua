-- React to a push button on GPIO 2 without polling.
-- Wire the button between GPIO 2 and GND; the internal pull-up keeps the pin high otherwise.
gpio.mode(2, "input_pullup")
gpio.mode(1, "output")

local count = 0
while true do
  local _, pin, level = os.pullEvent("gpio")
  if pin == 2 and level == false then -- falling edge = pressed
    count = count + 1
    gpio.toggle(1)
    print("pressed " .. count .. " times")
  end
end
