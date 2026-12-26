-- weather.lua: rain, snow and embers, drawn on the screen over the world.

local weather = {}

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local TURN = 400                        -- how far things move over the screen when you turn
local RAIN, DROP, SNOW = 9 * 256 + 11 * 16 + 14, 12 * 256 + 14 * 16 + 15, 4095
local EMBERS = { 15 * 256 + 8 * 16 + 2, 15 * 256 + 12 * 16 + 5, 14 * 256 + 4 * 16 + 1 }
local HOW_MANY = { rain = 220, snow = 220, embers = 50 }

local kind, sky, bits, drops, last_direction, frame, flash, next_flash

function weather.start(new_kind, new_sky)
    kind, sky = new_kind, new_sky
    bits, drops, frame, flash, next_flash = {}, {}, 0, 0, 300
    last_direction = RA:playerGetDirection()
    for i = 1, HOW_MANY[kind] or 0 do
        bits[i] = { x = math.random(0, W), y = math.random(0, H), near = math.random() }
    end
    for i = 1, kind == "rain" and 14 or 0 do
        drops[i] = { x = math.random(0, W), y = math.random(0, H), wait = math.random(200) }
    end
end

local function lightning()
    if frame == next_flash then
        flash = 14
        next_flash = frame + math.random(500, 1300)
        RA:audioPlaySE("thunder.wav", false, 0.45)
    end
    if flash > 0 then
        flash = flash - 1
        RA:worldSetSkybox(sky, (flash > 9 or flash == 5 or flash == 6) and 0.85 or 0.5)
    end
end

function weather.draw()
    if not kind then return end
    frame = frame + 1
    if kind == "rain" then lightning() end

    -- Turning left moves what you see to the right.
    local direction = RA:playerGetDirection()
    local turned = (direction - last_direction + math.pi) % (2 * math.pi) - math.pi
    last_direction = direction

    -- Nothing falls under a roof.
    local x, z = math.floor(RA:playerGetPosition(0)), math.floor(RA:playerGetPosition(2))
    if RA:worldGetCellCeilHeight(x, z) < 3 then return end

    for i, bit in ipairs(bits) do
        bit.x = (bit.x + turned * TURN) % W
        if kind == "rain" then
            bit.y = bit.y + 16 + bit.near * 14
            RA:uiFillRect(bit.x, bit.y, bit.near > 0.8 and 2 or 1, 8 + bit.near * 14, RAIN, 0.35 + bit.near * 0.2)
        elseif kind == "snow" then
            local size = 1 + math.floor(bit.near * 3.5)
            bit.y = bit.y + 1 + bit.near * 2.5
            bit.x = (bit.x + math.sin(frame * 0.02 + i) * 0.8 + 0.4) % W
            RA:uiFillRect(bit.x, bit.y, size, size, SNOW, 0.5)
        else
            local size = 1 + math.floor(bit.near * 2.5)
            bit.y = bit.y - 0.8 - bit.near * 2
            bit.x = (bit.x + math.sin(frame * 0.05 + i) * 1.2) % W
            RA:uiFillRect(bit.x, bit.y, size, size, EMBERS[i % 3 + 1], 0.5)
        end
        if bit.y > H then bit.x, bit.y = math.random(0, W), -20 end
        if bit.y < -20 then bit.x, bit.y = math.random(0, W), H end
    end

    -- Drops on your glasses: they stay for a moment, then run down.
    for _, drop in ipairs(drops) do
        drop.wait = drop.wait - 1
        if drop.wait < 0 then drop.y = drop.y + 3 end
        if drop.y > H then drop.x, drop.y, drop.wait = math.random(0, W), math.random(0, 300), math.random(60, 240) end
        RA:uiFillRect(drop.x, drop.y, 4, 6, DROP, 0.4)
        RA:uiFillRect(drop.x + 1, drop.y + 1, 1, 2, SNOW, 0.5)
    end
end

return weather
