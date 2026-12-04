-- PGM-T8W / PGM-S16E: expose the chip's pins over rednet so a normal computer can control the board.
--   On the computer:  rednet.send(id, { op = "write", pin = 3, value = true }, "ccpowergridmcu")
--                     rednet.send(id, { op = "read", pin = 5 }, "ccpowergridmcu")
rednet.open("back") -- the built-in modem
print("Listening as #" .. os.getComputerID())
while true do
  local sender, msg = rednet.receive("ccpowergridmcu")
  if type(msg) == "table" then
    local ok, result = pcall(function()
      if msg.op == "write" then return gpio.write(msg.pin, msg.value)
      elseif msg.op == "analogWrite" then return gpio.analogWrite(msg.pin, msg.value)
      elseif msg.op == "mode" then return gpio.mode(msg.pin, msg.value)
      elseif msg.op == "read" then return gpio.read(msg.pin)
      elseif msg.op == "analogRead" then return gpio.analogRead(msg.pin)
      elseif msg.op == "supply" then return gpio.supply()
      end
      error("unknown op")
    end)
    rednet.send(sender, { ok = ok, result = result }, "ccpowergridmcu")
  end
end
