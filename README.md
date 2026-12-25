# AI Smart Camera Coach V3 Pro (GitHub Actions Ready)

## What Is Fully Implemented On-Device
- **Real CameraX Live Preview & Quality Capture** (with hardware Flash OFF/AUTO/ON detection, tap-to-focus, 2s auto-capture countdown, manual shutter, original-resolution MediaStore gallery save)
- **Front & Back Mirror Control** (persistent toggles in Settings + physical JPEG pixel normalization + one-tap Flip on preview)
- **Multi-Object Tap-to-Select Tracking** (tap 1, 2, or more objects/faces; glowing cyan/green border + union framing guidance + autofocus on selection center)
- **14 Photography Modes** (Portrait, Selfie, Full Body, Group, Food, Product, Object, Nature, Landscape, Architecture, Pet, Macro, Night, Document) each with tailored composition rule & angle coaching
- **On-Device Auto Scene Classification** (`SceneClassifier.kt` powered by bundled ML Kit Image Labeler `17.0.9`, 400+ labels, zero internet) — automatically detects Food, Pet, Nature, Landscape, Architecture, Document, Product, Macro, and Night scenes with debounced suggestion chips and optional Auto-Switch Mode in Settings
- **Real-Time Improvement Feedback Loop** (`previousKey` + `previousErrorScore` tracking acknowledges improvements like "बेहतर! अब...")
- **Directional Lighting Analysis** (Low Light, Backlight, Harsh Overexposed Highlights, Strong Left/Right Side Light)
- **Live Photo Readiness Breakdown** (tap the `X/7` badge at top-left to inspect Composition, Lighting, Focus, Sharpness, Stability, Horizon)
- **Real Post-Capture JPEG Analysis** (`PostCaptureAnalyzer.kt` inspects the actual saved photo for blur, underexposure, and clipped highlights)
- **Voice Coach** (Hindi default + English, Mute, Replay button, adjustable speed `0.85x / 1.0x / 1.2x`)
- **Zero `INTERNET` permission** — 100% private on-device processing

## Honest Limitations / Partial Proxies
- **Smart Portrait Distraction Detection** combines ML Kit Face + Object detection with an intentional-prop filter: flags objects behind/above the head, poking into edges, or blocking the foreground with a dashed red highlight — while ignoring props held near the torso/hands and offering a one-tap **Keep it / ऐसे ही रखें** override.
- **Document Mode** enforces strict `<= 5°` overhead tilt with directional guidance, structure-tensor skew detection (`<= 4.5°`), outer-border edge-clipping check, 4-quadrant shadow/glare detection, and higher sharpness floor (does not yet include post-capture 4-corner perspective warp/auto-crop).
- **Exact Distance in Meters / Optical Telephoto Lens Switching** requires calibrated depth/Camera2 multi-lens probing per phone vendor, so guidance uses relative prompts ("थोड़ा पास / थोड़ा पीछे").
