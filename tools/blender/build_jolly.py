# SPDX-License-Identifier: Apache-2.0
"""
Build the 3D Jolly (Muse plushie) model in Blender and render:
  1. High-resolution studio preview sheet for visual inspection
  2. Transparent Adaptive Icon foreground + full blue/purple icon PNGs (512x512)
  3. Transparent animation frame PNGs (160x160) for Android overlay & widget

Run with:
  blender --background --python build_jolly.py -- --out <output_dir> [--mode preview|icons|sprites|all]
"""

import argparse
import json
import math
import os
import sys

import bpy
from mathutils import Euler, Vector

# ---------------------------------------------------------------------------
# Blender 4.x / 5.x compatibility helpers
# ---------------------------------------------------------------------------

def set_bsdf(bsdf, name, value):
    if name in bsdf.inputs:
        bsdf.inputs[name].default_value = value


def detect_engine():
    # Prefer Cycles CPU for rock-solid headless rendering on ARM64 without OpenGL quirks,
    # with low samples for crisp plush look at 160x160 and 512x512.
    return "CYCLES"


def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def ensure_collection(name, parent=None):
    if name in bpy.data.collections:
        return bpy.data.collections[name]
    col = bpy.data.collections.new(name)
    if parent is None:
        bpy.context.scene.collection.children.link(col)
    else:
        parent.children.link(col)
    return col


def link_only(obj, col):
    for c in list(obj.users_collection):
        c.objects.unlink(obj)
    col.objects.link(obj)


def smooth_shade(obj):
    if obj.type != "MESH":
        return
    for p in obj.data.polygons:
        p.use_smooth = True


def add_subsurf(obj, levels=2, render_levels=2):
    mod = obj.modifiers.new(name="Subsurf", type="SUBSURF")
    mod.levels = levels
    mod.render_levels = render_levels
    return mod


# ---------------------------------------------------------------------------
# Procedural Plush & Outfit Materials
# ---------------------------------------------------------------------------

def make_sherpa_material(name="Mat_Sherpa"):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()

    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    tex_coord = nt.nodes.new("ShaderNodeTexCoord")

    # Fine curly sherpa bumps
    noise_fine = nt.nodes.new("ShaderNodeTexNoise")
    noise_fine.inputs["Scale"].default_value = 34.0
    noise_fine.inputs["Detail"].default_value = 8.0
    noise_fine.inputs["Roughness"].default_value = 0.65

    # Clumpy fleece tuft pattern (Voronoi + noise mix)
    vor = nt.nodes.new("ShaderNodeTexVoronoi")
    vor.feature = "F1"
    vor.inputs["Scale"].default_value = 26.0

    noise_macro = nt.nodes.new("ShaderNodeTexNoise")
    noise_macro.inputs["Scale"].default_value = 9.0
    noise_macro.inputs["Detail"].default_value = 4.0

    mix_height = nt.nodes.new("ShaderNodeMix")
    mix_height.data_type = "FLOAT"
    mix_height.inputs["Factor"].default_value = 0.45

    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.16
    ramp.color_ramp.elements[0].color = (0.76, 0.69, 0.60, 1.0)  # warm creamy plush shadow
    ramp.color_ramp.elements[1].position = 0.78
    ramp.color_ramp.elements[1].color = (0.99, 0.96, 0.91, 1.0)  # bright off-white sherpa peak

    bump = nt.nodes.new("ShaderNodeBump")
    bump.inputs["Strength"].default_value = 0.58
    bump.inputs["Distance"].default_value = 0.032

    # Soft velvet/fleece rim sheen via Layer Weight
    lw = nt.nodes.new("ShaderNodeLayerWeight")
    lw.inputs["Blend"].default_value = 0.30

    mix_col = nt.nodes.new("ShaderNodeMix")
    mix_col.data_type = "RGBA"
    mix_col.inputs["B"].default_value = (0.98, 0.95, 0.90, 1.0)

    nt.links.new(tex_coord.outputs["Object"], noise_fine.inputs["Vector"])
    nt.links.new(tex_coord.outputs["Object"], vor.inputs["Vector"])
    nt.links.new(tex_coord.outputs["Object"], noise_macro.inputs["Vector"])
    nt.links.new(noise_fine.outputs["Fac"], mix_height.inputs["A"])
    nt.links.new(vor.outputs["Distance"], mix_height.inputs["B"])
    nt.links.new(mix_height.outputs["Result"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], mix_col.inputs["A"])
    nt.links.new(lw.outputs["Facing"], mix_col.inputs["Factor"])
    nt.links.new(mix_col.outputs["Result"], bsdf.inputs["Base Color"])
    nt.links.new(mix_height.outputs["Result"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

    set_bsdf(bsdf, "Roughness", 0.94)
    set_bsdf(bsdf, "Specular IOR Level", 0.12)
    set_bsdf(bsdf, "Sheen Weight", 1.0)
    set_bsdf(bsdf, "Sheen Roughness", 0.62)
    set_bsdf(bsdf, "Sheen Tint", (1.0, 0.98, 0.94, 1.0))
    set_bsdf(bsdf, "Subsurface Weight", 0.08)
    set_bsdf(bsdf, "Subsurface Scale", 0.04)

    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    return mat


def make_face_material(name="Mat_Face"):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()

    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    tex_coord = nt.nodes.new("ShaderNodeTexCoord")

    # Ultra-subtle brushed felt micro-grain
    noise = nt.nodes.new("ShaderNodeTexNoise")
    noise.inputs["Scale"].default_value = 95.0
    noise.inputs["Detail"].default_value = 4.0

    bump = nt.nodes.new("ShaderNodeBump")
    bump.inputs["Strength"].default_value = 0.04
    bump.inputs["Distance"].default_value = 0.005

    # Pale warm ivory-cream (matching real plushie & tote bag!)
    set_bsdf(bsdf, "Base Color", (0.95, 0.87, 0.76, 1.0))
    set_bsdf(bsdf, "Roughness", 0.84)
    set_bsdf(bsdf, "Specular IOR Level", 0.10)
    set_bsdf(bsdf, "Sheen Weight", 0.45)
    set_bsdf(bsdf, "Sheen Roughness", 0.55)
    set_bsdf(bsdf, "Subsurface Weight", 0.10)
    set_bsdf(bsdf, "Subsurface Scale", 0.03)

    nt.links.new(tex_coord.outputs["Object"], noise.inputs["Vector"])
    nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    return mat


def make_simple_material(name, color, roughness=0.5, specular=0.35, sheen=0.0, metallic=0.0, bump_scale=0.0):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nt = mat.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    set_bsdf(bsdf, "Base Color", (*color, 1.0))
    set_bsdf(bsdf, "Roughness", roughness)
    set_bsdf(bsdf, "Specular IOR Level", specular)
    set_bsdf(bsdf, "Sheen Weight", sheen)
    set_bsdf(bsdf, "Metallic", metallic)
    if bump_scale > 0.0:
        tc = nt.nodes.new("ShaderNodeTexCoord")
        noise = nt.nodes.new("ShaderNodeTexNoise")
        noise.inputs["Scale"].default_value = bump_scale
        noise.inputs["Detail"].default_value = 6.0
        bump = nt.nodes.new("ShaderNodeBump")
        bump.inputs["Strength"].default_value = 0.25
        bump.inputs["Distance"].default_value = 0.015
        nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])
        nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
        nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])
    return mat


def make_striped_knit_material(name, col_a, col_b, stripes=14.0):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nt = mat.node_tree
    bsdf = nt.nodes.get("Principled BSDF")

    tc = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    wave = nt.nodes.new("ShaderNodeTexWave")
    wave.wave_type = "BANDS"
    wave.bands_direction = "Z"
    wave.inputs["Scale"].default_value = stripes
    wave.inputs["Distortion"].default_value = 0.3

    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.interpolation = "CONSTANT"
    ramp.color_ramp.elements[0].position = 0.0
    ramp.color_ramp.elements[0].color = (*col_a, 1.0)
    ramp.color_ramp.elements[1].position = 0.52
    ramp.color_ramp.elements[1].color = (*col_b, 1.0)

    noise = nt.nodes.new("ShaderNodeTexNoise")
    noise.inputs["Scale"].default_value = 60.0
    noise.inputs["Detail"].default_value = 6.0
    bump = nt.nodes.new("ShaderNodeBump")
    bump.inputs["Strength"].default_value = 0.35
    bump.inputs["Distance"].default_value = 0.02

    nt.links.new(tc.outputs["Object"], wave.inputs["Vector"])
    nt.links.new(tc.outputs["Object"], sep.inputs["Vector"])
    nt.links.new(wave.outputs["Fac"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])
    nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

    set_bsdf(bsdf, "Roughness", 0.92)
    set_bsdf(bsdf, "Sheen Weight", 0.9)
    return mat


def add_fluff_displace(obj, tex_name, strength=0.055, noise_scale=0.14):
    """Add real geometric sherpa silhouette bump so outlines look fuzzy and plush!"""
    tex = bpy.data.textures.new(tex_name, type="CLOUDS")
    tex.noise_scale = noise_scale
    tex.noise_depth = 3
    mod = obj.modifiers.new(name="FluffDisplace", type="DISPLACE")
    mod.texture = tex
    mod.texture_coords = "LOCAL"
    mod.strength = strength
    mod.mid_level = 0.5
    return mod


def add_short_fur_particles(obj, count=3600, length=0.042, seed=7):
    """Add short soft sherpa fuzz strictly close to the surface (NOTE: keep normal_factor=0 so hairs stay short!)."""
    mod = obj.modifiers.new(name="SherpaFur", type="PARTICLE_SYSTEM")
    ps = obj.particle_systems[-1]
    ps.seed = seed
    st = ps.settings
    st.type = "HAIR"
    st.count = count
    st.hair_length = length
    st.hair_step = 3
    st.use_advanced_hair = False
    st.render_step = 3
    st.child_type = "SIMPLE"
    st.rendered_child_count = 3
    st.child_radius = 0.025
    st.child_roundness = 0.6
    st.clump_factor = 0.35
    st.clump_shape = 0.4
    st.kink = "CURL"
    st.kink_amplitude = 0.012
    st.kink_frequency = 1.8
    st.root_radius = 0.016
    st.tip_radius = 0.006
    st.use_even_distribution = True
    return mod


# ---------------------------------------------------------------------------
# Geometry Builders — Exact v4 / Real Plushie Proportions!
# ---------------------------------------------------------------------------

def create_curved_arc_mesh(name, radius, tube_r, arc_angle_deg, location, rotation_euler, mat, col):
    """Create a smooth 3D tube arc (for closed smiling eyes and tiny U-smile mouth)."""
    curve_data = bpy.data.curves.new(name + "_Curve", type="CURVE")
    curve_data.dimensions = "3D"
    curve_data.bevel_depth = tube_r
    curve_data.bevel_resolution = 4
    curve_data.use_fill_caps = True
    spline = curve_data.splines.new("POLY")
    steps = 14
    spline.points.add(steps)
    half = math.radians(arc_angle_deg) * 0.5
    for i in range(steps + 1):
        t = i / steps
        ang = -half + (2.0 * half * t)
        x = radius * math.sin(ang)
        z = -radius * math.cos(ang) + radius
        spline.points[i].co = (x, 0.0, z, 1.0)
    obj = bpy.data.objects.new(name, curve_data)
    obj.location = location
    obj.rotation_euler = rotation_euler
    obj.data.materials.append(mat)
    link_only(obj, col)
    return obj


def build_jolly():
    col_body = ensure_collection("Jolly_Body")
    col_face = ensure_collection("Jolly_Face")
    col_expr_open = ensure_collection("Expr_Open")
    col_expr_closed = ensure_collection("Expr_Closed")
    col_expr_happy = ensure_collection("Expr_Happy")
    col_sunglasses = ensure_collection("Outfit_Sunglasses")
    col_beanie = ensure_collection("Outfit_BeanieScarf")
    col_raincoat = ensure_collection("Outfit_Raincoat")
    col_nightcap = ensure_collection("Outfit_Nightcap")
    col_backpack = ensure_collection("Outfit_Backpack")

    mat_sherpa = make_sherpa_material()
    mat_face = make_face_material()
    mat_eye = make_simple_material("Mat_Eye", (0.04, 0.03, 0.03), roughness=0.45, specular=0.28)
    mat_mouth = make_simple_material("Mat_Mouth", (0.09, 0.06, 0.05), roughness=0.72, specular=0.10)
    mat_tongue = make_simple_material("Mat_Tongue", (0.76, 0.34, 0.34), roughness=0.65, specular=0.12)
    mat_blush = make_simple_material("Mat_Blush", (0.90, 0.66, 0.62), roughness=0.92, specular=0.04)

    # Root empty for whole-body animation (loc/rot/scale)
    root = bpy.data.objects.new("Jolly_Root", None)
    root.location = (0, 0, 0)
    link_only(root, col_body)

    # Head/body tilt pivot (at belly center)
    pivot = bpy.data.objects.new("Jolly_Pivot", None)
    pivot.location = (0, 0, 0.92)
    pivot.parent = root
    link_only(pivot, col_body)

    # ---- Sculpt EXACT v4 / Real Plushie Silhouette (NO onion/egg triangle!) ----
    # Target silhouette matching jolly_concept_sheet_v4_1798159984368.jpg:
    # - Upright chunky yeti-baby body (~1 : 1.24 torso+head aspect), NOT a squat round ball!
    # - Broad semicircular dome head curving smoothly down nearly-straight plush sides
    #   into a plump gently-rounded belly (NO pointy/triangular top!).
    # We use a smooth superellipse profile defined by z_norm in [-1, +1] -> exact radius rx(z), ry(z)!
    bpy.ops.mesh.primitive_uv_sphere_add(segments=56, ring_count=40, radius=1.0, location=(0, 0, 0.08))
    body = bpy.context.active_object
    body.name = "Body"
    link_only(body, col_body)
    body.parent = pivot

    def profile_width(zn):
        # Single C-infinity smooth plush silhouette (ZERO step/kink at chin level!)
        # Top half: generous rounded semicircle dome. Bottom half: plump cozy belly curving cleanly to legs.
        s = math.sqrt(max(0.0, 1.0 - zn * zn))
        # Soft superellipse fullness so head stays round AND belly feels plump & huggable!
        full = (1.0 - zn * zn) ** 0.38 if abs(zn) < 1.0 else 0.0
        # Slight pear warmth (narrower gentle head = 0.90, plumper belly = 1.05 around zn = -0.25)
        belly_bias = 0.96 + 0.11 * math.exp(-((zn + 0.25) / 0.56) ** 2) - 0.05 * max(0.0, zn) ** 1.4
        return 0.72 * full * belly_bias * (0.15 + 0.85 * min(1.0, s * 2.5))

    for v in body.data.vertices:
        r_orig = math.hypot(v.co.x, v.co.y)
        zn = max(-1.0, min(1.0, v.co.z))
        ang_w = profile_width(zn)
        if r_orig > 1e-6:
            cx = v.co.x / r_orig
            cy = v.co.y / r_orig
        else:
            cx, cy = 0.0, 0.0
        x = cx * ang_w
        y = cy * ang_w * 0.85
        z = zn * 0.98
        if z < -0.78:
            z = -0.78 + (z + 0.78) * 0.45
        if y < -0.32 and z > 0.12:
            fx = x / 0.40
            fz = (z - 0.46) / 0.30
            d2 = fx * fx + fz * fz
            if d2 < 1.15:
                depth = max(0.0, 1.0 - d2 / 1.15) ** 1.7
                y += 0.12 * depth
        v.co = (x, y, z)
    smooth_shade(body)
    body.data.materials.append(mat_sherpa)
    add_subsurf(body, 1, 2)
    add_fluff_displace(body, "Tex_BodyFluff", strength=0.044, noise_scale=0.13)
    add_short_fur_particles(body, count=4200, length=0.040, seed=11)

    # ---- Thick Chubby Plush Sausage Arms (smooth rounded uv_sphere — ZERO pointy fins!) ----
    arms = {}
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        arm_pivot = bpy.data.objects.new(f"ArmPivot_{side}", None)
        arm_pivot.location = (sgn * 0.62, -0.02, 0.16)
        arm_pivot.parent = pivot
        link_only(arm_pivot, col_body)

        bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=20, radius=1.0, location=(sgn * 0.10, -0.02, -0.25))
        arm = bpy.context.active_object
        arm.name = f"Arm_{side}"
        link_only(arm, col_body)
        for v in arm.data.vertices:
            x, y, z = v.co
            # Plump thick rounded mitten-arm (slightly fuller toward rounded cuff!)
            sw = 1.0 + 0.12 * math.exp(-((z + 0.25) / 0.65) ** 2)
            v.co = (x * 0.23 * sw, y * 0.22 * sw, z * 0.41)
        arm.rotation_euler = (0.08, sgn * -0.28, 0.0)
        smooth_shade(arm)
        arm.data.materials.append(mat_sherpa)
        add_subsurf(arm, 1, 2)
        add_fluff_displace(arm, f"Tex_ArmFluff_{side}", strength=0.032, noise_scale=0.15)
        add_short_fur_particles(arm, count=720, length=0.035, seed=21 if side == "L" else 22)
        arm.parent = arm_pivot
        arms[side] = arm_pivot

    # ---- Thick Upright Pillar Legs with Firm Flat Bottom Soles (exact v4!) ----
    legs = {}
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        leg_pivot = bpy.data.objects.new(f"LegPivot_{side}", None)
        leg_pivot.location = (sgn * 0.31, -0.02, -0.76)
        leg_pivot.parent = pivot
        link_only(leg_pivot, col_body)

        bpy.ops.mesh.primitive_cylinder_add(vertices=28, radius=0.23, depth=0.46, location=(0.0, 0.0, -0.18))
        leg = bpy.context.active_object
        leg.name = f"Leg_{side}"
        link_only(leg, col_body)
        for v in leg.data.vertices:
            zn = v.co.z / 0.23
            # Sturdy straight cylinder leg with gentle rounded foot sole curving slightly forward
            taper = 1.04 - 0.04 * zn
            if zn < -0.68:
                tt = (-0.68 - zn) / 0.32
                taper *= 1.05 - 0.14 * (tt * tt)
            elif zn > 0.72:
                tt = (zn - 0.72) / 0.28
                taper *= 1.0 - 0.12 * (tt * tt)
            v.co.x *= taper
            v.co.y *= taper * 1.06
            if zn < -0.55:
                v.co.y -= 0.06 * ((-0.55 - zn) / 0.45)
        smooth_shade(leg)
        leg.data.materials.append(mat_sherpa)
        add_subsurf(leg, 2, 2)
        add_fluff_displace(leg, f"Tex_LegFluff_{side}", strength=0.026, noise_scale=0.16)
        add_short_fur_particles(leg, count=600, length=0.032, seed=31 if side == "L" else 32)
        leg.parent = leg_pivot
        legs[side] = leg_pivot

    # ---- Flush Pale Warm Ivory-Cream Rounded-Squircle Face Plate (inside UPPER head!) ----
    bpy.ops.mesh.primitive_uv_sphere_add(segments=44, ring_count=28, radius=1.0, location=(0.0, -0.455, 0.52))
    face = bpy.context.active_object
    face.name = "FacePlate"
    link_only(face, col_face)
    for v in face.data.vertices:
        x, y, z = v.co
        # Plump rounded oval/squircle face matching v4 (taller, softer proportions!)
        x *= 0.39 * (1.0 + 0.04 * (-z))
        z *= 0.31
        y *= 0.165
        v.co = (x, y, z)
    smooth_shade(face)
    face.data.materials.append(mat_face)
    add_subsurf(face, 1, 1)
    face.parent = pivot

    # Ultra-subtle faint cheeks (barely-there warmth matching v4!)
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=18, ring_count=12, radius=1.0, location=(sgn * 0.235, -0.595, 0.455))
        cheek = bpy.context.active_object
        cheek.name = f"Cheek_{side}"
        cheek.scale = (0.046, 0.011, 0.028)
        smooth_shade(cheek)
        cheek.data.materials.append(mat_blush)
        cheek.parent = pivot
        link_only(cheek, col_face)

    # ---- Tiny Widely Spaced Matte Black Dot Eyes (Default IDLE/OPEN) ----
    eyes_open = []
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=20, ring_count=16, radius=0.036, location=(sgn * 0.185, -0.608, 0.545))
        eye = bpy.context.active_object
        eye.name = f"EyeDot_{side}"
        eye.scale = (1.0, 0.55, 1.04)
        smooth_shade(eye)
        eye.data.materials.append(mat_eye)
        eye.parent = pivot
        link_only(eye, col_expr_open)
        eyes_open.append(eye)

    # Delicate tiny centered U-smile (shared by open + closed states!)
    smile_default = create_curved_arc_mesh(
        "Mouth_Smile", radius=0.056, tube_r=0.011, arc_angle_deg=116.0,
        location=(0.0, -0.625, 0.460), rotation_euler=(0.0, 0.0, 0.0),
        mat=mat_mouth, col=col_face,
    )
    smile_default.parent = pivot

    # ---- Closed Smiling Arc Eyes (LOUNGE / SLEEP / BLINK) ----
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        arc = create_curved_arc_mesh(
            f"EyeArc_{side}", radius=0.048, tube_r=0.011, arc_angle_deg=124.0,
            location=(sgn * 0.185, -0.616, 0.532), rotation_euler=(0.0, 0.0, 0.0),
            mat=mat_mouth, col=col_expr_closed,
        )
        arc.parent = pivot

    # ---- Happy Laughing Eyes (^ ^) + Open Smile ----
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        arc = create_curved_arc_mesh(
            f"EyeHappy_{side}", radius=0.048, tube_r=0.012, arc_angle_deg=130.0,
            location=(sgn * 0.185, -0.616, 0.562), rotation_euler=(0.0, math.pi, 0.0),
            mat=mat_mouth, col=col_expr_happy,
        )
        arc.parent = pivot
    bpy.ops.mesh.primitive_uv_sphere_add(segments=20, ring_count=12, radius=1.0, location=(0.0, -0.618, 0.466))
    mouth_h = bpy.context.active_object
    mouth_h.name = "Mouth_HappyOpen"
    mouth_h.scale = (0.072, 0.018, 0.055)
    for v in mouth_h.data.vertices:
        if v.co.z > 0.15:
            v.co.z = 0.15
    smooth_shade(mouth_h)
    mouth_h.data.materials.append(mat_tongue)
    mouth_h.parent = pivot
    link_only(mouth_h, col_expr_happy)

    # -----------------------------------------------------------------------
    # Modular Outfits / Props (matching v4 + real giant plushie!)
    # -----------------------------------------------------------------------

    # 1. Pastel Pink Round Sunglasses (COOL — aligned to new higher head position!)
    mat_sg_frame = make_simple_material("Mat_SG_Pink", (0.94, 0.56, 0.68), roughness=0.32, specular=0.45)
    mat_sg_lens = make_simple_material("Mat_SG_Lens", (0.06, 0.04, 0.06), roughness=0.12, specular=0.80)
    for side, sgn in (("L", -1.0), ("R", 1.0)):
        bpy.ops.mesh.primitive_torus_add(
            major_radius=0.118, minor_radius=0.026, major_segments=32, minor_segments=14,
            location=(sgn * 0.185, -0.655, 0.565), rotation=(math.pi * 0.5, 0.0, sgn * -0.05),
        )
        rim = bpy.context.active_object
        rim.name = f"SG_Rim_{side}"
        smooth_shade(rim)
        rim.data.materials.append(mat_sg_frame)
        rim.parent = pivot
        link_only(rim, col_sunglasses)

        bpy.ops.mesh.primitive_uv_sphere_add(segments=24, ring_count=12, radius=0.108, location=(sgn * 0.185, -0.648, 0.565))
        lens = bpy.context.active_object
        lens.name = f"SG_Lens_{side}"
        lens.scale = (1.0, 0.16, 1.0)
        lens.rotation_euler = (0.0, 0.0, sgn * -0.05)
        smooth_shade(lens)
        lens.data.materials.append(mat_sg_lens)
        lens.parent = pivot
        link_only(lens, col_sunglasses)

        bpy.ops.mesh.primitive_cube_add(size=1.0, location=(sgn * 0.34, -0.46, 0.57))
        arm = bpy.context.active_object
        arm.name = f"SG_Temple_{side}"
        arm.scale = (0.026, 0.22, 0.024)
        arm.rotation_euler = (0.0, 0.0, sgn * -0.22)
        smooth_shade(arm)
        arm.data.materials.append(mat_sg_frame)
        arm.parent = pivot
        link_only(arm, col_sunglasses)

    bpy.ops.mesh.primitive_cube_add(size=1.0, location=(0.0, -0.668, 0.575))
    bridge = bpy.context.active_object
    bridge.name = "SG_Bridge"
    bridge.scale = (0.08, 0.026, 0.026)
    smooth_shade(bridge)
    bridge.data.materials.append(mat_sg_frame)
    bridge.parent = pivot
    link_only(bridge, col_sunglasses)

    # 2. Lavender Floppy Nightcap (SLEEP) — shifted up onto rounded head!
    mat_cap = make_simple_material("Mat_Nightcap", (0.66, 0.56, 0.86), roughness=0.90, sheen=0.85, bump_scale=38.0)
    mat_pom = make_simple_material("Mat_Pom", (0.96, 0.93, 0.89), roughness=0.95, sheen=1.0, bump_scale=28.0)
    bpy.ops.mesh.primitive_torus_add(
        major_radius=0.56, minor_radius=0.105, major_segments=36, minor_segments=16,
        location=(0.01, -0.02, 0.82), rotation=(-0.16, 0.14, 0.0),
    )
    brim = bpy.context.active_object
    brim.name = "Nightcap_Brim"
    brim.scale = (1.06, 0.96, 1.0)
    smooth_shade(brim)
    brim.data.materials.append(mat_cap)
    brim.parent = pivot
    link_only(brim, col_nightcap)

    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=20, radius=0.57, location=(0.04, 0.04, 0.91))
    cap_base = bpy.context.active_object
    cap_base.name = "Nightcap_Base"
    for v in cap_base.data.vertices:
        if v.co.z < -0.10:
            v.co.z = -0.10
        else:
            v.co.z *= 0.84
            v.co.x += 0.28 * (max(0.0, v.co.z) ** 1.3)
    smooth_shade(cap_base)
    cap_base.data.materials.append(mat_cap)
    cap_base.parent = pivot
    link_only(cap_base, col_nightcap)

    bpy.ops.mesh.primitive_cone_add(vertices=32, radius1=0.38, radius2=0.08, depth=0.68, location=(0.44, 0.04, 1.03))
    cone = bpy.context.active_object
    cone.name = "Nightcap_Cone"
    cone.rotation_euler = (-0.12, 1.15, 0.0)
    smooth_shade(cone)
    cone.data.materials.append(mat_cap)
    add_subsurf(cone, 1, 1)
    cone.parent = pivot
    link_only(cone, col_nightcap)

    bpy.ops.mesh.primitive_uv_sphere_add(segments=20, ring_count=14, radius=0.155, location=(0.78, 0.08, 0.89))
    pom = bpy.context.active_object
    pom.name = "Nightcap_Pom"
    smooth_shade(pom)
    pom.data.materials.append(mat_pom)
    add_fluff_displace(pom, "Tex_PomFluff", strength=0.032, noise_scale=0.14)
    pom.parent = pivot
    link_only(pom, col_nightcap)

    # 3. Small Blue Backpack (THINKING)
    mat_pack = make_simple_material("Mat_Backpack", (0.24, 0.44, 0.72), roughness=0.80, sheen=0.45, bump_scale=46.0)
    bpy.ops.mesh.primitive_cube_add(size=1.0, location=(0.0, 0.68, -0.02))
    pack = bpy.context.active_object
    pack.name = "Backpack_Main"
    pack.scale = (0.56, 0.30, 0.50)
    mod_b = pack.modifiers.new("Bevel", "BEVEL")
    mod_b.width = 0.14
    mod_b.segments = 4
    smooth_shade(pack)
    pack.data.materials.append(mat_pack)
    pack.parent = pivot
    link_only(pack, col_backpack)

    for side, sgn in (("L", -1.0), ("R", 1.0)):
        bpy.ops.mesh.primitive_torus_add(
            major_radius=0.38, minor_radius=0.052, major_segments=32, minor_segments=12,
            location=(sgn * 0.44, 0.32, 0.02), rotation=(0.0, math.pi * 0.5, sgn * -0.10),
        )
        strap = bpy.context.active_object
        strap.name = f"Backpack_Strap_{side}"
        strap.scale = (0.86, 0.92, 1.0)
        smooth_shade(strap)
        strap.data.materials.append(mat_pack)
        strap.parent = pivot
        link_only(strap, col_backpack)

    # 4. Striped Red & Cream Knit Beanie + Scarf (positioned cleanly for taller v4 head!)
    mat_knit = make_striped_knit_material("Mat_KnitStriped", (0.64, 0.13, 0.11), (0.93, 0.87, 0.76), stripes=3.2)
    bpy.ops.mesh.primitive_torus_add(
        major_radius=0.56, minor_radius=0.115, major_segments=36, minor_segments=14,
        location=(0.0, -0.02, 0.84), rotation=(-0.15, 0.0, 0.0),
    )
    hat_brim = bpy.context.active_object
    hat_brim.name = "Beanie_Brim"
    hat_brim.scale = (1.06, 0.96, 1.0)
    smooth_shade(hat_brim)
    hat_brim.data.materials.append(mat_knit)
    hat_brim.parent = pivot
    link_only(hat_brim, col_beanie)

    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=20, radius=0.58, location=(0.0, 0.01, 0.88))
    hat_top = bpy.context.active_object
    hat_top.name = "Beanie_Top"
    for v in hat_top.data.vertices:
        if v.co.z < -0.06:
            v.co.z = -0.06
        else:
            v.co.z *= 0.80
    smooth_shade(hat_top)
    hat_top.data.materials.append(mat_knit)
    hat_top.parent = pivot
    link_only(hat_top, col_beanie)

    bpy.ops.mesh.primitive_uv_sphere_add(segments=20, ring_count=14, radius=0.145, location=(0.0, 0.01, 1.38))
    bpom = bpy.context.active_object
    bpom.name = "Beanie_Pom"
    smooth_shade(bpom)
    bpom.data.materials.append(mat_pom)
    add_fluff_displace(bpom, "Tex_BPomFluff", strength=0.032, noise_scale=0.14)
    bpom.parent = pivot
    link_only(bpom, col_beanie)

    bpy.ops.mesh.primitive_torus_add(
        major_radius=0.61, minor_radius=0.108, major_segments=36, minor_segments=14,
        location=(0.0, -0.04, 0.16), rotation=(0.14, 0.0, 0.0),
    )
    scarf = bpy.context.active_object
    scarf.name = "Scarf_Wrap"
    scarf.scale = (1.12, 0.98, 0.88)
    smooth_shade(scarf)
    scarf.data.materials.append(mat_knit)
    scarf.parent = pivot
    link_only(scarf, col_beanie)

    bpy.ops.mesh.primitive_cube_add(size=1.0, location=(0.24, -0.74, -0.14))
    tail = bpy.context.active_object
    tail.name = "Scarf_Tail"
    tail.scale = (0.14, 0.06, 0.30)
    tail.rotation_euler = (-0.25, 0.0, 0.22)
    tb = tail.modifiers.new("Bevel", "BEVEL")
    tb.width = 0.08
    tb.segments = 3
    smooth_shade(tail)
    tail.data.materials.append(mat_knit)
    tail.parent = pivot
    link_only(tail, col_beanie)

    # 5. Yellow Raincoat (full wrap-around coat + cozy hood framing face!)
    mat_rain = make_simple_material("Mat_Raincoat", (0.96, 0.78, 0.14), roughness=0.34, specular=0.45)
    bpy.ops.mesh.primitive_cylinder_add(vertices=40, radius=0.82, depth=0.92, location=(0.0, 0.0, -0.26))
    coat = bpy.context.active_object
    coat.name = "Raincoat_Body"
    for v in coat.data.vertices:
        t = (v.co.z + 0.46) / 0.92
        sc = 1.06 - 0.14 * t
        v.co.x *= sc
        v.co.y *= sc * 0.90
    smooth_shade(coat)
    coat.data.materials.append(mat_rain)
    add_subsurf(coat, 1, 1)
    coat.parent = pivot
    link_only(coat, col_raincoat)

    bpy.ops.mesh.primitive_torus_add(
        major_radius=0.52, minor_radius=0.14, major_segments=36, minor_segments=16,
        location=(0.0, -0.06, 0.62), rotation=(1.28, 0.0, 0.0),
    )
    hood = bpy.context.active_object
    hood.name = "Raincoat_Hood"
    hood.scale = (1.16, 1.02, 1.10)
    smooth_shade(hood)
    hood.data.materials.append(mat_rain)
    hood.parent = pivot
    link_only(hood, col_raincoat)

    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=18, radius=0.72, location=(0.0, 0.06, 0.56))
    hood_back = bpy.context.active_object
    hood_back.name = "Raincoat_HoodBack"
    for v in hood_back.data.vertices:
        if v.co.y < -0.18:
            v.co.y = -0.18
        v.co.x *= 1.02
        v.co.y *= 0.90
        v.co.z *= 0.96
    smooth_shade(hood_back)
    hood_back.data.materials.append(mat_rain)
    hood_back.parent = pivot
    link_only(hood_back, col_raincoat)

    return {
        "root": root,
        "pivot": pivot,
        "arms": arms,
        "legs": legs,
        "smile_default": smile_default,
        "cols": {
            "expr_open": col_expr_open,
            "expr_closed": col_expr_closed,
            "expr_happy": col_expr_happy,
            "sunglasses": col_sunglasses,
            "beanie": col_beanie,
            "raincoat": col_raincoat,
            "nightcap": col_nightcap,
            "backpack": col_backpack,
        },
    }


def set_col_visible(col, visible):
    col.hide_render = not visible
    col.hide_viewport = not visible


def reset_pose(rig):
    rig["root"].location = (0.0, 0.0, 0.0)
    rig["root"].rotation_euler = (0.0, 0.0, 0.0)
    rig["root"].scale = (1.0, 1.0, 1.0)
    rig["pivot"].location = (0.0, 0.0, 0.92)
    rig["pivot"].rotation_euler = (0.0, 0.0, 0.0)
    rig["pivot"].scale = (1.0, 1.0, 1.0)
    for s in ("L", "R"):
        rig["arms"][s].rotation_euler = (0.0, 0.0, 0.0)
        rig["legs"][s].rotation_euler = (0.0, 0.0, 0.0)
    rig["smile_default"].hide_render = False
    rig["smile_default"].hide_viewport = False
    for k, c in rig["cols"].items():
        set_col_visible(c, k == "expr_open")


def apply_pose(rig, expr="open", outfit=None, root_loc=(0, 0, 0), pivot_rot=(0, 0, 0),
               pivot_scale=(1, 1, 1), arm_l=(0, 0, 0), arm_r=(0, 0, 0), leg_l=(0, 0, 0), leg_r=(0, 0, 0)):
    reset_pose(rig)
    rig["root"].location = root_loc
    rig["pivot"].rotation_euler = pivot_rot
    rig["pivot"].scale = pivot_scale
    rig["arms"]["L"].rotation_euler = arm_l
    rig["arms"]["R"].rotation_euler = arm_r
    rig["legs"]["L"].rotation_euler = leg_l
    rig["legs"]["R"].rotation_euler = leg_r

    set_col_visible(rig["cols"]["expr_open"], expr == "open")
    set_col_visible(rig["cols"]["expr_closed"], expr == "closed")
    set_col_visible(rig["cols"]["expr_happy"], expr == "happy")
    rig["smile_default"].hide_render = (expr == "happy")
    rig["smile_default"].hide_viewport = (expr == "happy")

    if outfit:
        for name in (outfit if isinstance(outfit, (list, tuple)) else [outfit]):
            if name in rig["cols"]:
                set_col_visible(rig["cols"][name], True)


# ---------------------------------------------------------------------------
# Studio Lighting & Camera
# ---------------------------------------------------------------------------

def setup_studio(engine="CYCLES", samples=24):
    scene = bpy.context.scene
    scene.render.engine = engine
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "None"
    scene.view_settings.exposure = 0.28

    if engine == "CYCLES":
        scene.cycles.device = "CPU"
        scene.cycles.samples = samples
        scene.cycles.use_denoising = True
        try:
            scene.cycles.denoiser = "OPENIMAGEDENOISE"
        except Exception:
            scene.cycles.use_denoising = False
        scene.cycles.max_bounces = 4
        scene.cycles.diffuse_bounces = 2
        scene.cycles.glossy_bounces = 2
        scene.cycles.transparent_max_bounces = 4

    # Soft studio world ambient
    world = bpy.data.worlds.new("StudioWorld")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs["Color"].default_value = (0.98, 0.96, 0.92, 1.0)
        bg.inputs["Strength"].default_value = 0.42

    col_light = ensure_collection("Studio_Lights")

    def area_light(name, loc, target, power, size, color=(1, 1, 1)):
        ld = bpy.data.lights.new(name, type="AREA")
        ld.energy = power
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        lo.location = loc
        direction = Vector(target) - Vector(loc)
        lo.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
        link_only(lo, col_light)

    # Warm soft key + gentle cool fill + crisp rim to bring out bright creamy sherpa fur!
    area_light("Key", (-2.8, -3.2, 3.0), (0, 0, 0.95), 62, 2.4, (1.0, 0.97, 0.92))
    area_light("Fill", (3.2, -2.4, 1.6), (0, 0, 0.95), 24, 3.4, (0.90, 0.93, 1.0))
    area_light("RimL", (-2.4, 2.6, 2.8), (0, 0, 1.0), 50, 2.0, (1.0, 0.96, 0.91))
    area_light("RimR", (2.4, 2.6, 2.4), (0, 0, 0.95), 36, 2.0, (0.93, 0.91, 1.0))

    cam_data = bpy.data.cameras.new("Camera")
    cam_data.lens = 55.0
    cam = bpy.data.objects.new("Camera", cam_data)
    cam.location = (0.0, -5.2, 1.02)
    cam.rotation_euler = (Vector((0.0, 0.0, 0.92)) - cam.location).to_track_quat("-Z", "Y").to_euler()
    link_only(cam, col_light)
    scene.camera = cam
    return cam


def render_to(path, res_x, res_y):
    scene = bpy.context.scene
    scene.render.resolution_x = res_x
    scene.render.resolution_y = res_y
    scene.render.resolution_percentage = 100
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


# ---------------------------------------------------------------------------
# Render Suites
# ---------------------------------------------------------------------------

def render_preview(rig, cam, out_dir):
    """Render 4 crisp 512x512 hero poses for user visual approval before full sprite bake."""
    pdir = os.path.join(out_dir, "preview")
    os.makedirs(pdir, exist_ok=True)
    cam.location = (0.0, -5.0, 1.05)
    cam.data.lens = 55.0
    cam.rotation_euler = (Vector((0.0, 0.0, 0.92)) - cam.location).to_track_quat("-Z", "Y").to_euler()

    poses = [
        ("idle", dict(expr="open", arm_l=(0, 0.10, 0), arm_r=(0, -0.10, 0))),
        ("cool", dict(expr="open", outfit="sunglasses", arm_l=(0, -0.35, -0.2), arm_r=(0, 0.35, 0.2), pivot_rot=(0, 0.05, 0.12))),
        ("lounge", dict(expr="closed", root_loc=(0.0, 0.0, -0.12), pivot_rot=(0.0, 1.38, 0.0), arm_l=(0.0, -0.55, 0.0), arm_r=(0.0, 0.35, 0.0), leg_l=(0.15, 0.0, 0.0), leg_r=(-0.15, 0.0, 0.0))),
        ("sleep", dict(expr="closed", outfit="nightcap", pivot_rot=(0.06, 0.04, 0.0))),
        ("thinking", dict(expr="open", outfit="backpack", pivot_rot=(0.0, 0.06, -0.78), arm_l=(-0.22, 0.18, 0.0), arm_r=(0.20, -0.14, 0.0))),
        ("beanie", dict(expr="open", outfit="beanie", arm_l=(0, 0.12, 0), arm_r=(0, -0.12, 0))),
    ]
    for name, kw in poses:
        apply_pose(rig, **kw)
        render_to(os.path.join(pdir, f"{name}.png"), 420, 420)
    print(f"PREVIEW_DONE: {pdir}")


def render_icons(rig, cam, out_dir):
    idir = os.path.join(out_dir, "icons")
    os.makedirs(idir, exist_ok=True)
    # Close-up charming plush portrait matching muse_in_hand_icon_v4!
    cam.location = (0.0, -3.55, 1.15)
    cam.data.lens = 58.0
    cam.rotation_euler = (Vector((0.0, 0.0, 1.12)) - cam.location).to_track_quat("-Z", "Y").to_euler()
    apply_pose(rig, expr="open", arm_l=(0, 0.08, 0), arm_r=(0, -0.08, 0))
    render_to(os.path.join(idir, "jolly_icon_fg.png"), 512, 512)
    print(f"ICONS_DONE: {idir}")


def render_sprites(rig, cam, out_dir):
    sdir = os.path.join(out_dir, "sprites")
    os.makedirs(sdir, exist_ok=True)
    cam.location = (0.0, -5.2, 1.02)
    cam.data.lens = 52.0
    cam.rotation_euler = (Vector((0.0, 0.0, 0.90)) - cam.location).to_track_quat("-Z", "Y").to_euler()

    def seq(name, frames, fps=10, loop=True):
        fdir = os.path.join(sdir, name)
        os.makedirs(fdir, exist_ok=True)
        for i, kw in enumerate(frames):
            apply_pose(rig, **kw)
            render_to(os.path.join(fdir, f"{i:02d}.png"), 160, 160)
        return {"name": name, "count": len(frames), "fps": fps, "loop": loop}

    manifest = []
    # IDLE (6 frames: breathing + gentle blink)
    idle_frames = []
    for i in range(6):
        ph = i / 6.0 * math.tau
        s = 1.0 + 0.025 * math.sin(ph)
        idle_frames.append(dict(
            expr="closed" if i == 5 else "open",
            pivot_scale=(1.0 / math.sqrt(s), 1.0 / math.sqrt(s), s),
            arm_l=(0.0, 0.08 + 0.04 * math.sin(ph), 0.0),
            arm_r=(0.0, -0.08 - 0.04 * math.sin(ph), 0.0),
        ))
    manifest.append(seq("idle", idle_frames, fps=6, loop=True))

    # WALK (6 frames: energetic waddle facing slightly right!)
    walk_frames = []
    for i in range(6):
        ph = i / 6.0 * math.tau
        sw = math.sin(ph)
        walk_frames.append(dict(
            expr="open",
            root_loc=(0.0, 0.0, abs(sw) * 0.08),
            pivot_rot=(0.04, 0.08 * sw, -0.22),
            leg_l=(0.55 * sw, 0.0, 0.0),
            leg_r=(-0.55 * sw, 0.0, 0.0),
            arm_l=(-0.52 * sw, 0.14, 0.0),
            arm_r=(0.52 * sw, -0.14, 0.0),
        ))
    manifest.append(seq("walk", walk_frames, fps=12, loop=True))

    # ROLL (6 frames: sideways joyful roll!)
    roll_frames = []
    for i in range(6):
        ang = (i / 6.0) * math.tau
        roll_frames.append(dict(
            expr="happy",
            root_loc=(0.0, 0.0, 0.06 * abs(math.sin(ang))),
            pivot_rot=(0.0, ang, -0.10),
            arm_l=(0.0, -0.45, 0.0),
            arm_r=(0.0, 0.45, 0.0),
        ))
    manifest.append(seq("roll", roll_frames, fps=12, loop=True))

    # LOUNGE (2 frames: lying on side breathing)
    manifest.append(seq("lounge", [
        dict(expr="closed", root_loc=(0, 0, -0.12), pivot_rot=(0, 1.38, 0), arm_l=(0, -0.55, 0), arm_r=(0, 0.32, 0), leg_l=(0.14, 0, 0), leg_r=(-0.14, 0, 0)),
        dict(expr="closed", root_loc=(0, 0, -0.11), pivot_rot=(0, 1.34, 0), pivot_scale=(1.015, 1.015, 0.99), arm_l=(0, -0.52, 0), arm_r=(0, 0.36, 0), leg_l=(0.16, 0, 0), leg_r=(-0.12, 0, 0)),
    ], fps=3, loop=True))

    # JUMP_UP / FALL / LAND
    manifest.append(seq("jump_up", [
        dict(expr="happy", pivot_scale=(1.08, 1.08, 0.88), arm_l=(-0.3, 0.25, 0), arm_r=(-0.3, -0.25, 0)),
        dict(expr="happy", root_loc=(0, 0, 0.12), pivot_scale=(0.93, 0.93, 1.10), arm_l=(-1.3, 0.25, 0), arm_r=(-1.3, -0.25, 0), leg_l=(-0.35, 0, 0), leg_r=(-0.35, 0, 0)),
    ], fps=10, loop=False))

    manifest.append(seq("fall", [
        dict(expr="open", pivot_scale=(0.96, 0.96, 1.06), arm_l=(-1.0, 0.35, 0), arm_r=(-1.0, -0.35, 0), leg_l=(0.3, 0, 0), leg_r=(-0.2, 0, 0)),
    ], fps=8, loop=True))

    manifest.append(seq("land", [
        dict(expr="open", pivot_scale=(1.14, 1.14, 0.82), arm_l=(0.0, 0.38, 0), arm_r=(0.0, -0.38, 0)),
        dict(expr="open", pivot_scale=(1.0, 1.0, 1.0)),
    ], fps=12, loop=False))

    # HAPPY (4 frames)
    manifest.append(seq("happy", [
        dict(expr="happy", pivot_scale=(1.06, 1.06, 0.92), arm_l=(-1.1, 0.25, 0), arm_r=(-1.1, -0.25, 0)),
        dict(expr="happy", root_loc=(0, 0, 0.14), pivot_scale=(0.96, 0.96, 1.06), arm_l=(-1.45, 0.2, 0), arm_r=(-1.45, -0.2, 0), pivot_rot=(0, -0.06, 0)),
        dict(expr="happy", root_loc=(0, 0, 0.08), pivot_scale=(0.99, 0.99, 1.02), arm_l=(-1.25, 0.25, 0), arm_r=(-1.25, -0.25, 0), pivot_rot=(0, 0.06, 0)),
        dict(expr="happy", pivot_scale=(1.02, 1.02, 0.98), arm_l=(-0.75, 0.2, 0), arm_r=(-0.75, -0.2, 0)),
    ], fps=10, loop=True))

    # COOL (pastel pink round sunglasses!)
    manifest.append(seq("cool", [
        dict(expr="open", outfit="sunglasses", arm_l=(0, -0.32, -0.2), arm_r=(0, 0.32, 0.2), pivot_rot=(0, 0.04, 0.10)),
        dict(expr="open", outfit="sunglasses", arm_l=(0, -0.36, -0.2), arm_r=(0, 0.36, 0.2), pivot_rot=(0, -0.04, 0.12), root_loc=(0, 0, 0.03)),
    ], fps=4, loop=True))

    # THINKING (blue backpack!)
    manifest.append(seq("thinking", [
        dict(expr="open", outfit="backpack", pivot_rot=(0.0, 0.08, -0.32), arm_l=(-0.25, 0.16, 0), arm_r=(0.20, -0.14, 0)),
        dict(expr="open", outfit="backpack", pivot_rot=(0.0, -0.08, -0.30), arm_l=(0.15, 0.16, 0), arm_r=(-0.22, -0.14, 0), root_loc=(0, 0, 0.03)),
    ], fps=4, loop=True))

    # SLEEP (lavender nightcap!)
    manifest.append(seq("sleep", [
        dict(expr="closed", outfit="nightcap", pivot_rot=(0.05, 0.04, 0), pivot_scale=(1.0, 1.0, 1.0)),
        dict(expr="closed", outfit="nightcap", pivot_rot=(0.09, -0.03, 0), pivot_scale=(1.02, 1.02, 0.97)),
    ], fps=2, loop=True))

    # ERROR (sad drooping)
    manifest.append(seq("error", [
        dict(expr="closed", pivot_rot=(0.14, -0.08, 0), arm_l=(0.15, 0.05, 0), arm_r=(0.15, -0.05, 0)),
        dict(expr="closed", pivot_rot=(0.16, 0.08, 0), arm_l=(0.18, 0.05, 0), arm_r=(0.18, -0.05, 0)),
    ], fps=3, loop=True))

    # DRAG (dangling legs!)
    manifest.append(seq("drag", [
        dict(expr="open", pivot_rot=(-0.10, 0.10, 0), leg_l=(0.45, 0, 0), leg_r=(-0.35, 0, 0), arm_l=(-1.1, 0.35, 0), arm_r=(-0.8, -0.35, 0)),
        dict(expr="open", pivot_rot=(-0.10, -0.10, 0), leg_l=(-0.35, 0, 0), leg_r=(0.45, 0, 0), arm_l=(-0.8, 0.35, 0), arm_r=(-1.1, -0.35, 0)),
    ], fps=10, loop=True))

    # WARDROBE OUTFIT STANDING VARIANTS (beanie & raincoat)
    manifest.append(seq("beanie", [
        dict(expr="open", outfit="beanie", arm_l=(0, 0.10, 0), arm_r=(0, -0.10, 0)),
        dict(expr="closed", outfit="beanie", arm_l=(0, 0.12, 0), arm_r=(0, -0.12, 0), pivot_scale=(0.99, 0.99, 1.02)),
    ], fps=2, loop=True))

    manifest.append(seq("raincoat", [
        dict(expr="open", outfit="raincoat", arm_l=(0, 0.14, 0), arm_r=(0, -0.14, 0)),
        dict(expr="closed", outfit="raincoat", arm_l=(0, 0.16, 0), arm_r=(0, -0.16, 0), pivot_scale=(0.99, 0.99, 1.02)),
    ], fps=2, loop=True))

    with open(os.path.join(sdir, "manifest.json"), "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
    print(f"SPRITES_DONE: {sdir} ({sum(m['count'] for m in manifest)} frames)")


def parse_args():
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1:]
    else:
        argv = []
    p = argparse.ArgumentParser()
    p.add_argument("--out", required=True)
    p.add_argument("--mode", choices=["preview", "icons", "sprites", "all"], default="preview")
    p.add_argument("--samples", type=int, default=20)
    return p.parse_args(argv)


def main():
    args = parse_args()
    os.makedirs(args.out, exist_ok=True)
    clear_scene()
    engine = detect_engine()
    cam = setup_studio(engine=engine, samples=args.samples)
    rig = build_jolly()

    if args.mode in ("preview", "all"):
        render_preview(rig, cam, args.out)
    if args.mode in ("icons", "all"):
        render_icons(rig, cam, args.out)
    if args.mode in ("sprites", "all"):
        render_sprites(rig, cam, args.out)

    # Save .blend file for future tweaks / extra outfits!
    blend_path = os.path.join(args.out, "jolly_v4.blend")
    reset_pose(rig)
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)
    print(f"BLEND_SAVED: {blend_path}")


if __name__ == "__main__":
    main()
