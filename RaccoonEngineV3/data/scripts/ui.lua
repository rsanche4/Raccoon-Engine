-- ui.lua: draws the letters, bars and panels that every screen uses. Load it with RA:scriptImport("ui.lua").

local ui = {}

ui.BLACK, ui.YELLOW = 1 * 256 + 2, 15 * 256 + 13 * 16 + 4      -- red * 256 + green * 16 + blue
local PANEL, EDGE, KEY = 2 * 256 + 1 * 16 + 4, 7 * 256 + 5 * 16 + 10, 12 * 256 + 12 * 16 + 14
local STEP = 14                                                -- from one letter to the next

function ui.width(text, scale)
    return (#text * STEP + 2) * scale
end

-- Every letter is a picture, letter_A.png and so on: A to Z and 0 to 9.
function ui.text(text, x, y, scale, brightness)
    for i = 1, #text do
        local c = text:sub(i, i)
        if c ~= " " then RA:uiDraw("letter_" .. c .. ".png", x + (i - 1) * STEP * scale, y, scale, brightness or 0.5) end
    end
end

function ui.centred(text, x, y, scale, brightness)
    ui.text(text, math.floor(x - ui.width(text, scale) / 2), y, scale, brightness)
end

function ui.panel(x, y, w, h, edge)
    RA:uiFillRect(x, y, w, h, ui.BLACK, 0.5)
    RA:uiFillRect(x + 2, y + 2, w - 4, h - 4, edge or EDGE, 0.5)
    RA:uiFillRect(x + 4, y + 4, w - 8, h - 8, PANEL, 0.5)
end

-- Ten blocks that go from green to red. value is 0 to 100.
function ui.bar(x, y, value)
    local color = 4 * 256 + 13 * 16 + 5
    if value <= 60 then color = 15 * 256 + 11 * 16 + 2 end
    if value <= 30 then color = 15 * 256 + 3 * 16 + 3 end
    RA:uiFillRect(x, y, 134, 22, ui.BLACK, 0.5)
    for i = 0, 9 do
        local full = value > i * 10
        local left = x + 3 + i * 13
        RA:uiFillRect(left, y + 3, 11, 16, full and color or PANEL, 0.5)
        if full then RA:uiFillRect(left, y + 3, 11, 4, color, 0.75) end     -- a shine along the top
    end
end

-- A key on the keyboard and what it does. Returns where the next one can start.
function ui.key(key, text, x, y)
    local w = ui.width(key, 1) + 12
    RA:uiFillRect(x, y, w, 28, ui.BLACK, 0.5)
    RA:uiFillRect(x + 2, y + 2, w - 4, 24, KEY, 0.25)
    RA:uiFillRect(x + 2, y + 2, w - 4, 20, KEY, 0.42)
    ui.text(key, x + 6, y + 3, 1)
    ui.text(text, x + w + 6, y + 3, 1)
    return x + w + 6 + ui.width(text, 1) + 22
end

-- A centred row of keys: { { "ESC", "BACK" }, { "ENTER", "PLAY" } }
function ui.keys(list, y)
    local total = -22
    for _, k in ipairs(list) do total = total + ui.width(k[1], 1) + ui.width(k[2], 1) + 40 end
    local x = math.floor((RA:uiScreenWidth() - total) / 2)
    for _, k in ipairs(list) do x = ui.key(k[1], k[2], x, y) end
end

return ui
