-- puff.lua: a small cloud that grows and disappears. For shots that hit something.

function update(x, y, z, size, light, image, id, radius, direction)
    local me = RA:entityData(id)
    me.age = (me.age or 0) + 1
    if me.age > 14 then
        RA:entityRemoveSprite(id)
    else
        RA:entityUpsertSprite(id, x, y + 0.01, z, size * 1.06, 0.5, image, "puff.lua", 0, 0)
    end
end
