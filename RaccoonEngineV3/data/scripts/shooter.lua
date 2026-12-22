-- shooter.lua: the game. Makes the ghosts, fires the balls, and draws score and health.
-- What a ghost does is in ghost.lua, what a ball does is in ball.lua.

local path = RA:scriptImport("path.lua")

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local FONT = "system_font.ttf"
local BLACK, RED = 0, 15 * 256          -- palette colours are red * 256 + green * 16 + blue, each 0 to 15

-- Change these to make the game easier or harder.
local MAX_GHOSTS    = 25
local FIRST_WAIT    = 150               -- frames between ghosts at the start (60 frames = 1 second)
local SHORTEST_WAIT = 45                -- and at the hardest
local SPAWN_STEPS   = 9                 -- a ghost starts at least this many steps from you
local RELOAD        = 15                -- frames between balls
local BALL_SPEED    = 0.35

RA:worldLoadMap("arena.rmap")
RA:worldSetSkybox("arena_sky.png", 0.5)
RA:playerSetPosition(13, 2, 12.5, 4.9)
RA:playerSetWalk(1.0, 0.15, 0.03)
path.load()

RA:storeSet("score", 0)
RA:storeSet("health", 100)

local frame = 0
local made = 0                          -- ghosts and balls made so far, for their ids
local next_ghost = 60
local next_ball = 0
local last_health = 100
local hurt_frames = 0
local game_over = false

local function everyGhost()
    local ghosts = {}
    for _, id in ipairs(RA:entityFindNear(0, 0, 1000)) do
        if RA:entityData(id).is_ghost then table.insert(ghosts, id) end
    end
    return ghosts
end

local function addGhost()
    -- Try some random places, and take the first that is far enough away on foot.
    for _ = 1, 50 do
        local x = math.random(0, RA:worldGetMapWidth() - 1)
        local z = math.random(0, RA:worldGetMapHeight() - 1)
        if (path.steps(x, z) or 0) >= SPAWN_STEPS then
            made = made + 1
            local id = "ghost" .. made
            -- Its middle floats 0.8 above the floor, so it can climb anything lower than that.
            RA:entityUpsertSprite(id, x + 0.5, RA:worldGetCellFloorHeight(x, z) + 0.8, z + 0.5,
                                  256, 0.5, "ghost.png", "ghost.lua", 0.35, 0)
            RA:entityData(id).is_ghost = true
            RA:entityData(id).speed = math.min(0.055, 0.03 + frame * 0.000004)
            return
        end
    end
end

-- The nearest ghost in the crosshair. Up and down don't matter, as in Doom.
local function aimedAt(x, y, z, direction)
    for _, id in ipairs(RA:entityFindNear(x, z, 25)) do
        if RA:entityData(id).is_ghost then
            local ghost = RA:entityGet(id)
            local dx, dz = ghost.x - x, ghost.z - z
            local ahead = dx * math.cos(direction) + dz * math.sin(direction)
            local aside = dx * math.sin(direction) - dz * math.cos(direction)
            if ahead > 0 and math.abs(aside) < 0.5 and RA:worldCanSee(x, y, z, ghost.x, ghost.y, ghost.z) then
                return ghost, ahead
            end
        end
    end
end

local function shoot()
    local x, y, z = RA:playerGetPosition(0), RA:playerGetPosition(1), RA:playerGetPosition(2)
    local direction = RA:playerGetDirection()
    made = made + 1
    local id = "ball" .. made
    RA:entityUpsertSprite(id, x, y - 0.1, z, 60, 0.5, "ball.png", "ball.lua", 0, direction)
    local ball = RA:entityData(id)
    ball.speed_x = math.cos(direction) * BALL_SPEED
    ball.speed_z = math.sin(direction) * BALL_SPEED
    ball.speed_y = 0
    local ghost, distance = aimedAt(x, y, z, direction)
    if ghost then ball.speed_y = (ghost.y - y) / math.max(distance, 1) * BALL_SPEED end
    RA:audioPlaySE("arena_shoot.wav", false, 0.7)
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
    for _, id in ipairs(everyGhost()) do RA:entityRemoveSprite(id) end
    if RA:storeGet("score") > (RA:storeGet("best_score") or 0) then
        RA:storeSet("best_score", RA:storeGet("score"))
    end
end

function update()
    if RA:inputGetKeyStatus(true, "esc") then RA:systemQuit() end

    if game_over then
        RA:uiFillRect(170, 170, W - 340, 130, BLACK, 0.5)
        centred("GAME OVER", 190, 1)
        centred("Score: " .. math.floor(RA:storeGet("score")), 220, 1)
        centred("Press ENTER", 260, 0.8)
        if RA:inputGetKeyStatus(true, "enter") then
            RA:scriptAdd("shooter_menu.lua", 10)
            RA:scriptEndByName("shooter.lua")
        end
        return
    end

    frame = frame + 1
    path.update(RA:playerGetPosition(0), RA:playerGetPosition(2))

    if frame >= next_ghost then
        if #everyGhost() < MAX_GHOSTS then addGhost() end
        next_ghost = frame + math.max(SHORTEST_WAIT, FIRST_WAIT - frame / 60)
    end

    if frame >= next_ball and RA:inputGetKeyStatus(false, "mouse_left") then
        shoot()
        next_ball = frame + RELOAD
    end

    -- ghost.lua lowers the health. Notice it here.
    if RA:storeGet("health") < last_health then
        last_health = RA:storeGet("health")
        hurt_frames = 15
    end
    hurt_frames = hurt_frames - 1
    drawHud()
    if last_health <= 0 then endGame() end
end
