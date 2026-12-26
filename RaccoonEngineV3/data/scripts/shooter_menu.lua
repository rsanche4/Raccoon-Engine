-- shooter_menu.lua: the title screen, and the screen where you pick a map.

local maps = RA:scriptImport("maps.lua")
local ui = RA:scriptImport("ui.lua")

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local CARD_W, CARD_H = 176, 132                 -- the size of the map pictures
local GAP_X, GAP_Y = 26, 50
local TITLE = { "START", "EXIT" }
local MENU_X = 480                              -- the middle of the buttons, right of the man in the picture

local screen = RA:storeGet("menu_screen") or "title"
local title_choice = 1
local map_choice = RA:storeGet("map") or 1

RA:audioPlayBGM("menu.wav", true, 0.45)

local function pressed(key)
    return RA:inputGetKeyStatus(true, key)
end

local function titleScreen()
    RA:uiDraw("title.png", 0, 0, 1, 0.5)
    for i, text in ipairs(TITLE) do
        local y, chosen = 334 + i * 50, i == title_choice
        ui.panel(MENU_X - 100, y - 6, 200, 46, chosen and ui.YELLOW or nil)
        ui.centred(text, MENU_X, y, 2, chosen and 0.5 or 0.25)
        if chosen then RA:uiDraw("icon_ghost.png", MENU_X - 144, y, 1, 0.5) end
    end
    if pressed("arrow_up") or pressed("arrow_down") or pressed("w") or pressed("s") then
        title_choice = 3 - title_choice
        RA:audioPlaySE("menu_move.wav", false, 0.25)
    elseif pressed("enter") then
        RA:audioPlaySE("menu_pick.wav", false, 0.25)
        if title_choice == 1 then screen = "maps" else RA:systemQuit() end
    elseif pressed("esc") then
        RA:systemQuit()
    end
end

local function mapScreen()
    RA:uiDraw("title.png", 0, 0, 1, 0.1)
    ui.centred("CHOOSE A MAP", W / 2, 3, 2)
    for i, map in ipairs(maps) do
        local column, row = (i - 1) % 3, math.floor((i - 1) / 3)
        local x = (W - 3 * CARD_W - 2 * GAP_X) / 2 + column * (CARD_W + GAP_X)
        local y = 48 + row * (CARD_H + GAP_Y)
        local chosen = i == map_choice
        ui.panel(x - 6, y - 6, CARD_W + 12, CARD_H + 12, chosen and ui.YELLOW or nil)
        RA:uiDraw(map.picture, x, y, 1, chosen and 0.5 or 0.28)
        ui.centred(map.name, x + CARD_W / 2, y + CARD_H + 7, 1, chosen and 0.5 or 0.25)
        local best = RA:storeGet("best " .. map.file)
        if best then ui.centred("BEST " .. math.floor(best), x + CARD_W / 2, y + CARD_H + 24, 1, 0.35) end
    end
    ui.keys({ { "WASD", "MOVE" }, { "MOUSE", "LOOK" }, { "CLICK", "SHOOT" } }, 412)
    ui.keys({ { "SPACE", "JUMP" }, { "ENTER", "PLAY" }, { "ESC", "BACK" } }, 446)

    local step = 0
    if pressed("arrow_right") or pressed("d") then step = 1 end
    if pressed("arrow_left") or pressed("a") then step = -1 end
    if pressed("arrow_up") or pressed("arrow_down") or pressed("w") or pressed("s") then step = 3 end
    if step ~= 0 then
        map_choice = (map_choice - 1 + step) % #maps + 1
        RA:audioPlaySE("menu_move.wav", false, 0.25)
    elseif pressed("esc") then
        screen = "title"
    elseif pressed("enter") then
        RA:audioPlaySE("menu_pick.wav", false, 0.25)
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
