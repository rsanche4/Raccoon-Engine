-- shooter.lua: the game. Makes the ghosts, works out what a shot hits, and draws score and health.
-- The menu stores which map to play. The other parts are in their own files:
--   maps.lua     the list of maps and what is special about each
--   gun.lua      the shotgun: firing, reloading, drawing it
--   weather.lua  rain, snow and embers
--   path.lua     how ghosts find you
--   ghost.lua, puff.lua, flicker.lua   run once for every ghost, puff of smoke and torch

local map = RA:scriptImport("maps.lua")[RA:storeGet("map")]
local gun = RA:scriptImport("gun.lua")
local weather = RA:scriptImport("weather.lua")
local path = RA:scriptImport("path.lua")

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local FONT = "system_font.ttf"
local BLACK, RED = 0, 15 * 256          -- palette colours are red * 256 + green * 16 + blue, each 0 to 15

-- Change these to make the game easier or harder.
local MAX_GHOSTS    = 25
local FIRST_WAIT    = 130               -- frames between ghosts at the start (60 frames = 1 second)
local SHORTEST_WAIT = 40                -- and at the hardest
local NEAREST       = 9                 -- a ghost starts this many steps from you, or more
local FURTHEST      = 26
local SHOT_RANGE    = 22
local SPREAD        = 0.07              -- how much wider a shot gets with every step of distance

local frame = 0
local ghosts_made, puffs_made = 0, 0    -- for their ids
local next_ghost = 60
local last_health = 100
local hurt_frames = 0
local game_over = false

local function removeSprites()
    for _, id in ipairs(RA:entityFindNear(0, 0, 1000)) do RA:entityRemoveSprite(id) end
end

removeSprites()
RA:worldLoadMap(map.file)
RA:worldSetSkybox(map.sky, 0.5)
RA:playerSetPosition(map.x, RA:worldGetCellFloorHeight(math.floor(map.x), math.floor(map.z)) + 1, map.z, map.direction)
RA:playerSetWalk(1.0, 0, 0)
RA:audioPlayBGM("game.wav", true, 0.9)
if map.sound then RA:audioPlaySE(map.sound, true, 0.85) end   -- waves, rain, wind
RA:storeSet("score", 0)
RA:storeSet("health", 100)
path.load()
gun.start()
weather.start(map.weather, map.sky)
if map.start then map.start() end

local function countGhosts()
    local count = 0
    for i = 1, ghosts_made do
        if RA:entityGet("ghost" .. i) then count = count + 1 end
    end
    return count
end

local function addGhost()
    -- Try some random places, and take the first that is the right distance away on foot.
    for _ = 1, 80 do
        local x = math.random(0, RA:worldGetMapWidth() - 1)
        local z = math.random(0, RA:worldGetMapHeight() - 1)
        local steps = path.steps(x, z) or 0
        if steps >= NEAREST and steps <= FURTHEST then
            ghosts_made = ghosts_made + 1
            local id = "ghost" .. ghosts_made
            -- Its middle floats 0.8 above the floor, so it can climb anything lower than that.
            RA:entityUpsertSprite(id, x + 0.5, RA:worldGetCellFloorHeight(x, z) + 0.8, z + 0.5, 256, 0.5,
                                  map.ghosts[math.random(#map.ghosts)], "ghost.lua", 0.35, 0)
            RA:entityData(id).is_ghost = true
            RA:entityData(id).speed = math.min(0.055, 0.03 + frame * 0.000004)
            return
        end
    end
end

local function addPuff(x, y, z, size, image)
    puffs_made = puffs_made + 1
    RA:entityUpsertSprite("puff" .. puffs_made, x, y, z, size, 0.5, image, "puff.lua", 0, 0)
end

-- A shot hits every ghost in front of you that isn't behind something. Up and down don't matter, as in Doom.
local function shoot()
    local x, y, z = RA:playerGetPosition(0), RA:playerGetPosition(1), RA:playerGetPosition(2)
    local direction = RA:playerGetDirection()
    for _, id in ipairs(RA:entityFindNear(x, z, SHOT_RANGE)) do
        if RA:entityData(id).is_ghost then
            local ghost = RA:entityGet(id)
            local dx, dz = ghost.x - x, ghost.z - z
            local ahead = dx * math.cos(direction) + dz * math.sin(direction)
            local aside = dx * math.sin(direction) - dz * math.cos(direction)
            if ahead > 0 and math.abs(aside) < 0.4 + ahead * SPREAD
               and RA:worldCanSee(x, y, z, ghost.x, ghost.y, ghost.z) then
                RA:entityRemoveSprite(id)
                addPuff(ghost.x, ghost.y, ghost.z, 200, "pop.png")
                RA:storeSet("score", RA:storeGet("score") + 1)
                RA:audioPlaySE("arena_pop.wav", false, 0.8)
            end
        end
    end
    -- Smoke where the pellets hit the walls.
    for i = -2, 2 do
        local hit = RA:worldRaycast(x, y, z, direction + i * SPREAD / 2, SHOT_RANGE, "")
        if hit.type == "wall" then
            local back = 0.1            -- a little in front of the wall, or it would be hidden in it
            addPuff(hit.x - math.cos(direction) * back, y + (math.random() - 0.5) * 0.4,
                    hit.z - math.sin(direction) * back, 50, "puff.png")
        end
    end
end

local function centred(text, y, brightness)
    RA:uiText(text, math.floor((W - RA:uiTextWidth(text, FONT)) / 2), y, FONT, brightness)
end

local function drawHud()
    local score = "SCORE " .. math.floor(RA:storeGet("score"))
    local health = "HEALTH " .. math.floor(RA:storeGet("health"))
    local health_width = RA:uiTextWidth(health, FONT)
    RA:uiFillRect(8, 8, RA:uiTextWidth(score, FONT) + 16, 28, BLACK, 0.5)
    RA:uiText(score, 16, 12, FONT, 1)
    RA:uiFillRect(W - health_width - 24, 8, health_width + 16, 28, BLACK, 0.5)
    RA:uiText(health, W - health_width - 16, 12, FONT, 1)
    RA:uiFillRect(W / 2 - 1, H / 2 - 6, 2, 12, BLACK, 1)     -- brightness 1 makes any colour white
    RA:uiFillRect(W / 2 - 6, H / 2 - 1, 12, 2, BLACK, 1)
    if hurt_frames > 0 then                                  -- a red frame after a hit
        RA:uiFillRect(0, 0, W, 6, RED, 0.5)
        RA:uiFillRect(0, H - 6, W, 6, RED, 0.5)
        RA:uiFillRect(0, 0, 6, H, RED, 0.5)
        RA:uiFillRect(W - 6, 0, 6, H, RED, 0.5)
    end
end

local function endGame()
    game_over = true
    if map.sound then RA:audioStopSE(map.sound) end
    removeSprites()
    local best = "best " .. map.file
    if RA:storeGet("score") > (RA:storeGet(best) or 0) then RA:storeSet(best, RA:storeGet("score")) end
end

local function backToMenu()
    removeSprites()
    RA:scriptReload("shooter_menu.lua")
    RA:scriptAdd("shooter_menu.lua", 10)
    RA:scriptEndByName("shooter.lua")
end

function update()
    if game_over then
        RA:uiFillRect(170, 170, W - 340, 130, BLACK, 0.5)
        centred("GAME OVER", 190, 1)
        centred("Score: " .. math.floor(RA:storeGet("score")), 220, 1)
        centred("Press ENTER", 260, 0.8)
        if RA:inputGetKeyStatus(true, "enter") or RA:inputGetKeyStatus(true, "esc") then backToMenu() end
        return
    end
    if RA:inputGetKeyStatus(true, "esc") then
        endGame()
        backToMenu()
        return
    end

    frame = frame + 1
    local x, y, z = RA:playerGetPosition(0), RA:playerGetPosition(1), RA:playerGetPosition(2)
    path.update(x, z)
    if map.update then map.update(x, y, z) end

    if frame >= next_ghost then
        if countGhosts() < MAX_GHOSTS then addGhost() end
        next_ghost = frame + math.max(SHORTEST_WAIT, FIRST_WAIT - frame / 60)
    end
    if gun.update() then shoot() end

    -- Ghosts and lava lower the health. Notice it here.
    local health = RA:storeGet("health")
    if health < last_health then hurt_frames = 15 end
    last_health = health
    hurt_frames = hurt_frames - 1

    weather.draw()
    gun.draw()
    drawHud()
    if health <= 0 then endGame() end
end
