-- mcuremote: talk to a Power Grid microcontroller through its socket's debug port,
-- in the spirit of MicroPython's mpremote. Run "mcuremote help" for usage.

local USAGE = [[
Usage: mcuremote [-s <side>] [command] [args]
  repl            Connect to the chip's console (default)
                  Ctrl+T: terminate its program
                  Ctrl+] or Ctrl+X: exit
  info            Show the chip's model and status
  ls [:path]      List files on the chip
  cat :file       Print a file from the chip
  cp <src> <dst>  Copy a file; prefix chip paths with ':'
                  e.g. cp blink.lua :startup.lua
  rm :path        Delete a file on the chip
  mkdir :path     Create a directory on the chip
  edit :file      Edit a file on the chip
  run <file>      Run a local file on the chip once
  exec <code>     Run a line of Lua on the chip once
  reset           Reboot the chip
  halt / start    Stop / start the chip
  label [name]    Show or set the chip's label]]

local args = { ... }
local side
if args[1] == "-s" or args[1] == "--side" then
    side = args[2]
    table.remove(args, 1)
    table.remove(args, 1)
end
local command = table.remove(args, 1) or "repl"

if command == "help" or command == "-h" or command == "--help" then
    textutils.pagedPrint(USAGE)
    return
end

local mcu
if side then
    if peripheral.getType(side) ~= "microcontroller" then
        printError("No microcontroller debug port on '" .. side .. "'")
        error()
    end
    mcu = peripheral.wrap(side)
else
    mcu = peripheral.find("microcontroller")
    if not mcu then
        printError("No microcontroller debug port found.")
        print("Put this computer (or a wired modem) against the circuit board face that the socket's arrow points at.")
        error()
    end
    side = peripheral.getName(mcu)
end

local function fail(message)
    printError(message)
    error()
end

-- Call a peripheral method, turning Lua errors into a clean message.
local function call(method, ...)
    local result = table.pack(pcall(mcu[method], ...))
    if not result[1] then fail(tostring(result[2]):gsub("^.-:%d+: ", "")) end
    return table.unpack(result, 2, result.n)
end

local function remotePath(path)
    if not path then fail("Expected a chip path (starting with ':')") end
    return (path:gsub("^:", ""))
end

local function isRemote(path) return path:sub(1, 1) == ":" end

local function readLocal(path)
    local resolved = shell.resolve(path)
    if not fs.exists(resolved) or fs.isDir(resolved) then fail("No such file: " .. path) end
    local h = fs.open(resolved, "rb")
    local data = h.readAll() or ""
    h.close()
    return data
end

local function writeLocal(path, data)
    local h, err = fs.open(path, "wb")
    if not h then fail(err) end
    h.write(data)
    h.close()
end

local function describe(info)
    local name = info.model .. " #" .. info.id
    if info.label then name = name .. " '" .. info.label .. "'" end
    return name
end

-- ---------------------------------------------------------------------------
-- repl: mirror the chip's screen and forward the keyboard.

local function repl()
    if not call("hasChip") then fail("The socket is empty") end
    local w, h = term.getSize()
    local info = call("getInfo")
    term.setBackgroundColour(colours.black)
    term.setTextColour(colours.white)
    term.clear()
    term.setCursorPos(1, 1)

    local function draw()
        local ok, screen = pcall(mcu.getTerminal)
        if not ok then return end
        for y = 1, math.min(h, screen.height) do
            local text, fg, bg = screen.text[y], screen.textColour[y], screen.backgroundColour[y]
            if #text > w then text, fg, bg = text:sub(1, w), fg:sub(1, w), bg:sub(1, w) end
            term.setCursorPos(1, y)
            term.blit(text, fg, bg)
        end
        local okState, state = pcall(mcu.getState)
        if okState and state ~= "running" then
            -- Status bar over the bottom line while the chip isn't running.
            local message = " " .. describe(info) .. ": " .. state .. "  (Ctrl+X to exit) "
            term.setCursorPos(1, math.min(h, screen.height))
            term.blit(message:sub(1, w), ("f"):rep(math.min(#message, w)), ("8"):rep(math.min(#message, w)))
        end
        term.setCursorPos(screen.cursorX, screen.cursorY)
        term.setCursorBlink(screen.cursorBlink)
    end

    draw()
    local ctrl = false
    while true do
        local event = table.pack(os.pullEventRaw())
        local name = event[1]
        if name == "terminate" then
            pcall(mcu.terminate)
        elseif name == "key" then
            local key = event[2]
            if key == keys.leftCtrl or key == keys.rightCtrl then ctrl = true end
            if ctrl and (key == keys.rightBracket or key == keys.x) then break end
            pcall(mcu.keyDown, key, event[3])
        elseif name == "key_up" then
            if event[2] == keys.leftCtrl or event[2] == keys.rightCtrl then ctrl = false end
            pcall(mcu.keyUp, event[2])
        elseif name == "char" then
            if not ctrl then pcall(mcu.charTyped, event[2]) end
        elseif name == "paste" then
            pcall(mcu.paste, event[2])
        elseif (name == "mcu_terminal" or name == "mcu_state") and event[2] == side then
            if name == "mcu_state" then
                local ok, newInfo = pcall(mcu.getInfo)
                if ok then info = newInfo end
            end
            draw()
        elseif name == "peripheral_detach" and event[2] == side then
            term.setCursorBlink(false)
            term.setCursorPos(1, h)
            printError("Debug port disconnected")
            return
        end
    end

    term.setBackgroundColour(colours.black)
    term.setTextColour(colours.white)
    term.setCursorBlink(false)
    term.clear()
    term.setCursorPos(1, 1)
    print("Disconnected from " .. describe(info))
end

-- ---------------------------------------------------------------------------

local commands = {}

commands.repl = repl
commands.connect = repl

function commands.info()
    local info = call("getInfo")
    print(describe(info))
    print(("  State:  %s (%.1f V, needs %g-%g V)"):format(info.state, info.supply, info.minVoltage, info.ratedVoltage))
    print(("  GPIO:   %d pins, ADC on %d, DAC on %d"):format(info.gpio, #info.adc, #info.dac))
    if info.modem ~= "none" then print("  Modem:  " .. info.modem .. " (side \"back\")") end
    print(("  Flash:  %d of %d KiB free"):format(math.floor(call("getFreeSpace") / 1024), info.flash / 1024))
end

function commands.ls(path)
    path = path and remotePath(path) or ""
    local dirs, files = {}, {}
    for _, name in ipairs(call("list", path)) do
        if call("isDir", fs.combine(path, name)) then dirs[#dirs + 1] = name else files[#files + 1] = name end
    end
    if term.isColour() then
        textutils.pagedTabulate(colours.green, dirs, colours.white, files)
    else
        for i, d in ipairs(dirs) do dirs[i] = d .. "/" end
        textutils.pagedTabulate(dirs, files)
    end
end

function commands.cat(path)
    local data = call("read", remotePath(path))
    if not data then fail("No such file on the chip: " .. path) end
    print(data)
end

function commands.cp(src, dst)
    if not src or not dst then fail("Usage: mcuremote cp <src> <dst> (prefix chip paths with ':')") end
    if isRemote(src) == isRemote(dst) then fail("Exactly one of the paths must be on the chip (start with ':')") end
    if isRemote(dst) then
        local target = remotePath(dst)
        if target == "" or target:sub(-1) == "/" or call("isDir", target) then target = fs.combine(target, fs.getName(src)) end
        call("write", target, readLocal(src))
        print(src .. " -> :" .. target)
    else
        local source = remotePath(src)
        local data = call("read", source)
        if not data then fail("No such file on the chip: " .. src) end
        local target = shell.resolve(dst)
        if fs.isDir(target) then target = fs.combine(target, fs.getName(source)) end
        writeLocal(target, data)
        print(src .. " -> " .. target)
    end
end

function commands.rm(path)
    call("delete", remotePath(path))
end

function commands.mkdir(path)
    call("makeDir", remotePath(path))
end

function commands.edit(path)
    local target = remotePath(path)
    local temp = "/.mcuremote_edit/" .. fs.getName(target)
    writeLocal(temp, call("read", target) or "")
    shell.run("edit", temp)
    call("write", target, readLocal(temp))
    fs.delete("/.mcuremote_edit")
    print("Saved :" .. target)
end

local function runCode(code)
    if not call("run", code) then fail("The chip has no power") end
    repl()
end

function commands.run(path)
    if not path then fail("Usage: mcuremote run <file>") end
    runCode(readLocal(path))
end

function commands.exec(...)
    local code = table.concat({ ... }, " ")
    if code == "" then fail("Usage: mcuremote exec <code>") end
    runCode(code)
end

function commands.reset()
    if call("reset") then print("Rebooting " .. describe(call("getInfo"))) else fail("The chip has no power") end
end

function commands.halt()
    call("halt")
    print("Halted")
end

function commands.start()
    if call("start") then print("Started") else fail("The chip has no power") end
end

function commands.label(...)
    local name = table.concat({ ... }, " ")
    if name == "" then
        print(call("getLabel") or "(no label)")
    elseif name == "clear" then
        call("setLabel")
    else
        call("setLabel", name)
    end
end

local fn = commands[command]
if not fn then
    printError("Unknown command '" .. command .. "'")
    print("Try: mcuremote help")
    error()
end
-- Failures print their message and make shell.run() return false.
local ok, err = pcall(fn, table.unpack(args))
if not ok then
    if err then printError(err) end
    error()
end
