-- Power Grid: Microcontrollers.
--  * On a microcontroller: runs a program sent with `mcuremote run` / `mcuremote exec` instead of startup.lua.
--  * On a computer: tab completion for the mcuremote program.

if gpio then
    local RUN, LAST = "/.mcuremote/run.lua", "/.mcuremote/last_run.lua"
    if fs.exists(RUN) then
        if fs.exists(LAST) then fs.delete(LAST) end
        fs.move(RUN, LAST) -- moved first, so a program that never returns doesn't run again on every boot
        settings.set("shell.allow_startup", false) -- skip startup.lua for this boot only (not saved)
        shell.run(LAST)
    end
    return
end

local completion = require "cc.shell.completion"
local commands = { "repl", "info", "ls", "cat", "cp", "rm", "mkdir", "edit", "run", "exec", "reset", "halt", "start", "label", "help" }
shell.setCompletionFunction("rom/programs/mcuremote.lua", function(shell, index, text, previous)
    if index == 1 then return completion.choice(shell, text, previous, commands, true) end
    local command = previous[2]
    if command == "cp" or command == "run" then return completion.file(shell, text) end
end)
