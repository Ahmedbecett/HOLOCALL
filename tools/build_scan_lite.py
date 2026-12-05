#!/usr/bin/env python3
"""Build android/app/src/main/assets/models/man-in-t-shirt-lite.glb from man-in-t-shirt.glb.

Key guarantees:
1. Follows glTF spec material -> baseColorTexture -> textures[t].source -> images[s]
   so the real photographic albedo texture (skin, face, clothing) is always embedded,
   never a normal map or metallic-roughness map.
2. Uses UV-island-preserving vertex clustering: vertices sharing a 3D cell share the
   exact same welded 3D position and smooth normal even across UV seams, while
   keeping distinct UV coordinates per UV island. Result: zero seam cracks and zero
   texture bleeding across UV islands.
3. Uses higher geometric detail on the head/face (y > 1.46m) so eyes, nose, lips,
   and beard stay crisp for close-up half-body conversations.
"""
from __future__ import annotations

import json
import math
import struct
import subprocess
import tempfile
from collections import defaultdict
from pathlib import Path

SRC_GLB = Path("man-in-t-shirt.glb")
DST_GLB = Path("android/app/src/main/assets/models/man-in-t-shirt-lite.glb")
TEX_SIZE = 2048
TEX_QUALITY = 85
HEAD_Y = 1.46
HEAD_CELL = 0.0036
BODY_CELL = 0.0076


def read_glb(path: Path) -> tuple[dict, bytes]:
    data = path.read_bytes()
    magic, ver, total = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67 and ver == 2
    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A
    gltf = json.loads(data[20 : 20 + jlen].decode("utf-8"))
    boff = 20 + jlen
    blen, btype = struct.unpack_from("<II", data, boff)
    assert btype == 0x004E4942
    return gltf, data[boff + 8 : boff + 8 + blen]


def extract_base_color_jpeg(gltf: dict, bin_data: bytes, material_index: int) -> bytes:
    mat = gltf["materials"][material_index]
    tex_idx = mat["pbrMetallicRoughness"]["baseColorTexture"]["index"]
    img_idx = gltf["textures"][tex_idx]["source"]
    img = gltf["images"][img_idx]
    bv = gltf["bufferViews"][img["bufferView"]]
    raw = bin_data[bv.get("byteOffset", 0) : bv.get("byteOffset", 0) + bv["byteLength"]]
    with tempfile.TemporaryDirectory() as td:
        src = Path(td) / "albedo_src.jpg"
        dst = Path(td) / "albedo_resized.jpg"
        src.write_bytes(raw)
        subprocess.run(
            [
                "convert",
                str(src),
                "-resize",
                f"{TEX_SIZE}x{TEX_SIZE}!",
                "-strip",
                "-sampling-factor",
                "4:2:0",
                "-quality",
                str(TEX_QUALITY),
                str(dst),
            ],
            check=True,
        )
        return dst.read_bytes()


def read_accessor_vec(gltf: dict, bin_data: bytes, acc_idx: int) -> list[tuple[float, ...]]:
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    comps = {"VEC2": 2, "VEC3": 3}[acc["type"]]
    stride = bv.get("byteStride") or (comps * 4)
    base = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    fmt = "<" + ("f" * comps)
    return [struct.unpack_from(fmt, bin_data, base + i * stride) for i in range(acc["count"])]


def read_indices(gltf: dict, bin_data: bytes, acc_idx: int) -> list[int]:
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    base = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    fmt_char = {5121: "B", 5123: "H", 5125: "I"}[acc["componentType"]]
    return list(struct.unpack_from(f"<{acc['count']}{fmt_char}", bin_data, base))


def find_uv_islands(num_verts: int, indices: list[int]) -> list[int]:
    """Union-Find over triangle connectivity (vertex indices already split at UV seams)."""
    parent = list(range(num_verts))

    def find(x: int) -> int:
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(a: int, b: int) -> None:
        ra, rb = find(a), find(b)
        if ra != rb:
            parent[rb] = ra

    for i in range(0, len(indices), 3):
        a, b, c = indices[i], indices[i + 1], indices[i + 2]
        union(a, b)
        union(b, c)

    return [find(i) for i in range(num_verts)]


def main() -> None:
    gltf, bin_data = read_glb(SRC_GLB)
    prim = gltf["meshes"][0]["primitives"][0]
    attrs = prim["attributes"]

    positions = read_accessor_vec(gltf, bin_data, attrs["POSITION"])
    normals = read_accessor_vec(gltf, bin_data, attrs["NORMAL"])
    uvs = read_accessor_vec(gltf, bin_data, attrs["TEXCOORD_0"])
    indices = read_indices(gltf, bin_data, prim["indices"])
    n_orig = len(positions)
    print(f"Loaded {SRC_GLB}: {n_orig} verts, {len(indices)//3} tris")

    # 1. Identify connected UV islands (original mesh splits vertex indices at UV seams).
    islands = find_uv_islands(n_orig, indices)

    # 2. Adaptive 3D spatial cell key per vertex (higher resolution on face/head).
    #    Use a smooth two-band quantization with an exact plane seam at HEAD_Y:
    #    Wait: to ensure ZERO cracks at HEAD_Y, quantize body cells as exact 2x multiples
    #    of HEAD_CELL? Even simpler & 100% crack-free: warp Y monotonically before
    #    uniform grid quantization! A monotonic 1D warp is a continuous bijection, so
    #    adjacent vertices NEVER separate across a plane boundary!
    def cell_key(p: tuple[float, float, float]) -> tuple[int, int, int]:
        x, y, z = p
        # Monotonic warp: stretch head region (y > HEAD_Y) by 2.0x relative to body!
        # Wait: stretch x,y,z smoothly around neck? To keep 100% seamless connectivity
        # across the neck without any cell-size jump, warp only by a smooth scalar s(y):
        # Better yet: use uniform cell everywhere EXCEPT scale (x, y-HEAD_Y, z) smoothly
        # via a smooth bijective map f(p)! Since f is continuous and bijective on R^3,
        # equal points map to equal cells and neighboring points stay adjacent!
        w = 0.0
        if y > HEAD_Y - 0.08:
            t = min(1.0, (y - (HEAD_Y - 0.08)) / 0.10)
            w = t * t * (3.0 - 2.0 * t)  # smoothstep 0..1
        scale = 1.0 + 0.85 * w  # 1.85x finer grid on head/face!
        fx = x * scale
        fy = (y - HEAD_Y) * scale + HEAD_Y
        fz = z * scale
        inv = 1.0 / BODY_CELL
        return (int(math.floor(fx * inv)), int(math.floor(fy * inv)), int(math.floor(fz * inv)))

    # Accumulate shared 3D position + smooth normal per spatial cell (across ALL islands!)
    cell_pos_sum: dict[tuple[int, int, int], list[float]] = {}
    cell_nrm_sum: dict[tuple[int, int, int], list[float]] = {}
    cell_cnt: dict[tuple[int, int, int], int] = defaultdict(int)
    vert_cell: list[tuple[int, int, int]] = []

    for i in range(n_orig):
        ck = cell_key(positions[i])
        vert_cell.append(ck)
        if ck not in cell_pos_sum:
            cell_pos_sum[ck] = [0.0, 0.0, 0.0]
            cell_nrm_sum[ck] = [0.0, 0.0, 0.0]
        ps = cell_pos_sum[ck]
        ns = cell_nrm_sum[ck]
        px, py, pz = positions[i]
        nx, ny, nz = normals[i]
        ps[0] += px; ps[1] += py; ps[2] += pz
        ns[0] += nx; ns[1] += ny; ns[2] += nz
        cell_cnt[ck] += 1

    cell_pos: dict[tuple[int, int, int], tuple[float, float, float]] = {}
    cell_nrm: dict[tuple[int, int, int], tuple[float, float, float]] = {}
    for ck, cnt in cell_cnt.items():
        ps = cell_pos_sum[ck]
        ns = cell_nrm_sum[ck]
        cell_pos[ck] = (ps[0] / cnt, ps[1] / cnt, ps[2] / cnt)
        nlen = math.sqrt(ns[0] * ns[0] + ns[1] * ns[1] + ns[2] * ns[2])
        cell_nrm[ck] = (ns[0] / nlen, ns[1] / nlen, ns[2] / nlen) if nlen > 1e-8 else (0.0, 1.0, 0.0)

    # 3. Assign output vertex per (cell, uv_island) so UV seams stay crisp with IDENTICAL XYZ+Normal!
    key_to_new: dict[tuple[tuple[int, int, int], int], int] = {}
    uv_sums: list[list[float]] = []
    uv_cnts: list[int] = []
    new_pos: list[tuple[float, float, float]] = []
    new_nrm: list[tuple[float, float, float]] = []
    old_to_new = [0] * n_orig

    for i in range(n_orig):
        ck = vert_cell[i]
        key = (ck, islands[i])
        nid = key_to_new.get(key)
        if nid is None:
            nid = len(new_pos)
            key_to_new[key] = nid
            new_pos.append(cell_pos[ck])
            new_nrm.append(cell_nrm[ck])
            uv_sums.append([0.0, 0.0])
            uv_cnts.append(0)
        old_to_new[i] = nid
        u, v = uvs[i]
        uv_sums[nid][0] += u
        uv_sums[nid][1] += v
        uv_cnts[nid] += 1

    new_uv = [(uv_sums[i][0] / uv_cnts[i], uv_sums[i][1] / uv_cnts[i]) for i in range(len(new_pos))]

    # 4. Remap triangles, dropping degenerate triangles where two corners collapsed to the same 3D cell.
    new_indices: list[int] = []
    seen_tris: set[tuple[int, int, int]] = set()
    for i in range(0, len(indices), 3):
        a0, b0, c0 = indices[i], indices[i + 1], indices[i + 2]
        a, b, c = old_to_new[a0], old_to_new[b0], old_to_new[c0]
        if a == b or b == c or c == a:
            continue
        # Also skip if two corners share the exact same 3D position (zero-area sliver)
        if new_pos[a] == new_pos[b] or new_pos[b] == new_pos[c] or new_pos[c] == new_pos[a]:
            continue
        tri_key = (a, b, c) if a < b and a < c else ((b, c, a) if b < c else (c, a, b))
        if tri_key in seen_tris:
            continue
        seen_tris.add(tri_key)
        new_indices.extend((a, b, c))

    # 5. Compact unused vertices (from collapsed slivers).
    used = sorted(set(new_indices))
    remap = {old: new for new, old in enumerate(used)}
    out_pos = [new_pos[i] for i in used]
    out_nrm = [new_nrm[i] for i in used]
    out_uv = [new_uv[i] for i in used]
    out_idx = [remap[i] for i in new_indices]

    print(f"Simplified seamless mesh: {len(out_pos)} verts, {len(out_idx)//3} tris")
    assert len(out_pos) <= 65_000, f"Too many vertices: {len(out_pos)}"
    assert len(out_idx) // 3 <= 150_000, f"Too many triangles: {len(out_idx)//3}"

    # 6. Extract and resize the REAL baseColorTexture (skin, beard, grey shirt, blue jeans, shoes).
    albedo_jpg = extract_base_color_jpeg(gltf, bin_data, prim.get("material", 0))
    print(f"Embedded real baseColorTexture: {len(albedo_jpg)} bytes ({TEX_SIZE}x{TEX_SIZE} q{TEX_QUALITY})")

    # 7. Pack binary buffer (4-byte aligned chunks).
    idx_bytes = struct.pack(f"<{len(out_idx)}I", *out_idx)
    pos_bytes = b"".join(struct.pack("<fff", *p) for p in out_pos)
    nrm_bytes = b"".join(struct.pack("<fff", *n) for n in out_nrm)
    uv_bytes = b"".join(struct.pack("<ff", *uv) for uv in out_uv)

    def pad4(buf: bytes) -> bytes:
        rem = len(buf) % 4
        return buf if rem == 0 else buf + b"\x00" * (4 - rem)

    parts = [pad4(idx_bytes), pad4(pos_bytes), pad4(nrm_bytes), pad4(uv_bytes), pad4(albedo_jpg)]
    raw_lens = [len(idx_bytes), len(pos_bytes), len(nrm_bytes), len(uv_bytes), len(albedo_jpg)]
    offsets = []
    cur = 0
    for p in parts:
        offsets.append(cur)
        cur += len(p)
    out_bin = b"".join(parts)

    xs = [p[0] for p in out_pos]; ys = [p[1] for p in out_pos]; zs = [p[2] for p in out_pos]
    out_gltf = {
        "asset": {"version": "2.0", "generator": "HOLOCALL build_scan_lite.py"},
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"name": "holocall-human", "mesh": 0}],
        "meshes": [
            {
                "name": "holocall-human",
                "primitives": [
                    {
                        "attributes": {"POSITION": 1, "NORMAL": 2, "TEXCOORD_0": 3},
                        "indices": 0,
                        "mode": 4,
                        "material": 0,
                    }
                ],
            }
        ],
        "materials": [
            {
                "name": "HumanAlbedo",
                "doubleSided": True,
                "pbrMetallicRoughness": {
                    "baseColorTexture": {"index": 0},
                    "roughnessFactor": 0.85,
                    "metallicFactor": 0.0,
                },
            }
        ],
        "textures": [{"source": 0}],
        "images": [{"bufferView": 4, "mimeType": "image/jpeg"}],
        "accessors": [
            {"bufferView": 0, "componentType": 5125, "count": len(out_idx), "type": "SCALAR"},
            {
                "bufferView": 1,
                "componentType": 5126,
                "count": len(out_pos),
                "type": "VEC3",
                "min": [min(xs), min(ys), min(zs)],
                "max": [max(xs), max(ys), max(zs)],
            },
            {"bufferView": 2, "componentType": 5126, "count": len(out_nrm), "type": "VEC3"},
            {"bufferView": 3, "componentType": 5126, "count": len(out_uv), "type": "VEC2"},
        ],
        "bufferViews": [
            {"buffer": 0, "byteOffset": offsets[0], "byteLength": raw_lens[0], "target": 34963},
            {"buffer": 0, "byteOffset": offsets[1], "byteLength": raw_lens[1], "target": 34962},
            {"buffer": 0, "byteOffset": offsets[2], "byteLength": raw_lens[2], "target": 34962},
            {"buffer": 0, "byteOffset": offsets[3], "byteLength": raw_lens[3], "target": 34962},
            {"buffer": 0, "byteOffset": offsets[4], "byteLength": raw_lens[4]},
        ],
        "buffers": [{"byteLength": len(out_bin)}],
    }

    json_bytes = json.dumps(out_gltf, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    total_len = 12 + 8 + len(json_bytes) + 8 + len(out_bin)
    glb = (
        struct.pack("<III", 0x46546C67, 2, total_len)
        + struct.pack("<II", len(json_bytes), 0x4E4F534A)
        + json_bytes
        + struct.pack("<II", len(out_bin), 0x004E4942)
        + out_bin
    )
    DST_GLB.write_bytes(glb)
    print(f"Wrote {DST_GLB}: {len(glb):,} bytes ({len(glb)/1024/1024:.2f} MB)")


if __name__ == "__main__":
    main()
