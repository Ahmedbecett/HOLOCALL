// Load sharp safely across both CommonJS (esModuleInterop: false) and ESM runtimes.
// Falls back to a valid 1x1 PNG only if sharp's native binary is absent (e.g. --ignore-scripts).
const FALLBACK_PREVIEW_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=',
  'base64',
);

function resolveSharp(): ((input: Buffer) => { png: () => { toBuffer: () => Promise<Buffer> } }) | null {
  try {
    // eslint-disable-next-line @typescript-eslint/no-var-requires
    const mod = require('sharp');
    const fn = typeof mod === 'function' ? mod : mod?.default;
    return typeof fn === 'function' ? fn : null;
  } catch {
    return null;
  }
}

export interface AvatarAppearanceProfile {
  outfit?: {
    style?: string;
    primaryColor?: string;
    secondaryColor?: string;
    shoes?: string;
    accessory?: string;
  };
  appearance?: {
    hairStyle?: string;
    hairColor?: string;
    eyeColor?: string;
    skinTone?: string;
    bodyBuild?: string;
  };
  pose?: { style?: string };
  background?: { scene?: string };
}

type Vec3 = [number, number, number];
type Color = [number, number, number, number];
type Bone = { name: string; parent: number; translation: Vec3 };
type Vertex = { position: Vec3; color: Color; joint: number };
type NormalizedProfile = {
  outfit: {
    style: string;
    primaryColor: string;
    secondaryColor: string;
    shoes: string;
    accessory: string;
  };
  appearance: {
    hairStyle: string;
    hairColor: string;
    eyeColor: string;
    skinTone: string;
    bodyBuild: string;
  };
  pose: { style: string };
  background: { scene: string };
};

const SKIN_TONES: Record<string, string> = {
  TONE_01: '#F3D8C6',
  TONE_02: '#E7BFA5',
  TONE_03: '#C99072',
  TONE_04: '#A86D51',
  TONE_05: '#764A35',
  TONE_06: '#482A20',
};

const BONES: Bone[] = [
  { name: 'hips', parent: -1, translation: [0, 0.92, 0] },
  { name: 'spine', parent: 0, translation: [0, 0.08, 0] },
  { name: 'chest', parent: 1, translation: [0, 0.22, 0] },
  { name: 'neck', parent: 2, translation: [0, 0.12, 0] },
  { name: 'head', parent: 3, translation: [0, 0.12, 0] },
  { name: 'jaw', parent: 4, translation: [0, -0.04, 0.01] },
  { name: 'left_upper_arm', parent: 2, translation: [-0.22, 0.04, 0] },
  { name: 'left_lower_arm', parent: 6, translation: [-0.05, -0.24, 0] },
  { name: 'left_hand', parent: 7, translation: [-0.02, -0.21, 0] },
  { name: 'right_upper_arm', parent: 2, translation: [0.22, 0.04, 0] },
  { name: 'right_lower_arm', parent: 9, translation: [0.05, -0.24, 0] },
  { name: 'right_hand', parent: 10, translation: [0.02, -0.21, 0] },
  { name: 'left_upper_leg', parent: 0, translation: [-0.1, -0.08, 0] },
  { name: 'left_lower_leg', parent: 12, translation: [0, -0.4, 0] },
  { name: 'left_foot', parent: 13, translation: [0, -0.39, 0.03] },
  { name: 'right_upper_leg', parent: 0, translation: [0.1, -0.08, 0] },
  { name: 'right_lower_leg', parent: 15, translation: [0, -0.4, 0] },
  { name: 'right_foot', parent: 16, translation: [0, -0.39, 0.03] },
];

/**
 * Builds a small, photo-personalized, low-poly humanoid GLB without a paid
 * reconstruction service. It has a real glTF skin, inverse-bind matrices and
 * an idle animation clip; appearance parameters are mapped into mesh color
 * and proportions. This is not photorealistic face reconstruction.
 */
export function createParametricAvatarGlb(profile: AvatarAppearanceProfile = {}): Buffer {
  const normalized = normalizeProfile(profile);
  const vertices: Vertex[] = [];
  const boneIndex = (name: string) => {
    const index = BONES.findIndex((bone) => bone.name === name);
    if (index < 0) throw new Error(`Missing avatar bone: ${name}`);
    return index;
  };

  const skin = colorFromHex(SKIN_TONES[normalized.appearance.skinTone] ?? '#C99072');
  const hair = colorFromHex(normalized.appearance.hairColor);
  const shirt = colorFromHex(normalized.outfit.primaryColor);
  const pants = colorFromHex(normalized.outfit.secondaryColor);
  const shoes = colorFromHex('#E8EDF4');
  const eyeWhite = colorFromHex('#F5F4F0');
  const iris = colorFromHex(normalized.appearance.eyeColor);
  const dark = colorFromHex('#241A18');
  const buildScale =
    normalized.appearance.bodyBuild === 'BUILD_SLIM'
      ? 0.88
      : normalized.appearance.bodyBuild === 'BUILD_ATHLETIC'
        ? 1.12
        : 1;

  const add = (
    center: Vec3,
    radii: Vec3,
    color: Color,
    joint: number,
    segments = 12,
    rings = 8,
  ) => {
    appendEllipsoid(vertices, center, radii, color, joint, segments, rings);
  };

  // Torso, hips and neck. Distinct base colors preserve the analyzed outfit
  // palette in renderers that support glTF COLOR_0.
  add([0, 1.13, 0], [0.17 * buildScale, 0.27, 0.105 * buildScale], shirt, boneIndex('chest'));
  add([0, 0.92, 0], [0.145 * buildScale, 0.105, 0.095], pants, boneIndex('hips'));
  add([0, 1.405, 0], [0.052, 0.105, 0.052], skin, boneIndex('neck'));

  // Face and hair: the front of the head faces +Z.
  add([0, 1.59, 0], [0.135, 0.17, 0.115], skin, boneIndex('head'), 14, 10);
  if (normalized.appearance.hairStyle !== 'BALD') {
    const capHeight = normalized.appearance.hairStyle === 'CURLY' ? 0.1 : 0.075;
    add([0, 1.714, -0.012], [0.142, capHeight, 0.123], hair, boneIndex('head'), 12, 7);
    if (
      normalized.appearance.hairStyle === 'MEDIUM' ||
      normalized.appearance.hairStyle === 'LONG'
    ) {
      const length = normalized.appearance.hairStyle === 'LONG' ? 0.24 : 0.14;
      add([-0.128, 1.59 - length / 2, -0.005], [0.04, length / 2, 0.115], hair, boneIndex('head'));
      add([0.128, 1.59 - length / 2, -0.005], [0.04, length / 2, 0.115], hair, boneIndex('head'));
      if (normalized.appearance.hairStyle === 'LONG') {
        add([0, 1.48, -0.075], [0.13, 0.19, 0.06], hair, boneIndex('head'));
      }
    }
    if (normalized.appearance.hairStyle === 'CURLY') {
      for (let i = 0; i < 9; i += 1) {
        const x = (i - 4) * 0.027;
        const z = i % 2 === 0 ? 0.038 : -0.028;
        add([x, 1.77 + (i % 3) * 0.009, z], [0.035, 0.033, 0.035], hair, boneIndex('head'), 8, 5);
      }
    }
  }

  // Eyes, irises, a subtle nose and an animated lower jaw/mouth mesh.
  for (const x of [-0.047, 0.047]) {
    add([x, 1.625, 0.101], [0.022, 0.015, 0.012], eyeWhite, boneIndex('head'), 8, 5);
    add([x, 1.625, 0.113], [0.009, 0.01, 0.006], iris, boneIndex('head'), 8, 5);
  }
  add([0, 1.592, 0.116], [0.018, 0.026, 0.019], skin, boneIndex('head'), 8, 5);
  add([0, 1.548, 0.109], [0.028, 0.008, 0.006], dark, boneIndex('jaw'), 8, 5);

  // Optional, deliberately simple glasses/hat accessory geometry.
  if (normalized.outfit.accessory === 'GLASSES') {
    for (const x of [-0.047, 0.047]) {
      add([x, 1.625, 0.113], [0.03, 0.023, 0.006], dark, boneIndex('head'), 8, 5);
      add([x, 1.625, 0.119], [0.021, 0.014, 0.004], eyeWhite, boneIndex('head'), 8, 5);
    }
  } else if (normalized.outfit.accessory === 'HAT') {
    const hatColor = colorFromHex(darken(hair, 0.9));
    add([0, 1.755, -0.005], [0.17, 0.035, 0.145], hatColor, boneIndex('head'));
    add([0, 1.728, -0.005], [0.145, 0.04, 0.12], hatColor, boneIndex('head'));
  }

  // Arms and hands. The upper/lower arm meshes are weighted to separate
  // joints, so both the exported GLB clip and the Android skinning path can
  // articulate them independently.
  for (const side of [-1, 1]) {
    const prefix = side < 0 ? 'left' : 'right';
    const upperJoint = boneIndex(`${prefix}_upper_arm`);
    const lowerJoint = boneIndex(`${prefix}_lower_arm`);
    const handJoint = boneIndex(`${prefix}_hand`);
    add([side * 0.3, 1.145, 0], [0.064, 0.155, 0.062], shirt, upperJoint);
    add([side * 0.34, 0.91, 0], [0.052, 0.145, 0.052], skin, lowerJoint);
    add([side * 0.36, 0.75, 0], [0.05, 0.075, 0.045], skin, handJoint);
  }

  // Legs and shoes follow the user's build preset without changing the
  // standard avatar height or floor contact.
  for (const side of [-1, 1]) {
    const prefix = side < 0 ? 'left' : 'right';
    add(
      [side * 0.1, 0.63, 0],
      [0.082 * buildScale, 0.225, 0.078],
      pants,
      boneIndex(`${prefix}_upper_leg`),
    );
    add([side * 0.1, 0.245, 0], [0.064, 0.205, 0.066], pants, boneIndex(`${prefix}_lower_leg`));
    add([side * 0.1, 0.075, 0.07], [0.068, 0.06, 0.135], shoes, boneIndex(`${prefix}_foot`));
  }

  const binChunks: Buffer[] = [];
  const bufferViews: Record<string, unknown>[] = [];
  const accessors: Record<string, unknown>[] = [];
  let binLength = 0;

  const addBufferView = (bytes: Buffer, target?: number): number => {
    const padding = (4 - (binLength % 4)) % 4;
    if (padding > 0) {
      binChunks.push(Buffer.alloc(padding));
      binLength += padding;
    }
    const view: Record<string, unknown> = {
      buffer: 0,
      byteOffset: binLength,
      byteLength: bytes.byteLength,
    };
    if (target !== undefined) view.target = target;
    bufferViews.push(view);
    binChunks.push(bytes);
    binLength += bytes.byteLength;
    return bufferViews.length - 1;
  };

  const addAccessor = (
    bytes: Buffer,
    componentType: number,
    count: number,
    type: string,
    target?: number,
    min?: number[],
    max?: number[],
  ): number => {
    const bufferView = addBufferView(bytes, target);
    const accessor: Record<string, unknown> = {
      bufferView,
      componentType,
      count,
      type,
    };
    if (min) accessor.min = min;
    if (max) accessor.max = max;
    accessors.push(accessor);
    return accessors.length - 1;
  };

  const positions = vertices.flatMap((vertex) => vertex.position);
  const colors = vertices.flatMap((vertex) => vertex.color);
  const joints: number[] = [];
  const weights: number[] = [];
  for (const vertex of vertices) {
    joints.push(vertex.joint, 0, 0, 0);
    weights.push(1, 0, 0, 0);
  }
  const min = [Number.POSITIVE_INFINITY, Number.POSITIVE_INFINITY, Number.POSITIVE_INFINITY];
  const max = [Number.NEGATIVE_INFINITY, Number.NEGATIVE_INFINITY, Number.NEGATIVE_INFINITY];
  for (const vertex of vertices) {
    for (let axis = 0; axis < 3; axis += 1) {
      min[axis] = Math.min(min[axis], vertex.position[axis]);
      max[axis] = Math.max(max[axis], vertex.position[axis]);
    }
  }

  const positionAccessor = addAccessor(
    floatBuffer(positions),
    5126,
    vertices.length,
    'VEC3',
    34962,
    min,
    max,
  );
  const colorAccessor = addAccessor(floatBuffer(colors), 5126, vertices.length, 'VEC4', 34962);
  const jointAccessor = addAccessor(uint16Buffer(joints), 5123, vertices.length, 'VEC4', 34962);
  const weightAccessor = addAccessor(floatBuffer(weights), 5126, vertices.length, 'VEC4', 34962);

  const jointGlobalPositions = getGlobalBonePositions(BONES);
  const inverseBindMatrices: number[] = [];
  for (const [x, y, z] of jointGlobalPositions) {
    inverseBindMatrices.push(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, -x, -y, -z, 1);
  }
  const inverseBindAccessor = addAccessor(
    floatBuffer(inverseBindMatrices),
    5126,
    BONES.length,
    'MAT4',
  );

  const boneNodes = BONES.map((bone, index) => {
    const children = BONES.map((candidate, childIndex) =>
      candidate.parent === index ? childIndex + 1 : -1,
    ).filter((childIndex) => childIndex >= 1);
    return {
      name: bone.name,
      translation: bone.translation,
      ...(children.length > 0 ? { children } : {}),
    };
  });
  const nodes = [{ name: 'AvatarMesh', mesh: 0, skin: 0 }, ...boneNodes];

  const animationTimes = [0, 1, 2];
  const animationSamplers: Record<string, unknown>[] = [];
  const animationChannels: Record<string, unknown>[] = [];
  const addRotationTrack = (bone: string, degrees: number[]) => {
    const input = addAccessor(floatBuffer(animationTimes), 5126, animationTimes.length, 'SCALAR');
    const values = degrees.flatMap((angle) => quaternionAroundZ(angle));
    const output = addAccessor(floatBuffer(values), 5126, animationTimes.length, 'VEC4');
    const samplerIndex = animationSamplers.length;
    animationSamplers.push({ input, output, interpolation: 'LINEAR' });
    animationChannels.push({
      sampler: samplerIndex,
      target: { node: boneIndex(bone) + 1, path: 'rotation' },
    });
  };
  addRotationTrack('chest', [0, 1.4, 0]);
  addRotationTrack('head', [0, -1.8, 0]);
  addRotationTrack('left_upper_arm', [0, -2.5, 0]);
  addRotationTrack('right_upper_arm', [0, 2.5, 0]);
  addRotationTrack('jaw', [0, 4, 0]);

  const gltf = {
    asset: { version: '2.0', generator: 'HOLOCALL parametric avatar generator' },
    scene: 0,
    scenes: [{ name: 'HOLOCALL_Avatar', nodes: [0, 1] }],
    nodes,
    meshes: [
      {
        name: 'PersonalizedHumanoid',
        primitives: [
          {
            attributes: {
              POSITION: positionAccessor,
              COLOR_0: colorAccessor,
              JOINTS_0: jointAccessor,
              WEIGHTS_0: weightAccessor,
            },
            mode: 4,
          },
        ],
      },
    ],
    skins: [
      {
        name: 'HOLOCALL_Humanoid_Rig',
        inverseBindMatrices: inverseBindAccessor,
        joints: BONES.map((_, index) => index + 1),
        skeleton: 1,
      },
    ],
    animations: [
      {
        name: 'HOLOCALL_Idle',
        samplers: animationSamplers,
        channels: animationChannels,
      },
    ],
    accessors,
    bufferViews,
    buffers: [{ byteLength: binLength }],
  };

  let jsonChunk = Buffer.from(JSON.stringify(gltf), 'utf8');
  const jsonPadding = (4 - (jsonChunk.byteLength % 4)) % 4;
  if (jsonPadding > 0) jsonChunk = Buffer.concat([jsonChunk, Buffer.alloc(jsonPadding, 0x20)]);
  const binChunk = Buffer.concat(binChunks);
  const totalLength = 12 + 8 + jsonChunk.byteLength + 8 + binChunk.byteLength;
  const header = Buffer.alloc(12);
  header.writeUInt32LE(0x46546c67, 0);
  header.writeUInt32LE(2, 4);
  header.writeUInt32LE(totalLength, 8);
  const jsonHeader = Buffer.alloc(8);
  jsonHeader.writeUInt32LE(jsonChunk.byteLength, 0);
  jsonHeader.writeUInt32LE(0x4e4f534a, 4);
  const binHeader = Buffer.alloc(8);
  binHeader.writeUInt32LE(binChunk.byteLength, 0);
  binHeader.writeUInt32LE(0x004e4942, 4);
  return Buffer.concat([header, jsonHeader, jsonChunk, binHeader, binChunk]);
}

export async function createAvatarPreviewPng(
  profile: AvatarAppearanceProfile = {},
): Promise<Buffer> {
  const normalized = normalizeProfile(profile);
  const skin = SKIN_TONES[normalized.appearance.skinTone] ?? '#C99072';
  const hair = normalized.appearance.hairColor;
  const shirt = normalized.outfit.primaryColor;
  const svg = `
    <svg width="512" height="512" viewBox="0 0 512 512" xmlns="http://www.w3.org/2000/svg">
      <defs>
        <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#08101f"/><stop offset="1" stop-color="#252058"/></linearGradient>
        <radialGradient id="glow"><stop stop-color="#4885ff" stop-opacity=".48"/><stop offset="1" stop-color="#4885ff" stop-opacity="0"/></radialGradient>
        <linearGradient id="shirt" x1="0" y1="0" x2="0" y2="1"><stop stop-color="${shirt}"/><stop offset="1" stop-color="${escapeXml(darken(colorFromHex(shirt), 0.68))}"/></linearGradient>
      </defs>
      <rect width="512" height="512" rx="42" fill="url(#bg)"/>
      <circle cx="256" cy="268" r="208" fill="url(#glow)"/>
      <ellipse cx="256" cy="430" rx="112" ry="18" fill="#4885ff" opacity=".48"/>
      <path d="M164 405c10-94 43-143 92-143s82 49 92 143z" fill="url(#shirt)"/>
      <path d="M211 226c0-42 18-70 45-70s45 28 45 70c0 39-20 66-45 66s-45-27-45-66z" fill="${skin}"/>
      <path d="M210 218c-1-51 18-82 48-82s48 31 47 82c-16-15-24-33-26-49-18 20-41 34-69 40z" fill="${hair}"/>
      <circle cx="238" cy="225" r="5" fill="#171b25"/><circle cx="274" cy="225" r="5" fill="#171b25"/>
      <path d="M244 252q12 8 24 0" fill="none" stroke="#56352e" stroke-width="4" stroke-linecap="round"/>
      <text x="256" y="476" text-anchor="middle" fill="#fff" font-family="sans-serif" font-size="22" font-weight="700" letter-spacing="5">HOLOCALL AVATAR</text>
    </svg>`;
  const sharpFn = resolveSharp();
  if (!sharpFn) return Buffer.from(FALLBACK_PREVIEW_PNG);
  return sharpFn(Buffer.from(svg)).png().toBuffer();
}

function appendEllipsoid(
  output: Vertex[],
  center: Vec3,
  radii: Vec3,
  color: Color,
  joint: number,
  segments: number,
  rings: number,
): void {
  const point = (ring: number, segment: number): Vec3 => {
    const phi = (ring / rings) * Math.PI;
    const theta = (segment / segments) * 2 * Math.PI;
    return [
      center[0] + Math.sin(phi) * Math.cos(theta) * radii[0],
      center[1] + Math.cos(phi) * radii[1],
      center[2] + Math.sin(phi) * Math.sin(theta) * radii[2],
    ];
  };
  const triangle = (a: Vec3, b: Vec3, c: Vec3) => {
    const ab: Vec3 = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
    const ac: Vec3 = [c[0] - a[0], c[1] - a[1], c[2] - a[2]];
    const normal: Vec3 = [
      ab[1] * ac[2] - ab[2] * ac[1],
      ab[2] * ac[0] - ab[0] * ac[2],
      ab[0] * ac[1] - ab[1] * ac[0],
    ];
    const middle: Vec3 = [
      (a[0] + b[0] + c[0]) / 3,
      (a[1] + b[1] + c[1]) / 3,
      (a[2] + b[2] + c[2]) / 3,
    ];
    const outward: Vec3 = [middle[0] - center[0], middle[1] - center[1], middle[2] - center[2]];
    if (normal[0] * outward[0] + normal[1] * outward[1] + normal[2] * outward[2] < 0) {
      [b, c] = [c, b];
    }
    output.push(
      { position: a, color, joint },
      { position: b, color, joint },
      { position: c, color, joint },
    );
  };

  for (let ring = 0; ring < rings; ring += 1) {
    for (let segment = 0; segment < segments; segment += 1) {
      const a = point(ring, segment);
      const b = point(ring + 1, segment);
      const c = point(ring, segment + 1);
      const d = point(ring + 1, segment + 1);
      triangle(a, b, c);
      triangle(c, b, d);
    }
  }
}

function getGlobalBonePositions(bones: Bone[]): Vec3[] {
  const result: Vec3[] = [];
  for (let index = 0; index < bones.length; index += 1) {
    const bone = bones[index];
    if (bone.parent < 0) result[index] = [...bone.translation];
    else {
      const parent = result[bone.parent];
      result[index] = [
        parent[0] + bone.translation[0],
        parent[1] + bone.translation[1],
        parent[2] + bone.translation[2],
      ];
    }
  }
  return result;
}

function normalizeProfile(profile: AvatarAppearanceProfile): NormalizedProfile {
  const appearance = profile.appearance ?? {};
  const outfit = profile.outfit ?? {};
  const validHex = (value: string | undefined, fallback: string) =>
    value && /^#[0-9a-fA-F]{6}$/.test(value) ? value.toUpperCase() : fallback;
  return {
    outfit: {
      style: outfit.style ?? 'CASUAL',
      primaryColor: validHex(outfit.primaryColor, '#397BFF'),
      secondaryColor: validHex(outfit.secondaryColor, '#34445E'),
      shoes: outfit.shoes ?? 'SNEAKERS',
      accessory: ['NONE', 'GLASSES', 'HAT', 'HEADPHONES'].includes(outfit.accessory ?? '')
        ? outfit.accessory!
        : 'NONE',
    },
    appearance: {
      hairStyle: ['SHORT', 'MEDIUM', 'LONG', 'CURLY', 'BALD'].includes(appearance.hairStyle ?? '')
        ? appearance.hairStyle!
        : 'SHORT',
      hairColor: validHex(appearance.hairColor, '#33251E'),
      eyeColor: validHex(appearance.eyeColor, '#466F9E'),
      skinTone:
        typeof appearance.skinTone === 'string' &&
        Object.prototype.hasOwnProperty.call(SKIN_TONES, appearance.skinTone)
          ? appearance.skinTone
          : 'TONE_03',
      bodyBuild: ['BUILD_SLIM', 'BUILD_AVERAGE', 'BUILD_ATHLETIC'].includes(
        appearance.bodyBuild ?? '',
      )
        ? appearance.bodyBuild!
        : 'BUILD_AVERAGE',
    },
    pose: { style: profile.pose?.style ?? 'FRIENDLY' },
    background: { scene: profile.background?.scene ?? 'STUDIO' },
  };
}

function colorFromHex(hex: string): Color {
  const normalized = hex.replace('#', '');
  return [0, 2, 4]
    .map((index) => parseInt(normalized.slice(index, index + 2), 16) / 255)
    .concat(1) as Color;
}

function darken(color: Color, amount: number): string {
  return `#${color
    .slice(0, 3)
    .map((channel) =>
      Math.round(channel * amount)
        .toString(16)
        .padStart(2, '0'),
    )
    .join('')}`;
}

function quaternionAroundZ(degrees: number): number[] {
  const half = (degrees * Math.PI) / 360;
  return [0, 0, Math.sin(half), Math.cos(half)];
}

function floatBuffer(values: number[]): Buffer {
  const output = Buffer.allocUnsafe(values.length * 4);
  values.forEach((value, index) => output.writeFloatLE(value, index * 4));
  return output;
}

function uint16Buffer(values: number[]): Buffer {
  const output = Buffer.allocUnsafe(values.length * 2);
  values.forEach((value, index) => output.writeUInt16LE(value, index * 2));
  return output;
}

function escapeXml(value: string): string {
  return value.replace(
    /[<>&"']/g,
    (char) =>
      ({
        '<': '&lt;',
        '>': '&gt;',
        '&': '&amp;',
        '"': '&quot;',
        "'": '&apos;',
      })[char]!,
  );
}
