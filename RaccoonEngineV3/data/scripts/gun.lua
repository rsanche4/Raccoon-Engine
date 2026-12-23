-- gun.lua: the double-barrelled shotgun. It fires twice, then you press R.

local gun = {}

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local FONT = "system_font.ttf"
local LEFT, TOP = W / 2 - 170, H - 200
local RELOAD_FRAMES = 60

local shells, wait, reloading, down, kick, frame

function gun.start()
    shells, wait, reloading, down, kick, frame = 2, 0, 0, 200, 0, 0
end

-- Returns true in the frame it fires.
function gun.update()
    frame = frame + 1
    wait = wait - 1
    kick = kick * 0.8

    -- How far down the gun is held. It drops when it is empty, and between the steps of a reload.
    local target = shells == 0 and 90 or 0
    if reloading > 0 then
        reloading = reloading - 1
        target = (reloading > 50 or reloading < 14 and reloading > 8) and 220 or 0
        if reloading == 48 then RA:audioPlaySE("gun_open.wav", false, 0.85) end
        if reloading == 26 then RA:audioPlaySE("gun_empty.wav", false, 0.9) end
        if reloading == 8 then
            RA:audioPlaySE("gun_close.wav", false, 0.85)
            shells = 2
        end
    end
    down = down + (target - down) * 0.3

    if reloading > 0 then return false end
    if shells < 2 and RA:inputGetKeyStatus(true, "r") then
        reloading = RELOAD_FRAMES
    elseif RA:inputGetKeyStatus(true, "mouse_left") and wait <= 0 then
        if shells == 0 then
            RA:audioPlaySE("gun_empty.wav", false, 0.9)
        else
            shells = shells - 1
            wait = 18
            kick = 45
            RA:audioPlaySE("shotgun.wav", false, 0.9)
            return true
        end
    end
    return false
end

function gun.draw()
    local picture = "gun.png"
    if reloading > 26 and reloading <= 50 then picture = "gun_open.png" end
    if reloading > 8 and reloading <= 26 then picture = "gun_loaded.png" end
    local y = TOP + down + kick
    if wait > 14 then RA:uiDraw("gun_flash.png", W / 2 - 90, y - 66, 2, 0.5) end
    RA:uiDraw(picture, LEFT, y, 2, 0.5)

    for i = 1, 2 do
        RA:uiDraw("shell.png", W - 80 + i * 24 - 24, H - 62, 1.5, i <= shells and 0.5 or 0.12)
    end
    if shells == 0 and reloading == 0 and frame % 30 < 20 then
        local text = "RELOAD!  PRESS R"
        local width = RA:uiTextWidth(text, FONT)
        RA:uiFillRect((W - width) / 2 - 10, 300, width + 20, 28, 15 * 256, 0.35)
        RA:uiText(text, (W - width) / 2, 304, FONT, 1)
    end
end

return gun
