# HOLOCALL Unity Avatar Engine

This Unity project is the 3D avatar rendering engine for the HOLOCALL Android application.
It is integrated using **Unity as a Library** to render realistic 3D digital humans
inside the native Android app.

## Architecture

```
unity-avatar/
├── Assets/
│   ├── Models/           # 3D model files (GLB/GLTF)
│   ├── Materials/        # PBR materials for skin, hair, clothing
│   ├── Animations/       # Body animation clips and controllers
│   ├── Facial/           # Facial blendshapes and expression presets
│   ├── Scripts/          # C# scripts for engine logic
│   ├── Rendering/        # URP rendering configuration
│   ├── Plugins/          # Android native plugins
│   └── Tests/            # Unity test scripts
├── Packages/             # Unity package manifest
└── ProjectSettings/      # Unity project settings
```

## Integration

The Unity project is exported as an Android Library (AAR) and included
in the Android app's build as a dependency.

## Features

- Realistic PBR skin rendering with subsurface scattering
- Facial blendshapes for expressions (smile, blink, surprise, etc.)
- Lip sync from audio input (viseme-based)
- Body animations (idle, breathing, gestures)
- Camera control (orbit, zoom, angle changes)
- Quality level switching (Low/Medium/High)
- GLB model loading at runtime
- Memory-efficient asset management

## Unity Version

Tested with Unity 2022.3 LTS with URP (Universal Render Pipeline).

## Build

The Unity project builds to an Android Library that is consumed by the
HOLOCALL Android application.
