/**
 * HOLOCALL — generates the FREE default 3D avatar shipped with the backend.
 *
 * Until the AI reconstruction provider is configured (the user will supply
 * AI keys later), every avatar job completes with this bundled humanoid so
 * the whole call experience works end-to-end at zero cost:
 *   photos upload -> job processes -> default GLB + preview stored in R2
 *   -> AVATAR_COMPLETE push -> peers see a real 3D human during calls.
 *
 * Outputs (committed to Git, tiny):
 *   backend/assets/default_avatar.glb        — valid glTF 2.0 binary (boxes humanoid)
 *   backend/assets/default_avatar_preview.png — 512x512 branded preview
 *
 * Run:  cd backend && node scripts/generate-default-avatar.cjs
 */
const fs = require('fs');
const path = require('path');

const OUT_DIR = path.join(__dirname, '..', 'assets');
fs.mkdirSync(OUT_DIR, { recursive: true });

// ---------------------------------------------------------------------------
// 1) Build the humanoid from boxes (units: meters, y-up, feet at y=0)
// ---------------------------------------------------------------------------
const COLORS = {
  skin: [0.776, 0.584, 0.502, 1], // #C69580
  shirt: [0.192, 0.416, 0.671, 1], // blue shirt like the reference render
  jeans: [0.243, 0.345, 0.478, 1],
  shoes: [0.925, 0.925, 0.937, 1],
  hair: [0.184, 0.145, 0.118, 1],
};

const BOXES = [
  { name: 'head', c: [0, 1.62, 0], s: [0.22, 0.24, 0.22], mat: 'skin' },
  { name: 'hair', c: [0, 1.735, -0.01], s: [0.23, 0.09, 0.23], mat: 'hair' },
  { name: 'torso', c: [0, 1.22, 0], s: [0.36, 0.52, 0.2], mat: 'shirt' },
  { name: 'pelvis', c: [0, 0.9, 0], s: [0.32, 0.16, 0.18], mat: 'jeans' },
  { name: 'upperArmL', c: [-0.24, 1.28, 0], s: [0.1, 0.3, 0.11], mat: 'shirt' },
  { name: 'upperArmR', c: [0.24, 1.28, 0], s: [0.1, 0.3, 0.11], mat: 'shirt' },
  { name: 'lowerArmL', c: [-0.24, 0.97, 0], s: [0.09, 0.3, 0.1], mat: 'skin' },
  { name: 'lowerArmR', c: [0.24, 0.97, 0], s: [0.09, 0.3, 0.1], mat: 'skin' },
  { name: 'legL', c: [-0.1, 0.48, 0], s: [0.13, 0.62, 0.14], mat: 'jeans' },
  { name: 'legR', c: [0.1, 0.48, 0], s: [0.13, 0.62, 0.14], mat: 'jeans' },
  { name: 'shoeL', c: [-0.1, 0.045, 0.03], s: [0.13, 0.09, 0.26], mat: 'shoes' },
  { name: 'shoeR', c: [0.1, 0.045, 0.03], s: [0.13, 0.09, 0.26], mat: 'shoes' },
];

/** Axis-aligned box -> 8 positions + 12 triangles (CCW winding). */
function makeBox(center, size) {
  const [cx, cy, cz] = center;
  const [sx, sy, sz] = size.map((v) => v / 2);
  const positions = new Float32Array([
    cx - sx, cy - sy, cz - sz, // 0
    cx + sx, cy - sy, cz - sz, // 1
    cx + sx, cy + sy, cz - sz, // 2
    cx - sx, cy + sy, cz - sz, // 3
    cx - sx, cy - sy, cz + sz, // 4
    cx + sx, cy - sy, cz + sz, // 5
    cx + sx, cy + sy, cz + sz, // 6
    cx - sx, cy + sy, cz + sz, // 7
  ]);
  const indices = new Uint32Array([
    4, 5, 6, 4, 6, 7, // front (+z)
    1, 0, 3, 1, 3, 2, // back  (-z)
    0, 4, 7, 0, 7, 3, // left  (-x)
    5, 1, 2, 5, 2, 6, // right (+x)
    3, 7, 6, 3, 6, 2, // top   (+y)
    0, 1, 5, 0, 5, 4, // bottom(-y)
  ]);
  const min = positions.reduce((acc, v, i) => {
    const axis = i % 3;
    acc.min[axis] = Math.min(acc.min[axis], v);
    acc.max[axis] = Math.max(acc.max[axis], v);
    return acc;
  }, { min: [Infinity, Infinity, Infinity], max: [-Infinity, -Infinity, -Infinity] });
  return { positions, indices, min: min.min, max: min.max };
}

// ---------------------------------------------------------------------------
// 2) Assemble the glTF 2.0 JSON + BIN buffer
// ---------------------------------------------------------------------------
const binChunks = [];
const bufferViews = [];
const accessors = [];
const meshes = [];
const nodes = [];
const materials = Object.entries(COLORS).map(([name, color]) => ({
  name: `mat_${name}`,
  pbrMetallicRoughness: { baseColorFactor: color, metallicFactor: 0.05, roughnessFactor: 0.85 },
  doubleSided: true,
}));
const materialIndex = Object.fromEntries(Object.keys(COLORS).map((k, i) => [k, i]));

let binOffset = 0;
function pushView(typedArray, target) {
  const bytes = Buffer.from(
    typedArray.buffer,
    typedArray.byteOffset,
    typedArray.byteLength,
  );
  const view = { buffer: 0, byteOffset: binOffset, byteLength: bytes.byteLength, target };
  binChunks.push(bytes);
  binOffset += bytes.byteLength;
  bufferViews.push(view);
  return bufferViews.length - 1;
}

BOXES.forEach((box, i) => {
  const { positions, indices, min, max } = makeBox(box.c, box.s);
  const posView = pushView(positions, 34962);
  const idxView = pushView(indices, 34963);
  accessors.push(
    {
      bufferView: posView,
      componentType: 5126,
      count: 8,
      type: 'VEC3',
      min,
      max,
    },
    { bufferView: idxView, componentType: 5125, count: 36, type: 'SCALAR' },
  );
  const posAcc = accessors.length - 2;
  const idxAcc = accessors.length - 1;
  meshes.push({
    name: box.name,
    primitives: [{ attributes: { POSITION: posAcc }, indices: idxAcc, material: materialIndex[box.mat] }],
  });
  nodes.push({ mesh: i, name: box.name });
});

const gltf = {
  asset: { version: '2.0', generator: 'HOLOCALL default-avatar generator (free tier)' },
  scene: 0,
  scenes: [{ name: 'HOLOCALL_Avatar', nodes: nodes.map((_, i) => i) }],
  nodes,
  meshes,
  materials,
  accessors,
  bufferViews,
  buffers: [{ byteLength: binOffset }],
};

let jsonChunk = Buffer.from(JSON.stringify(gltf), 'utf8');
if (jsonChunk.byteLength % 4 !== 0) {
  jsonChunk = Buffer.concat([jsonChunk, Buffer.alloc(4 - (jsonChunk.byteLength % 4), 0x20)]);
}
let binChunk = Buffer.concat(binChunks);
if (binChunk.byteLength % 4 !== 0) {
  binChunk = Buffer.concat([binChunk, Buffer.alloc(4 - (binChunk.byteLength % 4), 0x00)]);
}

const totalLength = 12 + 8 + jsonChunk.byteLength + 8 + binChunk.byteLength;
const header = Buffer.alloc(12);
header.writeUInt32LE(0x46546c67, 0); // 'glTF'
header.writeUInt32LE(2, 4); // version
header.writeUInt32LE(totalLength, 8);

const jsonHeader = Buffer.alloc(8);
jsonHeader.writeUInt32LE(jsonChunk.byteLength, 0);
jsonHeader.writeUInt32LE(0x4e4f534a, 4); // 'JSON'

const binHeader = Buffer.alloc(8);
binHeader.writeUInt32LE(binChunk.byteLength, 0);
binHeader.writeUInt32LE(0x004e4942, 4); // 'BIN\0'

const glb = Buffer.concat([header, jsonHeader, jsonChunk, binHeader, binChunk]);
const glbPath = path.join(OUT_DIR, 'default_avatar.glb');
fs.writeFileSync(glbPath, glb);

// --- validate by re-parsing the header ---
const magic = glb.readUInt32LE(0);
const len = glb.readUInt32LE(8);
if (magic !== 0x46546c67 || len !== glb.byteLength) {
  throw new Error('GLB self-validation failed');
}
JSON.parse(gltf && fs.readFileSync(glbPath).subarray(20, 20 + jsonChunk.byteLength).toString());
console.log(`default_avatar.glb written: ${(glb.byteLength / 1024).toFixed(1)} KB (valid glTF 2.0)`);

// ---------------------------------------------------------------------------
// 3) Branded preview PNG (sharp renders SVG silhouette -> PNG)
// ---------------------------------------------------------------------------
const svg = `
<svg width="512" height="512" xmlns="http://www.w3.org/2000/svg">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#0B1120"/>
      <stop offset="100%" stop-color="#1E1B4B"/>
    </linearGradient>
    <linearGradient id="body" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#397BFF"/>
      <stop offset="100%" stop-color="#875BFF"/>
    </linearGradient>
    <radialGradient id="glow" cx="0.5" cy="0.55" r="0.5">
      <stop offset="0%" stop-color="#397BFF" stop-opacity="0.55"/>
      <stop offset="100%" stop-color="#397BFF" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="512" height="512" fill="url(#bg)"/>
  <circle cx="256" cy="280" r="180" fill="url(#glow)"/>
  <ellipse cx="256" cy="430" rx="120" ry="18" fill="#397BFF" opacity="0.45"/>
  <circle cx="256" cy="160" r="46" fill="url(#body)"/>
  <rect x="216" y="212" width="80" height="120" rx="24" fill="url(#body)"/>
  <rect x="196" y="222" width="22" height="96" rx="11" fill="url(#body)" opacity="0.85"/>
  <rect x="294" y="222" width="22" height="96" rx="11" fill="url(#body)" opacity="0.85"/>
  <rect x="224" y="332" width="26" height="80" rx="10" fill="url(#body)" opacity="0.9"/>
  <rect x="262" y="332" width="26" height="80" rx="10" fill="url(#body)" opacity="0.9"/>
  <text x="256" y="470" text-anchor="middle" font-family="Segoe UI, DejaVu Sans, sans-serif"
        font-size="30" fill="#FFFFFF" font-weight="600" letter-spacing="6">HOLOCALL</text>
</svg>
`;

(async () => {
  const pngPath = path.join(OUT_DIR, 'default_avatar_preview.png');
  await renderSvgToPng(Buffer.from(svg), pngPath, 512, 512);
  const size = fs.statSync(pngPath).size;
  console.log(`default_avatar_preview.png written: ${(size / 1024).toFixed(1)} KB`);
})();

/**
 * Minimal PNG encoder (no external deps): rasterizes the handful of shapes
 * we need and encodes with zlib. 512x512 RGBA, non-interlaced.
 */
async function renderSvgToPng(svg, outPath, width, height) {
  // Rasterize our fixed scene (the SVG above is only the source of truth for
  // shapes/colors; we redraw them raster-side to avoid an SVG dependency).
  const px = (x, y) => (y * width + x) * 4;
  const raw = Buffer.alloc(width * height * 4, 0);

  const setPx = (x, y, r, g, b, a) => {
    if (x < 0 || y < 0 || x >= width || y >= height) return;
    const i = px(x, y);
    const ia = raw[i + 3] / 255;
    const na = a + ia * (1 - a);
    if (na <= 0) return;
    raw[i] = (r * a + raw[i] * ia * (1 - a)) / na;
    raw[i + 1] = (g * a + raw[i + 1] * ia * (1 - a)) / na;
    raw[i + 2] = (b * a + raw[i + 2] * ia * (1 - a)) / na;
    raw[i + 3] = na * 255;
  };

  const blendAt = (x, y, r, g, b, a) => setPx(Math.round(x), Math.round(y), r, g, b, a);

  // background: diagonal gradient #0B1120 -> #1E1B4B
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const t = (x / width + y / height) / 2;
      blendAt(x, y, 11 + 19 * t, 17 + 10 * t, 32 + 43 * t, 1);
    }
  }

  const inEllipse = (cx, cy, rx, ry, x, y) =>
    ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1;

  // radial glow (alpha fades from 0.55 to 0)
  for (let y = 100; y < 460; y++) {
    for (let x = 76; x < 436; x++) {
      const d = Math.sqrt(((x - 256) / 180) ** 2 + ((y - 280) / 180) ** 2);
      if (d <= 1) blendAt(x, y, 57, 123, 255, 0.55 * (1 - d));
    }
  }

  // ground ellipse
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      if (inEllipse(256, 430, 120, 18, x, y)) blendAt(x, y, 57, 123, 255, 0.45);
    }
  }

  // body gradient color by y (top #397BFF -> bottom #875BFF)
  const bodyColor = (y) => {
    const t = Math.min(1, Math.max(0, (y - 114) / 300));
    return [57 + 78 * t, 123 - 32 * t, 255 - 63 * t];
  };

  const fillEllipse = (cx, cy, rx, ry, alpha = 1) => {
    for (let y = Math.floor(cy - ry); y <= Math.ceil(cy + ry); y++) {
      for (let x = Math.floor(cx - rx); x <= Math.ceil(cx + rx); x++) {
        if (inEllipse(cx, cy, rx, ry, x, y)) {
          const [r, g, b] = bodyColor(y);
          blendAt(x, y, r, g, b, alpha);
        }
      }
    }
  };
  const fillRoundedRect = (cx, cy, w, h, radius, alpha = 1) => {
    for (let y = Math.floor(cy - h / 2); y <= Math.ceil(cy + h / 2); y++) {
      for (let x = Math.floor(cx - w / 2); x <= Math.ceil(cx + w / 2); x++) {
        const dx = Math.max(Math.abs(x - cx) - (w / 2 - radius), 0);
        const dy = Math.max(Math.abs(y - cy) - (h / 2 - radius), 0);
        if (dx * dx + dy * dy <= radius * radius) {
          const [r, g, b] = bodyColor(y);
          blendAt(x, y, r, g, b, alpha);
        }
      }
    }
  };

  fillEllipse(256, 160, 46, 46); // head
  fillRoundedRect(256, 272, 80, 120, 24); // torso
  fillRoundedRect(207, 270, 22, 96, 11, 0.85); // left arm
  fillRoundedRect(305, 270, 22, 96, 11, 0.85); // right arm
  fillRoundedRect(237, 372, 26, 80, 10, 0.9); // left leg
  fillRoundedRect(275, 372, 26, 80, 10, 0.9); // right leg

  // HOLOCALL wordmark — simplified blocky letters (no font dependency)
  const text = 'HOLOCALL';
  const letterW = 8;
  const gap = 4;
  const startX = 256 - ((letterW * text.length + gap * (text.length - 1)) / 2) - 4;
  const glyph = { H: [[0,0],[0,1],[0,2],[0,3],[0,4],[1,2],[2,0],[2,1],[2,2],[2,3],[2,4]],
    O: [[1,0],[0,1],[0,2],[0,3],[1,4],[2,1],[2,2],[2,3]],
    L: [[0,0],[0,1],[0,2],[0,3],[0,4],[1,4],[2,4]],
    C: [[1,0],[2,0],[0,1],[0,2],[0,3],[1,4],[2,4]],
    A: [[0,4],[1,0],[1,1],[1,2],[1,3],[0,0],[2,0],[0,2],[2,2],[2,3],[2,4]] };
  for (let li = 0; li < text.length; li++) {
    const pts = glyph[text[li]] || [];
    for (const [gx, gy] of pts) {
      for (let dy = 0; dy < 5; dy++) {
        for (let dx = 0; dx < 3; dx++) {
          blendAt(startX + li * (letterW + gap) + gx * 3 + dx, 468 + gy * 4 + dy, 255, 255, 255, 1);
        }
      }
    }
  }

  // --- encode PNG (RGBA, filter 0 per scanline) ---
  const zlib = require('zlib');
  const stride = width * 4;
  const rawImage = Buffer.alloc((stride + 1) * height);
  for (let y = 0; y < height; y++) {
    rawImage[y * (stride + 1)] = 0; // filter type None
    raw.copy(rawImage, y * (stride + 1) + 1, y * stride, (y + 1) * stride);
  }
  const idat = zlib.deflateSync(rawImage, { level: 9 });

  const crcTable = new Int32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    crcTable[n] = c;
  }
  const crc32 = (buf) => {
    let c = 0xffffffff;
    for (const byte of buf) c = crcTable[(c ^ byte) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  };
  const chunk = (type, data) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.byteLength, 0); // PNG lengths are big-endian
    const typeBuf = Buffer.from(type, 'ascii');
    const crcBuf = Buffer.alloc(4);
    crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
    return Buffer.concat([len, typeBuf, data, crcBuf]);
  };

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // color type RGBA
  const png = Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', idat),
    chunk('IEND', Buffer.alloc(0)),
  ]);
  fs.writeFileSync(outPath, png);
  return png;
}
