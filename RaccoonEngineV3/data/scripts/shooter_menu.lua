-- shooter_menu.lua: the title screen. The arena turns slowly behind it; Enter starts the game.

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local FONT = "system_font.ttf"
local BLACK = 0                         -- a palette colour, for uiFillRect

RA:worldLoadMap("arena.rmap")
RA:worldSetSkybox("arena_sky.png", 0.5)
RA:playerSetWalk(1.0, 0, 0)

local direction = 0
local frame = 0

local function centred(text, y, brightness)
    RA:uiText(text, math.floor((W - RA:uiTextWidth(text, FONT)) / 2), y, FONT, brightness)
end

function update()
    frame = frame + 1
    direction = (direction + 0.003) % (2 * math.pi)
    RA:playerSetPosition(6, 2.5, 6, direction)    -- on top of the pyramid, whatever keys are held

    RA:uiFillRect(150, 130, W - 300, 200, BLACK, 0.5)
    centred("GHOST ARENA", 155, 1)
    centred("WASD to move, mouse to look", 200, 0.8)
    centred("Left mouse to shoot, Space to jump", 222, 0.8)
    centred("Best score: " .. math.floor(RA:storeGet("best_score") or 0), 250, 0.8)
    if frame % 60 < 40 then centred("Press ENTER", 290, 1) end

    if RA:inputGetKeyStatus(true, "enter") then
        RA:scriptReload("shooter.lua")            -- so a second game starts from the beginning
        RA:scriptAdd("shooter.lua", 10)
        RA:scriptEndByName("shooter_menu.lua")
    elseif RA:inputGetKeyStatus(true, "esc") then
        RA:systemQuit()
    end
end
