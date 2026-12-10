# Home Pet 2

Pet that stands on your real home screen icons (gravity, landing, jumping between icons).
Its look is loaded from a theme file.

## Theme file (.json) — coordinates are a 100x100 canvas, character faces RIGHT
Top level: name, size_dp, foot_y (y where feet touch the ground, usually 96), shapes[], face{}.
Shapes (drawn in order): 
  oval/rect: x,y,w,h,color (rect also r = corner radius)
  circle: cx,cy,r,color
  polygon: points [[x,y],...], color
  line: x1,y1,x2,y2,width,color
  optional "anim": "step_a" | "step_b" (leg swing while walking) | "wag" (swings side to side)
Face: eye_x, eye_y, eye_gap, eye_r, eye_color, mouth_y, mouth_w, mouth_color, cheek_color (optional)
Colors: "#RRGGBB" or "#AARRGGBB". See app/src/main/assets/default_theme.json and themes/robot.json.
In the app: "Choose theme file" -> pick your .json. Invalid files are rejected with a message.

## Icon vision
Turn on Home Pet in Settings > Accessibility. On Android 13+ with a sideloaded APK, if the switch is
greyed out: Settings > Apps > Home Pet > (⋮ menu) > "Allow restricted settings", then try again.

### How icons are found (icons/IconDetector.kt)
The pet stands on the icon's own rectangle, never on the label or the icon+label cell. Accessibility only, no screenshots.
Evidence order: image node (0.95) > non-text visual node (0.80) > cell minus a separately exposed label (0.60) >
combined icon+label node estimated from geometry (0.45-0.50, strictly gated). Label-only nodes and unpredictable layouts
are rejected, not guessed. Scans are event-driven + debounced (no polling); other apps' events are ignored.
Debug builds only: Settings > Developer > "Icon detection overlay" draws icon box (green/orange), top edge (cyan),
label (yellow) and rejects (red, with reason); `adb logcat -s MimoIcons` prints the same.

## Dynamic characters (ZIP packages)
Characters > Import character (.zip). Package layout:
  character.json, preview.png, animations/... (PNG sequences, PNG sprite sheets, Lottie .json — mix freely)
character.json (schemaVersion 1): character{id,name,description,preview,sizeDp,footY}, defaultAnimation (optional),
animations[] (any number, any ids), behaviorMappings{ON_IDLE,ON_TAP,ON_DRAG_START,ON_DRAG_END,ON_SCREEN_WAKE,ON_INTERACTION_COMPLETE}.
PNG animation: format "png", type "sequence" (frames[]) or "spritesheet" (sheet{file,frameWidth,frameHeight,rows,columns,frameCount}),
  fps, loop, speed, direction forward|reverse, ordering listed|natural.
Lottie animation: format "lottie", file, loop, speed.
Try samples/SampleBlob.zip. Run unit tests with: gradle testDebugUnitTest

## UI (Jetpack Compose, Material 3)
Bottom navigation: Home / Library / Settings (the editor opens from the Library). Theme: Settings > Appearance
(System / Light / Dark, saved). Design tokens live in ui/theme/MimoTheme.kt, shared widgets in ui/components.
English + Arabic (RTL) strings: res/values and res/values-ar.

## Character packages: discovery rules
The importer does not assume folder names or animation names.
1. The ZIP is extracted safely, then every .json (any depth, any name; character.json / manifest.json / config.json are tried first)
   is checked for an "animations" section. Lottie files are ignored automatically.
2. Asset paths are resolved relative to the config's folder, then each parent folder up to the ZIP root.
3. Two schemas are understood:
   - native: { schemaVersion, character{...}, animations: [ ... ] }
   - sprite-sheet: { schema_version "1.x", character_id, display_name, preview_image, master_reference, default_animation,
     animations: { "<any key>": { id?, sprite_sheet, frame_width, frame_height, frame_count, fps, loop, [rows, columns, speed, direction] } } }
     (an animation may instead give "frames": [...] or "lottie": "file.json")
   Sheet rows/columns are derived from the image size unless given.
4. Broken animations in the sprite-sheet schema are skipped with a note (shown after import); structural problems
   (bad JSON, unsupported schema_version, duplicate ids, unsafe paths, no config) reject the package with a message.
5. If default_animation is missing/invalid, the animation whose id sorts first (case-insensitive) becomes the default.
6. The parsed result is stored as character.json inside the character folder (original kept as character.source.json when replaced).

## Keyboard interaction
When a keyboard opens in any app, the pet hops onto the keyboard's top edge and stays there; when it closes the pet hops
back to where it was. Needs the same Accessibility service as icon vision (no extra permission; the service config now
also lists `typeWindowsChanged` + `flagRetrieveInteractiveWindows`, so toggle the service off/on once if the keyboard is
ignored right after updating).
- Primary source (keyboard/KeyboardTracker.kt): the `TYPE_INPUT_METHOD` accessibility window and its screen bounds, any
  keyboard app. Event-driven and debounced; one confirmation re-check after a change; no polling, no screenshots, no text read.
- Rules (keyboard/KeyboardGeometry.kt, unit-tested): non-empty, on screen, plausible size, not full-screen, docked
  keyboards must sit at the bottom. Floating keyboards use their own bounds. Doubtful bounds keep the previous platform.
- Fallback (keyboard/InsetsKeyboardReporter.kt): IME insets of a Mimo Activity, only when the window bottom equals the display bottom.
- Not supported: split keyboards (the IME window still spans the full width, so the gap cannot be detected) are treated
  as one platform; keyboards that expose no accessibility window and no usable bounds are ignored.

## Release APK / updating without uninstalling
`.github/workflows/release.yml` builds `Mimo-release.apk` with a persistent key from GitHub Secrets and verifies
applicationId, versionCode, signature and certificate fingerprint. Android only installs an APK as an update when the
applicationId matches, the versionCode is higher, AND the signing certificate is identical.
Secrets: ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD.
Variables (recommended): EXPECTED_CERT_SHA256, LAST_RELEASED_VERSION_CODE.
Create a key once (never commit it):
    keytool -genkeypair -v -keystore mimo-release.jks -alias mimo -keyalg RSA -keysize 2048 -validity 10000
    base64 -w0 mimo-release.jks      # paste the output into ANDROID_KEYSTORE_BASE64
Keep a private backup of the .jks and its passwords: if it is lost, no future APK can update installed copies.
Debug builds (build.yml) are signed with a throw-away key generated on each CI run, so they can never update each other.
