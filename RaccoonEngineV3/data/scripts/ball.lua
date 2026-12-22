-- ball.lua: flies straight until it hits a ghost or a wall. shooter.lua sets the speeds.

function update(x, y, z, size, light, image, id, radius, direction)
    local me = RA:entityData(id)
    local new_x, new_y, new_z = x + me.speed_x, y + me.speed_y, z + me.speed_z

    if not RA:worldCanSee(x, y, z, new_x, new_y, new_z) then
        RA:entityRemoveSprite(id)
        return
    end

    for _, other in ipairs(RA:entityFindNear(new_x, new_z, 0.5)) do
        if RA:entityData(other).is_ghost and math.abs(RA:entityGet(other).y - new_y) < 0.6 then
            RA:entityRemoveSprite(other)
            RA:entityRemoveSprite(id)
            RA:storeSet("score", RA:storeGet("score") + 1)
            RA:audioPlaySE("arena_pop.wav", false, 0.8)
            return
        end
    end

    RA:entityUpsertSprite(id, new_x, new_y, new_z, size, 0.5, image, "ball.lua", radius, direction)
end
