# HYBRID PLAYER — SURGICAL FEATURE-LOCK MAP (OPTION #1 ACTIVE)

> **Purpose:** Keep every existing Hybrid Player feature 100% intact whenever any new feature or fix is requested.
> Only modify the exact target module(s) requested by the user — never refactor, rename, or alter unrelated modules.

## 1. Golden Surgical Rules
1. **Single-Target Scope:** When the user asks to add or change feature `X`, edit ONLY the file(s)/section(s) for `X`.
2. **Zero Side-Effects on Existing Code:** Do NOT remove, rewrite, or restyle existing screens, buttons, dialogs, gestures, services, or animations outside the requested target.
3. **Keystore, Package & CI Protected:** Never touch `applicationId`, `debug.keystore`, `debug.keystore.base64`, `signingConfigs`, or `metadata.json`. `.github/workflows/build-apk.yml` automatically enforces the Feature-Lock Guard (`CoreFeatureRegressionGuardTest`) before building any APK.
4. **Built-In Performance & Battery Guard Always Active:** Keep `HybridPerformanceGuard` automatic eco optimizations active and keep heavy file/bitmap work off the main UI thread.
5. **100% Original Branding:** Only `"Hybrid Player"` branding across UI and notifications.

## 2. Frozen Feature-to-Module Isolation Map

| # | Locked Feature | Isolated Module(s) | Protected Guarantees |
|---|----------------|--------------------|----------------------|
| 1 | **Video Player & 25+ Pro Tools** | `ui/components/VideoPlayerView.kt`, `ui/video/VisualVideoControlsStrip.kt`, `helpers/VideoGestureHelper.kt`, `helpers/VideoPlaybackRecoveryPolicy.kt`, `helpers/PlayerGestureHelper.kt`, `helpers/HybridPipHelper.kt` | Immersive Sticky System Bars (Back/Home/Recent hidden in player & lock), 10s control timeout, smoked-glass center controls + sleek SeekBar, non-overlapping top HUD buttons, unified-theme full-width Studio Tools, Small/Medium/Large PiP sizing with zero black bars, compact bottom strip strictly scroll-locked so control scrolling never seeks video |
| 2 | **Video Section & 3-Dot Precision** | `ui/screens/VideoSectionScreen.kt` | 3-dot `MoreVert` & checkbox never trigger accidental playback; direct Recycle Bin (30-Day Safe) & Permanent Delete inside 3-dot menu |
| 3 | **Audio Library & Music Player** | `ui/screens/AudioLibraryScreen.kt`, `ui/screens/MusicPlayerScreen.kt`, `ui/components/MusicVisualizerView.kt` | Clean header, tap-to-play inline so 3D Mascot dances live, mini-player/re-tap opens Full Music Player, Speed/Pitch, EQ, Queue |
| 4 | **Lock-Screen & Notification Studio** | `helpers/MediaNotificationHelper.kt`, `helpers/NotificationStyleStudio.kt`, `ui/screens/NotificationStyleStudioScreen.kt`, `AndroidManifest.xml` | 5-button layout (Left/Shuffle, Prev, Play/Pause, Next, Right/Repeat), live lock-screen Play/Pause/Next/Prev controls, `AudioService` wake handling |
| 5 | **50 Hz Shake / Pocket Sensor** | `helpers/ShakeDetectorEngine.kt`, `viewmodel/PlayerViewModel.kt` (`onSensorChanged`), `MusicPlayerScreen.kt`, `MeToolkitScreen.kt` | 3 simple modes: **Low** (`3x` firm shakes, `16.0 m/s²`), **Normal** (`2x` balanced, `11.5 m/s²`), **High** (`2x` light, `8.8 m/s²`); 50 Hz-safe hysteresis + engine-buzz guard; Vault Panic Lock |
| 6 | **3D Plush Mascot ("Gudda") Companion** | `helpers/MascotCompanionHelper.kt`, `helpers/RealPlushMascotRenderer.kt`, `helpers/MascotStateMachine.kt` | 20 3D mascots, clean dance stage without top/bottom underlines, hold-to-open Mascot Studio, Namaste, Flower Petal Shower, Turbo Boost, Disco Laser |
| 7 | **Background Video-to-Audio Studio** | `MainActivity.kt` (mini bar & studio sheet), `viewmodel/PlayerViewModel.kt` | Headphone handoff from exact ms, Convert to MP3 (`ToolkitModulesHelper.kt`), Queue, 3-Dot Pro Menu, working close `(X)` |
| 8 | **Status Reels & Download/Repost** | `ui/screens/AudioLibraryScreen.kt` / `VideoSectionScreen.kt` / `helpers/ToolkitModulesHelper.kt` | Vertical swipe Reels, Double-Tap Heart Burst, Single-Tap Play/Pause, Full HD View, Spinning Vinyl Disc, WhatsApp/Business filter, Save/Repost/Share |
| 9 | **Me Section, Simple Mode & Vault/Share/Cleaner** | `ui/screens/MeToolkitScreen.kt`, `ui/screens/PrivateFolder*.kt`, `ui/screens/SyncMusicPartyScreen.kt`, `helpers/WifiDirectTransferEngine.kt`, `helpers/HybridCleanerHubHelper.kt`, `helpers/PermanentDeleteHelper.kt`, `helpers/SecurityAndLyricsHelper.kt` | Built-in Eco mode, Simple Mode 1-tap toggle, Private Vault PIN/Panic Lock, Offline Share Hub, Cleaner & 30-Day Recycle Bin |
| 10 | **Shared State & GitHub CI Feature-Lock Guard** | `viewmodel/PlayerViewModel.kt`, `src/test/java/com/example/CoreFeatureRegressionGuardTest.kt`, `.github/workflows/build-apk.yml` | Only edit the specific ViewModel method/state needed; verify `compile_applet` + targeted tests locally and automatically in GitHub Actions before APK packaging |
