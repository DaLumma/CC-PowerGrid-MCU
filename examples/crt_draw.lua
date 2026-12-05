-- Draw on a Power Grid Cathode Ray Tube with a PGM-S16 / PGM-S16E.
--
--   crt_draw [shape]      shapes: heart (default), star, cube, lissajous, spiral, smiley
--
-- How the CRT works: it's a vector display. The beam sits wherever the currents through the
-- X and Y deflection coils put it (full deflection at +-0.5 A, measured from the X/Y terminal into
-- "Deflection Common"), and the screen keeps a fading trail of the last ~100 beam positions,
-- one per game tick, joined by straight lines. So this program traces a shape as a path,
-- moving the beam to the next corner every tick, over and over.
--
-- Wiring (S16 or S16E at 24 V). Picture size: the CRT needs +-0.5 A through its 40 ohm coils for the screen
-- edge, about 41 V between the X and Y pins, so at 24 V the picture fills ~55% of the screen with an
-- S16E (1 ohm outputs) and ~35% with an S16 (25 ohm outputs).
--   GPIO 7 (DAC)  ->  CRT "X Deflection"
--   GPIO 8 (DAC)  ->  CRT "Y Deflection"
--   GPIO 9 (DAC)  ->  CRT "Deflection Common"
-- The beam itself needs the CRT's usual supplies, separate from the chip: about 12 V on the heater
-- (it wants ~1 A), and 500-1000 V from cathode to anode (brighter the higher), grid tied to cathode.
--
-- Optional blanking, so separate strokes (e.g. the smiley's eyes) aren't joined by lines:
-- set BLANK_PIN = 11 below, wire GPIO 11 -> CRT "Grid", and connect CRT "Cathode" to the chip's VCC.
-- GPIO 11 high puts the grid at the cathode's potential (beam on); low pulls it 24 V below (beam off).

local X_PIN, Y_PIN, COMMON_PIN = 7, 8, 9
local BLANK_PIN = nil       -- 11 to enable blanking (see above)
local FLIP_X, FLIP_Y = false, false
local MAX_POINTS = 95       -- keep a frame within the CRT's trail (crtPointCount, 100 by default)

-- Electrical constants: the chip's output resistance (25 ohm on the S16, 1 ohm on the S16E),
-- CRT coil resistance, and coil current for full deflection.
local R_OUT, R_COIL, I_FULL = gpio.info().outputResistance, 40, 0.5

for _, pin in ipairs({ X_PIN, Y_PIN, COMMON_PIN }) do
    local ok = false
    for _, dac in ipairs(gpio.info().dac) do ok = ok or dac == pin end
    if not ok then error("GPIO " .. pin .. " has no DAC: this needs a PGM-S16 or PGM-S16E", 0) end
end
if BLANK_PIN then gpio.mode(BLANK_PIN, "output") end

-- Largest deflection (as a fraction of the screen) we can reach at this supply voltage. The worst case
-- is X and Y at opposite corners: the X and Y pins then need 2 * (R_OUT + R_COIL) * I volts between them.
local function maxScale()
    return math.min(1, gpio.supply() / ((2 * (R_OUT + R_COIL)) * I_FULL)) * 0.95
end

--- Put the beam at (x, y), both from -1 to 1 (fractions of the usable area).
-- Solves the little resistor network so the coil currents come out exactly right: X and Y share the
-- Common pin's output resistance, so without correcting for it, moving X would also nudge Y.
local function beam(x, y, scale)
    if FLIP_X then x = -x end
    if FLIP_Y then y = -y end
    local ix, iy = x * scale * I_FULL, y * scale * I_FULL
    -- Voltages relative to the coils' shared node: current flows X pin -> coil -> node -> Common pin.
    local vx = (R_OUT + R_COIL) * ix
    local vy = (R_OUT + R_COIL) * iy
    local vc = -R_OUT * (ix + iy)
    -- Centre the three outputs inside 0..VCC.
    local lo, hi = math.min(vx, vy, vc), math.max(vx, vy, vc)
    local node = (gpio.supply() - hi - lo) / 2
    gpio.analogWrite(X_PIN, node + vx)
    gpio.analogWrite(Y_PIN, node + vy)
    gpio.analogWrite(COMMON_PIN, node + vc)
end

local function setBeamOn(on)
    if BLANK_PIN then gpio.write(BLANK_PIN, on) end
end

-- ---------------------------------------------------------------------------
-- Shapes. Each returns a list of strokes; a stroke is a list of {x, y} points in -1..1.
-- Straight edges only need their corners: the CRT draws the lines in between.

local function circle(cx, cy, r, n, from, to)
    from, to = from or 0, to or 2 * math.pi
    local pts = {}
    for i = 0, n do
        local a = from + (to - from) * i / n
        pts[#pts + 1] = { cx + r * math.cos(a), cy + r * math.sin(a) }
    end
    return pts
end

local shapes = {}

function shapes.heart()
    local pts = {}
    for i = 0, 48 do
        local t = i / 48 * 2 * math.pi
        local x = 16 * math.sin(t) ^ 3
        local y = 13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)
        pts[#pts + 1] = { x / 17, y / 17 + 0.1 }
    end
    return { pts }
end

function shapes.star()
    local pts = {}
    for i = 0, 5 do
        local a = math.pi / 2 + i * 4 * math.pi / 5 -- every second corner of a pentagon
        pts[#pts + 1] = { math.cos(a), math.sin(a) }
    end
    return { pts }
end

function shapes.spiral()
    local pts = {}
    for i = 0, 80 do
        local a, r = i / 80 * 6 * math.pi, i / 80
        pts[#pts + 1] = { r * math.cos(a), r * math.sin(a) }
    end
    return { pts }
end

function shapes.smiley()
    return {
        circle(0, 0, 1, 36),                             -- face
        circle(-0.35, 0.35, 0.12, 8),                    -- left eye
        circle(0.35, 0.35, 0.12, 8),                     -- right eye
        circle(0, 0.05, 0.6, 14, math.pi * 1.15, math.pi * 1.85), -- mouth
    }
end

-- Animated shapes get the frame number.
local animated = {}

function animated.lissajous(frame)
    local pts, phase = {}, frame * 0.15
    for i = 0, 60 do
        local t = i / 60 * 2 * math.pi
        pts[#pts + 1] = { math.sin(3 * t + phase), math.sin(2 * t) }
    end
    return { pts }
end

-- A rotating wire-frame cube, drawn as one path that covers all 12 edges.
local CUBE = { { -1, -1, -1 }, { 1, -1, -1 }, { 1, 1, -1 }, { -1, 1, -1 },
               { -1, -1, 1 }, { 1, -1, 1 }, { 1, 1, 1 }, { -1, 1, 1 } }
local CUBE_PATH = { 1, 2, 3, 4, 1, 5, 6, 2, 6, 7, 3, 7, 8, 4, 8, 5 }

function animated.cube(frame)
    local a, b = frame * 0.12, frame * 0.07
    local pts = {}
    for _, index in ipairs(CUBE_PATH) do
        local x, y, z = table.unpack(CUBE[index])
        x, z = x * math.cos(a) - z * math.sin(a), x * math.sin(a) + z * math.cos(a)
        y, z = y * math.cos(b) - z * math.sin(b), y * math.sin(b) + z * math.cos(b)
        local p = 2.2 / (4 + z) -- perspective
        pts[#pts + 1] = { x * p * 0.75, y * p * 0.75 }
    end
    return { pts }
end

-- ---------------------------------------------------------------------------

local name = ... or "heart"
local shape = shapes[name] or animated[name]
if not shape then
    local names = {}
    for k in pairs(shapes) do names[#names + 1] = k end
    for k in pairs(animated) do names[#names + 1] = k end
    table.sort(names)
    error("Unknown shape '" .. name .. "'. Try: " .. table.concat(names, ", "), 0)
end

print("Drawing " .. name .. " on the CRT. Ctrl+T to stop.")
local frame = 0
while true do
    local strokes = shape(frame)
    local count = 0
    for _, stroke in ipairs(strokes) do count = count + #stroke end
    if count > MAX_POINTS then print(("Warning: %d points per frame, the CRT trail only shows ~%d"):format(count, MAX_POINTS)) end

    local scale = maxScale()
    if scale <= 0 then
        print("Waiting for power...")
        repeat sleep(1) until maxScale() > 0
        scale = maxScale()
    end
    for _, stroke in ipairs(strokes) do
        setBeamOn(false)
        beam(stroke[1][1], stroke[1][2], scale)
        sleep(0.05) -- one game tick: let the beam jump to the stroke's start
        setBeamOn(true)
        for i = 2, #stroke do
            beam(stroke[i][1], stroke[i][2], scale)
            sleep(0.05)
        end
    end
    frame = frame + 1
end
