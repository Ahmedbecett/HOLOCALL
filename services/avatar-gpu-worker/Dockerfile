FROM nvidia/cuda:12.1.1-runtime-ubuntu22.04

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    AVATAR_GPU_ENGINE=trellis \
    BLENDER_BIN=blender \
    RIG_TARGET_TRIS=30000

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-pip git wget ca-certificates \
    blender libgl1-mesa-glx libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt .
RUN pip3 install --no-cache-dir -r requirements.txt

# Install either Microsoft TRELLIS (MIT) or Tencent Hunyuan3D-2 at image build/startup
# depending on your target deployment region and license compliance:
#   TRELLIS (MIT, global):      https://github.com/microsoft/TRELLIS
#   Hunyuan3D-2 (non-EU/UK/KR): https://github.com/Tencent-Hunyuan/Hunyuan3D-2

COPY server.py blender_rig.py ./

EXPOSE 8080
CMD ["uvicorn", "server:app", "--host", "0.0.0.0", "--port", "8080"]
