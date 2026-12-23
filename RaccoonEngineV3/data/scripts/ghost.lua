-- ghost.lua: walks to the player around walls and up stairs, and hurts them when it gets there.

local path = RA:scriptImport("path.lua")
local DAMAGE = 10                       -- one bar
local TURN = 0.1                        -- the most it turns in one frame, so it never spins around

function update(x, y, z, size, light, image, id, radius, direction)
    local dx = RA:playerGetPosition(0) - x
    local dz = RA:playerGetPosition(2) - z

    -- The steps make sure it can't reach you through a fence, or from below a ledge.
    if dx * dx + dz * dz < 0.75 * 0.75 and (path.steps(x, z) or 9) <= 2 then
        RA:storeSet("health", RA:storeGet("health") - DAMAGE)
        RA:audioPlaySE("ghost_hit.wav", false, 1)
        RA:entityRemoveSprite(id)
        return
    end

    -- No way there, or already next to you? Then go straight.
    local way = path.direction(x, z) or math.atan2(dz, dx)
    local me = RA:entityData(id)
    local speed = me.speed
    if not RA:entityMove(id, way, speed) then
        -- Something is in the way, maybe another ghost. A random step aside stops them
        -- from blocking each other forever.
        RA:entityMove(id, way + (math.random() - 0.5) * 4, speed)
    end

    -- Moving also turns it, even for a step aside. So turn it back, to look where it wants to go.
    local turn = (way - (me.face or way) + math.pi) % (2 * math.pi) - math.pi
    me.face = ((me.face or way) + math.max(-TURN, math.min(TURN, turn))) % (2 * math.pi)
    local now = RA:entityGet(id)
    RA:entityUpsertSprite(id, now.x, now.y, now.z, size, now.light, image, "ghost.lua", radius, me.face)
end
