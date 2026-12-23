-- heart.lua: the bonus heart. It spins, floats and disappears after a while. Touch it for full health.

local STAYS = 20 * 60                   -- frames, so 20 seconds
local BONUS = 10                        -- points, if you didn't need the health

function update(x, y, z, size, light, image, id, radius, direction)
    local me = RA:entityData(id)
    me.age = (me.age or 0) + 1
    me.y = me.y or y
    local dx, dy, dz = RA:playerGetPosition(0) - x, RA:playerGetPosition(1) - me.y, RA:playerGetPosition(2) - z
    if dx * dx + dz * dz < 0.8 * 0.8 and math.abs(dy) < 1.5 then
        if RA:storeGet("health") >= 100 then
            RA:storeSet("score", RA:storeGet("score") + BONUS)
            RA:storeSet("message", "BONUS " .. BONUS)
        else
            RA:storeSet("health", 100)
            RA:storeSet("message", "FULL HEALTH")
        end
        RA:audioPlaySE("heart_get.wav", false, 0.95)
        RA:entityRemoveSprite(id)
    elseif me.age > STAYS then
        RA:entityRemoveSprite(id)
    else
        -- It blinks in the last 5 seconds, and glows and sparkles all the time.
        local shown = me.age < STAYS - 300 or me.age % 20 < 12
        local light_now = 0.52 + math.sin(me.age * 0.2) * 0.04
        RA:entityUpsertSprite(id, x, me.y + math.sin(me.age * 0.07) * 0.18, z, shown and 300 or 1, light_now, image,
                              "heart.lua", 0, me.age * 0.05 % (2 * math.pi))
        if me.age % 5 == 0 then
            local a = math.random() * 2 * math.pi
            RA:entityUpsertSprite("sparkle" .. me.age, x + math.cos(a) * 0.45, me.y + math.random() - 0.5,
                                  z + math.sin(a) * 0.45, 45, 0.5, "sparkle.png", "puff.lua", 0, 0)
        end
    end
end
