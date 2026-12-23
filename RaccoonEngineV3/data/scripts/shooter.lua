-- shooter.lua: the game. Makes the ghosts, works out what a shot hits, and draws score and health.
-- The menu stores which map to play. The other parts are in their own files:
--   maps.lua     the list of maps and what is special about each
--   gun.lua      the shotgun: firing, reloading, drawing it
--   weather.lua  rain, snow and embers
--   path.lua     how ghosts find you
--   ui.lua       letters, bars and panels
--   hurt.lua     claw marks and red when you get hit
--   ghost.lua, puff.lua, heart.lua, flicker.lua   run once for every ghost, puff of smoke, heart and torch

local map = RA:scriptImport("maps.lua")[RA:storeGet("map")]
local gun = RA:scriptImport("gun.lua")
local weather = RA:scriptImport("weather.lua")
local path = RA:scriptImport("path.lua")
local ui = RA:scriptImport("ui.lua")
local hurt = RA:scriptImport("hurt.lua")

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()

-- Change these to make the game easier or harder.
local MAX_GHOSTS    = 25
local FIRST_WAIT    = 130               -- frames between ghosts at the start (60 frames = 1 second)
local SHORTEST_WAIT = 40                -- and at the hardest
local NEAREST       = 9                 -- a ghost starts this many steps from you, or more
local FURTHEST      = 26
local SHOT_RANGE    = 22
local SPREAD        = 0.07              -- how much wider a shot gets with every step of distance
local MOVE_SPEED    = 0.08              -- how fast you walk
local FIRST_HEART   = 25                -- ghosts to shoot for the first bonus heart
local HEART_MORE    = 10                -- and how many more each next one takes: 25, then 35, then 45

local frame = 0
local ghosts_made, puffs_made = 0, 0    -- for their ids
local next_ghost = 60
local kills, heart_gap, next_heart = 0, FIRST_HEART, FIRST_HEART
local message_frames, last_message = 0, ""
local last_health = 100
local game_over = false

local function removeSprites()
    for _, id in ipairs(RA:entityFindNear(0, 0, 1000)) do RA:entityRemoveSprite(id) end
end

removeSprites()
RA:worldLoadMap(map.file)
RA:worldSetSkybox(map.sky, 0.5)
RA:worldClearFog()                      -- from the last map
if map.fog then RA:worldSetFog(map.fog.color, map.fog.near, map.fog.far) end
RA:playerSetPosition(map.x, RA:worldGetCellFloorHeight(math.floor(map.x), math.floor(map.z)) + 1, map.z, map.direction)
RA:playerSetWalk(1.0, 0, 0)
RA:playerSetMoveSpeed(MOVE_SPEED)        -- game over sets it to 0
RA:audioPlayBGM("game.wav", true, 0.9)
if map.sound then RA:audioPlaySE(map.sound, true, 0.85) end   -- waves, rain, wind
RA:storeSet("score", 0)
RA:storeSet("health", 100)
RA:storeSet("message", "")              -- shown for 2 seconds, or for as long as there is a heart
path.load()
gun.start()
hurt.start()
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

-- The reward for surviving: it comes out of the ghost you just shot.
local function addHeart(x, z)
    RA:entityRemoveSprite("heart")              -- the last one, if it is still there
    RA:entityUpsertSprite("heart", x, RA:worldGetCellFloorHeight(math.floor(x), math.floor(z)) + 0.8, z, 300, 0.5,
                          "heart.png", "heart.lua", 0, 0)
    RA:audioPlaySE("heart_new.wav", false, 0.95)
    RA:storeSet("message", "GRAB THE HEART")
    heart_gap = heart_gap + HEART_MORE
    next_heart = kills + heart_gap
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
                kills = kills + 1
                if kills >= next_heart then addHeart(ghost.x, ghost.z) end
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

local function drawHud()
    local health = RA:storeGet("health")
    RA:uiDraw("icon_ghost.png", 10, 8, 1, 0.5)
    ui.text(tostring(math.floor(RA:storeGet("score"))), 48, 8, 2)
    ui.bar(W - 146, 14, health)
    local beat = health <= 30 and frame % 30 < 8 and 3 or 0      -- the heart jumps when you are nearly dead
    RA:uiDraw("icon_heart.png", W - 186, 8 - beat, 1, 0.5)
end

local function drawMessage()
    local message = RA:storeGet("message")
    if message ~= last_message then message_frames = 0 end
    last_message = message
    if message == "" then return end
    message_frames = message_frames + 1
    ui.centred(message, W / 2, 70, 2, message_frames % 20 < 10 and 0.5 or 0.85)     -- flashes white
    if message_frames > 120 and not RA:entityGet("heart") then RA:storeSet("message", "") end
end

local function endGame()
    game_over = true
    RA:playerSetMoveSpeed(0)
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
        RA:uiDraw("title.png", 0, 0, 1, 0.15)            -- covers the map
        ui.panel(150, 206, W - 300, 220)
        ui.centred("GAME OVER", W / 2, 224, 2)
        local score = tostring(math.floor(RA:storeGet("score")))
        local left = math.floor((W - 44 - ui.width(score, 2)) / 2)
        RA:uiDraw("icon_ghost.png", left, 278, 1, 0.5)
        ui.text(score, left + 44, 278, 2)
        ui.centred("BEST " .. math.floor(RA:storeGet("best " .. map.file) or 0), W / 2, 332, 1)
        ui.key("ENTER", "MAPS", 242, 374)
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
    if health < last_health then hurt.hit(last_health - health) end
    last_health = health
    hurt.update()

    weather.draw()
    gun.draw()
    hurt.draw()
    drawHud()
    drawMessage()
    if health <= 0 then endGame() end
end
