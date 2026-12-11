# Desk Buddy

Desk Buddy puts a digital entity on your home screen. It can land on icons and move between them.
Its built-in entity's look is loaded from a theme file.

## Theme file (.json) — coordinates are a 100x100 canvas, entity faces RIGHT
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
Turn on Desk Buddy in Settings > Accessibility. On Android 13+ with a sideloaded APK, if the switch is
greyed out: Settings > Apps > Desk Buddy > (⋮ menu) > "Allow restricted settings", then try again.

### How icons are found (icons/IconDetector.kt)
The entity stands on the icon's own rectangle, never on the label or the icon+label cell. Accessibility only, no screenshots.
Evidence order: image node (0.95) > non-text visual node (0.80) > cell minus a separately exposed label (0.60) >
combined icon+label node estimated from geometry (0.45-0.50, strictly gated). Label-only nodes and unpredictable layouts
are rejected, not guessed. Scans are event-driven + debounced (no polling); other apps' events are ignored.
Debug builds only: Settings > Developer > "Icon detection overlay" draws icon box (green/orange), top edge (cyan),
label (yellow) and rejects (red, with reason); `adb logcat -s MimoIcons` prints the same.

## Entities (ZIP packages)
Entity Library > Import (.zip). Package layout:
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

## Entity packages: discovery rules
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
6. The parsed result is stored as character.json inside the entity folder (original kept as character.source.json when replaced).

## Shake reactions & music companion (feature/)
Settings > Reactions. Both features are optional per entity: an entity without the animations below keeps working unchanged.

Optional animation ids (exact id, or map your own ids in character.json with `"featureMappings": {"shake_dizzy": "my_dizzy_anim"}`):
  shake_surprised, shake_stumble, shake_dizzy, shake_balance, shake_recover
  music_listen, music_head_bob, music_dance, music_slow_dance, music_excited, music_stop
Missing ids fall back to the closest available one (e.g. shake_stumble -> shake_dizzy -> shake_surprised, then a keyword match on
animation id/name), then to the entity's ON_TAP animation (shake only), then to plain idle. music_stop has no substitute.

Shake: accelerometer (no permission) on a background thread, only while the overlay runs, the screen is on and the feature is enabled.
Music: MediaSessionManager callbacks (no polling). Needs "Notification access" for Desk Buddy (the Settings screen explains and opens the page);
Desk Buddy reads playback state only, never audio, titles or notifications. Priority: touch > shake > music > movement > random idle.
