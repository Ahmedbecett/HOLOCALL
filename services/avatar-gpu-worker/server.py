"""
HOLOCALL Self-Hosted Open-Source 3D Avatar GPU + Headless Blender Worker.

Supports:
  - Microsoft TRELLIS (MIT License — global commercial safe default)
  - Tencent Hunyuan3D-2 (Tencent Community License — excludes EU, UK, South Korea; <= 1M MAU)
  - Headless Blender CLI Rigging (GNU GPL — strictly isolated via subprocess execution)

Never fabricates fake/placeholder 3D models: if CUDA GPU or model weights are not
installed on the host, `/generate` returns HTTP 503 honestly.
"""

from __future__ import annotations

import base64
import io
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import List, Optional

from fastapi import FastAPI, Header, HTTPException, Request, Response
from pydantic import BaseModel

ENGINE = os.getenv("AVATAR_GPU_ENGINE", "trellis").strip().lower()
WORKER_API_KEY = os.getenv("WORKER_API_KEY", "").strip()
BLENDER_BIN = os.getenv("BLENDER_BIN", "blender").strip()
TARGET_TRIS = int(os.getenv("RIG_TARGET_TRIS", "30000"))
BLENDER_SCRIPT = Path(__file__).parent / "blender_rig.py"

app = FastAPI(title="HOLOCALL Avatar GPU & Blender Worker", version="1.0.0")

_pipeline = None
_pipeline_error: Optional[str] = None


class GenerateRequest(BaseModel):
    engine: Optional[str] = None
    image: str
    images: Optional[List[str]] = None
    texture: bool = True
    type: str = "glb"
    face_count: int = 30000


def _verify_auth(authorization: Optional[str]) -> None:
    if not WORKER_API_KEY:
        return
    if not authorization or authorization.strip() != f"Bearer {WORKER_API_KEY}":
        raise HTTPException(status_code=401, detail="Invalid or missing worker bearer token")


def _load_pipeline(engine_name: str):
    global _pipeline, _pipeline_error
    if _pipeline is not None:
        return _pipeline

    try:
        import torch  # type: ignore

        if not torch.cuda.is_available():
            raise RuntimeError("CUDA GPU not detected on this host")

        if engine_name == "trellis":
            from trellis.pipelines import TrellisImageTo3DPipeline  # type: ignore

            model_id = os.getenv("TRELLIS_MODEL_ID", "microsoft/TRELLIS-image-large")
            pipe = TrellisImageTo3DPipeline.from_pretrained(model_id)
            pipe.cuda()
            _pipeline = ("trellis", pipe)
            return _pipeline

        if engine_name == "hunyuan3d":
            from hy3dgen.shapegen import Hunyuan3DDiTFlowMatchingPipeline  # type: ignore
            from hy3dgen.texgen import Hunyuan3DPaintPipeline  # type: ignore

            model_id = os.getenv("HUNYUAN3D_MODEL_ID", "tencent/Hunyuan3D-2")
            shape_pipe = Hunyuan3DDiTFlowMatchingPipeline.from_pretrained(model_id)
            tex_pipe = Hunyuan3DPaintPipeline.from_pretrained(model_id)
            _pipeline = ("hunyuan3d", (shape_pipe, tex_pipe))
            return _pipeline

        raise RuntimeError(f"Unsupported AVATAR_GPU_ENGINE='{engine_name}'")
    except Exception as exc:  # noqa: BLE001
        _pipeline_error = str(exc)
        raise HTTPException(
            status_code=503,
            detail=f"3D GPU engine '{engine_name}' is not ready on this host: {exc}",
        ) from exc


@app.get("/health")
def health():
    cuda_ok = False
    try:
        import torch  # type: ignore

        cuda_ok = bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001
        cuda_ok = False

    return {
        "status": "ok",
        "engine": ENGINE,
        "cudaAvailable": cuda_ok,
        "pipelineLoaded": _pipeline is not None,
        "pipelineError": _pipeline_error,
        "blenderAvailable": shutil.which(BLENDER_BIN) is not None,
    }


@app.post("/generate")
def generate_glb(req: GenerateRequest, authorization: Optional[str] = Header(default=None)):
    _verify_auth(authorization)
    selected_engine = (req.engine or ENGINE).strip().lower()
    kind, pipe = _load_pipeline(selected_engine)

    from PIL import Image  # type: ignore

    raw_bytes = base64.b64decode(req.image)
    pil_image = Image.open(io.BytesIO(raw_bytes)).convert("RGBA")

    with tempfile.TemporaryDirectory(prefix="holocall_gen_") as tmpdir:
        out_glb = Path(tmpdir) / "avatar.glb"

        if kind == "trellis":
            from trellis.utils import postprocessing_utils  # type: ignore

            outputs = pipe.run(pil_image, seed=1)
            glb = postprocessing_utils.to_glb(
                outputs["gaussian"][0],
                outputs["mesh"][0],
                simplify=0.95,
                texture_size=1024,
            )
            glb.export(str(out_glb))
        elif kind == "hunyuan3d":
            shape_pipe, tex_pipe = pipe
            mesh = shape_pipe(image=pil_image)[0]
            if req.texture:
                mesh = tex_pipe(mesh, image=pil_image)
            mesh.export(str(out_glb))
        else:
            raise HTTPException(status_code=500, detail=f"Unknown loaded engine {kind}")

        data = out_glb.read_bytes()
        if len(data) < 20 or data[:4] != b"glTF":
            raise HTTPException(status_code=502, detail="Engine produced invalid GLB output")

        return Response(content=data, media_type="model/gltf-binary")


@app.post("/rig")
async def rig_glb(request: Request, authorization: Optional[str] = Header(default=None)):
    """
    Headless Blender CLI rigging endpoint.
    Executes Blender strictly as an external subprocess to respect GNU GPL boundaries.
    """
    _verify_auth(authorization)

    blender_path = shutil.which(BLENDER_BIN)
    if not blender_path:
        raise HTTPException(
            status_code=503,
            detail=f"Blender binary '{BLENDER_BIN}' is not installed on this worker host",
        )

    raw_glb = await request.body()
    if len(raw_glb) < 20 or raw_glb[:4] != b"glTF":
        raise HTTPException(status_code=400, detail="Request body must be a valid binary GLB")

    with tempfile.TemporaryDirectory(prefix="holocall_rig_") as tmpdir:
        in_path = Path(tmpdir) / "input.glb"
        out_path = Path(tmpdir) / "rigged.glb"
        in_path.write_bytes(raw_glb)

        cmd = [
            blender_path,
            "--background",
            "--factory-startup",
            "--python-exit-code",
            "1",
            "--python",
            str(BLENDER_SCRIPT),
            "--",
            "--input",
            str(in_path),
            "--output",
            str(out_path),
            "--max-tris",
            str(TARGET_TRIS),
        ]

        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=120, check=False)
        if proc.returncode != 0 or not out_path.exists():
            err_tail = (proc.stderr or proc.stdout)[-400:]
            raise HTTPException(
                status_code=502,
                detail=f"Blender rigging exited with code {proc.returncode}: {err_tail}",
            )

        rigged_bytes = out_path.read_bytes()
        if len(rigged_bytes) < 20 or rigged_bytes[:4] != b"glTF":
            raise HTTPException(status_code=502, detail="Blender produced invalid GLB output")

        return Response(content=rigged_bytes, media_type="model/gltf-binary")
