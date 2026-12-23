-- path.lua: finds the way to the player. Use it with RA:scriptImport("path.lua").
--
-- It counts how many steps every cell of the map is from the player: the player's cell is 0,
-- the cells next to it are 1, and so on outwards. Then the way to the player, from anywhere,
-- is to keep walking to a cell with a lower number. It works for any map.

local path = {}

local CLIMB = 0.8                       -- the highest step a ghost can go up
local SIDES = { {1, 0}, {-1, 0}, {0, 1}, {0, -1} }

local width, height
local ways = {}                         -- ways[a][b] is true if you can walk from cell a to cell b
local steps = {}                        -- how far each cell is from the player
local player_cell = nil

local function cellAt(x, z)
    return math.floor(z) * width + math.floor(x)
end

local function canWalk(x, z, side)
    local to_x, to_z = x + side[1], z + side[2]
    if to_x < 0 or to_z < 0 or to_x >= width or to_z >= height then return false end
    local floor, to_floor = RA:worldGetCellFloorHeight(x, z), RA:worldGetCellFloorHeight(to_x, to_z)
    if to_floor >= floor + CLIMB or RA:worldGetCellCeilHeight(to_x, to_z) <= floor + CLIMB then return false end
    -- The line between the two cells: orientation 0 is crossed going along x, 1 along z.
    return not RA:worldGetEdgeSolid(math.max(x, to_x), math.max(z, to_z), side[1] ~= 0 and 0 or 1)
end

-- Call this once after loading a map.
function path.load()
    width, height = RA:worldGetMapWidth(), RA:worldGetMapHeight()
    ways, steps, player_cell = {}, {}, nil
    for z = 0, height - 1 do
        for x = 0, width - 1 do
            local from = {}
            for _, side in ipairs(SIDES) do
                if canWalk(x, z, side) then from[cellAt(x + side[1], z + side[2])] = true end
            end
            ways[cellAt(x, z)] = from
        end
    end
end

-- Call this every frame. It only counts again when the player is in another cell.
function path.update(player_x, player_z)
    local cell = cellAt(player_x, player_z)
    if cell == player_cell then return end
    player_cell = cell
    steps = { [cell] = 0 }
    local todo, next_todo = { cell }, 1
    while todo[next_todo] do
        local to = todo[next_todo]
        next_todo = next_todo + 1
        for _, side in ipairs(SIDES) do
            local from = to + side[1] + side[2] * width
            if ways[from] and ways[from][to] and not steps[from] then
                steps[from] = steps[to] + 1
                table.insert(todo, from)
            end
        end
    end
end

-- How many steps (x, z) is from the player. nil if there is no way.
function path.steps(x, z)
    return steps[cellAt(x, z)]
end

-- The direction to walk in from (x, z). nil if there is no way, or it is the next cell already.
function path.direction(x, z)
    local cell = cellAt(x, z)
    if not steps[cell] or steps[cell] <= 1 then return nil end
    local go_x, go_z = 0, 0
    for _, side in ipairs(SIDES) do
        local to = cell + side[1] + side[2] * width
        if ways[cell][to] and steps[to] and steps[to] < steps[cell] then
            if go_x == 0 then go_x = side[1] end
            if go_z == 0 then go_z = side[2] end
        end
    end
    -- Only cut a corner if the cell on the other side of it is closer too.
    if go_x ~= 0 and go_z ~= 0 then
        local corner = steps[cell + go_x + go_z * width]
        if not corner or corner >= steps[cell] then go_z = 0 end
    end
    -- To the middle of the next cell, so it stays clear of corners.
    return math.atan2(math.floor(z) + 0.5 + go_z - z, math.floor(x) + 0.5 + go_x - x)
end

return path
