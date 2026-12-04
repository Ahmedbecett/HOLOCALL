#!/usr/bin/env python3
"""Static GLSL ES precision audit for the HOLOCALL 3D stage.

The device error "Variable uDepthOn has unmatched precision qualifier in
different shaders" is a LINK error: a uniform or varying declared in both the
vertex and the fragment stage must carry the same precision. Vertex shaders
default to highp and fragment shaders have no default, so forgetting one
qualifier silently breaks the whole stage on strict drivers (Adreno/Mali on
low-end phones).

This script reads the Kotlin source that embeds the shaders, pairs each
*_VERTEX with its *_FRAGMENT, and fails when:

  * a symbol used by both stages resolves to different precision,
  * a fragment shader has no `precision ... float;` statement,
  * a varying has a different type in the two stages.

Runs offline; wired into CI so this class of bug cannot come back.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

RENDERER = Path("android/avatar-sdk/src/main/kotlin/com/holocall/avatar/HologramRenderer.kt")
QUALIFIERS = {"lowp", "mediump", "highp"}
DECL = re.compile(
    r"^\s*(?:uniform|varying)\s+(?:(lowp|mediump|highp)\s+)?"
    r"([A-Za-z0-9_]+)\s+([A-Za-z0-9_]+)\s*(?:\[[^\]]*\])?\s*;"
)
PRECISION_STMT = re.compile(r"^\s*precision\s+(lowp|mediump|highp)\s+float\s*;")


def shader_blocks(source: str) -> dict[str, str]:
    """name -> GLSL source for every `private val NAME = \"\"\"...\"\"\"` block."""
    blocks: dict[str, str] = {}
    for match in re.finditer(r'private val (\w+) = """(.*?)"""', source, re.S):
        blocks[match.group(1)] = match.group(2)
    return blocks


def analyse(name: str, src: str) -> tuple[dict[str, tuple[str, str]], str | None]:
    """Returns (symbol -> (type, precision), default_float_precision)."""
    symbols: dict[str, tuple[str, str]] = {}
    default: str | None = "highp" if "_VERTEX" in name else None
    for line in src.splitlines():
        p = PRECISION_STMT.match(line)
        if p:
            default = p.group(1)
            continue
        d = DECL.match(line)
        if d:
            explicit, gl_type, ident = d.group(1), d.group(2), d.group(3)
            precision = explicit or default
            if gl_type == "mat4":
                precision = precision or "highp"
            symbols[ident] = (gl_type, precision or "unset")
    return symbols, default


def main() -> int:
    if not RENDERER.exists():
        print(f"::error::renderer source not found: {RENDERER}")
        return 1
    blocks = shader_blocks(RENDERER.read_text())
    pairs = []
    for name in blocks:
        if name.endswith("_VERTEX") or name.endswith("_VERTEX_FLAT"):
            base = name.replace("_VERTEX_FLAT", "").replace("_VERTEX", "")
            frag = f"{base}_FRAGMENT"
            if frag in blocks:
                pairs.append((name, frag))
    if not pairs:
        print("::error::no vertex/fragment shader pairs found")
        return 1

    failures: list[str] = []
    for vs_name, fs_name in pairs:
        vs, _ = analyse(vs_name, blocks[vs_name])
        fs, fs_default = analyse(fs_name, blocks[fs_name])
        if fs_default is None and not any(
            PRECISION_STMT.match(l) for l in blocks[fs_name].splitlines()
        ):
            failures.append(
                f"{fs_name}: no `precision mediump float;` (fragment shaders have no default)"
            )
        for ident in sorted(set(vs) & set(fs)):
            v_type, v_prec = vs[ident]
            f_type, f_prec = fs[ident]
            if v_type != f_type:
                failures.append(
                    f"{vs_name}/{fs_name}: '{ident}' type mismatch ({v_type} vs {f_type})"
                )
            elif v_prec != f_prec:
                failures.append(
                    f"{vs_name}/{fs_name}: '{ident}' precision mismatch "
                    f"({v_prec} vs {f_prec}) — GLSL ES link error on strict drivers"
                )
        for ident, (f_type, f_prec) in sorted(fs.items()):
            if f_type in QUALIFIERS:  # paranoia: qualifier parsed as type
                failures.append(f"{fs_name}: malformed declaration for '{ident}'")
            if f_prec == "unset":
                failures.append(f"{fs_name}: '{ident}' has no resolvable precision")

    if failures:
        for f in failures:
            print(f"::error::SHADER PRECISION: {f}")
        return 1
    print(f"Shader precision audit passed ({len(pairs)} programs: "
          + ", ".join(f"{v}/{f}" for v, f in pairs) + ")")
    return 0


if __name__ == "__main__":
    sys.exit(main())
