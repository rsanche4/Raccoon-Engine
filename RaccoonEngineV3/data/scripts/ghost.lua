-- ghost.lua: walks to the player around walls and up stairs, and hurts them when it gets there.

local path = RA:scriptImport("path.lua")
local DAMAGE = 20

function update(x, y, z, size, light, image, id, radius, direction)
    local dx = RA:playerGetPosition(0) - x
    local dz = RA:playerGetPosition(2) - z

    -- The steps make sure it can't reach you through a fence, or from below a ledge.
    if dx * dx + dz * dz < 0.75 * 0.75 and (path.steps(x, z) or 9) <= 2 then
        RA:storeSet("health", RA:storeGet("health") - DAMAGE)
        RA:audioPlaySE("arena_hurt.wav", false, 0.8)
        RA:entityRemoveSprite(id)
        return
    end

    -- No way there, or already next to you? Then go straight.
    local way = path.direction(x, z) or math.atan2(dz, dx)
    local speed = RA:entityData(id).speed
    if not RA:entityMove(id, way, speed) then
        -- Something is in the way, maybe another ghost. A random step aside stops them
        -- from blocking each other forever.
        RA:entityMove(id, way + (math.random() - 0.5) * 4, speed)
    end
end
