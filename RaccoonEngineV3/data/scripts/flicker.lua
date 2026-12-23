-- flicker.lua: makes a torch or a fire flicker. Attached to sprites in the map editor.

function update(x, y, z, size, light, image, id, radius, direction)
    if math.random() < 0.2 then
        RA:entityUpsertSprite(id, x, y, z, size, 0.5 + math.random() * 0.12, image, "flicker.lua", radius, direction)
    end
end
