#!/usr/bin/env python3
"""Generate the built-in Neo 3D phone models (real .glb files) and their previews.

Neo 3D, 2026-12-22. The models are original, procedurally built geometry (rounded
slab body, screen plane, camera lenses, buttons) with embedded PNG textures, so
they can ship with the app without third-party model licences. They are loaded by
exactly the same GLB mechanism as models imported by the user; the material named
"screen" is where the app puts the firmware's last screen at runtime.

Requires Pillow (pip install Pillow) for the textures/previews.
Output: app/src/main/models3d/{models.json,*.glb,*.png} plus a base64 copy of
each binary (*.glb.b64, *.png.b64). The .b64 files are the form committed to
git (the tooling used to publish this branch only carries text files); the
Gradle build decodes them back into the exact .glb/.png assets, so the APK
contains real GLB files. The plain .glb/.png are gitignored build artefacts.
"""
import base64
import json
import math
import os
import struct
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "models3d")


# ------------------------------------------------------------------ geometry

class Prim:
    """One glTF primitive: interleaved-free position/normal/uv arrays + indices."""

    def __init__(self, material):
        self.material = material
        self.pos = []
        self.nor = []
        self.uv = []
        self.idx = []

    def vert(self, p, n, uv):
        self.pos.append(p)
        self.nor.append(n)
        self.uv.append(uv)
        return len(self.pos) - 1

    def tri(self, a, b, c):
        self.idx += [a, b, c]

    def quad(self, a, b, c, d):
        self.tri(a, b, c)
        self.tri(a, c, d)


def rounded_outline(w, h, r, seg=6):
    """Counter-clockwise rounded-rectangle outline points with 2D outward normals."""
    pts = []
    corners = [(w / 2 - r, h / 2 - r, 0), (-w / 2 + r, h / 2 - r, 90),
               (-w / 2 + r, -h / 2 + r, 180), (w / 2 - r, -h / 2 + r, 270)]
    for cx, cy, start in corners:
        for i in range(seg + 1):
            a = math.radians(start + 90 * i / seg)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a), math.cos(a), math.sin(a)))
    return pts


def rounded_slab(prim, w, h, d, r, cx=0.0, cy=0.0, cz=0.0):
    """Phone body: rounded rectangle extruded along Z with bevelled front/back edges."""
    bev = min(d * 0.42, r * 0.9)
    inset = 1.0 - bev / min(w, h)
    outline = rounded_outline(w, h, r)
    rings = [(-d / 2, inset, -1.0), (-d / 2 + bev, 1.0, 0.0), (d / 2 - bev, 1.0, 0.0), (d / 2, inset, 1.0)]
    ring_ids = []
    for z, s, nz in rings:
        ids = []
        for x, y, nx, ny in outline:
            n = norm((nx, ny, nz * 1.4))
            ids.append(prim.vert((cx + x * s, cy + y * s, cz + z), n,
                                 (x / w + 0.5, y / h + 0.5)))
        ring_ids.append(ids)
    n = len(outline)
    for k in range(len(rings) - 1):
        for i in range(n):
            j = (i + 1) % n
            prim.quad(ring_ids[k][i], ring_ids[k][j], ring_ids[k + 1][j], ring_ids[k + 1][i])
    # caps (triangle fans around a centre vertex)
    for z, s, nz in (rings[0], rings[-1]):
        centre = prim.vert((cx, cy, cz + z), (0, 0, nz), (0.5, 0.5))
        ids = [prim.vert((cx + x * s, cy + y * s, cz + z), (0, 0, nz),
                         (x / w + 0.5, y / h + 0.5)) for x, y, _, _ in outline]
        for i in range(n):
            j = (i + 1) % n
            if nz > 0:
                prim.tri(centre, ids[i], ids[j])
            else:
                prim.tri(centre, ids[j], ids[i])


def box(prim, w, h, d, cx=0.0, cy=0.0, cz=0.0):
    faces = [((0, 0, 1), [(1, 1), (-1, 1), (-1, -1), (1, -1)]),
             ((0, 0, -1), [(-1, 1), (1, 1), (1, -1), (-1, -1)]),
             ((1, 0, 0), [(1, 1), (1, -1), (-1, -1), (-1, 1)]),
             ((-1, 0, 0), [(-1, -1), (1, -1), (1, 1), (-1, 1)]),
             ((0, 1, 0), [(-1, 1), (1, 1), (1, -1), (-1, -1)]),
             ((0, -1, 0), [(-1, -1), (1, -1), (1, 1), (-1, 1)])]
    # build each face from its normal and two tangent axes
    for normal, _ in faces:
        n = normal
        up = (0, 1, 0) if abs(n[1]) < 0.9 else (0, 0, 1)
        t = norm(cross(up, n))
        b = cross(n, t)
        ext = (w / 2, h / 2, d / 2)
        centre = tuple((cx, cy, cz)[i] + n[i] * ext[i] for i in range(3))
        ids = []
        for sx, sy in [(-1, -1), (1, -1), (1, 1), (-1, 1)]:
            p = tuple(centre[i] + t[i] * sx * dot(ext, abs3(t)) + b[i] * sy * dot(ext, abs3(b))
                      for i in range(3))
            ids.append(prim.vert(p, n, (sx * 0.5 + 0.5, sy * 0.5 + 0.5)))
        prim.quad(*ids)


def cylinder_z(prim, radius, depth, cx, cy, cz, seg=28):
    """Cylinder whose axis is Z (camera lens / flash)."""
    front, back = [], []
    for i in range(seg):
        a = 2 * math.pi * i / seg
        x, y = cx + radius * math.cos(a), cy + radius * math.sin(a)
        n = (math.cos(a), math.sin(a), 0)
        uv = (math.cos(a) * 0.5 + 0.5, math.sin(a) * 0.5 + 0.5)
        front.append(prim.vert((x, y, cz + depth / 2), n, uv))
        back.append(prim.vert((x, y, cz - depth / 2), n, uv))
    for i in range(seg):
        j = (i + 1) % seg
        prim.quad(back[i], back[j], front[j], front[i])
    for z, nz, ring in ((cz + depth / 2, 1, front), (cz - depth / 2, -1, back)):
        centre = prim.vert((cx, cy, z), (0, 0, nz), (0.5, 0.5))
        ids = []
        for i in range(seg):
            a = 2 * math.pi * i / seg
            ids.append(prim.vert((cx + radius * math.cos(a), cy + radius * math.sin(a), z),
                                 (0, 0, nz),
                                 (math.cos(a) * 0.5 + 0.5, math.sin(a) * 0.5 + 0.5)))
        for i in range(seg):
            j = (i + 1) % seg
            if nz > 0:
                prim.tri(centre, ids[i], ids[j])
            else:
                prim.tri(centre, ids[j], ids[i])


def sphere(prim, radius, cx, cy, cz, seg=20, rings=14):
    ids = []
    for r in range(rings + 1):
        phi = math.pi * r / rings
        row = []
        for s in range(seg + 1):
            theta = 2 * math.pi * s / seg
            n = (math.sin(phi) * math.cos(theta), math.cos(phi), math.sin(phi) * math.sin(theta))
            row.append(prim.vert((cx + radius * n[0], cy + radius * n[1], cz + radius * n[2]),
                                 n, (s / seg, r / rings)))
        ids.append(row)
    for r in range(rings):
        for s in range(seg):
            prim.quad(ids[r][s], ids[r][s + 1], ids[r + 1][s + 1], ids[r + 1][s])


def plane(prim, w, h, cx, cy, cz):
    """Screen plane facing +Z; UV (0,0) is the bottom-left of the image as displayed."""
    ids = [prim.vert((cx - w / 2, cy - h / 2, cz), (0, 0, 1), (0, 1)),
           prim.vert((cx + w / 2, cy - h / 2, cz), (0, 0, 1), (1, 1)),
           prim.vert((cx + w / 2, cy + h / 2, cz), (0, 0, 1), (1, 0)),
           prim.vert((cx - w / 2, cy + h / 2, cz), (0, 0, 1), (0, 0))]
    prim.quad(*ids)


def norm(v):
    l = math.sqrt(sum(c * c for c in v)) or 1.0
    return tuple(c / l for c in v)


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def abs3(v):
    return tuple(abs(c) for c in v)


# ------------------------------------------------------------------ textures

def png_bytes(img):
    import io
    buf = io.BytesIO()
    img.save(buf, "PNG")
    return buf.getvalue()


def gradient(w, h, top, bottom, circles=()):
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        t = y / max(h - 1, 1)
        c = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        for x in range(w):
            px[x, y] = c
    d = ImageDraw.Draw(img, "RGBA")
    for cx, cy, r, col in circles:
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col)
    return img


def screen_texture(top, bottom, accent):
    img = gradient(512, 1024, top, bottom,
                   [(430, 180, 190, accent + (70,)), (60, 820, 230, (255, 255, 255, 36)),
                    (470, 950, 120, accent + (50,))])
    d = ImageDraw.Draw(img, "RGBA")
    d.rectangle([0, 0, 512, 44], fill=(0, 0, 0, 90))
    for i in range(4):
        d.rectangle([392 + i * 16, 30 - i * 6, 402 + i * 16, 34], fill=(255, 255, 255, 220))
    d.rounded_rectangle([446, 14, 496, 34], 4, outline=(255, 255, 255, 220), width=3)
    d.rectangle([450, 18, 482, 30], fill=(255, 255, 255, 220))
    # app-icon-ish grid so the fallback wallpaper reads as a phone screen
    cols = [(255, 112, 67), (66, 165, 245), (102, 187, 106), (171, 71, 188),
            (255, 202, 40), (38, 198, 218), (239, 83, 80), (141, 110, 99)]
    for i, c in enumerate(cols * 2):
        x, y = 56 + (i % 4) * 112, 640 + (i // 4) * 140
        d.rounded_rectangle([x, y, x + 76, y + 76], 20, fill=c + (235,))
    return png_bytes(img)


def body_texture(top, bottom):
    img = gradient(256, 512, top, bottom)
    d = ImageDraw.Draw(img, "RGBA")
    for i in range(0, 512, 4):  # brushed-metal hint
        d.line([(0, i), (256, i)], fill=(255, 255, 255, 7))
    return png_bytes(img)


def lens_texture():
    img = Image.new("RGB", (256, 256), (8, 10, 16))
    d = ImageDraw.Draw(img)
    for r, c in [(120, (24, 28, 38)), (92, (16, 24, 44)), (62, (10, 18, 40)),
                 (36, (18, 42, 84)), (16, (4, 6, 12))]:
        d.ellipse([128 - r, 128 - r, 128 + r, 128 + r], fill=c)
    d.ellipse([84, 62, 118, 96], fill=(190, 220, 255))
    return png_bytes(img)


def preview_png(body, screen_top, screen_bottom, w_ratio=0.47):
    img = Image.new("RGBA", (240, 480), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    pw = int(480 * w_ratio)
    x0 = (240 - pw) // 2
    d.rounded_rectangle([x0, 14, x0 + pw, 466], 34, fill=body + (255,),
                        outline=(255, 255, 255, 90), width=2)
    scr = gradient(pw - 22, 408, screen_top, screen_bottom,
                   [(pw - 40, 70, 60, (255, 255, 255, 50))]).convert("RGBA")
    mask = Image.new("L", scr.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, scr.width, scr.height], 24, fill=255)
    img.paste(scr, (x0 + 11, 40), mask)
    d.rounded_rectangle([x0 + pw // 2 - 26, 22, x0 + pw // 2 + 26, 30], 4, fill=(10, 10, 12, 255))
    return png_bytes(img)


# ------------------------------------------------------------------ GLB writer

class Glb:
    def __init__(self):
        self.prims = []
        self.materials = []   # (name, rgba, texture_png|None, metallic, roughness, emissive)
        self._mat_ids = {}

    def material(self, name, rgba, texture=None, metallic=0.0, roughness=0.6, emissive=(0, 0, 0)):
        if name in self._mat_ids:
            return self._mat_ids[name]
        self._mat_ids[name] = len(self.materials)
        self.materials.append((name, rgba, texture, metallic, roughness, emissive))
        return self._mat_ids[name]

    def prim(self, material_id):
        p = Prim(material_id)
        self.prims.append(p)
        return p

    def write(self, path):
        blob = bytearray()
        views, accessors, images, textures, materials = [], [], [], [], []

        def add_view(data, target=None):
            while len(blob) % 4:
                blob.append(0)
            off = len(blob)
            blob.extend(data)
            v = {"buffer": 0, "byteOffset": off, "byteLength": len(data)}
            if target:
                v["target"] = target
            views.append(v)
            return len(views) - 1

        def add_accessor(view, comp, count, typ, minmax=None):
            a = {"bufferView": view, "componentType": comp, "count": count, "type": typ}
            if minmax:
                a["min"], a["max"] = minmax
            accessors.append(a)
            return len(accessors) - 1

        tex_ids = {}
        for name, rgba, tex, metallic, roughness, emissive in self.materials:
            pbr = {"baseColorFactor": list(rgba), "metallicFactor": metallic,
                   "roughnessFactor": roughness}
            if tex is not None:
                if id(tex) not in tex_ids:
                    view = add_view(tex)
                    images.append({"bufferView": view, "mimeType": "image/png", "name": name})
                    textures.append({"source": len(images) - 1, "sampler": 0})
                    tex_ids[id(tex)] = len(textures) - 1
                pbr["baseColorTexture"] = {"index": tex_ids[id(tex)]}
            m = {"name": name, "pbrMetallicRoughness": pbr, "doubleSided": False}
            if any(emissive):
                m["emissiveFactor"] = list(emissive)
            materials.append(m)

        prims_json = []
        for p in self.prims:
            pos = b"".join(struct.pack("<3f", *v) for v in p.pos)
            nor = b"".join(struct.pack("<3f", *v) for v in p.nor)
            uv = b"".join(struct.pack("<2f", *v) for v in p.uv)
            idx = b"".join(struct.pack("<I", i) for i in p.idx)
            lo = [min(v[i] for v in p.pos) for i in range(3)]
            hi = [max(v[i] for v in p.pos) for i in range(3)]
            prims_json.append({
                "attributes": {
                    "POSITION": add_accessor(add_view(pos, 34962), 5126, len(p.pos), "VEC3", (lo, hi)),
                    "NORMAL": add_accessor(add_view(nor, 34962), 5126, len(p.nor), "VEC3"),
                    "TEXCOORD_0": add_accessor(add_view(uv, 34962), 5126, len(p.uv), "VEC2"),
                },
                "indices": add_accessor(add_view(idx, 34963), 5125, len(p.idx), "SCALAR"),
                "material": p.material,
                "mode": 4,
            })

        gltf = {
            "asset": {"version": "2.0", "generator": "AEmulator Neo tools/make_neo3d_models.py"},
            "scene": 0,
            "scenes": [{"nodes": [0], "name": "Neo3D phone"}],
            "nodes": [{"mesh": 0, "name": "phone"}],
            "meshes": [{"primitives": prims_json, "name": "phone"}],
            "materials": materials,
            "textures": textures,
            "images": images,
            "samplers": [{"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497}],
            "accessors": accessors,
            "bufferViews": views,
            "buffers": [{"byteLength": len(blob)}],
        }
        js = json.dumps(gltf, separators=(",", ":")).encode()
        js += b" " * ((4 - len(js) % 4) % 4)
        bin_chunk = bytes(blob) + b"\0" * ((4 - len(blob) % 4) % 4)
        total = 12 + 8 + len(js) + 8 + len(bin_chunk)
        with open(path, "wb") as f:
            f.write(struct.pack("<III", 0x46546C67, 2, total))
            f.write(struct.pack("<II", len(js), 0x4E4F534A))
            f.write(js)
            f.write(struct.pack("<II", len(bin_chunk), 0x004E4942))
            f.write(bin_chunk)
        return total


# ------------------------------------------------------------------ the models

def hex_rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def rgba(h, a=1.0):
    return tuple(c / 255 for c in hex_rgb(h)) + (a,)


def build_classic():
    g = Glb()
    body = g.material("body", rgba("ffffff"), body_texture(hex_rgb("3a4048"), hex_rgb("14171c")),
                      metallic=0.55, roughness=0.42)
    screen = g.material("screen", rgba("ffffff"),
                        screen_texture(hex_rgb("1565c0"), hex_rgb("0d2b66"), hex_rgb("42a5f5")),
                        roughness=0.25, emissive=(0.25, 0.25, 0.25))
    dark = g.material("dark", rgba("0b0d10"), metallic=0.3, roughness=0.5)
    lens = g.material("lens", rgba("ffffff"), lens_texture(), metallic=0.2, roughness=0.2)
    flash = g.material("flash", rgba("fff3c4"), emissive=(0.7, 0.62, 0.35))
    metal = g.material("metal", rgba("9aa2ac"), metallic=0.9, roughness=0.3)
    w, h, d = 0.72, 1.52, 0.075
    rounded_slab(g.prim(body), w, h, d, 0.09)
    plane(g.prim(screen), 0.645, 1.37, 0, 0.005, d / 2 + 0.0015)
    box(g.prim(dark), 0.16, 0.012, 0.004, 0, h / 2 - 0.045, d / 2 + 0.001)       # earpiece
    box(g.prim(dark), 0.27, 0.27, 0.022, -w / 2 + 0.185, h / 2 - 0.20, -d / 2 - 0.008)  # camera island
    for dy in (0.065, -0.065):
        cylinder_z(g.prim(lens), 0.052, 0.03, -w / 2 + 0.165, h / 2 - 0.20 + dy, -d / 2 - 0.016)
        cylinder_z(g.prim(metal), 0.058, 0.012, -w / 2 + 0.165, h / 2 - 0.20 + dy, -d / 2 - 0.010)
    cylinder_z(g.prim(flash), 0.02, 0.014, -w / 2 + 0.27, h / 2 - 0.135, -d / 2 - 0.012)
    box(g.prim(metal), 0.008, 0.16, 0.03, w / 2 + 0.002, 0.28, 0)               # volume
    box(g.prim(metal), 0.008, 0.09, 0.03, w / 2 + 0.002, 0.05, 0)               # power
    return g, preview_png(hex_rgb("23272e"), hex_rgb("1565c0"), hex_rgb("0d2b66"))


def build_retro():
    g = Glb()
    body = g.material("body", rgba("ffffff"), body_texture(hex_rgb("c8ccd2"), hex_rgb("7d838d")),
                      metallic=0.65, roughness=0.38)
    screen = g.material("screen", rgba("ffffff"),
                        screen_texture(hex_rgb("7cb342"), hex_rgb("1b2a08"), hex_rgb("aed581")),
                        roughness=0.3, emissive=(0.22, 0.22, 0.22))
    dark = g.material("dark", rgba("15181c"), metallic=0.3, roughness=0.55)
    lens = g.material("lens", rgba("ffffff"), lens_texture(), metallic=0.2, roughness=0.2)
    accent = g.material("accent", rgba("7cb342"), roughness=0.45)
    w, h, d = 0.68, 1.38, 0.11
    rounded_slab(g.prim(body), w, h, d, 0.07)
    box(g.prim(dark), 0.58, 0.98, 0.006, 0, 0.16, d / 2 + 0.001)                 # screen bezel
    plane(g.prim(screen), 0.54, 0.92, 0, 0.16, d / 2 + 0.005)
    box(g.prim(dark), 0.14, 0.012, 0.004, 0, h / 2 - 0.05, d / 2 + 0.001)
    for i, x in enumerate((-0.24, -0.085, 0.085, 0.24)):                         # hardware keys
        box(g.prim(accent if i == 1 else dark), 0.12, 0.055, 0.012, x, -h / 2 + 0.16, d / 2 + 0.004)
    sphere(g.prim(dark), 0.045, 0, -h / 2 + 0.30, d / 2 + 0.01)                  # trackball
    cylinder_z(g.prim(lens), 0.055, 0.028, 0, h / 2 - 0.22, -d / 2 - 0.01)
    box(g.prim(dark), 0.008, 0.13, 0.035, w / 2 + 0.002, 0.22, 0)
    return g, preview_png(hex_rgb("9aa0a8"), hex_rgb("7cb342"), hex_rgb("1b2a08"), 0.49)


def build_wide():
    g = Glb()
    body = g.material("body", rgba("ffffff"), body_texture(hex_rgb("147d74"), hex_rgb("06332e")),
                      metallic=0.45, roughness=0.4)
    screen = g.material("screen", rgba("ffffff"),
                        screen_texture(hex_rgb("00897b"), hex_rgb("00251f"), hex_rgb("4db6ac")),
                        roughness=0.25, emissive=(0.25, 0.25, 0.25))
    dark = g.material("dark", rgba("0a1210"), metallic=0.3, roughness=0.5)
    lens = g.material("lens", rgba("ffffff"), lens_texture(), metallic=0.2, roughness=0.2)
    flash = g.material("flash", rgba("fff3c4"), emissive=(0.7, 0.62, 0.35))
    w, h, d = 0.86, 1.44, 0.07
    rounded_slab(g.prim(body), w, h, d, 0.06)
    plane(g.prim(screen), 0.79, 1.31, 0, 0, d / 2 + 0.0015)
    cylinder_z(g.prim(dark), 0.016, 0.004, 0, h / 2 - 0.055, d / 2 + 0.002)      # punch-hole camera
    box(g.prim(dark), w - 0.04, 0.17, 0.02, 0, h / 2 - 0.16, -d / 2 - 0.007)     # camera bar
    for x in (-0.26, 0.0, 0.26):
        cylinder_z(g.prim(lens), 0.05, 0.028, x, h / 2 - 0.16, -d / 2 - 0.014)
    cylinder_z(g.prim(flash), 0.018, 0.012, 0.38, h / 2 - 0.16, -d / 2 - 0.01)
    box(g.prim(dark), 0.008, 0.15, 0.028, w / 2 + 0.002, 0.24, 0)
    return g, preview_png(hex_rgb("0d4f47"), hex_rgb("00897b"), hex_rgb("00251f"), 0.60)


MODELS = [
    ("neo-classic", "Neo Classic", "AEmulator Neo", build_classic),
    ("neo-retro", "Neo Retro", "AEmulator Neo", build_retro),
    ("neo-wide", "Neo Wide", "AEmulator Neo", build_wide),
]


def main():
    os.makedirs(OUT, exist_ok=True)
    meta = []
    for model_id, name, maker, builder in MODELS:
        glb, preview = builder()
        size = glb.write(os.path.join(OUT, model_id + ".glb"))
        with open(os.path.join(OUT, model_id + ".png"), "wb") as f:
            f.write(preview)
        for ext in (".glb", ".png"):
            raw = open(os.path.join(OUT, model_id + ext), "rb").read()
            with open(os.path.join(OUT, model_id + ext + ".b64"), "w") as f:
                f.write(base64.encodebytes(raw).decode())
        meta.append({"id": model_id, "name": name, "manufacturer": maker,
                     "file": model_id + ".glb", "preview": model_id + ".png"})
        print(f"{model_id}.glb {size} bytes")
    with open(os.path.join(OUT, "models.json"), "w") as f:
        json.dump({"models": meta}, f, indent=2)
        f.write("\n")
    print("models.json", len(meta), "models ->", OUT)


if __name__ == "__main__":
    sys.exit(main())
