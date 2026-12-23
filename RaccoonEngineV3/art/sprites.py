# Builds Ghost Arena's sprites and gun from simple 3D shapes and takes their pictures. Run it with Blender:
#   blender -b --factory-startup -P art/sprites.py -- data              makes everything
#   blender -b --factory-startup -P art/sprites.py -- data umbrella gun  makes only these (letter = all letters)
# Every sprite is one function. Its front looks along +X and it stands on Z = 0.

import bpy, sys, os, random, tempfile
import numpy as np
from math import sin, cos, pi, radians, atan2, hypot
from mathutils import Vector

args = sys.argv[sys.argv.index("--") + 1:]
DATA, ONLY = os.path.abspath(args[0]), args[1:]
SHARPER = 4                     # pictures are taken this much bigger, then shrunk

# ------------------------------------------------------------------ materials

materials = {}

def paint(r, g, b, glow=0, shine=0.0):
    """A plain colour, 0 to 255. With glow it gives light, like neon."""
    key = (r, g, b, glow, shine)
    if key not in materials:
        m = bpy.data.materials.new("paint")
        m.use_nodes = True
        p = m.node_tree.nodes["Principled BSDF"]
        color = [(c / 255) ** 2.2 for c in (r, g, b)] + [1]
        p.inputs["Base Color"].default_value = color
        p.inputs["Roughness"].default_value = 0.35 if shine else 0.9
        p.inputs["Metallic"].default_value = shine
        if glow:
            p.inputs["Base Color"].default_value = (0, 0, 0, 1)
            p.inputs["Emission Color"].default_value = color
            p.inputs["Emission Strength"].default_value = glow
        materials[key] = m
    return materials[key]

def fire():
    """Bright in the middle, red at the edges, from every side."""
    if "fire" not in materials:
        m = bpy.data.materials.new("fire")
        m.use_nodes = True
        n, link = m.node_tree.nodes, m.node_tree.links
        n.clear()
        facing, ramp = n.new("ShaderNodeLayerWeight"), n.new("ShaderNodeValToRGB")
        light, out = n.new("ShaderNodeEmission"), n.new("ShaderNodeOutputMaterial")
        facing.inputs["Blend"].default_value = 0.5
        ramp.color_ramp.interpolation = "CONSTANT"
        steps = ramp.color_ramp.elements
        steps[0].color = (1, 0.88, 0.4, 1)
        steps[1].position, steps[1].color = 0.62, (0.75, 0.06, 0.01, 1)
        middle = steps.new(0.13)
        middle.color = (1, 0.36, 0.03, 1)
        link.new(facing.outputs["Facing"], ramp.inputs["Fac"])
        link.new(ramp.outputs["Color"], light.inputs["Color"])
        link.new(light.outputs["Emission"], out.inputs["Surface"])
        materials["fire"] = m
    return materials["fire"]

# --------------------------------------------------------------------- shapes

def finish(material, smooth):
    o = bpy.context.object
    o.data.materials.append(material)
    if smooth:
        bpy.ops.object.shade_smooth()
    return o

def ball(x, y, z, r, material, scale=(1, 1, 1), turn=(0, 0, 0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, radius=r, location=(x, y, z), rotation=turn)
    bpy.context.object.scale = scale
    return finish(material, True)

def rock(x, y, z, r, material):
    bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=2, radius=r, location=(x, y, z))
    return finish(material, False)

def box(x, y, z, sx, sy, sz, material, turn=(0, 0, 0)):
    bpy.ops.mesh.primitive_cube_add(size=1, location=(x, y, z), rotation=turn)
    bpy.context.object.scale = (sx, sy, sz)
    return finish(material, False)

def cone(x, y, z, r1, r2, h, material, sides=24, turn=(0, 0, 0), smooth=False):
    bpy.ops.mesh.primitive_cone_add(vertices=sides, radius1=r1, radius2=r2, depth=h, location=(x, y, z), rotation=turn)
    return finish(material, smooth)

def stick(a, b, r1, r2, material, sides=12):
    """A round stick from point a to point b."""
    a, b = Vector(a), Vector(b)
    o = cone(*((a + b) / 2), r1, r2, (b - a).length, material, sides, smooth=False)
    o.rotation_mode = "QUATERNION"
    o.rotation_quaternion = (b - a).to_track_quat("Z", "Y")
    return o

def ring(x, y, z, r, thick, material, turn=(0, 0, 0)):
    bpy.ops.mesh.primitive_torus_add(major_radius=r, minor_radius=thick, major_segments=32, minor_segments=10,
                                     location=(x, y, z), rotation=turn)
    return finish(material, True)

def mesh(points, faces, face_materials, smooth=False):
    """Any shape from points and faces. face_materials: one, or one for every face."""
    m = bpy.data.meshes.new("mesh")
    m.from_pydata(points, [], faces)
    o = bpy.data.objects.new("mesh", m)
    bpy.context.collection.objects.link(o)
    many = isinstance(face_materials, list)
    for material in dict.fromkeys(face_materials if many else [face_materials]):
        m.materials.append(material)
    for i, p in enumerate(m.polygons):
        p.use_smooth = smooth
        if many:
            p.material_index = m.materials[:].index(face_materials[i])
    return o

def lathe(profile, material, sides=32, smooth=True, wave=None):
    """Turns a line of (radius, height) points into a round shape. wave(angle) moves the lowest edge."""
    points, faces = [], []
    for k, (r, z) in enumerate(profile):
        for i in range(sides):
            a = 2 * pi * i / sides
            points.append((r * cos(a), r * sin(a), z + (wave(i) if wave and k == 0 else 0)))
    for k in range(len(profile) - 1):
        for i in range(sides):
            j = (i + 1) % sides
            faces.append((k * sides + i, k * sides + j, (k + 1) * sides + j, (k + 1) * sides + i))
    return mesh(points, faces, material, smooth)

def words(text, x, z, size, material):
    """Letters that stick out towards +X."""
    bpy.ops.object.text_add(location=(x, 0, z), rotation=(pi / 2, 0, pi / 2))
    o = bpy.context.object
    o.data.body, o.data.size, o.data.extrude, o.data.offset = text, size, 0.05, 0.012
    o.data.align_x = o.data.align_y = "CENTER"
    o.data.materials.append(material)
    return o

def flame(x, y, z, r, h):
    o = lathe([(0.02, 0), (0.75 * r, 0.12 * h), (r, 0.3 * h), (0.8 * r, 0.52 * h), (0.42 * r, 0.76 * h), (0.0, h)], fire())
    o.location = (x, y, z)

# -------------------------------------------------------------------- sprites

def ghost(body):
    def build():
        r, g, b = body
        skin = paint(r, g, b)
        dome = [(0.72 * cos(a), 1.12 + 0.76 * sin(a)) for a in np.linspace(0, pi / 2, 10)]
        lathe([(0.84, 0.2), (0.8, 0.45), (0.74, 0.8)] + dome, skin, 32, wave=lambda i: 0.2 if i % 4 < 2 else -0.06)
        for side in (-1, 1):
            ball(0.6, side * 0.28, 1.28, 0.21, paint(255, 255, 255), (0.55, 1, 1.25))
            ball(0.71, side * 0.27, 1.26, 0.1, paint(225, 20, 40), (0.5, 1, 1.25))
            ball(0.3, side * 0.78, 0.85, 0.2, skin, (1.3, 0.7, 0.8), (0, 0.5, 0))
        ball(0.7, 0, 0.88, 0.16, paint(40, 8, 60), (0.4, 1.1, 1))
    return build

def umbrella():
    red, white, pole = paint(228, 40, 52), paint(250, 246, 236), paint(230, 230, 236)
    top, rim, sides = 1.82, 1.32, 12
    points, faces, colors = [(0, 0, top)], [], []
    for r, z in ((0.45, top - 0.09), (0.8, top - 0.27), (1.02, rim)):
        points += [(r * cos(2 * pi * i / sides), r * sin(2 * pi * i / sides), z) for i in range(sides)]
    for i in range(sides):
        j = (i + 1) % sides
        faces.append((0, 1 + i, 1 + j))
        faces += [(1 + k * sides + i, 1 + (k + 1) * sides + i, 1 + (k + 1) * sides + j, 1 + k * sides + j) for k in (0, 1)]
        colors += [red if i % 2 else white] * 3
    canopy = mesh(points, faces, colors)
    canopy.rotation_euler = (0, 0.12, 0)
    stick((0, 0, 0), (0.2, 0, top + 0.05), 0.035, 0.035, pole)
    ball(0.21, 0, top + 0.05, 0.06, red)
    box(0.3, -0.52, 0.03, 1.1, 0.5, 0.05, paint(50, 120, 220))         # a towel
    box(0.3, -0.52, 0.035, 0.16, 0.5, 0.05, paint(250, 246, 236))
    ball(-0.2, 0.55, 0.19, 0.19, paint(250, 214, 60))                  # a beach ball
    ring(-0.2, 0.55, 0.19, 0.185, 0.025, paint(228, 40, 52), (0.6, 0.4, 0))

def sign(text, r, g, b):
    def build():
        tube, board = paint(r, g, b, 1.1), paint(30, 28, 44)
        z, wide, high = 1.0, 1.78, 0.86
        box(0, 0, z, 0.22, wide, high, board)
        words(text, 0.16, z, 0.72 if len(text) < 4 else 0.52, tube)
        for side in (-1, 1):
            box(0.15, side * (wide / 2 - 0.07), z, 0.07, 0.05, high - 0.1, tube)
            box(0.15, 0, z + side * (high / 2 - 0.07), 0.07, wide - 0.1, 0.05, tube)
            stick((-0.1, side * 0.6, z), (-0.45, side * 0.6, z), 0.04, 0.04, paint(90, 90, 104))   # what it hangs on
    return build

def palm():
    bark, dark, nut = paint(168, 116, 66), paint(128, 84, 46), paint(104, 62, 34)
    greens = [paint(52, 156, 58), paint(36, 126, 48), paint(74, 178, 66)]
    spot = lambda t: (0.36 * t * t - 0.26, 0, 1.55 * t)             # the trunk bends forwards
    for i in range(9):
        stick(spot(i / 9), spot((i + 1) / 9 + 0.01), 0.085 - i * 0.004, 0.062 - i * 0.003, dark if i % 2 else bark, 10)
    tx, _, tz = spot(1)
    for i in range(3):
        ball(tx + 0.09 * cos(i * 2.1), 0.09 * sin(i * 2.1), tz - 0.05, 0.07, nut)
    for i in range(9):
        a, long, points, faces = i * 2 * pi / 9 + 0.2, 0.84 + 0.07 * (i % 3), [], []
        for k in range(7):                                          # a leaf: a folded strip that hangs down
            t = k / 6
            out, up = long * t, tz + 0.34 * t - 0.85 * t * t + 0.05 * (i % 2)
            wide = 0.17 * sin(pi * min(1, t * 0.9 + 0.1))
            for side, drop in ((-1, 0.07), (0, 0), (1, 0.07)):
                points.append((tx + out * cos(a) - side * wide * sin(a), out * sin(a) + side * wide * cos(a), up - drop * (wide > 0.02)))
        for k in range(6):
            faces += [(3 * k + j, 3 * k + j + 1, 3 * k + j + 4, 3 * k + j + 3) for j in (0, 1)]
        mesh(points, faces, greens[i % 3])

def pine():
    needles, snow = [paint(22, 92, 58), paint(28, 108, 66)], paint(240, 246, 255)
    cone(0, 0, 0.12, 0.08, 0.07, 0.24, paint(100, 64, 38), 10)
    for i, (z, r, h) in enumerate([(0.2, 0.62, 0.62), (0.56, 0.51, 0.56), (0.9, 0.39, 0.5), (1.22, 0.27, 0.46)]):
        cone(0, 0, z + h / 2, r, 0.03, h, needles[i % 2], 9, (0, 0, i * 0.35))
        # Snow: the same cone a little higher, with an edge that hangs down unevenly.
        lathe([(r * 0.74, z + h * 0.3), (r * 0.5, z + h * 0.56), (0.03, z + h + 0.03)], snow, 18, False,
              lambda k: (0.0, -0.09, 0.05, -0.03, 0.07, -0.1)[(k + i) % 6] * r * 1.6)
    ball(0, 0, 1.67, 0.055, snow)

def snowman():
    snow, coal, red = paint(242, 247, 255), paint(24, 24, 34), paint(212, 32, 44)
    ball(0, 0, 0.44, 0.48, snow, (1, 1, 0.94))
    ball(0, 0, 1.03, 0.35, snow)
    ball(0, 0, 1.52, 0.25, snow)
    ring(0, 0, 1.3, 0.21, 0.065, red)
    box(0.3, 0.13, 1.12, 0.05, 0.12, 0.32, red, (0, 0.12, 0.4))
    stick((0.22, 0, 1.5), (0.52, 0, 1.47), 0.05, 0.0, paint(255, 138, 28))
    for side in (-1, 1):
        ball(0.21, side * 0.09, 1.6, 0.035, coal)
        stick((0, side * 0.3, 1.1), (0.08, side * 0.72, 1.36), 0.026, 0.018, paint(98, 62, 38), 6)
        stick((0.05, side * 0.58, 1.27), (0.1, side * 0.62, 1.45), 0.018, 0.012, paint(98, 62, 38), 6)
    for z in (0.92, 1.08):
        ball(0.34, 0, z, 0.036, coal)
    cone(0, 0, 1.72, 0.29, 0.29, 0.035, coal, smooth=False)
    cone(0, 0, 1.84, 0.18, 0.17, 0.24, coal)

def street_lamp():
    metal, bulb = paint(92, 98, 116), paint(255, 240, 176, 1.1)
    cone(0, 0, 0.1, 0.16, 0.1, 0.2, paint(62, 66, 82), 8)
    stick((0, 0, 0.1), (0, 0, 2.1), 0.06, 0.045, metal)
    box(0, 0, 2.1, 0.07, 0.6, 0.06, metal)
    for side in (-1, 1):
        box(0, side * 0.36, 2.1, 0.24, 0.36, 0.11, metal)
        box(0, side * 0.36, 2.02, 0.2, 0.3, 0.1, bulb)

def torch():
    stick((0, 0, 0.1), (0, 0, 0.95), 0.055, 0.075, paint(112, 72, 42))
    ring(0, 0, 0.93, 0.1, 0.035, paint(84, 84, 98))
    flame(0, 0, 0.9, 0.2, 0.75)

def campfire():
    log, stone = paint(112, 70, 40), [paint(128, 130, 142), paint(102, 104, 118)]
    for i in range(5):
        a = i * 2 * pi / 5
        stick((0.5 * cos(a), 0.5 * sin(a), 0.05), (0.03 * cos(a), 0.03 * sin(a), 0.36), 0.07, 0.055, log)
    for i in range(10):
        a = i * 2 * pi / 10
        rock(0.68 * cos(a), 0.68 * sin(a), 0.07, 0.115, stone[i % 2])
    flame(0, 0, 0.14, 0.3, 1.05)
    flame(0.12, 0.2, 0.14, 0.17, 0.62)
    flame(-0.05, -0.23, 0.14, 0.17, 0.7)

def dot(r, g, b):
    return lambda: ball(0, 0, 0.5, 0.4, paint(r, g, b, shine=0.05))

def pop():
    for i in range(12):                                             # rays in every direction
        z = 1 - 2 * (i + 0.5) / 12
        a, r = i * 2.4, (1 - z * z) ** 0.5
        stick((0, 0, 0.5), (0.5 * r * cos(a), 0.5 * r * sin(a), 0.5 + 0.5 * z), 0.12, 0.0, paint(255, 186, 60, 1), 6)
    ball(0, 0, 0.5, 0.26, paint(255, 250, 216, 1))

def sparkle():
    glow = paint(255, 252, 214, 1)
    for i in range(4):
        a = i * pi / 2
        stick((0, 0, 0.5), (0, 0.46 * cos(a), 0.5 + 0.46 * sin(a)), 0.09, 0.0, glow, 6)
        stick((0, 0, 0.5), (0.46 * cos(a), 0, 0.5 + 0.46 * sin(a)), 0.09, 0.0, glow, 6)
    ball(0, 0, 0.5, 0.12, glow)

def puff():
    gray = paint(206, 206, 218)
    for x, y, z, r in ((0, 0, 0.45, 0.27), (0.2, 0.12, 0.6, 0.2), (-0.18, 0.16, 0.6, 0.19), (0.05, -0.23, 0.55, 0.19), (0.1, 0.1, 0.3, 0.18)):
        ball(x, y, z, r, gray)

# ------------------------------------------------------------------------ gun

STEEL, DARK = (118, 126, 146), (52, 56, 70)

def shotgun(state):
    def build():
        steel, dark, wood = paint(*STEEL, shine=0.55), paint(*DARK, shine=0.5), paint(150, 82, 38)
        brass = paint(236, 186, 70, shine=0.3)
        fixed = set(bpy.data.objects)
        for side in (-1, 1):
            x = side * 0.075
            stick((x, 0, 0), (x, 1.7, 0), 0.075, 0.062, steel, 24).data.shade_smooth()
            ring(x, 0.0, 0, 0.062, 0.016, steel, (pi / 2, 0, 0))
            stick((x, -0.012, 0), (x, 0.02, 0), 0.056, 0.056, paint(6, 6, 10))
            if state == "loaded":
                stick((x, -0.03, 0), (x, 0.0, 0), 0.054, 0.054, brass, 24)
                stick((x, -0.036, 0), (x, -0.028, 0), 0.02, 0.02, paint(120, 80, 30))
        box(0, 0.85, 0.06, 0.035, 1.66, 0.03, dark)                     # the rib, and the sight on it
        ball(0, 1.66, 0.095, 0.026, paint(255, 226, 120, 1))
        box(0, 0.42, -0.06, 0.35, 0.62, 0.1, wood)
        barrels = [o for o in bpy.data.objects if o not in fixed]
        if state != "closed":
            hinge = bpy.data.objects.new("hinge", None)
            bpy.context.collection.objects.link(hinge)
            hinge.location = (0, 0.12, -0.1)
            bpy.context.view_layer.update()
            for o in barrels:
                o.parent = hinge
                o.matrix_parent_inverse = hinge.matrix_world.inverted()
            hinge.rotation_euler = (radians(-40), 0, 0)
            hinge.location = (0, 0.16, 0.1)                         # held up, so you can see the shells go in
        box(0, -0.13, -0.05, 0.27, 0.26, 0.17, wood)
        for side in (-1, 1):
            box(side * 0.075, -0.1, 0.05, 0.1, 0.18, 0.06, steel)
        box(0, -0.13, 0.05, 0.035, 0.24, 0.09, brass)
        stick((0, -0.24, -0.06), (0, -0.62, -0.2), 0.1, 0.12, wood, 16)
    return build

def flash():
    spikes(paint(255, 120, 20, 1), 11, 1.0, 5)
    spikes(paint(255, 200, 60, 1), 9, 0.72, 9)
    ball(0, 0, 0, 0.3, paint(255, 250, 210, 1))

def spikes(material, count, length, seed):
    r = random.Random(seed)
    for i in range(count):
        a, l = 2 * pi * i / count + r.uniform(-0.15, 0.15), length * r.uniform(0.7, 1)
        stick((0, 0, 0), (l * cos(a), r.uniform(-0.3, 0.1), l * sin(a) * 0.8), 0.17 * length, 0.0, material, 5)

# ---------------------------------------------------------- icons and letters

def heart():
    rings, sides, points, faces = 8, 40, [(0, -0.42, 0.05)], []
    for k in range(1, rings + 1):
        s = k / rings
        for i in range(sides):
            t = 2 * pi * i / sides
            points.append((s * 0.056 * 16 * sin(t) ** 3, -0.42 * (1 - s * s) ** 0.5,
                           s * 0.056 * (13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)) + 0.05))
    for i in range(sides):
        j = (i + 1) % sides
        faces.append((0, 1 + i, 1 + j))
        faces += [(1 + k * sides + i, 1 + (k + 1) * sides + i, 1 + (k + 1) * sides + j, 1 + k * sides + j) for k in range(rings - 1)]
    for side in (-1, 1):                                            # the front half and the back half
        mesh([(-side * x, -side * y, z) for x, y, z in points], faces, paint(240, 40, 60), True)
        ball(side * 0.36, side * 0.3, 0.36, 0.15, paint(255, 226, 230, 1), (1, 0.45, 0.7), (0, -side * 0.6, 0))

def spinning_heart():
    before = set(bpy.data.objects)
    heart()
    turn = bpy.data.objects.new("turn", None)
    bpy.context.collection.objects.link(turn)
    for o in [o for o in bpy.data.objects if o not in before and o != turn]:
        o.parent = turn
    turn.rotation_euler = (0, 0, pi / 2)

def ghost_icon():
    ghost((168, 100, 236))()
    turn = bpy.data.objects.new("turn", None)
    bpy.context.collection.objects.link(turn)
    for o in [o for o in bpy.data.objects if o.type == "MESH"]:
        o.parent = turn
    turn.rotation_euler, turn.location = (0, 0, -pi / 2), (0, 0, -0.93)

def letter(c):
    def build():
        bpy.ops.object.text_add(location=(-0.03, 0, -0.32), rotation=(pi / 2, 0, 0))
        o = bpy.context.object
        o.data.body, o.data.size, o.data.offset, o.data.align_x = c, 1.0, 0.01 if c in "4689" else 0.035, "CENTER"
        o.scale.x = {"W": 0.68, "M": 0.78}.get(c, 1.1 if c in "4689" else 0.95)
        o.data.materials.append(paint(255, 244, 200, 1))
    return build

def orange_edge(p):
    """Adds an orange edge right of and below a letter, but not in its holes. Row 0 is the bottom."""
    solid = p[..., 3] > 0
    height, width = solid.shape
    for y in range(height - 1):
        for x in range(1, width):
            hole = solid[y, x:].any() and solid[:y, x].any()
            if not solid[y, x] and not hole and (solid[y, x - 1] or solid[y + 1, x] or solid[y + 1, x - 1]):
                p[y, x] = (1, 7 / 15, 3 / 15, 1)
    return p

def outlined(p):
    """Adds a dark line around a picture, so it can be read on any background."""
    solid = p[..., 3] > 0
    near = np.zeros_like(solid)
    padded = np.pad(solid, 1)
    for dy in range(3):
        for dx in range(3):
            near |= padded[dy:dy + solid.shape[0], dx:dx + solid.shape[1]]
    p[near & ~solid] = (1 / 15, 0, 2 / 15, 1)
    return p

# name: (function, picture size, size of the scene, camera looks down by this many degrees, height of the bottom)
SPRITES = {
    "ghost": (ghost((168, 100, 236)), 128, 2.1, 6, -0.1),
    "heart": (spinning_heart, 128, 2.1, 5, -1.05),
    "umbrella": (umbrella, 128, 2.3, 9, -0.14),
    "palm": (palm, 128, 2.25, 0, 0.0),
    "pine": (pine, 128, 1.74, 6, -0.02),
    "snowman": (snowman, 128, 2.02, 6, -0.03),
    "street_lamp": (street_lamp, 128, 2.2, 0, 0.0),
    "torch": (torch, 64, 1.7, 0, 0.0),
    "campfire": (campfire, 64, 1.6, 12, -0.17),
    "dot": (dot(255, 220, 120), 16, 1.6, 0, -0.3),
    "big_dot": (dot(255, 140, 50), 32, 0.9, 0, 0.05),
    "pop": (pop, 32, 1.05, 0, -0.02),
    "sparkle": (sparkle, 32, 1.0, 0, 0.0),
    "puff": (puff, 32, 0.95, 10, 0.0),
    "neon_bar": (sign("BAR", 255, 70, 150), 128, 2.0, 0, 0.0),
    "neon_hotel": (sign("HOTEL", 80, 215, 255), 128, 2.0, 0, 0.0),
}
for name, color in {"red": (246, 66, 74), "pink": (255, 136, 204), "cyan": (70, 208, 236),
                    "orange": (255, 162, 56), "green": (92, 208, 116)}.items():
    SPRITES["ghost_" + name] = (ghost(color),) + SPRITES["ghost"][1:]

# name: (function, width, height)
PICTURES = {
    "gun": (shotgun("closed"), 170, 130), "gun_open": (shotgun("open"), 170, 130),
    "gun_loaded": (shotgun("loaded"), 170, 130), "gun_flash": (flash, 90, 70),
    "icon_heart": (heart, 34, 34), "icon_ghost": (ghost_icon, 34, 34),
}
for c in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789":
    PICTURES["letter_" + c] = (letter(c), 16, 18)

# How much of the scene fits in the picture, and the height the camera looks at.
VIEWS = {"gun_flash": (2.1, 0), "icon": (2.15, 0), "letter": (1.06, 0)}

# ------------------------------------------------------------- taking pictures

def empty_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete()
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 12
    scene.cycles.use_denoising = False
    scene.cycles.max_bounces = 2
    scene.render.threads_mode, scene.render.threads = "FIXED", 3
    scene.render.film_transparent = True
    scene.view_settings.view_transform = "Standard"
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs[0].default_value = (0.62, 0.66, 0.78, 1)
    scene.world.node_tree.nodes["Background"].inputs[1].default_value = 0.55
    bpy.ops.object.light_add(type="SUN", rotation=(radians(48), 0, radians(-38)))   # over your left shoulder
    bpy.context.object.data.energy = 2.6
    bpy.context.object.data.angle = 0.1
    bpy.ops.object.camera_add()
    scene.camera = bpy.context.object
    return scene

def take(scene, width, height):
    """Returns the picture in the engine's 4096 colours, with no half-transparent dots."""
    scene.render.resolution_x, scene.render.resolution_y = width * SHARPER, height * SHARPER
    scene.render.filepath = os.path.join(tempfile.gettempdir(), "raccoon_%d.png" % os.getpid())
    bpy.ops.render.render(write_still=True)
    image = bpy.data.images.load(scene.render.filepath)
    p = np.array(image.pixels[:]).reshape(height, SHARPER, width, SHARPER, 4)
    bpy.data.images.remove(image)
    os.remove(scene.render.filepath)
    alpha = p[..., 3:].sum(axis=(1, 3))
    color = (p[..., :3] * p[..., 3:]).sum(axis=(1, 3)) / np.maximum(alpha, 1e-6)
    solid = alpha >= SHARPER * SHARPER / 2
    return np.concatenate([np.round(np.clip(color, 0, 1) * 15) / 15 * solid, solid], axis=2)

def save(pixels, path):
    height, width = pixels.shape[:2]
    image = bpy.data.images.new("out", width, height, alpha=True)
    image.pixels = pixels.ravel().tolist()
    image.filepath_raw, image.file_format = path, "PNG"
    image.save()
    print("made", path)

for name, (build, size, scene_size, down, bottom) in SPRITES.items():
    if ONLY and name not in ONLY and name.split("_")[0] not in ONLY: continue
    scene = empty_scene()
    camera = scene.camera
    keep = set(bpy.data.objects)
    build()
    table = bpy.data.objects.new("turntable", None)
    bpy.context.collection.objects.link(table)
    for o in [o for o in bpy.data.objects if o not in keep and o != table and o.parent is None]:
        o.parent = table
    camera.data.type, camera.data.ortho_scale = "ORTHO", scene_size
    middle, d = bottom + scene_size / 2, radians(down)
    camera.location = (0, -10 * cos(d), middle + 10 * sin(d))
    camera.rotation_euler = (pi / 2 - d, 0, 0)
    views = []
    for view in range(8):       # view 0 is the front; each next one is seen from 45 degrees further around
        table.rotation_euler = (0, 0, radians(-90 - view * 45))
        views.append(take(scene, size, size))
    save(np.concatenate(views, axis=1), os.path.join(DATA, "sprites", name + ".png"))

for name, (build, width, height) in PICTURES.items():
    if ONLY and name not in ONLY and name.split("_")[0] not in ONLY: continue
    scene = empty_scene()
    camera = scene.camera
    build()
    if name in ("gun", "gun_open", "gun_loaded"):
        camera.data.angle = radians(38)
        camera.location = (0, -0.7, 0.42)
        camera.rotation_euler = (radians(70.5), 0, 0)
    else:
        camera.data.type = "ORTHO"
        camera.data.ortho_scale, middle = VIEWS.get(name) or VIEWS[name.split("_")[0]]
        camera.location = (0, -10, middle)
        camera.rotation_euler = (pi / 2, 0, 0)
    picture = take(scene, width, height)
    if name.startswith("letter"):
        picture = orange_edge(picture)
    if name.startswith(("icon", "letter")):
        picture = outlined(picture)
    save(picture, os.path.join(DATA, "pics", name + ".png"))
