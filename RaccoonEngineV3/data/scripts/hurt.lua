-- hurt.lua: what you see when you lose health. A ghost gives claw marks, a red splash and a jolt.
-- Lava only gives a little red at the edges.

local hurt = {}

local W, H = RA:uiScreenWidth(), RA:uiScreenHeight()
local LONG = 48                         -- frames until the red is gone
local left, clawed, turned

function hurt.start()
    left, clawed, turned = 0, false, 0
end

function hurt.hit(lost)
    clawed = lost >= 10
    left = math.max(left, clawed and LONG or 14)
end

-- Turns the view a little to both sides, less every frame, and back to where it was.
local function shake()
    local turn = 0
    if clawed and left > LONG - 16 then turn = math.sin(left * 1.9) * 0.07 * (left - LONG + 16) / 16 end
    if turn ~= turned then
        RA:playerSetPosition(RA:playerGetPosition(0), RA:playerGetPosition(1), RA:playerGetPosition(2),
                             (RA:playerGetDirection() + turn - turned) % (2 * math.pi))
        turned = turn
    end
end

function hurt.update()
    if left > 0 then left = left - 1 end
    shake()
end

function hurt.draw()
    if left <= 0 then return end
    local picture = 4 - math.floor(left * 4 / (LONG + 1))              -- hurt_1.png is the reddest
    RA:uiDraw("hurt_" .. picture .. ".png", 0, 0, 2, 0.5)
    if clawed and left > LONG - 20 then RA:uiDraw("claws.png", W / 2 - 200, H / 2 - 130, 2, 0.5) end
end

return hurt
