-- shooter_menu.lua: the title screen, and the screen where you pick a map.

local maps = RA:scriptImport("maps.lua")

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local FONT = "system_font.ttf"
local BLACK, YELLOW = 0, 15 * 256 + 13 * 16 + 4
local CARD_W, CARD_H = 176, 132                 -- the size of the map pictures
local GAP_X, GAP_Y = 26, 58
local TITLE = { "START", "EXIT" }

local screen = RA:storeGet("menu_screen") or "title"
local title_choice = 1
local map_choice = RA:storeGet("map") or 1

RA:audioPlayBGM("menu.wav", true, 0.9)

local function pressed(key)
    return RA:inputGetKeyStatus(true, key)
end

local function centred(text, x, y, brightness)
    RA:uiText(text, math.floor(x - RA:uiTextWidth(text, FONT) / 2), y, FONT, brightness)
end

local function titleScreen()
    RA:uiDraw("title.png", 0, 0, 1, 0.5)
    for i, text in ipairs(TITLE) do
        local y = 365 + i * 36
        if i == title_choice then
            RA:uiFillRect(W / 2 - 82, y - 7, 164, 30, YELLOW, 0.5)
            RA:uiFillRect(W / 2 - 80, y - 5, 160, 26, 5 * 256 + 5, 0.5)
        end
        centred(text, W / 2, y, i == title_choice and 1 or 0.6)
    end
    if pressed("arrow_up") or pressed("arrow_down") then
        title_choice = 3 - title_choice
        RA:audioPlaySE("menu_move.wav", false, 0.85)
    elseif pressed("enter") then
        RA:audioPlaySE("menu_pick.wav", false, 0.85)
        if title_choice == 1 then screen = "maps" else RA:systemQuit() end
    elseif pressed("esc") then
        RA:systemQuit()
    end
end

local function mapScreen()
    RA:uiDraw("title.png", 0, 0, 1, 0.1)
    centred("CHOOSE A MAP", W / 2, 24, 1)
    for i, map in ipairs(maps) do
        local column, row = (i - 1) % 3, math.floor((i - 1) / 3)
        local x = (W - 3 * CARD_W - 2 * GAP_X) / 2 + column * (CARD_W + GAP_X)
        local y = 62 + row * (CARD_H + GAP_Y)
        local chosen = i == map_choice
        if chosen then RA:uiFillRect(x - 5, y - 5, CARD_W + 10, CARD_H + 10, YELLOW, 0.5) end
        RA:uiDraw(map.picture, x, y, 1, chosen and 0.5 or 0.28)
        centred(map.name, x + CARD_W / 2, y + CARD_H + 10, chosen and 1 or 0.5)
        local best = RA:storeGet("best " .. map.file)
        if best then centred("Best: " .. math.floor(best), x + CARD_W / 2, y + CARD_H + 28, 0.6) end
    end
    centred("Arrows: choose    Enter: play    Esc: back", W / 2, 440, 0.7)

    local step = 0
    if pressed("arrow_right") then step = 1 end
    if pressed("arrow_left") then step = -1 end
    if pressed("arrow_up") or pressed("arrow_down") then step = 3 end
    if step ~= 0 then
        map_choice = (map_choice - 1 + step) % #maps + 1
        RA:audioPlaySE("menu_move.wav", false, 0.85)
    elseif pressed("esc") then
        screen = "title"
    elseif pressed("enter") then
        RA:audioPlaySE("menu_pick.wav", false, 0.85)
        RA:storeSet("map", map_choice)
        RA:storeSet("menu_screen", "maps")          -- come back here after the game
        RA:scriptReload("shooter.lua")              -- so a second game starts from the beginning
        RA:scriptAdd("shooter.lua", 10)
        RA:scriptEndByName("shooter_menu.lua")
    end
end

function update()
    if screen == "title" then titleScreen() else mapScreen() end
end
