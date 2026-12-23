# AI Smart Camera Coach (Android — GitHub Actions Ready)

Bina Android Studio ke seedha **GitHub Actions** se `.apk` build karne ke liye ready Kotlin + CameraX + ML Kit project.

## GitHub Se APK Kaise Banayein (Step-by-Step)
1. **ZIP Extract karein**: Apne PC/Phone par `AI_Smart_Camera_Coach_GitHub_Ready.zip` ko extract karein.
   - Dhyan dein: GitHub par **`.github/workflows/build.yml`** file zaroor upload honi chahiye! (Hidden folder `.github` ko show karke check kar lein.)
2. **New Repository banayein**: GitHub.com par login karein → **New repository** → naam rakhein `ai-smart-camera-coach` → **Create repository**.
3. **Files Upload karein**:
   - **Upload files** click karein aur `AISmartCameraCoach` folder ke **andar ki saari files aur folders** (including `.github`, `app`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`) upload karein.
   - Commit branch **`main`** rakhein → **Commit changes** dabayein.
   *(Tip: Agar browser upload `.github` hidden folder skip kar de, to repo mein **Add file → Create new file** click karke filename `.github/workflows/build.yml` type karein aur uska content paste karke commit kar dein.)*
4. **APK Download karein**:
   - Repository ke **Actions** tab mein jayein.
   - **Build Android APK** workflow apne-aap chal jayega (lagbhag 2–4 minute lagenge).
   - Green tick ✅ aane ke baad us run par click karein → neeche **Artifacts** section se **`AI-Smart-Camera-Coach-debug-apk`** download karein.
   - Downloaded ZIP ko extract karein — andar **`app-debug.apk`** mil jayega. Ise Android phone par bhej kar install karein!

## Tech Stack (100% On-Device)
- Kotlin 2.0.21 + Jetpack Compose + Material 3
- CameraX 1.4.0 (`Preview`, `ImageAnalysis`, `ImageCapture`)
- Google ML Kit: Face Detection, Pose Detection, Object Detection
- Pure-Kotlin Y-plane ImageQualityAnalyzer (low light, backlight, sharpness/blur, document edge score)
- Hardware Sensors (`TYPE_ROTATION_VECTOR` / `TYPE_ACCELEROMETER`) for level & stability
- Hindi & English TextToSpeech Voice Coach
- No `INTERNET` permission (100% on-device privacy)
