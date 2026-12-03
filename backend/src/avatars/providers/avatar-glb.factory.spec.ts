import { AvatarAppearanceProfile, createParametricAvatarGlb } from './avatar-glb.factory';

describe('createParametricAvatarGlb', () => {
  const profile: AvatarAppearanceProfile = {
    outfit: { primaryColor: '#C2185B', secondaryColor: '#263238', accessory: 'GLASSES' },
    appearance: {
      hairStyle: 'CURLY',
      hairColor: '#1B120F',
      skinTone: 'TONE_05',
      bodyBuild: 'BUILD_ATHLETIC',
    },
  };

  it('creates a structurally valid GLB with personalized colors, a humanoid skin and an idle clip', () => {
    const glb = createParametricAvatarGlb(profile);
    expect(glb.readUInt32LE(0)).toBe(0x46546c67);
    expect(glb.readUInt32LE(4)).toBe(2);
    expect(glb.readUInt32LE(8)).toBe(glb.byteLength);

    const jsonLength = glb.readUInt32LE(12);
    const jsonType = glb.readUInt32LE(16);
    expect(jsonType).toBe(0x4e4f534a);
    const gltf = JSON.parse(glb.subarray(20, 20 + jsonLength).toString('utf8')) as {
      nodes: { name: string }[];
      meshes: { primitives: { attributes: Record<string, number> }[] }[];
      skins: { joints: number[]; inverseBindMatrices: number }[];
      animations: { name: string; channels: unknown[]; samplers: unknown[] }[];
      accessors: { count: number; type: string; min?: number[]; max?: number[] }[];
    };

    const skin = gltf.skins[0];
    const animation = gltf.animations[0];
    const attributes = gltf.meshes[0].primitives[0].attributes;
    expect(skin.joints.length).toBeGreaterThanOrEqual(18);
    expect(gltf.accessors[skin.inverseBindMatrices].type).toBe('MAT4');
    expect(animation.name).toBe('HOLOCALL_Idle');
    expect(animation.channels.length).toBeGreaterThanOrEqual(5);
    expect(attributes).toHaveProperty('JOINTS_0');
    expect(attributes).toHaveProperty('WEIGHTS_0');
    expect(attributes).toHaveProperty('COLOR_0');
    expect(gltf.nodes.some((node) => node.name === 'left_lower_arm')).toBe(true);

    const positionAccessor = gltf.accessors[attributes.POSITION];
    const colorAccessor = gltf.accessors[attributes.COLOR_0];
    expect(colorAccessor.count).toBe(positionAccessor.count);
    expect(positionAccessor.count).toBeGreaterThan(1_000);
    expect(positionAccessor.min?.[1]).toBeGreaterThanOrEqual(0);
    expect(positionAccessor.max?.[1]).toBeGreaterThan(1.6);

    const binLength = glb.readUInt32LE(20 + jsonLength);
    expect(20 + jsonLength + 8 + binLength).toBe(glb.byteLength);
  });

  it('falls back safely for invalid color and appearance presets', () => {
    const glb = createParametricAvatarGlb({
      outfit: { primaryColor: 'not-a-color' },
      appearance: { hairStyle: 'unknown-style', skinTone: 'unknown-tone' },
    });
    expect(glb.readUInt32LE(0)).toBe(0x46546c67);
    expect(glb.readUInt32LE(8)).toBe(glb.byteLength);
  });
});
