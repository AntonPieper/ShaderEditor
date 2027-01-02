# Examples

Status: accepted on 2026-11-11. This is the design for the bundled examples and the include library. The work is track X of the plan.

## Recommendation

Do not overhaul everything at once, and do not write one shader per uniform. Rebuild the set around one rule: **an example maps one group of inputs to a picture through a mapping a person can check by looking** (tilt left, the ball rolls left). Such an example teaches and also serves as a device check, so one set does both jobs.

Grow the set from 12 to about 20 now, as single-file shaders that work for today's database shaders and stay valid unchanged in project mode. Add four multi-file examples and a small include library when project mode can load them. The set has no cap; what it takes to be in it is in section 5. The examples' `README.md` lists them under six headings (First steps, Wallpapers, Touch & tilt, Patterns, 3D, Simulations), so that whoever looks for a wallpaper does not scroll past everything else; the drawer shows the folder like any other, names as files are named, with their ending. In project mode, ship the examples as one read-only project inside the APK that the user opens in place and keeps with **Save a copy**; this needs no new copy or update rules.

## 1. What examples are for

| Job | Today | Where it belongs |
| --- | --- | --- |
| Say what a uniform means | Done by the Add Uniform list, which shows name, type and description, and soon by completion (E14) | The uniform table. Not a shader per uniform. |
| Show how to turn a raw value into something usable | Almost absent. `sample_battery` draws `step(uv.x, battery)`; `sample_gravity` uses `9.80665 / abs(gravity - 4.90332)`, which nobody can reuse | **Bundled examples.** This is the gap the owner describes. |
| Teach a technique (feedback, textures, includes, passes) | Three Conway variants, two texture samples | Bundled examples |
| Be a starting point | Works: loading inserts an editable copy | Bundled examples. No template gallery: an example you own is the template. Keep the single new-shader template. |
| Show off | Weak | The web site (`docs-site/`, which has video). In the app, a few examples good enough to set as wallpaper unchanged. |
| Check that the app works | Only for what samples use: 11 of 39 builtin names (34 table entries plus `cameraBack`, `cameraFront`, `cameraAddent`, `cameraOrientation`, `backbuffer`). 28 have no sample, and there is no cubemap sample although rule 8 of the plan asks for one in every rendering check. | Bundled examples for by-eye checks. Deterministic pixel fixtures stay in tests and in `docs/project-mode/examples/`, which should not be shipped: they are minimal on purpose. |

**Raw display.** It has one real use: finding out what a value reads on this phone. One example serves it (Meters, below), written so that any uniform can be swapped in. Every other input example shows three visible steps: read the uniform, shape it (units to a 0..1 signal, clamp, smooth, the value when the sensor is missing), draw. The second step is the lesson.

**Kitchen sinks.** A shader that reads everything is the wrong kind. The unmerged branch `origin/feat/uniform-showcase-shaders` shows why: its Sensorium declares 22 uniforms in 245 lines and mixes them into terms like `rot(gyroscope.z * 0.14 + magnetic.z * 0.012)`. A reader cannot learn what `magnetic` does from it and a tester cannot tell whether it works. Loading it starts every sensor and asks for notification access, because the notification source requests the permission when it starts. Do not merge that branch; its ideas (time-of-day skyline, front camera) are reused below. The right kitchen sink combines techniques with a purpose: a complete wallpaper. The set has one now and one multi-file one later.

**Coverage.** "Every builtin uniform and every project feature appears in some example" is worth having, as a tested property of the set and not as a design principle for single shaders. One JVM test asserts that each table name is declared by at least one bundled example, with an exemption list that needs a reason per entry. Two uniforms are hard to show legibly on their own (`rotationVector`, `inclinationMatrix`); they get an alternative code path behind a `#define` or an exemption. Formats of floats stay out where 8 bits do: a device without float targets refuses them. `Shoal` needs them, because a place that moves slowly stands still in fewer bits, and so does every sound.

## 2. Structure

**What the user sees.** Menu, **Load sample** (rename to Examples), one scrolling list as today: thumbnail, title, one line. New: section headings, and learning order instead of alphabetical order. The examples' `README.md` has six, and the files lie in a folder each; the drawer shows one line of words over all of them instead (NAVIGATION 6.2.2):

1. **First steps**: coordinates, time, touch, a texture, a graph, GLSL ES 3.00.
2. **Wallpapers**: finished pieces, each cheap in its own way.
3. **Touch & tilt**: one example per source group, and what is built on them. Examples that need a permission say so in their line and are the only ones that read those uniforms.
4. **Patterns**: a swirl, blobs, a fractal.
5. **3D**: the sky all around, a box behind the glass, ray marched solids.
6. **Simulations**: feedback and rules that run on the picture itself.

The classic "Load sample" list keeps its own headings.

No tabs or difficulty levels; a list of this length does not need them. The drawer's search finds examples by tags: each `main.frag` has one line of `#words` in a doc comment (NAVIGATION 6.7.1), which adds to what its code says, the six folders' names go on being found, and an older link or place in one still leads there. The description line is written as "do this, see that" ("Tilt the phone; the ball rolls downhill"), so it is also the instruction for a by-eye check.

**Today (database shaders).** Unchanged: a tap inserts a copy. Its known flaw, that browsing five samples leaves five shaders in the list, is not worth fixing in code that project mode replaces.

**Project mode.** The examples are one project tree in the APK, shaped like the user's library folder:

```text
examples/
  README.md
  Touch & tilt/Tilt/main.frag
  Patterns/Blobs/main.frag     #include <sdf/sdf.glsl>
  Patterns/Blobs/lib/sdf/      sdf.glsl, LICENSE: a copy of the library
  Patterns/Blobs/shader-project.json
  Wallpapers/Ink/main.frag     passes, includes
  Wallpapers/Ink/textures/noise.png
libraries/
  sdf/                         sdf.glsl, LICENSE, shader-project.json
```

The six folders are `Wallpapers`, `Touch & tilt`, `First steps`, `Patterns`, `3D` and `Simulations`. Each example is a folder with a `main.frag` (and its passes), also one of a single file. It is a whole project: the libraries it uses lie in its own `lib/`, named in its own manifest, and the pictures it reads in its own `textures/`, so nothing in it reaches above its folder. A README orders each level (NAVIGATION 6.7): the root's lists the six folders, each with a line; a subject's lists its examples, in the order and with the lines the examples have always had, under no heading. A shader's subject is the name of its folder.

The names follow SPEC 2.1: a shader that runs, and every pass, is `*.frag`; code that is included is `*.glsl`. A reader can tell from a listing what to tap and what is a library, although nothing depends on the names.

A tap opens the example in place from a read-only store and runs it. UX 5 already defines the rest: on read-only storage the user keeps editing locally and is offered Save a copy, which copies the running shader and its dependencies. Nothing is written until the user wants to keep something, edits belong to the copy, and an app update replaces the bundled tree without touching any copy. There is no example versioning and no update prompt.

Built (X10): the first edit of an example says that it is read-only and offers Save a copy; Save is not offered there. Save a copy goes to the library without asking where, and takes along the folder of a `main.frag`, wherever it lies, under its own name (`Wallpapers/Ink/main.frag` becomes `Ink/main.frag`, then `Ink 2/main.frag`); when nothing else of that folder is copied it becomes one file named for the folder (`Horizon.frag`, `Horizon 2.frag`). The folder goes as it is, its `lib/`, manifest and `textures/` with it, so no line changes and the copy shares no file with another. The example then forgets the edits that went into the copy, and the copy opens and runs at the quality and the frame rate limit the example ran at, kept for it in the library. The tree lies in the debug source set while only debug builds have project mode; release builds keep their examples as raw resources.

The rejected alternative is copying on tap into the open folder with a shared `lib/`. It needs a rule for a `lib/sdf.glsl` that already exists and differs, and an example loaded after an app update can then fail to compile against the user's older copy.

## 3. A shared include library

Yes, small, and only from the point where includes exist (Gate A). It answers the request in upstream issue 191 for bundled 2D and 3D SDF functions, and DECISIONS (Reusing code across shaders) fixes the model: a library is a project, and who uses it has a copy.

**Built** (SPEC 8.1, 2026-12-23): eighteen libraries, `shadereditor/noise` and so on, each a folder with its files, `LICENSE` and manifest in the assets' `libraries/`, beside the examples' tree and not in it: the drawer does not show them, and nothing reads them until Add to shader offers them. Each example that uses one has a copy in its own `lib/noise/` (without the manifest), names it in its manifest as `shadereditor/noise@1` and says `#include <noise/noise.glsl>`. The copies, and those of a picture, are duplicates on purpose; a test holds them equal. A change to a library is made in `libraries/` and copied to the examples. Each function a user calls has a doc comment (`///`, EDITOR 4.3), with `@param` only where the name does not say it.

**Their sentences** (2026-12-27): `libraries/README.md` and `README.<language>.md` give each library one line, what one can do with it, read as the examples' are. They lie beside the libraries' folders, so none is copied into a shader. The list of Add to shader shows the reader's and searches the English one too; the library's sheet begins with the reader's line and goes on with what its comment says after its first sentence, in English. `BundledLibraryLinesTest` holds that each has a line in every language.

**Demos** (2026-12-26): one sees what a library does before adding it. Each bundled library has a project `library-demos/<name>/` in the assets, whose `lib/<name>/` is the library; it lies beside `libraries/`, so that none of it is copied with one. `fft` and `spectrum` run the `main.frag` of their own folder instead, and have only their picture there. A published library brings its own `main.frag`. Add to shader shows the picture, and its sheet runs the demo, read only and stopped with the sheet. The picture stays where the demo does not build, is too slow, has a sound, or asks for the camera, the microphone or notifications: nobody is asked for anything, and looking makes no noise. The pictures of the bundled ones, 360 x 240, are drawn by the site's build and are drawn again when a demo or its library changes what it shows.

Rules that keep it from becoming a dumping ground:

- **Each has a version**, in `BundledVersions`, with the hashes of the files it has had: a change to a library adds them, under a new number where the code changed (a test asks for it). A copy says its number (`shadereditor/noise@2`), and **Look for an update** in its folder brings the app's files, without the network, names what the user changed, and has Undo. Never back to an older number.
- **Every function is called by a bundled example**, but those of `was`. This bounds the size and means every function has been seen running on a device. A 3D SDF file arrives together with an example that needs it. A library may have a small demo of its own in `main.frag`, which Add library does not copy and which counts as an example. A ready pass is built by a test.
- `sdf.glsl` (2D shapes, smooth union), `noise.glsl` (hash, value noise, fbm), `color.glsl` (palette), `digits.glsl` (numbers as distances to strokes), `pack.glsl` (a number in two 8-bit channels, for the simulations and the passes that remember), `text.glsl` with `read.glsl` (letters of a file read as text, SPEC 4, with a font picture), and three that take on what is possible but tedious (2026-12-26): `march` (solids from a distance function: ray, hit, normal, shadow, occlusion), `drag` (a value a finger drags, that stays and coasts) and `glow` (bloom). Four more bring a pass of their own with their include (SPEC 8, 2026-12-26): `look` (2027-01-01: `looked(p)` for `p`, counted from the middle of the screen with 1 for its shorter side, so that a turned phone shows the same place; and one finger moves the picture, two zoom), `touch` (the fingers: place, speed, taps, swipes, and since version 4 the last lift of each number, which another finger or a pass drawn less often cannot miss), `sense` (`attitude`: how the phone lies, out of gyroscope, accelerometer and compass; `turn`: compass angles and inclination of it) and `was`, the old touch names for a shader that still reads them, which no example does. `sky` (2027-01-01) says where the sun and the moon stand, how the moon is lit and when the sun rises and sets; being pure, it is handed `date`, `utcOffset` and `location`. `buttons` (2027-01-01) says of a button the shader paints itself whether it is held or was tapped, and whether a finger began on it and so is not for the picture; it reads the fingers of `touch`, draws nothing and keeps clear of `coveredEdges`. `photo` (2027-01-01) has a photo fill any screen in its own shape, with what matters in sight, whole or in layers that shift without showing an edge; it counts places from 0 to 1 from the lower left, as `texture2D` does. What an include file holds is one job, short enough to read.
- **The file `<name>.glsl` is pure** but for the input it brings: no other uniforms, no `precision`, no `#version`, no other host directives. It may read a sampler it is given, through a macro that names `texture2D` in GLSL ES 1.00 and `texture` in 3.00 (`dragged`, `glowOf`). The code of a pass of the library's own (`dragging.glsl`, `glowing.glsl`) may declare uniforms, says so at its head, and a ready pass (`drag.frag`) is a file of the library one input line reads. Since version 2 `drag.glsl` brings `drag.frag` along and has `dragged()`, and `read.glsl` reads a pass of one's own, so that a pass that includes it does not bring a second one (2026-12-26). `spectrum` does the same since version 3: `spectrum.glsl` brings `notes.frag` and `beat.frag` and has `noteAt()` and `beatNow()`, and since version 5 `playback.glsl` and `sound.glsl` do so for the other two sources; its passes, and a shader that reads one of them by a line of its own, include `tones.glsl`. Where there is no ready pass, as for `glow`, the comment on the include says what to write. It works without `highp` in the fragment shader, but for `sky`, whose days and angles need it, and the random numbers of `noise`, of which 16 bits leave a handful. `text` needs no macro: a text is read as whole numbers, which only GLSL ES 3.00 has, so there is one way to sample.
- **What only GLSL ES 3.00 can do is written for it alone** (`fft` and `spectrum`, 2026-12-26): their passes are `#version 300 es`, which a shader of either version can read, and their `.glsl` may `texelFetch` what it is handed. A library that needs another has that one's copy in its own `lib/`. Such a `.glsl` holds its code in `#if __VERSION__ >= 300`, inside its include guard, and the first paragraph of its comment says so: with its default ticks every library builds in a new shader, which is GLSL ES 1.00 (a test adds each).
- **Each source of sound has its own names** (Anton, 2026-12-31: "Es sind zwei uniforms, nicht eine"; it replaces the control `LISTEN_TO`, which made two sources one): in `spectrum`, `spectrum.glsl` is the microphone (`noteAt()`, `beatNow()`, `notes.frag`, `beat.frag`), `playback.glsl` what the phone plays (`playbackNoteAt()`, `playbackBeatNow()`, `notes-playback.frag`, `beat-playback.frag`), `sound.glsl` what the shader itself plays (`soundNoteAt()` and so on, `-sound`). The words are the engine's, `playbackSamples` and `soundSamples`. A shader includes one, two or all three, and only what it includes is opened. The passes hold the source and nothing else, `tones.glsl` reckons for all. The sheet of an update from an older version says that the old names hear the microphone and which to write for the phone.
- Include guards, since `#pragma once` is unsupported. Conventional names (`sdCircle`, `hash21`, `fbm`) without an app prefix, so pasted code reads the same.
- Functions are added, not changed. A copy in a user's folder changes only when the user takes a newer version.
- Each file header states origin and licence. Contributions are welcome under the first rule.

Built (X11): the three files and Blobs, which calls every function in them.

Most examples keep their helpers inline. On a phone, the function the learner wants to read should be on the same screen; only composition examples include the library.

## 4. The set

Status: K keep, R rework, N new, X remove. Lengths are targets. The row numbers are those of the first design, so the gaps are examples that live in `AntonPieper/pocket-shaders` instead of the app.

| # | Section | Title | Teaches | Exercises | Status and reason |
| --- | --- | --- | --- | --- | --- |
| 1 | Start | Shapes | Pixel to centered, aspect-correct coordinates; a circle by distance; a soft edge | `resolution`, `time`, `mouse` | R, replaces Circles, whose rings alias and teach nothing reusable |
| 2 | Start | Loop | Animation that never drifts: `ftime` with `FTIME_PERIOD`, `second` + `subsecond` | `ftime`, `second`, `subsecond`, `frame`, `startRandom` | N. Answers a FAQ entry (`time` loses accuracy) |
| 3 | Start | Touch | A ring around every finger, and the dots around it grow; calm waves without one | library `touch` | R, since 2026-12-26 |
| 4 | Start | Texture | Sampling an image; later wrap, filter and mipmap options | library texture; `se input` options, `mipmap` | K now, R after Gate A |
| 5 | Inputs | Tilt | m/s² to a tilt vector; a ball rolls downhill; a shake kicks it | library `sense`, `linear` | R, replaces Gravity |
| 6 | Inputs | Compass | A heading from the orientation angles; field strength and dip | library `sense`, `screenTurn`, `magnetic` | R, replaces Orientation |
| 7 | Inputs | Shadow box | A box behind the glass; a tilt, measured from how the phone was lately held, moves the eye | `rotationMatrix`, `timeDelta`, `self frame=previous` | N, replaces Window, which showed the ground to whoever held the phone to read |
| 8 | Inputs | Meters | The raw-display example: three bars with unit-to-range mapping; swap in any uniform | `light`, `pressure`, `proximity` | N |
| 9 | Inputs | Battery | Charge as a fill level; animates while charging | `battery`, `powerConnected` | R |
| 10 | Inputs | Clock | Angles from time of day; date marks; dark palette at night | `daytime`, `date`, `nightMode` | N |
| 11 | Inputs | Sound | A ring that follows loudness, with smoothing (microphone permission) | `micAmplitude`, `mediaVolume` | N |
| 12 | Inputs | Notifications | A dot per notification, a pulse for a new one; handles the NaN "none yet" value (notification access) | `notificationCount`, `lastNotificationTime` | N |
| 13 | Inputs | Camera | Getting the camera image upright; the orientation maths is the lesson (camera permission) | `cameraBack`, `cameraAddent`, `cameraOrientation` | K; fix the description, which still mentions Ice Cream Sandwich |
| 14 | Inputs | Mirror | A filter on the front camera | `cameraFront` | N. A separate shader because both cameras cannot be open together |
| 15 | Techniques | Trails | Feedback as previous × decay + new: finger painting that fades | `self frame=previous filter=linear`, `touch` | N. The most reusable feedback idiom |
| 16 | Techniques | Game of Life | State in its own last picture at low resolution | `self frame=previous`, `se pass scale` | K |
| 17 | Techniques | Electric Fade | Starting feedback from an image; sparks that burn out and leave a glow | `se output initial`, `se pass scale`, `fps`; `self frame=previous` | R |
| 18 | Techniques | Swirl | Distorting texture coordinates by a drag | texture, `touch`, `touchStart` | R, small |
| 19 | Techniques | GLES 3 | Something 3.00 only: integer hash, `textureSize` | `#version 300 es` | R. Today it is the default shader with a version line and the default thumbnail |
| 20 | Wallpapers | Horizon | A complete, cheap wallpaper: sky by time of day, layers that shift with the home screen | `offset`, `daytime`, `nightMode`, `se pass present` later | N |
| — | — | Cloudy Conway | — | — | X. Third variant of the same automaton; 67 lines that differ from Electric Fade in channel order |
| 21 | Techniques | Blobs | Composing shapes and colour from the library | `#include`, the libraries `sdf` and `color` | N, after Gate A |
| 22 | Techniques | Skybox | The sky all around, read from a cubemap; the look is lifted by 45 degrees, so a phone held to read shows the horizon | `samplerCube` strip, `rotationMatrix` | N, after Gate A. Needs a generated, original strip image |
| 23 | Techniques | Bloom | Bright parts out, blur small, add back | shader input, `se pass scale`, `filter=linear` | N, after Gate B |
| 24 | Wallpapers | Ink | The technique kitchen sink: a simulation pass with history and a display pass | `frame=previous`, `initial` from a shader, `#include`, a texture, `touch`, `gravity` | N, after Gate B |
| 25 | Wallpapers | Rain | A lens is a second look at another pass; what is wiped is remembered in alpha | shader inputs, `scale`, `fps`, `frame=previous`, `pointers` | N |
| 31 | Wallpapers | Night city | A picture from the clock alone; a hash that gives each window its own evening | `daytime`, `offset` | N |
| 32 | Wallpapers | Silk | A soft picture at an eighth of the size, coloured and dithered at full size | `time`, `se pass scale`, `filter=linear` | N |
| 33 | Wallpapers | Contours | Lines equally thin on any slope, from an analytic gradient | `time` | N |
| 34 | Touch & tilt | Zen garden | A state worth keeping, which the app keeps; light from slopes, not heights | `keep=yes`, `pictureResolution`, `orientation`, `format=rg8` | N |
| 35 | 3D | Planet | An expensive map drawn once, a cheap picture of it in every frame; sliders for its climate | `se control`, `mipmap` of a pass | N |
| 36 | Simulations | Shoal | A thousand fish that feel each other through a coarse map, drawn by a vertex shader | `se draw` with `points` and `triangle_strip`, `copies`, `blend`, two outputs, `format=` | N |
| 37 | Touch & tilt | Harp | A sound with a memory, and a picture that listens to it for one note a string | `se sound`, `input sound`, `soundPosition`, `soundRate`, `pointers` | N |
| 38 | Touch & tilt | Tunnel | A flight through the last seconds of sound; a drum is a ring, a held note a rail (what the phone plays; microphone permission) | `spectrum` on what the phone plays, `text` for silence, `scale` | N |
| 39 | Touch & tilt | Spectrogram | A picture of sound one can read, in hertz, seconds and piano keys (the microphone; microphone permission) | `spectrum`, `digits`, a pass drawn once | N |

Built: Blobs (X11); Skybox, whose strip `3D/Skybox/textures/sky.png` is drawn by `tools/examples/sky.py`, and Texture's floor in perspective with `filter`, `mipmap` and `wrap` (X12). Texture keeps its list picture and line, which release builds share. Bloom (X13): three passes in `Bloom/` (lanterns over a lake, `glow.frag` of the library `glow`, three runs at `scale=0.0625` for what is bright, blur along x and along y, and the composite); the small pictures hold square roots, because 8 bits are coarse in the dark; every target is `rgba8`, so it runs the same on every device, and the threshold lies below 1 because a pixel cannot be brighter. Game of Life and Ink (X14): `Game of Life/` keeps the board in `life.frag` at `scale=0.125`, the one place the cell size is written, which reads its own previous frame and starts from `seed.frag` (drawn at full size and stretched over the board), and `main.frag` draws it large with cell borders, the board's size read with `textureSize`; `Ink/` works out a curl-noise flow, with `gravity` in it, in `flow.frag` at `scale=0.0625`, moves ink along it in `ink.frag` at `scale=0.5`, starts from `seed.frag` and is laid on paper grain from `textures/noise.png` by `main.frag`. Colour and amount are kept apart, the amount in alpha: faded together, the weakest channel dies first and every ink ends in pure red or blue. In 8 bits a fade of a fraction per frame rounds back to the same value, so Ink fades one step in every fourth of its 30 frames a second. Game of Life keeps its list picture, which release builds share.

Simulations, each in a folder under Simulations, with `rgba8` targets and a pace from `fps=`: `Sand/` (a Margolus block rule in one pass with `steps=8`, eight steps a frame, so grains are never lost or doubled; the blocks go through all four places, because with two of them half of the grains can never slide to one side and sand stands in needles; `gravity`).

Living wallpaper, row 25: `Rain` (a misted window over blurred city lights; a lens pass bends the lights and drops clear a trail, remembered in alpha). What never moves is painted once and kept. It costs at most half of what Horizon costs at 60 pictures a second, measured on a Mac's GPU.

Quiet wallpapers, rows 31 to 33, each saving in its own way: `Night city` (every window has its own evening from `daytime`; three rows of houses shift with `offset`, drawn front to back and stopping at the first house that hides the rest), `Silk` (soft folds from a pass at 1/8 size, three palettes by one number) and `Contours` (height lines equally thin on any slope, from the analytic gradient of the noise). Against Horizon at 60 pictures a second, measured on a Mac's GPU, they cost 0.03 (Silk) to 0.83 (Night city).

All six wallpapers, `Sand`, `Bloom`, `Electric Fade`, `Shoal` and `Zen garden` have controls (SPEC 3.3), as have `Planet` and the three that play with sound, so a newcomer meets Adjust: a few each, on what is seen at once (but for `Horizon`'s sunset colour, which Adjust's Hour shows), in ranges where the picture stays good and the work bounded. Left alone, each draws what the constants alone drew.

Rows 34 to 37 (2026-12-25) show what the format learned since: a state that is kept, sound, vertex shaders, several outputs. Arm's compiler counts for a Mali-G68, on the longest path of the pass that fills the screen, 25 cycles a pixel (Zen garden), 14 (Harp), 9 (Planet) and 18 (Shoal), and no pass spills. Planet's map costs 179 at 2048 x 1024, once.

`Still life` and `Planet` take their hand from `drag`, `Still life` its solids, light and shadow from `march`.

Tools and techniques the set lacked, beyond the table: `Plot` (the graph of the function at the top of the file) under First steps, `Still life` (ray marching) under 3D and `Julia` under Patterns. They bring `digits.glsl` to the library, numbers as distances to strokes; their passes of one to three pixels (`size=`) keep a mean or a zoom from frame to frame in `pack.glsl`.

Where the other twelve live: `AntonPieper/pocket-shaders`. They were made to be looked at, or are a tool of their own. The app keeps what teaches one thing, and six wallpapers for the first day without a network.

Rows 1 to 20 declare all 39 builtin names. No example shows yet: `se loop`, `levels`, `where`, `size=` of another pass, whole numbers and the samples of the microphone.

## 5. Quality bar

A reviewer checks each example against this list.

1. **One idea**, named in the title, and visible within two seconds of doing what the description says.
2. **Length**: 60 lines at most for Start and Inputs, 120 for Techniques and Wallpapers. No dead code.
3. **Three marked steps** in input examples: read, shape, draw. Comments give the unit and range of each uniform used and nothing that restates the code.
4. **Works without its input.** A missing sensor or a denied permission leaves the uniform at zero (or NaN for `lastNotificationTime`); the example must still draw something sensible, not a black screen.
5. **Permissions**: at most one permission per example, named in its description. No example outside its group reads those uniforms.
6. **Cost**: holds the refresh rate on a mid-range phone at the quality it ships with; no loop over 32 iterations, but in a pass of at most 16 pixels; no raymarching at full resolution. A Wallpapers example must be something one would leave on a home screen: calm, readable behind icons, correct in portrait and landscape.
7. **Both language versions matter**: GLSL ES 1.00 unless the example is about 3.00. Use the `GL_FRAGMENT_PRECISION_HIGH` guard the current samples use.
8. **Own thumbnail**, captured from the running example, 288 x 360 (the middle of the screen, 4:5; a run on the phone replaces it with the app's own of 576 x 720, except for an example that reads the microphone or what the phone plays: in silence its own would be dark). No reused default thumbnail. It lies beside the tree, by path (`example-pictures/Touch & tilt/Bloom/main.webp` for `examples/Touch & tilt/Bloom/main.frag`), and `ExamplePictures` puts it into the store. An example without one there shows the picture release builds have for it in `Samples`; one that looks different in the tree (Touch, Electric Fade) has its own. Nothing else (no entry in `Samples`, no string) is needed for an example in the tree.
9. **Original** code and images, or a licence stated in the file. Bundled images are generated by a script kept in the repository.
10. **Languages**: a line in the `README.<language>.md` of its folder for every language of the app (`ExamplesTest`).
11. **Strings**: a file name of one or two words and a README line under 60 characters, in English (for an example that release builds share the line is also its `sample_*_rationale` string, with the same text in every locale file).
12. **It earns its place**: one idea nobody else in the set shows, or a picture someone would keep on the home screen.

## 6. Delivery

A third track, X, next to E and M. Each PR follows the plan's rules; content PRs are marked ★ because the user sees new samples, and their evidence is one emulator screenshot per changed shader.

Now, with no dependency on project mode. These help the engine track at once: E6 (camera) and E17 need exactly the by-eye coverage that is missing.

| PR | Change |
| --- | --- |
| X1 | JVM test: every builtin name is declared by a bundled sample; the exemption list starts with the 28 uncovered names and each later PR shortens it |
| X2 ★ | Sample list in learning order with section headings |
| X3 ★ | Start here: Shapes replaces Circles, Loop |
| X4 ★ | Motion sensors: Tilt, Compass, Window (now Shadow box) |
| X5 ★ | Environment and system: Meters, Battery, Clock |
| X6 ★ | Permission inputs: Sound, Notifications, Mirror |
| X7 ★ | Techniques: Trails, GLES 3, Swirl; remove Cloudy Conway |
| X8 ★ | Wallpapers: Horizon |

After Gate A (needs M11 read-only handling and M13 Save a copy):

| PR | Change |
| --- | --- |
| X9 | Move the examples to one asset tree and rewrite the three texture users in project form (move and edit as separate commits); JVM test that `prepare` accepts every example. M5's converter tests keep the old sample texts as their own test resources. |
| X10 ★ | Examples open in place from a read-only store; remove the insert-from-resource path for samples |
| X11 ★ | Include library with Blobs; Add include offers the bundled files |
| X12 ★ | Skybox with its strip image; Texture gains sampling and mipmap options |

After Gate B: X13 ★ Bloom, X14 ★ Ink and Game of Life on `se pass scale`.

Separately, not for upstream review of the app: `docs-site/` holds a full copy of each sample's source in the front matter of 13 walkthrough files. It should read the code from the example files at build time, as its FAQ loader already reads `FAQ.md`.

Changes to the documents:

- **SPEC 4**, last paragraph: bundled include files and examples follow the same rule as bundled textures (copies, no global references, no updates).
- **UX 1 and 4**: Examples as an entry that opens the bundled project read-only; Add library may pick a bundled library, copied to the project's `lib/`.
- **DECISIONS**: "library code, if it is ever added" becomes a decision, with the pure-function rule and a corrected sampler example.
- **IMPLEMENTATION**: track X; rule 8 names the examples to check and notes that no cubemap example exists before X12.
- **ACCEPTANCE**: one case for opening an example and saving a copy.

## 7. Decisions taken

| Question | Decision |
| --- | --- |
| How an example reaches the user in project mode | Opened in place from a read-only project inside the app; kept with Save a copy |
| Coverage | A JVM test with a justified exemption list: every builtin name is declared by some bundled example |
| Size and existing samples | About 20 now; the cap of 24 went on 2026-12-20, when the owner asked for more, and the set is 39; twelve more shaders live in `AntonPieper/pocket-shaders`. Circles, Gravity and Orientation are replaced; Cloudy Conway is removed |
| Include library | A few small files; every function is used by a bundled example |
| Timing | Phase one (X1 to X8) now, beside the engine track |
| Languages | Titles (the folders' and files' names) are English. What a README says of an example or a library is in the six languages of the app, a `README.<language>.md` beside `README.md` (NAVIGATION 6.7.1); the search looks in the reader's sentence and the English one. Code comments stay English: they are part of the file |

A broad community library stays out of the app. The folder model already allows one: a library can be its own repository that a user places next to their shaders and includes by relative path.

## 8. What was checked when this was written

Read in this session: every bundled sample and the code that lists and inserts them; `UniformTable.java` and its sources; the sample strings in all locale files; SPEC, UX, DECISIONS, ENGINE, the plan, the acceptance list and the fixtures; the showcase branch; the `docs-site` examples component and FAQ loader; issue 191 with its comments. The count of 28 uncovered names comes from matching uniform declarations in the sample files against the table.

Not verified:

- Nothing was built, run or rendered. No example in the list has been written, so the line targets and the claim that each mapping is legible are estimates. `rotationVector` and `inclinationMatrix` are the likeliest to need an exemption.
- That lint fails on a missing translation. The lint configuration does not disable the check and the locale files are kept in parity, but lint was not run.
- That `se pass scale` takes effect for a single-pass shader before M15. If it does not, Game of Life keeps its quality as app metadata until then.
- How the shader list will show files in subfolders, and how much of read-only handling M11 will deliver; X10 depends on both.
- Emulator support for each sensor used in by-eye checks.
- The licence of any third-party function. None is proposed for inclusion here.
- The upstream maintainer's view on removing or renaming samples he wrote.
- The plan's handoff file still says no PR has started; I took "E1 to E5 and M1 to M3 merged" from the brief and the commit log.
