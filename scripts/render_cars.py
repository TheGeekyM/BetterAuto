# Renders the 3D cars shown for the driver's car on the map (Map > Your car on the map): each built here from simple
# shapes, so they are our own, rendered twice with Cycles on a transparent background with its shadow:
#   car_<model>_top.png   from straight above, front up (the flat map)
#   car_<model>_tilt.png  from behind at the map's tilt (TILT_DEG) (the map leaning back along a route)
# Run: blender -b --factory-startup --python scripts/render_cars.py -- <output folder>
# The app takes them from res/drawable-nodpi; the car's position is the centre of the picture.
import math
import sys

import bpy
from mathutils import Vector

OUT = sys.argv[sys.argv.index("--") + 1] if "--" in sys.argv else "."
SIZE = 256
TILT_DEG = 55.0  # SECTION_TILT in MapScreen.kt


def material(name, color, metallic=0.0, rough=0.5, coat=0.0, emit=None):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    bsdf = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = (*color, 1)
    bsdf.inputs["Metallic"].default_value = metallic
    bsdf.inputs["Roughness"].default_value = rough
    if "Coat Weight" in bsdf.inputs:
        bsdf.inputs["Coat Weight"].default_value = coat
    if emit:
        bsdf.inputs["Emission Color"].default_value = (*emit, 1)
        bsdf.inputs["Emission Strength"].default_value = 4.0
    return m


def box(name, size, at, mat, bevel=0.0, taper=None, segments=4):
    """A box [size] (x width, y length, z height) centred at [at]; [taper]: (top x, top y front, top y back) inset of the top face."""
    bpy.ops.mesh.primitive_cube_add(size=1, location=at)
    o = bpy.context.object
    o.name = name
    o.scale = size
    bpy.ops.object.transform_apply(scale=True)
    if taper:
        ix, front, back = taper
        for v in o.data.vertices:
            if v.co.z > 0:
                v.co.x -= math.copysign(ix, v.co.x)
                v.co.y -= front if v.co.y > 0 else -back
    if bevel:
        mod = o.modifiers.new("bevel", "BEVEL")
        mod.width = bevel
        mod.segments = segments
        mod.limit_method = "NONE"
    bpy.ops.object.shade_smooth() if bevel else None
    o.data.materials.append(mat)
    return o


def wheel(at, radius, width, rubber, rim):
    bpy.ops.mesh.primitive_cylinder_add(radius=radius, depth=width, location=at, rotation=(0, math.pi / 2, 0), vertices=32)
    o = bpy.context.object
    o.data.materials.append(rubber)
    bpy.ops.object.shade_smooth()
    side = math.copysign(1, at[0])
    bpy.ops.mesh.primitive_cylinder_add(radius=radius * 0.62, depth=0.02, location=(at[0] + side * width / 2, at[1], at[2]), rotation=(0, math.pi / 2, 0), vertices=32)
    bpy.context.object.data.materials.append(rim)


# Each car: body (width, length, height, ground clearance), cabin (width, length, height, centre y, top inset x,
# windscreen and rear window slopes), wheel radius, extras. Front toward +y.
MODELS = {
    "sedan": dict(color=(0.62, 0.02, 0.03), body=(1.85, 4.6, 0.6, 0.24), shoulder=(0.12, 0.35, 0.25), cabin=(1.62, 2.5, 0.52, -0.2, 0.22, 0.7, 0.55), wheel=0.34),
    "suv": dict(color=(0.018, 0.02, 0.024), body=(1.98, 4.7, 0.82, 0.32), shoulder=(0.08, 0.3, 0.06), cabin=(1.84, 3.3, 0.68, -0.35, 0.17, 0.55, 0.15), wheel=0.4, rails=True),
    "suv_white": dict(color=(0.82, 0.83, 0.85), body=(1.98, 4.7, 0.82, 0.32), shoulder=(0.08, 0.3, 0.06), cabin=(1.84, 3.3, 0.68, -0.35, 0.17, 0.55, 0.15), wheel=0.4, rails=True),
    "sport": dict(color=(0.86, 0.87, 0.88), body=(1.92, 4.5, 0.48, 0.14), shoulder=(0.14, 0.55, 0.3), cabin=(1.56, 2.1, 0.4, -0.35, 0.22, 0.75, 0.7), wheel=0.34, sport=True),
}


def build(spec):
    for o in list(bpy.data.objects):
        bpy.data.objects.remove(o)
    paint = material("paint", spec["color"], metallic=0.5, rough=0.22, coat=1.0)
    glass = material("glass", (0.06, 0.1, 0.16), metallic=0.3, rough=0.04, coat=1.0)
    rubber = material("rubber", (0.015, 0.015, 0.015), rough=0.8)
    rim = material("rim", (0.6, 0.62, 0.65), metallic=1.0, rough=0.3)
    dark = material("dark", (0.02, 0.02, 0.022), rough=0.4)
    head = material("head", (1, 1, 1), emit=(1, 0.95, 0.85))
    tail = material("tail", (0.8, 0.02, 0.02), emit=(1, 0.05, 0.03))
    w, l, h, clear = spec["body"]
    box("body", (w, l, h), (0, 0, clear + h / 2), paint, bevel=min(0.2, h * 0.35), taper=spec["shoulder"])
    cw, cl, ch, cy, inset, front, back = spec["cabin"]
    cz = clear + h + ch / 2 - 0.04
    box("cabin", (cw, cl, ch), (0, cy, cz), glass, bevel=0.1, taper=(inset, front, back))
    # The roof: the cabin's top in the body's paint
    rl = cl - front - back - 0.12
    box("roof", (cw - 2 * inset - 0.1, rl, 0.05), (0, cy + (back - front) / 2, cz + ch / 2 + 0.005), paint, bevel=0.025)
    r = spec["wheel"]
    for x in (-w / 2 + 0.06, w / 2 - 0.06):
        for y in (l / 2 - 0.85, -l / 2 + 0.85):
            wheel((x, y, r), r, 0.26, rubber, rim)
    for x in (-w / 2 + 0.28, w / 2 - 0.28):
        # Set into the sloping nose and tail, only their faces showing
        _, nose, tail_slope = spec["shoulder"]
        box("headlight", (0.4, 0.3, 0.1), (x, l / 2 - nose - 0.12, clear + h * 0.86), head, bevel=0.03)
        box("taillight", (0.4, 0.3, 0.1), (x, -l / 2 + tail_slope + 0.1, clear + h * 0.86), tail, bevel=0.03)
        box("mirror", (0.26, 0.14, 0.12), (math.copysign(w / 2 - 0.02, x), cy + cl / 2 - front * 0.6, clear + h + 0.02), paint, bevel=0.04)
    box("bumper", (w - 0.1, 0.2, 0.14), (0, -l / 2 + 0.06, clear + 0.08), dark, bevel=0.05)
    if spec.get("rails"):
        for x in (-(cw / 2 - inset - 0.08), cw / 2 - inset - 0.08):
            box("rail", (0.05, rl + 0.2, 0.06), (x, cy + (back - front) / 2, cz + ch / 2 + 0.06), rim, bevel=0.02)
    if spec.get("sport"):
        for x in (-0.16, 0.16):
            box("stripe-bonnet", (0.18, l / 2 + cy - cl / 2 + front - 0.05, 0.012), (x, (l / 2 + cy - cl / 2 + front) / 2 + 0.02, clear + h + 0.002), dark)
            box("stripe-roof", (0.18, rl, 0.012), (x, cy + (back - front) / 2, cz + ch / 2 + 0.035), dark)
        box("spoiler", (w - 0.05, 0.28, 0.05), (0, -l / 2 + 0.25, clear + h + 0.22), dark, bevel=0.02)
        for x in (-0.6, 0.6):
            box("strut", (0.06, 0.08, 0.2), (x, -l / 2 + 0.25, clear + h + 0.1), dark)


def scene():
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.samples = 96
    sc.cycles.use_denoising = True
    sc.render.film_transparent = True
    sc.render.resolution_x = sc.render.resolution_y = SIZE
    sc.render.image_settings.file_format = "PNG"
    sc.render.image_settings.color_mode = "RGBA"
    sc.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("sky")
    world.use_nodes = True
    bg = next(n for n in world.node_tree.nodes if n.type == "BACKGROUND")
    bg.inputs[0].default_value = (0.75, 0.8, 0.88, 1)
    bg.inputs[1].default_value = 0.9
    sc.world = world


def lights_and_ground():
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(35), 0, math.radians(200)))
    bpy.context.object.data.energy = 3.5
    bpy.context.object.data.angle = math.radians(12)
    bpy.ops.mesh.primitive_plane_add(size=30)
    bpy.context.object.is_shadow_catcher = True


def camera(top):
    bpy.ops.object.camera_add()
    cam = bpy.context.object
    if top:
        cam.data.type = "ORTHO"
        cam.data.ortho_scale = 5.6
        cam.location = (0, 0, 20)
        cam.rotation_euler = (0, 0, 0)
    else:
        cam.data.lens = 50
        d = 9.5
        a = math.radians(TILT_DEG)
        cam.location = (0, -d * math.sin(a), d * math.cos(a))
        direction = Vector((0, 0, 0)) - cam.location
        cam.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
    bpy.context.scene.camera = cam


scene()
for name, spec in MODELS.items():
    for top in (True, False):
        build(spec)
        lights_and_ground()
        camera(top)
        bpy.context.scene.render.filepath = f"{OUT}/car_{name}_{'top' if top else 'tilt'}.png"
        bpy.ops.render.render(write_still=True)
