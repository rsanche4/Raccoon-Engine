-- flicker.lua: makes a torch or a fire flicker. Attached to sprites in the map editor.

function update(x, y, z, size, light, image, id, radius, direction)
    if math.random() < 0.2 then
        RA:entityUpsertSprite(id, x, y, z, size, 1 + math.random() * 0.24, image, "flicker.lua", radius, direction)
    end
end
