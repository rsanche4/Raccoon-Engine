-- maps.lua: the maps you can pick in the menu, and what is special about each of them.
-- To add a map, add a table to the list at the bottom.

-- Makes water or lava flow: "beach_water" becomes beach_water0.png to beach_water3.png in turn.
-- It changes a few cells every frame, so it runs over the map like a wave.
local function flowing(name, brightness)
    local cells, next_cell, picture = {}, 1, 0
    for z = 0, RA:worldGetMapHeight() - 1 do
        for x = 0, RA:worldGetMapWidth() - 1 do
            if RA:worldGetCellTexture(x, z, 0) == name .. "0.png" then table.insert(cells, { x, z }) end
        end
    end
    return function()
        for _ = 1, math.ceil(#cells / 24) do
            local cell = cells[next_cell]
            RA:worldSetCellSurface(cell[1], cell[2], 0, name .. picture .. ".png", brightness, 1, false)
            next_cell = next_cell + 1
            if next_cell > #cells then next_cell, picture = 1, (picture + 1) % 4 end
        end
    end
end

local beach = { name = "BEACH", file = "beach.rmap", picture = "map_beach.png", sky = "beach_sky.png",
                sound = "sea.wav", ghosts = { "ghost_orange.png", "ghost_pink.png" },
                x = 30, z = 23, direction = 3.1 }
function beach.start() beach.flow = flowing("beach_water", 0.5) end
function beach.update() beach.flow() end

local city = { name = "RAINY CITY", file = "city.rmap", picture = "map_city.png", sky = "city_sky.png",
               sound = "rain.wav", weather = "rain", ghosts = { "ghost.png", "ghost_cyan.png" },
               x = 10, z = 10, direction = 0.75 }

-- The maze has dots to eat: 1 point each, and the big ones give 25 health. Its tunnel leads round.
local maze = { name = "DUNGEON MAZE", file = "maze.rmap", picture = "map_maze.png", sky = "arena_sky.png",
               x = 9.5, z = 5.5, direction = 0,
               ghosts = { "ghost_red.png", "ghost_pink.png", "ghost_cyan.png", "ghost_orange.png" } }
local BIG_DOTS = { ["1,19"] = true, ["17,19"] = true, ["1,5"] = true, ["17,5"] = true }

function maze.start()
    maze.dots, maze.dots_left = {}, 0
    for z = 0, RA:worldGetMapHeight() - 1 do
        for x = 0, RA:worldGetMapWidth() - 1 do
            if RA:worldGetCellFloorHeight(x, z) == 0 and not (x == 9 and z == 5) then   -- not where you start
                local cell = x .. "," .. z
                local big = BIG_DOTS[cell]
                RA:entityUpsertSprite("dot" .. cell, x + 0.5, 0.45, z + 0.5, big and 130 or 60, 0.5,
                                      big and "big_dot.png" or "dot.png", nil, 0, 0)
                maze.dots[cell] = true
                maze.dots_left = maze.dots_left + 1
            end
        end
    end
end

function maze.update(x, y, z)
    local cell = math.floor(x) .. "," .. math.floor(z)
    if maze.dots[cell] then
        maze.dots[cell] = nil
        maze.dots_left = maze.dots_left - 1
        RA:entityRemoveSprite("dot" .. cell)
        RA:storeSet("score", RA:storeGet("score") + 1)
        if BIG_DOTS[cell] then RA:storeSet("health", math.min(100, RA:storeGet("health") + 25)) end
        RA:audioPlaySE(BIG_DOTS[cell] and "big_dot.wav" or "dot.wav", false, 0.15)
        if maze.dots_left == 0 then maze.start() end       -- all eaten: a new set
    end
    if x < 0.45 then RA:playerSetPosition(18.4, y, z, RA:playerGetDirection()) end
    if x > 18.55 then RA:playerSetPosition(0.6, y, z, RA:playerGetDirection()) end
end

local arena = { name = "THE ARENA", file = "arena.rmap", picture = "map_arena.png", sky = "arena_sky.png",
                sound = "wind.wav", ghosts = { "ghost.png" }, x = 13, z = 12.5, direction = 4.9 }

local cabin = { name = "SNOWY CABIN", file = "cabin.rmap", picture = "map_cabin.png", sky = "snow_sky.png",
                sound = "wind.wav", weather = "snow", ghosts = { "ghost_cyan.png", "ghost_green.png" },
                fog = { color = 12 * 256 + 13 * 16 + 14, near = 4, far = 22 },
                x = 20.5, z = 9, direction = 1.57 }

-- Standing in the lava hurts.
local volcano = { name = "VOLCANO", file = "volcano.rmap", picture = "map_volcano.png", sky = "lava_sky.png",
                  sound = "lava.wav", weather = "embers", ghosts = { "ghost_red.png", "ghost_orange.png" },
                  x = 18, z = 29.5, direction = 4.71 }
function volcano.start()
    volcano.flow = flowing("lava", 0.54)
    volcano.burn_wait = 0
end
function volcano.update(x, y, z)
    volcano.flow()
    volcano.burn_wait = volcano.burn_wait - 1
    if y < 1.1 and volcano.burn_wait <= 0 and RA:worldGetCellFloorHeight(math.floor(x), math.floor(z)) == 0 then
        RA:storeSet("health", math.max(0, RA:storeGet("health") - 5))
        RA:audioPlaySE("arena_hurt.wav", false, 0.15)
        volcano.burn_wait = 30
    end
end

return { arena, beach, city, maze, cabin, volcano }
