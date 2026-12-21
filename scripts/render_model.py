# Renders a car model of the driver's own (a .glb, e.g. one they made with a 3D generator) as the pictures the app
# looks for in app/src/main/assets/vehicle/ (git-ignored: the model is theirs, not ours to publish):
#   spin/<row>/NN.webp             SPIN views all around from each of ELEVATIONS, the Vehicle page's car turned by a drag
#   map/NN.png                     the map's car seen at the map's tilt, turned NN x 5 degrees clockwise from driving
#                                  away from the camera (the map picks the one for the car's heading against its own)
# Run: blender -b --factory-startup --python scripts/render_model.py -- <model.glb> app/src/main/assets/vehicle/<car> [turn] [spin|map]
# <car>: coupe, muscle or racer, the cars of Settings > Map > Your car on the map and Settings > Vehicle > Car on the
# Vehicle page. "spin" or "map" renders only those pictures.
# A model without textures (an untextured mesh) is painted glossy in its own colour.
# The model's front is taken to be its -X side (as Meshy exports); [turn] degrees turn it if not (180: front on +X).
import math
import os
import sys

import bpy
from bpy_extras.object_utils import world_to_camera_view
from mathutils import Vector

ARGS = sys.argv[sys.argv.index("--") + 1:]
GLB, OUT = ARGS[:2]
FRONT_DEG = -90.0 + (float(ARGS[2]) if len(ARGS) > 2 else 0.0)  # turns the model's front to +Y
SPIN_ONLY = "spin" in ARGS[3:]
MAP_ONLY = "map" in ARGS[3:]
LENGTH = 4.7
TILT_DEG = 55.0  # SECTION_TILT in MapScreen.kt
SPIN = 72
SPIN_HEIGHT = 560
# The camera's heights above the Vehicle page's car, level to nearly straight down; the page opens on the second
ELEVATIONS = [0, 15, 30, 45, 60, 75, 88]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=GLB)
meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
pivot = bpy.data.objects.new("pivot", None)
bpy.context.scene.collection.objects.link(pivot)
for o in bpy.context.scene.objects:
    if o.parent is None and o is not pivot:
        o.parent = pivot
corners = [o.matrix_world @ Vector(c) for o in meshes for c in o.bound_box]
lo = Vector([min(c[i] for c in corners) for i in range(3)])
hi = Vector([max(c[i] for c in corners) for i in range(3)])
for m in bpy.data.materials:
    nodes = m.node_tree.nodes if m.node_tree else []
    bsdf = next((n for n in nodes if n.type == "BSDF_PRINCIPLED"), None)
    if bsdf and not any(n.type == "TEX_IMAGE" for n in nodes):
        # Off white: a pure white under this light loses every shape
        c = bsdf.inputs["Base Color"].default_value
        bsdf.inputs["Base Color"].default_value = (c[0] * 0.62, c[1] * 0.63, c[2] * 0.66, 1)
        bsdf.inputs["Roughness"].default_value = 0.3
        if "Coat Weight" in bsdf.inputs:
            bsdf.inputs["Coat Weight"].default_value = 1.0
scale = LENGTH / max(hi.x - lo.x, hi.y - lo.y)
for o in pivot.children:
    o.location -= Vector(((lo.x + hi.x) / 2, (lo.y + hi.y) / 2, lo.z))
pivot.scale = (scale,) * 3
height = (hi.z - lo.z) * scale

sc = bpy.context.scene
try:
    sc.render.engine = "BLENDER_EEVEE_NEXT"
except TypeError:
    sc.render.engine = "BLENDER_EEVEE"
sc.render.film_transparent = True
sc.render.image_settings.file_format = "PNG"
sc.render.image_settings.color_mode = "RGBA"
sc.view_settings.view_transform = "Standard"
world = bpy.data.worlds.new("sky")
world.use_nodes = True
bg = next(n for n in world.node_tree.nodes if n.type == "BACKGROUND")
bg.inputs[0].default_value = (0.75, 0.8, 0.88, 1)
bg.inputs[1].default_value = 1.1
sc.world = world
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
sc.collection.objects.link(sun)
sun.data.energy = 3.5
sun.data.angle = math.radians(12)
sun.rotation_euler = (math.radians(35), 0, math.radians(200))
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
sc.collection.objects.link(cam)
sc.camera = cam


def aim(location, target=(0, 0, 0)):
    cam.location = location
    cam.rotation_euler = (Vector(target) - Vector(location)).to_track_quat("-Z", "Y").to_euler()


def shot(path):
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)


os.makedirs(f"{OUT}/spin", exist_ok=True)
pivot.rotation_euler = (0, 0, math.radians(FRONT_DEG))
if not SPIN_ONLY:
    # The map's car all around, from behind and above at the map's tilt, ortho as the map draws it at a distance; the
    # picture wider for a tall model (a driver standing out of it), its top kept in
    os.makedirs(f"{OUT}/map", exist_ok=True)
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = max(5.6, 2 * (height * math.cos(math.radians(90 - TILT_DEG)) + 0.6))
    sc.render.resolution_x = sc.render.resolution_y = 256
    a = math.radians(TILT_DEG)
    aim((0, -20 * math.sin(a), 20 * math.cos(a)))
    for i in range(SPIN):
        pivot.rotation_euler = (0, 0, math.radians(FRONT_DEG - 360.0 * i / SPIN))
        shot(f"{OUT}/map/{i:02d}.png")
    pivot.rotation_euler = (0, 0, math.radians(FRONT_DEG))

if not MAP_ONLY:
    # All around: the camera still, ahead and to the right, the car turned a step each picture, at each of ELEVATIONS
    # (spin/<row>/NN.webp: a drag across turns it, a drag up and down moves the camera between the rows), further back for a
    # tall model; all cropped to the one box its bounds take at any angle, so it never jumps
    sc.render.resolution_x, sc.render.resolution_y = 720, 450
    sc.render.image_settings.file_format = "WEBP"
    sc.render.image_settings.quality = 85
    cam.data.type = "PERSP"
    cam.data.lens = 85
    az = math.radians(60)
    d = 14.5 * max(1.0, (height + 0.4) / 2.0)


    def place(elevation):
        e = math.radians(elevation)
        aim((d * math.cos(e) * math.cos(az), d * math.cos(e) * math.sin(az), d * math.sin(e)), (0, 0, height * 0.45))


    def turn(i):
        pivot.rotation_euler = (0, 0, math.radians(FRONT_DEG + 360.0 * i / SPIN))


    xs, ys = [], []
    for elevation in ELEVATIONS:
        place(elevation)
        for i in range(SPIN):
            turn(i)
            bpy.context.view_layer.update()
            for o in meshes:
                for c in o.bound_box:
                    p = world_to_camera_view(sc, cam, o.matrix_world @ Vector(c))
                    xs.append(p.x)
                    ys.append(p.y)
    sc.render.use_border = sc.render.use_crop_to_border = True
    sc.render.border_min_x, sc.render.border_max_x = max(0.0, min(xs) - 0.01), min(1.0, max(xs) + 0.01)
    sc.render.border_min_y, sc.render.border_max_y = max(0.0, min(ys) - 0.01), min(1.0, max(ys) + 0.01)
    # Sharp in the card whatever part of the frame the car takes: the crop about SPIN_HEIGHT pixels tall
    k = SPIN_HEIGHT / ((sc.render.border_max_y - sc.render.border_min_y) * 450)
    sc.render.resolution_x, sc.render.resolution_y = round(720 * k), round(450 * k)
    for row, elevation in enumerate(ELEVATIONS):
        place(elevation)
        for i in range(SPIN):
            turn(i)
            shot(f"{OUT}/spin/{row}/{i:02d}.webp")
