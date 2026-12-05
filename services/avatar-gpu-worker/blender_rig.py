"""
Headless Blender CLI script for HOLOCALL Avatar Rigging & Mobile Optimization.

Executed strictly as an isolated subprocess:
  blender --background --factory-startup --python blender_rig.py -- \
      --input input.glb --output rigged.glb --max-tris 30000

Steps:
  1. Import reconstructed GLB mesh.
  2. Merge mesh parts, normalize scale to ~1.72m standing upright on Z=0 (glTF Y=0).
  3. Decimate safely to <= max_tris so mid-range Android GPUs maintain smooth FPS.
  4. Build standard HOLOCALL humanoid armature matching MotionRetargeter bone names
     (hips, spine, chest, neck, head, shoulderL/R, elbowL/R, hipL/R, kneeL/R).
  5. Parent mesh with Automatic Weights and export clean binary glTF 2.0 (.glb).
"""

from __future__ import annotations

import argparse
import sys

import bpy  # type: ignore
from mathutils import Vector  # type: ignore


def parse_args():
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1 :]
    else:
        argv = []
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--max-tris", type=int, default=30000)
    return parser.parse_args(argv)


def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def normalize_and_join_meshes(max_tris: int):
    meshes = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
    if not meshes:
        raise RuntimeError("Input GLB contains no mesh objects")

    bpy.ops.object.select_all(action="DESELECT")
    for obj in meshes:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    if len(meshes) > 1:
        bpy.ops.object.join()

    body = bpy.context.view_layer.objects.active
    body.name = "HoloAvatarMesh"
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

    # Compute world-space bounding box and normalize height to 1.72m with feet on Z=0
    coords = [body.matrix_world @ Vector(corner) for corner in body.bound_box]
    min_z = min(v.z for v in coords)
    max_z = max(v.z for v in coords)
    center_x = 0.5 * (min(v.x for v in coords) + max(v.x for v in coords))
    center_y = 0.5 * (min(v.y for v in coords) + max(v.y for v in coords))
    height = max(max_z - min_z, 1e-4)

    target_height = 1.72
    scale_factor = target_height / height
    body.location = (-center_x * scale_factor, -center_y * scale_factor, -min_z * scale_factor)
    body.scale = (scale_factor, scale_factor, scale_factor)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

    # Decimate high-poly AI meshes for mid-range Android devices
    tri_count = sum(max(len(p.vertices) - 2, 1) for p in body.data.polygons)
    if tri_count > max_tris and max_tris > 1000:
        ratio = max(0.05, min(1.0, max_tris / float(tri_count)))
        mod = body.modifiers.new(name="MobileDecimate", type="DECIMATE")
        mod.ratio = ratio
        bpy.ops.object.modifier_apply(modifier=mod.name)

    return body


def create_holocall_armature():
    arm_data = bpy.data.armatures.new("HoloArmature")
    arm_obj = bpy.data.objects.new("HoloArmature", arm_data)
    bpy.context.collection.objects.link(arm_obj)
    bpy.context.view_layer.objects.active = arm_obj
    bpy.ops.object.mode_set(mode="EDIT")

    eb = arm_data.edit_bones

    def add_bone(name, head, tail, parent_name=None):
        bone = eb.new(name)
        bone.head = Vector(head)
        bone.tail = Vector(tail)
        if parent_name:
            bone.parent = eb[parent_name]
        return bone

    # Blender Z-up coordinates for a 1.72m upright humanoid
    add_bone("hips", (0.0, 0.0, 0.90), (0.0, 0.0, 1.05))
    add_bone("spine", (0.0, 0.0, 1.05), (0.0, 0.0, 1.24), "hips")
    add_bone("chest", (0.0, 0.0, 1.24), (0.0, 0.0, 1.43), "spine")
    add_bone("neck", (0.0, 0.0, 1.43), (0.0, 0.0, 1.53), "chest")
    add_bone("head", (0.0, 0.0, 1.53), (0.0, 0.0, 1.72), "neck")

    # Arms (matching HOLOCALL MotionRetargeter bone names)
    add_bone("shoulderL", (0.16, 0.0, 1.40), (0.42, 0.0, 1.36), "chest")
    add_bone("elbowL", (0.42, 0.0, 1.36), (0.68, 0.0, 1.32), "shoulderL")
    add_bone("shoulderR", (-0.16, 0.0, 1.40), (-0.42, 0.0, 1.36), "chest")
    add_bone("elbowR", (-0.42, 0.0, 1.36), (-0.68, 0.0, 1.32), "shoulderR")

    # Legs
    add_bone("hipL", (0.10, 0.0, 0.88), (0.10, 0.0, 0.46), "hips")
    add_bone("kneeL", (0.10, 0.0, 0.46), (0.10, 0.0, 0.06), "hipL")
    add_bone("hipR", (-0.10, 0.0, 0.88), (-0.10, 0.0, 0.46), "hips")
    add_bone("kneeR", (-0.10, 0.0, 0.46), (-0.10, 0.0, 0.06), "hipR")

    bpy.ops.object.mode_set(mode="OBJECT")
    return arm_obj


def main():
    args = parse_args()
    clear_scene()
    bpy.ops.import_scene.gltf(filepath=args.input)

    body = normalize_and_join_meshes(args.max_tris)
    arm_obj = create_holocall_armature()

    bpy.ops.object.select_all(action="DESELECT")
    body.select_set(True)
    arm_obj.select_set(True)
    bpy.context.view_layer.objects.active = arm_obj
    bpy.ops.object.parent_set(type="ARMATURE_AUTO")

    bpy.ops.export_scene.gltf(
        filepath=args.output,
        export_format="GLB",
        export_skins=True,
        export_yup=True,
        export_materials="EXPORT",
    )


if __name__ == "__main__":
    main()
