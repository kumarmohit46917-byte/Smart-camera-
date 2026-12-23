# AI Smart Camera Coach V3 Pro (GitHub Actions Ready)

## What Is Fully Implemented On-Device
- **Real CameraX Live Preview & Quality Capture** (with hardware Flash OFF/AUTO/ON detection, tap-to-focus, 2s auto-capture countdown, manual shutter, original-resolution MediaStore gallery save)
- **Front & Back Mirror Control** (persistent toggles in Settings + physical JPEG pixel normalization + one-tap Flip on preview)
- **Multi-Object Tap-to-Select Tracking** (tap 1, 2, or more objects/faces; glowing cyan/green border + union framing guidance + autofocus on selection center)
- **14 Photography Modes** (Portrait, Selfie, Full Body, Group, Food, Product, Object, Nature, Landscape, Architecture, Pet, Macro, Night, Document) each with tailored composition rule & angle coaching
- **Real-Time Improvement Feedback Loop** (`previousKey` + `previousErrorScore` tracking acknowledges improvements like "बेहतर! अब...")
- **Directional Lighting Analysis** (Low Light, Backlight, Harsh Overexposed Highlights, Strong Left/Right Side Light)
- **Live Photo Readiness Breakdown** (tap the `X/7` badge at top-left to inspect Composition, Lighting, Focus, Sharpness, Stability, Horizon)
- **Real Post-Capture JPEG Analysis** (`PostCaptureAnalyzer.kt` inspects the actual saved photo for blur, underexposure, and clipped highlights)
- **Voice Coach** (Hindi default + English, Mute, Replay button, adjustable speed `0.85x / 1.0x / 1.2x`)
- **Zero `INTERNET` permission** — 100% private on-device processing

## Honest Limitations / Partial Proxies
- **Background Clutter** uses an outer-margin edge-gradient density estimate (not semantic segmentation identifying exact background objects like poles or trash cans).
- **Document Mode** verifies 90° flat tilt + edge density (does not yet include 4-corner perspective warp/auto-crop).
- **Exact Distance in Meters / Optical Telephoto Lens Switching** requires calibrated depth/Camera2 multi-lens probing per phone vendor, so guidance uses relative prompts ("थोड़ा पास / थोड़ा पीछे").
- **Auto Scene Classification** (automatically naming food vs pet vs flower without picking a mode) requires an additional TFLite Image Labeler/VLM model.
