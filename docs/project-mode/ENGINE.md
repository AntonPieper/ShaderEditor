# Rendering engine: diagnosis and design

This file covers the engine and its driver, for existing DB shaders as much as for project mode. It is the design behind `PlanRuntime` in ARCHITECTURE 2. The engine work is a track of its own (IMPLEMENTATION, track E): every step is useful without project mode and can land upstream by itself.

Paths are under `app/src/main/java/de/markusfisch/android/shadereditor/`. Findings refer to checkout `cf4ac23`. The engine now follows the design in section 2; section 1 and the left column of section 3 name the code it replaced, which is deleted.

## 1. What was wrong

### One uniform is declared in up to seven places

Take `battery`:

| Place | What is repeated |
| --- | --- |
| `opengl/ShaderRenderer` | The name, as a public `UNIFORM_BATTERY` constant |
| `opengl/BuiltinSystemUniforms` field | `hasBattery` |
| `BuiltinSystemUniforms.configure` | `hasBattery = device.hasUniform(...)` |
| `BuiltinSystemUniforms.apply` | `if (hasBattery) ... bindings.setFloat(...)`, which fixes the type |
| `BuiltinSystemUniforms` fields | The value and its refresh timestamp |
| `adapter/PresetUniformAdapter` | The name again, and the type again as the string `"float"` |
| `res/values/strings.xml` | The description |

The `UNIFORM_*` constants are referenced 143 times across six files. Nothing checks that the type in the adapter, the setter in the module, and the declaration in the user's shader agree; a mismatch renders garbage without a message. Sensor uniforms repeat the pattern with a listener field, a registration block, and a release block each.

### The same fact is tracked in five layers

"Does the program use uniform X, and where?" is answered separately by:

1. `has*` booleans in the three `Builtin*Uniforms` modules;
2. `GlProgram.uniformLocations`, a `HashMap<String, Integer>` filled lazily and queried by name for every uniform on every frame;
3. `ProgramBindings`, a second name-keyed map whose `active` flags are cleared and set again every frame;
4. the `location > -1` guard inside every `GlDevice.uniform*` call;
5. for samplers, a regex over the source text (`ShaderSourcePreparer.PATTERN_SAMPLER`), which also matches declarations in comments and misses ones built by macros.

Frame uniforms such as `time` skip layer 1 and rely on layer 4; sensor uniforms use layers 1 through 4. Texture bindings pass through `DiscoveredSampler`, `SamplerTextureBinding`, `ProgramBindings.TextureValue`, and `GlStateCache` before reaching GL. The state cache then needs a `markBindingDirty` escape hatch because the camera rebinds its texture behind the cache's back.

### Hidden dependencies

| Where | Dependency |
| --- | --- |
| `BuiltinUniforms.updateSurface` | Computes the render-target size and resets clock, frame number, and `startRandom`. The renderer asks the uniform module how large its framebuffers are. |
| `BuiltinCameraUniforms`, `BuiltinSystemUniforms` | Cast the `Context` to `Activity` to request permissions, from the GL thread. Cast it to `LifecycleOwner` to open the camera, so the camera silently does nothing in the wallpaper service. |
| `BuiltinSystemUniforms.apply` | Reads the `ShaderEditorApp.preferences` global and `NotificationService` statics. |
| `ShaderTextureResources.load`, `BackBufferParameters.getPresetBitmap` | Query the database singleton and decode bitmaps on the GL thread, the second one from inside `onDrawFrame`. |
| `ShaderSourcePreparer` | Imports a name pattern from a UI fragment (`AbstractSamplerPropertiesFragment`). |
| `TextureParameters` | One mutable class is the UI model, the `///` comment codec, and the GL state. `BackBufferParameters` extends it with database access and bitmap tiling. |
| `widget/ShaderView.setFragmentShader` | Reloads a shader by calling `onPause()` then `onResume()`. That destroys and recreates the EGL context; `reload` runs only in `onSurfaceCreated`. Every edit rebuilds every GL resource, and a compile error leaves a black preview. |
| `ShaderRenderer.getThumbnail` | The UI thread blocks on `wait(1000)` for the GL thread. |
| `touchAt`, `setOffset` | The UI thread writes arrays that the GL thread reads, without synchronization. |

### Shallow modules

`GlDevice` (616 lines) forwards GL calls one to one and keeps a state cache whose savings do not matter at a handful of draws per frame. `Mesh`, `Geometry`, and `VertexAttribute` model arbitrary meshes for one full-screen quad, and `GlDevice.draw` duplicates the vertex buffer on every frame. `PreparedShaderInput`, `PreparedShaderSource`, `DiscoveredSampler`, `GlProgramBuildResult`, and `RendererProgramManager.ReloadResult` each wrap two or three fields and are unpacked by their only caller. `GpuBitmapTransformer` (503 lines) carries a second copy of context setup, program compilation, and quad drawing.

## 2. Design

Five parts, each with one job and a small surface. The rule that removes the duplication: **a program describes itself once at link time, and a uniform is declared once in a table. Everything else is derived.**

```mermaid
flowchart LR
    D[Driver: ShaderView / wallpaper] -->|plan, surface, touch| E[ShaderEngine]
    E --> R[PlanRuntime]
    R --> P[GlProgram with reflection]
    R --> U[Uniform table + sources]
    E --> F[FrameInputs]
    F --> U
    E -->|diagnostics, fps, thumbnail| D
    E -->|needs permission, camera owner| H[EngineHost]
```

### 2.1 `GlProgram` reflects itself

Linking enumerates the active uniforms once (`glGetActiveUniform`) into an immutable list of slots: name, GL type, array size, location, and a texture unit for samplers. There is no lazy lookup, no name query per frame, and no source regex. "Which samplers does this shader use" and "does it use `battery`" are both answered by this list. It also exposes facts nobody could report before: a uniform the engine does not provide, and a uniform declared with the wrong type.

### 2.2 The uniform table

Every builtin is one entry. The table is the only place a builtin is declared.

The code below shows the shape; names and string resources are illustrative.

```java
static final List<UniformDef> BUILTINS = List.of(
    uniform("time",       FLOAT, R.string.time_in_seconds,
            (in, out) -> out.set(in.time)),
    uniform("resolution", VEC2,  R.string.resolution_in_pixels,
            (in, out) -> out.set(in.width, in.height)).on(Change.BUILD),
    uniform("battery",    FLOAT, R.string.battery_level, Battery::new,
            (battery, out) -> out.set(battery.level())).on(Change.TOLD),
    uniform("gravity",    VEC3,  R.string.gravity_vector, Gravity::new,
            (gravity, out) -> out.set(gravity.values())),
    ...
);
```

A value that needs the outside world comes from a source:

```java
interface UniformSource {
    void start(EngineHost host, UniformSources sources);  // register listeners; may report a missing permission
    void stop();
    default void update(long now) {}    // once per frame, before any write; throttle here
}
```

The engine does the rest, the same way for every uniform:

1. After linking, intersect each program's slots with the table. A type mismatch is a located diagnostic.
2. Start the sources that at least one active uniform of any pass needs; stop the ones no longer needed. Several uniforms share one source (`rotationMatrix` and `orientation`; `inclination` and `inclinationMatrix`), and it starts once. The compass runs only for the second pair, or when the phone has no fused rotation vector. `gyroscope` is (1, 1, 1) turned like the phone since the source started, from the game rotation vector (a shader written for the old sum, which depended on the way taken, sees the same for a turn about one axis); without that sensor it adds up the gyroscope. The motion sensors rest only while the host draws on demand to save power (the wallpaper on battery saver, `ShaderEngine.setStands`); a paused picture keeps them, so a Step has fresh values. The microphone rests there too, and also while the picture is paused, because Android shows the person that it listens; a Step then shows the last samples. It reads 256 samples at a time into a ring (`SoundRing`) on a thread of its own, which also opens it again, so no frame waits for it. The camera is given back while the picture is paused and while the host draws on demand; its listener stays, so it is not asked for again, and a shader that starts under either opens neither camera nor microphone until both are over. Where the host draws on demand and the camera has given no picture yet, as in a wallpaper that starts on battery saver, it stays open until the first one is there, asks for a frame and is given back with it. A frame drawn meanwhile has the camera's last picture. When the host goes on the listeners are registered again and the next frame is drawn at once, with the last values until the first reading.
3. Per frame, call `update` once per running source, then run each active entry's writer against its location, per pass.

The microphone is read by an input as well as by `micAmplitude`: `uniform sampler2D rawMicrophone` (or a line `se input rawMicrophone` with an option) is `RenderPlan.Source.Kind.WORD` with the word `rawMicrophone`, as `rawSound` is, whose samples `EngineSound` gives out of `SoundPlayer`. `PlanBindings` lists such a sampler as a `SoundBinding`; a pass that has one is drawn in every frame (`Change.ALWAYS`) and starts the `Microphone` source, whatever uniforms it reads. Once per frame, before any pass is drawn, `PlanRuntime` has `SoundTexture` copy the newest 2048 samples out of the ring (`SoundRing.newest`, no lock, no wait for the thread that reads) into one 2048x1 `rgba16f` texture, and uploads it only when new samples came; each pass then binds that texture with the sampling of its own input, so passes of one frame see the same numbers. Nothing is allocated per frame. A frame never waits for the microphone: where it rests, the texture keeps the last samples. The microphone is opened at `EngineHost.soundRate()`, the rate of the shader's own sound too, and `soundRate` is that number; its source only reads it, so reading the rate opens nothing. `rawPlayback` is a second `Microphone` source (`Microphone.PLAYBACK`) whose `Opener` is `hardware/PlaybackCapture`: it polls the `Visualizer` every 10 ms and `CaptureJoin` joins its windows of 1024 samples by their overlap (where they do not overlap, as after a stall, the whole window follows). The shader `#pragma se sound` names is `RenderPlan.sound`, a plan of its own with one pass, so nothing that walks the passes of the picture meets it; what asks for every program, as tuning and the outline, takes `RenderPlan.allPrograms()`.

The raw names (`project/ListWords`) are found by `HostDirectives` in the text (where a name stands, how many rows) and by `AskedUniforms` in what GL says of the linked program, so what is compiled out reads nothing.

The sound is drawn apart from the picture. `EngineSound` is what the engine holds of it; only for a plan with a `sound` does it make a `SoundMaker`, a thread with a GL context (`SoundContext`) and `UniformSources` of its own. It links `RenderPlan.sound` as a `PlanRuntime`, waits in `SoundPlayer.next()` for room, draws a block of 256 (`PlanRuntime.drawBlock`), reads it back and gives it away. `time`, `frame`, `timeDelta` and `frameRate` follow from the block's first sample; touches are copied from `EngineInputs` for every block. What reads only such values is made up to a second ahead, never what reads `backbuffer`. A new build of the same sound adopts the targets of the one before, draws the block it drew last again, and is faded in over that block; a turned control is faded in the same way, so that it does not click; another sound, and Restart, begin at sample 0, and so does one that reads `backbuffer` whenever the block asked for does not follow the one it drew last (`SoundMaker.make()`). Its diagnostics come after the picture's, with a frame of their own, and never stop the picture. It is silent until `setAudible(true)`, and again once the context is lost (`Listener.onSilenced`).

An entry also says when its value changes (`Change`), so that a picture that reads only values that stand is not drawn (SPEC 7); without `on(…)` it changes in every frame. A source with a new value calls `sources.changed()`, which asks for a frame where the picture rests. After each frame of such a picture the engine tells the host when the next is due (`Pacer.onFrameDue`), by the pure function `Change.next`; the host applies the limits.

A table entry never mentions `has`, a location, registration, or release. The Add Uniform list (`PresetUniformAdapter`) and editor completion read the same table, so name, type, and description cannot drift.

Adding a uniform becomes: one table line with when it changes, one string, and a `UniformSource` class only when new hardware is involved.

### 2.3 `FrameInputs`

Clock, frame number, pointer state, wallpaper offset, surface size, quality, and device rotation are plain engine state (`EngineInputs`), captured into one `FrameInputs` value at the start of a frame. Writers read it. Render size is computed by the engine from surface size and quality, not by a uniform class. Per-pass fields (`width`, `height`, pointer positions scaled to the pass) derive from the same capture, which is exactly the rule in SPEC 7.

### 2.4 `EngineHost`

The engine receives what it needs from its host through one explicit interface instead of casting a `Context`:

```java
interface EngineHost {
    Context context();
    boolean onPermissionNeeded(String permission);    // the host decides whether and how to ask; false: it cannot
    boolean onNotificationAccessNeeded();             // the same, for notification access
    @Nullable LifecycleOwner cameraOwner();           // null: camera inputs report "not available here"
    default int screenTurn();                         // a Surface.ROTATION_*
    default float refreshRate();
    default SensorRegistry sensors();
    default long nanoTime();                          // the clocks, so that a test, or a page, has its own
    default long wallMillis();
}
```

`ContextEngineHost` in `widget/` implements it for `ShaderView`, which the editor, the preview activity, and the wallpaper service use; a context that is not an `Activity` cannot ask. No rendering code requests permissions or reads preference globals.

### 2.5 `ShaderEngine` and the driver

`ShaderEngine` is the only class the driver talks to:

```text
setPlan(plan)                    // any thread; applied on the GL thread at a frame boundary
onContextCreated / onHidden / onDetached
onSurfaceChanged(width, height)
drawFrame()
pointer(touch) / offset(x, y)    // queued to the GL thread
requestThumbnail(callback)
listener: diagnostics, fps
pacer: fps of the running file, whether it rests, when a frame is due
```

`ShaderView` holds the `GLSurfaceView.Renderer` adapter, a few lines that call the engine. A new plan is built while the old one keeps drawing, and it replaces the old one only when it links. Its programs are compiled on a thread of their own (below). The plan that becomes current is the newest requested revision at the moment it becomes current, or nothing changes: whether it is still the newest and the swap are one step under the lock that a new request takes, and the plan it replaces is released only after that step. A build that is replaced while the driver compiles stops after the pass it is at, leaves nothing and tells nobody. Only what drew last and is made again, because the newest text has an error, is always finished: while somebody types, most texts have one, and the picture would never come back. A new build takes over each program of the drawing one whose text is the same and names no tuned number (`GlProgram.share`, one pass for one pass), so an edit compiles only the passes it changed; it is no cache, a program goes with the last build that has it. The values the build before wrote into it are zero again as it starts to draw (`PlanRuntime.begin`), and time and histories start anew. The EGL context survives edits. A file with an error shows its last picture also when it is opened again and when the screen is made again, as by a turn: what the engine drew last of it (`ShaderEngine.drawn`, its sources and files, nothing of the context) is kept when something else runs or the screen goes, and handed to the next `setPlan` of the same picture, which builds it only if the newest plan fails, as after a lost context; time, frame and histories start again, unless a state goes with it. `ScreenModel` keeps it for each file that ran (`ProjectHolds.Picture`), and the engine tells pictures apart by that object, not by a path: a rename or move the app makes takes it along, a file deleted takes it with it, so a file never shows the picture of another that had its name. It is kept in memory only, together at most an eighth of the app's memory, the lines of their shaders counted; the ones drawn longest ago go first, never the last nor that of what runs, which is not counted. Once the screen is left for good or the app has ended, a shader with an error has no picture. All engine state is touched on the GL thread only.

**Where programs are compiled.** The programs of a build's passes are not compiled on the thread that draws, so the picture moves on, and Home, a turn and leaving Full screen, which wait for that thread, do not wait for the compiler. `PlanLink` is the programs of one build being made: it begins and ends on the GL thread, which alone counts the owners of a program (it holds those of the drawing build until then), and `run` may be elsewhere. `Builder` says where. `BuildThread` runs it in a context that shares the objects of the drawing one, made for this build and destroyed after it; `Builder.BETWEEN_FRAMES` is for a host without threads, such as the page, and where the device makes no second context (below); `Builder.IN_PLACE` runs it at once, for a host that shows nothing meanwhile. Targets, framebuffers, samplers and images stay with the GL thread. After the last program each new one draws a pixel into a target of its pass's own formats, with its blending, because some drivers leave their work to the first draw; then `glFinish`, and the build is asked for with a frame, as one is whose images are decoded.

On ANGLE, the OpenGL driver of phones with a Xclipse GPU, contexts that share wait for each other: while the shared one compiled Smoke and Tinderbox (23 programs), the drawing one stood still for up to 2258 ms on the Galaxy A55, against 6 to 49 ms on four phones with a Mali or Adreno. There the context shares nothing (6 ms). Its programs cannot be handed over, so `PlanLink.rehearse` makes and draws them there and throws them away, and `PlanLink.next` makes them again on the GL thread from what the driver remembers, one a frame, each with its draw: at most 22 ms a frame. It is not the way for all, because Mali and Adreno compile a remembered program again for up to 5.7 s. The draw stays on every phone: without it the first pictures took 5.2 s more on the A55, with it 4 ms. (Phone lab, 25 December 2026.)

**Without a thread, `PlanLink.next` makes them between the frames.** It is the same call that takes the rehearsed ones. A driver with `KHR_parallel_shader_compile` (`GlDevice.tellsWhenMade`) is given all programs of the build in the first frame (`startProgram` asks for no status, as an answer waits for the compiler), and each frame asks only `COMPLETION_STATUS` of the first that is not finished (`isMade`); one that is made is finished: its status, its messages, its uniforms. They are finished in the order of the passes, so errors come in that order whichever was made first. Any other driver gets one new program a frame, with its status asked at once, as every Android driver was asked before. A build that is replaced deletes what it started. The app hardly meets the extension: 0.88 % of the Android reports at gpuinfo.org name it (December 2026), so its way is `BuildThread`; the page meets it in Safari and in Chrome on a computer (iOS 98 %, Mac 93 %, Windows 86 % of the browsers at web3dsurvey.com), and hardly in a browser on Android (0.4 %).

"Made" is what the driver calls it. Metal compiles the program for the GPU at the first draw, whatever the extension said before, and that draw holds the GPU's thread. In Chrome on an M1 Pro, new texts each time, the page stood still before its first draw for 18 ms where it had been 484 to 507 (Smoke, 9 programs) and for 84 where it had been 2.1 s (Tinderbox, 16); the first draws then take 87 ms and 9 to 10 s as before, nearly all of the latter in one program. No extension says when that is over; a program that the driver compiles faster is the only cure. (27 December 2026.)

One build is made at a time, by one thread for all engines of the app, the wallpaper's too, since a compiler can take hundreds of megabytes. A call of it cannot be ended. At Home it goes on out of sight, and the first frame back takes it. When the context is lost meanwhile, as at a turn, `PlanLink.drop` lets the build go: it stops at the next program, its objects go with its own context, and the next context builds anew once the compiler is free. The other context counts as a user of the display (`eglInitialize`, `eglTerminate`), so a view that goes, and gives up its share of it, cannot end it under the compiler. Where that context cannot be made or entered, `PlanLink.next` makes the programs on the GL thread, as for a host without threads. The few programs of the engine itself are compiled where they are used: `SurfacePrograms`, the passes sheet's, and the one that copies the resting tiles of a pass with `where=`, for every build.

A thumbnail asked for is taken from the next complete frame. A picture that goes on from the one before, such as a simulation's, is often empty at first: while it runs, its thumbnail waits for frame 60, or is taken as the picture is left (a newer plan is asked for, the view pauses). It is 576 x 720 for a project (sharp on a tile half the screen wide at 420 dpi, some 18 KB a file) and 288 x 360 in the release's database; a list decodes it no wider than its place. Older small pictures stay until their shader runs again. While a picture runs, the GL thread only reads the pixels back and another thread encodes them.

**Out of sight the context stays** (`setPreserveEGLContextOnPause`), with its programs, textures and histories: to compile a shader of many passes again took a second or more after every Home, the wallpaper's view included. `onHidden` ends what must not go on: sensors, microphone, camera and sound rest, and the clocks stand. The next frame (`comeBack`) wakes them; a camera shows its last picture until it is open. It also tells the host again what draws, its diagnostics, whether it has a sound and that it settled, because a host drops what it was told right before a pause. What was refused for want of a permission, or a camera that did not open, is tried again (`UniformSource.retry`): the person may have allowed it in the settings, or for a wallpaper in the app, and nothing else tells of it. The memory of the textures stays taken meanwhile. Android may still take the context, and a turn or a closed screen does; the view then makes a new one and all is built again, which is what the state below is for. `GLSurfaceView` hears of the loss from the swap after the first frame, so the kept state is dropped only with the second (`cameBack`). A known limit, read in its source (Android 36), not seen: when `eglMakeCurrent` already fails for a lost context, it takes the surface for bad, keeps the dead context and tells the renderer nothing, at each later return too. Then the view stays black until it is made again, as by a turn or by setting the wallpaper anew. `hidden` keeps what the host still queues, such as the read back as its surface goes, from a context that is not current.

A view that pauses has the engine read the state of a shader with a past, or of any while paused, in case its context goes (`keepState`, `ShaderState`; SPEC 7). Whom the state belongs to is said by identity, not by equal files, which cannot tell a return from a Run: every plan set carries a world. `setPlan` makes a new one, `continuePlan` takes that of the plan set before it, drawn or not, and a new quality keeps it. A build of the world that drew the state takes it, once. The editor's return sets an unchanged file with `continuePlan`. A pause goes with the passes sheet's saved state to the screen made again, which pauses before that run. A screen made again runs its file once: a second time, for the quality the library keeps, only when the library was not known to the process yet, as after its end, where no state is left either.

Files are compared only where a state is handed to another engine with the last picture, as after a turn: the first plan there has the world of the plan set last in the engine before when the author's files are the same, without the values of controls (`Preparation.author`). The last picture keeps its own world, so it goes on when a newer text has an error.

A pass with `steps` runs several times in a frame by the clock that holds `fps` back (`PassClock`), so the rule for what counts as a frame of the pass is in one place: the runs of a frame are its draws one after another, each reading the texture the run before wrote (`PassTarget.start`), and the frame ends when the last run has. The target of such a pass holds a third texture for the frame before (SPEC 5); `PassSchedule.textures` says how many any pass holds.

A pass with `levels` (SPEC 5) goes the same way, and one without it is a pass of one level: `PlanRuntime.drawPass` loops over the levels and the runs of each, and `PassTarget` has a framebuffer for each texture and level. Its textures are made with `glTexStorage2D`, because ES 3.0 calls a framebuffer incomplete when the level it draws into lies outside the range that is read, unless the texture is immutable. That range, `GL_TEXTURE_BASE_LEVEL` to `GL_TEXTURE_MAX_LEVEL`, is what keeps a run from reading the level it draws: `PassTarget` sets it as a run binds what it reads of itself (`GlDevice.readLevels`, which tells GL only of a change), and opens the texture whole again when the pass is done. How many levels a target has at its size is `RenderPlan.Target.levels(Size)`, asked nowhere else. A read of one level sees it as lod 0, so a shader never counts from a base. With an even number of runs the two textures change places between levels as well, so every level ends in the same one and others read one texture.

A pass with a vertex shader of its own (SPEC 5, "What it draws") is one program like any other: `PlanSource` compiles both files with the same tunings and keeps a source map for each, so the driver's messages about the vertex shader go to its file, and `GlDevice.createProgram` takes both maps. `PlanRuntime.drawPass` clears its target to `(0,0,0,0)` and calls `GlDevice.drawVertices(draw)` instead of covering it: one `glDrawArraysInstanced` with GL's constant for the mode, the vertices and the copies, for every mode alike. That is the only GL call it adds, so a host with its own `GlDevice`, the page among them, draws it with nothing else to learn. The driver refuses a stage that reads more textures than it may as it links; `StageLink` only places what it says, and binding goes up to `GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS`.

A pass with several out variables (SPEC 3.1) draws all of them into one framebuffer, a texture to each location that something reads, and to each of the running pass (`PassSchedule.locations`, `PassTarget`); `glDrawBuffers` names them, and is called only where it is not the first alone, so a pass with one output makes the calls it always made. The number of textures in the history (1, 2, 3) is the pass's, shared by its outputs, and a target is kept only for the same set of read locations (`PassTarget.fits`), so a pass whose reads change is made again with all of them and never mixes runs. The maximum is read once from the context (`GlDevice.getMaxOutputs`) and a plan with a location beyond it is refused at the declaration (`PlanSupport.refusals`). `PlanBindings` keys a read by pass and location; the sheet keys its pictures the same way, and a tap on another picture of a row calls `showPass(file, location)`.

**Passes draw into the same textures in turn** (`TurnTextures`). Once the last pass of a frame that reads an output has drawn (`PassSchedule.until`), its texture serves the next output of the same size, format, levels and mipmaps; the second texture of a pass whose runs read one another is free as soon as the pass has drawn, because its last run always ends in the first (`PassTarget.start`). It is decided once, as the targets are made. A pass keeps its own textures if its frame before is read, a reset draws or reads it, it has `fps=`, is in a loop, always draws the same, or is the running one; what the running one reads stays to the end of the frame. Nobody ever sees a picture that was drawn over: as soon as one of a pass is read, by the passes sheet, a pass shown full size or a thumbnail of one, all that take turns get textures of their own (`PlanRuntime.arrange`), and what took turns in the frame drawn last is drawn again (`keepPictures`), also while paused, with a pass that `fps=` held changing its picture where it did in that frame (`redraw`); the next frame that nobody looks at gives them back. A pass that has its own anyway is read without that. Where the device has no room for that, they go on in turns: those rows have no picture, and shown full size such a pass is an empty screen. Where it has none for giving them back, each keeps its own; either way it is tried again with the next build or size. Without room for either, the build ends with the error, as after a new size. A graph of 42 passes at up to 768x1408 with pyramids and float targets holds 98 MB instead of 152; the examples have few passes and stay as they were. Held by `TurnTexturesTest`, which compares random graphs with a texture for each.

**What each pass costs the GPU** (`PassTimer`, `PassTimes`) is measured only while the passes sheet is open: a query of `GL_EXT_disjoint_timer_query` around each pass drawn in a running frame, all runs, levels and turns of a pass counted together, read some frames later and never waited for. A pass is timed again after ten frames, because it is not proven that queries cost nothing. Its cost is the median of its last nine times, times the share of the last 120 frames, and of two seconds at least, that drew it, so that the costs add up to the sum; one that stands or is held by `fps=` pays only for the frames that draw it. Times that are disjoint are dropped, and a new build, another size, a pause and a lost context leave no query behind. Some phones answer nonsense, and no list of GPUs says which: **the times are believed as long as most of the last ten measurements are usable, which is not disjoint, not zero for every pass, and together no longer than one and a half times the frames they are of.** Until they are again there are no times; after five seconds without, the timer is left alone and the sheet says that it is not available on this phone, until it is opened again. A picture that rests gets frames until its times are known or refused, and not one more. While paused the last times stay. **On tile-based GPUs, which nearly all phones have, the time of one pass is approximate:** the passes overlap there, the work of one may be counted in another, and small passes look somewhat dearer than they are; the values cannot show it, so the numbers compare passes and do not add up a budget to the tenth. A pass that was drawn and is told as zero has no number (`PassTimes.UNKNOWN`, a dash in its row), never 0 ms.

**Only the tiles that are busy are drawn** (`Tiles`; `where=`, SPEC 5). The mask is an input like any other, under the uniform `se_tiles`, so the graph, the order, the histories and the sampler units need no rule for it. The vertex shader of the pass reads it and moves a tile that rests out of the picture: no fragment of it is shaded and the CPU knows nothing of what is busy. A tile is a point where it is square, whole and no larger than the device's points, else a strip of two triangles, whose seam is shaded twice. A target with several textures takes turns in them, so each knows which mask was drawn since it was drawn into; what rests now and was busy then is copied into it first, in the same render pass, from the texture drawn last (`Tiles.copies`). If the mask is no longer there, all that rests is copied: dearer, never wrong. Hence a mask keeps its picture before when its pass takes turns (`PassSchedule`); no state holds that, as all tiles are drawn after one, and with `fps` both go on in step (`PassClock.keepStepWith`). Such a target keeps its own textures and the running pass never draws to the screen directly. A pass without `where=` is drawn by the same calls as before.

**A window moves in its world between two frames** (`WorldWindow`, `WorldPages`; `world=`, SPEC 5). The plan says which passes are part of the world and how many of their pixels a step is, across and up, as `scale=` may say a share for each axis (`RenderPlan.World`, `Scale`); the step itself is one number, so the pages stay square; everything outside `PlanRuntime.moveWindow` counts in steps. The pass that says the corner is an output of the plan but no input of any pass (`PassGraph.Node.window`), so it may read the world it moves. Its pixel is copied into a buffer behind the frame and read once a fence says so. Then the pages are asked for what comes into the window, and only when they have it the next frame moves: `PassTarget.move` blits the overlap of each picture with a past into the free texture of its pair and swaps their roles, before that the strip that leaves is copied into a buffer behind a fence, and in the strip that comes the initial shader is drawn under a scissor and the pages are written over it. A pass with `fps=` shows two pictures while it is held, so both move and its target has a third texture (`PassSchedule`). A strip is taken out of its buffer at most 4 MB a frame; while it is on its way nothing goes where it was, and while more than 32 MB are, the window stands. The pages are squares of 256 pixels with all kept outputs, worked on by one thread in the order it is told, the ones used last plain, the others deflated, and beyond the limit only on the storage.

A look at a world (`KeepLook`) copies the whole window in strips behind the frame and puts them into the pages after all that left before, so once the last is in, the pages are of that frame; what leaves later is put in after. `WorldPages.save` marks the pages then and packs one a turn, so that who asks for a page need not wait for all, and one that is to change is packed first. `Keep` takes the look at once and waits for the save on its own thread, never on the GL thread, which keeps what is asked of it afterwards in order; when it is written it tells the pages, which only then may let go of them. A page is read on the pages' thread, not on `Keep`'s, which may be writing. A strip that is lost on its way, or a page that cannot be read, leaves the page as it was saved last (`WorldPages.lose`). A page has the outputs in the order the world's name lists them, which is that of the passes when it began. A build that draws them in another order is of the same world (`KeptWorld.isSame`): it takes over that order (`PlanRuntime.arrange`), and of the build before the pages in memory (`WorldWindow.follow`), and waits only until what left the old window is in them. No look begins while one before it waits for the storage, as each holds the window once more. An index is checked against its name before a page of it is loaded (`KeptWorld.isOf`).

A reset by a new screen size shares the targets of what is kept with the new ones and leaves window and pages alone (`PlanRuntime.shareKept`), so it waits for no storage. A state (`ShaderState`) waits for the strips and holds the pages themselves, not a copy: what enters the window is not taken out of them, so a frame drawn after it spoils nothing. Android 6 has no `glReadPixels` into a buffer (`GlDevice.copiesTexels`) and waits for the GPU at each move and each look, so while it runs a world is looked at only once half of its memory waits, and again at `Keep`'s pace until that is written. `PassClock` adds up the moves for a pass that is not drawn in every frame.

**A pass that would draw what is there is left out** (`Rest`; SPEC 7). What a frame draws from is the pictures of the passes with a past and the values of the uniforms, so once every such picture equals the one before and no value changed since, all later frames are the same. Values are compared bit by bit, as `Change` says only when they may change. Pictures are compared on the GPU: after a frame in which a pass with a past was drawn, one fragment shader of the engine discards where its new and previous picture are equal (`floatBitsToUint`, or the whole numbers themselves), over every output and level, into a scratch target with no colour read back, inside an occlusion query. The answer is taken some frames later and never waited for. Passes are compared together, one frame after the values stood still; where a picture kept moving, the next comparison is twice as late, at most 64 frames, so a simulation that never stands costs one comparison, two texel reads a pixel, every 64th frame. A pass with `where=` that reads what never rests (the frame, say) may still rest while no tile is busy: it goes by its mask alone, and the query round its tiles answers for it, since on Mali a render pass that draws nothing still loads and stores its target, 0.15 to 0.5 ms each. Readers of the clock, the frame, a motion sensor, the camera or a sound are never asked. Nor is a file that reads `frame=previous` of another file with `fps=`: that picture becomes another when the other is drawn, also where it draws what is there. A pass with `where=` goes by its own pictures and values, not by its mask, where it uses `discard`, takes turns in a loop or lists touches or a sensor. A list is only looked at to know whether its rows changed (`UniformOutput.Lists.LOOK`), so none is taken by a frame that is not drawn; after a frame with rows one more is asked for, in which there are none (`PlanRuntime.holds`). Nor is anything on OpenGL ES 2.0, whose past counts as a change in every frame (`PlanPass.changes`). A file with `fps=` that was told of a frame between two of its draws, a touch or a move of a world's window, is drawn once more, as the next one is told nothing (`PassClock.isLate`). While `fps=` holds a file with a change to draw, who reads it draws the same twice, and that counts for nothing: no reader rests before the held file does, nor by a comparison made until then. A pass that shares its textures with others, or draws into the screen, is drawn all the same, so nothing is given up for resting. When every past stands, the engine tells the host that the picture rests (`Pacer.onPace`) and asks one more frame, so that a touch posted in the very frame it fell asleep is drawn.

**A look at a vertex shader** (`VertexLook`, `VertexNet`): `showPass` of a `.vert` draws over the screen the net of what it hands on, and a `PassWatcher` is told facts (`onVertices`, `VertexFacts`) and the values of the vertex chosen with `lookAtVertex`. The pass's own vertex text is linked a second time with an empty fragment shader, and transform feedback writes `gl_Position`, `gl_PointSize` where the text names it, and every `out` of a number, vector or matrix into a buffer, drawn as points so that there is one record a vertex in GL's order. `hidden` names what is not shown: a struct; an array, as ANGLE refuses to capture one by its name; and what goes beyond the device's components. One name the driver does not know refuses the whole link, as an `out` that nothing writes yet does on Apple's OpenGL, or one under an `#if` only the compiler decides: then it is linked with GL's own two alone, and the others are `hidden`. The capture's uniforms are written by its own list and not by the pass's, whose driver may have dropped what only an unread `out` needs; a sensor nothing else reads is not started for it, and reads zero. The capture runs in `PlanRuntime.drawRun` right before the pass draws, so it reads what the pass reads, under the pass's own framebuffer, which is never an input of it: at the last run of the finest level of a loop's last turn. The pass draws the same calls as ever. A look that begins draws a picture that stands once more, and paused the frame drawn last (`Playback.Draw.AGAIN`); a pass drawn only on reset is captured at time 0 without a draw, so its picture stays. The net is drawn from the buffer with `w` kept, so GL cuts what is behind the camera; coverage and edges are added up in an `RGBA8` target, which every device blends into, to 255 at most, and shown by their logarithm. At most 8 MB and 2^18 vertices are captured, whole copies (`captured`), as the GL thread reads them all for the facts: at most once a second, but at once for a newly chosen vertex and where no frame follows. A device that refuses the position, the buffer or the first capture is told as `refused`; OpenGL ES 2 builds no vertex shader in the first place. The host says where the net lies (`setLookView`: the picture's clip space scaled and moved, `w` kept) and picks a vertex (`pickVertex`: the nearest in front of the camera within a radius, of two the later); the facts carry the places of the chosen vertex's copy (up to 1,024 vertices), which the host marks itself, and `onVertices` says whether they are of the picture that stands: only then is a mark in its place. While nobody shows a `.vert`, none of it exists. The pass timer counts the capture in its pass while it runs.

**The value of a name** (`tree/ValueProbe`, `ValueLook`, `ShaderEngine.askValue`): the source of the pass that compiles the name's line is built a second time with one call more, `se_probe(name)`, placed by the syntax tree: behind the statement the name stands in; in a condition or the third part of a `for` behind that part each time it is worked out, by a comma; at the start of the body for a parameter and for what a `for` declares; before a `return`, `switch` or an initializer that reads an outer name it hides; and for a name of the whole shader once `main` is done, which is renamed for it. Where the statement may change the name and nothing can stand behind it (`return f(a)` with an `out` parameter), and behind a call or an index, there is no value rather than a wrong one. Overloads of `se_probe` write the bits into `se_bits`, and what they are and how often it got there into `se_kind`, so the compiler types the name, and what has no overload (a matrix, a struct, an array, a sampler) is "no value here". Of several passes that include the file, the first whose `main` gets to the function answers. The ask holds the line up to the name, so a text the running shader is not of (the next is still built, or the driver refused it) has no value either. A vertex shader hands both over transform feedback for every vertex, which gives the chosen one's value (the last chosen with `lookAtVertex`, else the first) and the range and NaN count over all (at most 2^18); a fragment shader is drawn once into 2 x 2 pixels of whole numbers, the block the GPU takes derivatives of (two `RGBA32UI` targets, `gl_FragCoord` moved, in macros too, its own outs made plain variables): the pixel last touched, else the middle one. In a loop it is the last value, and how many there were. Taken where the pass is captured, at most once a second, at once for another pixel or vertex, and only while asked; GLSL ES 3 alone.

A plan is the `RenderPlan` of ARCHITECTURE 2, and `prepare` is its only producer. A DB shader is converted to project files in memory first (SPEC 12), so the engine has one dialect: name-based texture lookup, `///` comments, and backbuffer presets are known to the converter and to nothing else. Images are decoded before the plan reaches the GL thread.

**The context's version.** `ShaderView`, the view of the editor, Full screen and the wallpaper, asks EGL for version 3 and else 2. That needs no minor version (`EGL_CONTEXT_MINOR_VERSION` of EGL_KHR_create_context): EGL returns the requested version "or any later version which is backwards compatible" ([eglCreateContext](https://registry.khronos.org/EGL/sdk/docs/man/html/eglCreateContext.xhtml)), and the five phones of the lab of 24 December 2026, asked this way, all reported OpenGL ES 3.2. So the engine reads `GL_MINOR_VERSION` once a context and derives the newest GLSL ES it compiles (`CompiledSource.language`); what a context does with anything else is unchanged.

### 2.6 Tuned numbers

While numbers of the text are tuned, the host builds a temporary preparation with some of them replaced by names of uniforms (`se_tune0`, `se_tune1`, …) and hands it over with `continuePlan(preparation, quality, picture, tunings, heard)`:

- `tunings` are the `Tuning`s whose names the text may use, any number of them; the build keeps its own copy of the list. Each program declares the ones its code uses, after the last `#extension`, and the others are left out; a uniform the host sets is never "provided by nothing". A `Tuning` is a name, a type and a volatile value: one object can be part of several builds of a session, and `applyTuning()` writes the values of every uniform of the build that draws, on the GL thread, with the next frame.
- `heard`, if not null, is told on the GL thread whether the build drew (`onLive`) or was refused (`onRefused`); a refusal then goes to it instead of the engine's listener, and the build before keeps drawing. A host passes it for a build that tries a uniform the compiler might refuse (GLSL needs a constant there), and null for one whose errors should be shown as any build's are.
- Such a build goes on from the plan set before it: time, frame and the passes' histories run on when every target stays as it is. After an edit that has not drawn, it starts anew as the edit does.

A control's value (SPEC 3.3) is the same mechanism, not a second one: `ControlValues.build` makes `Replacement`s and `Tuning`s of the values the host holds, for `continuePlan`.

- A value that is not adjusted replaces the author's number on its line (`Replacement` of the value's span), with the digits of the double that is kept. A value that is, is a uniform: float, int, or `VEC3` for a colour, which `applyTuning()` writes with `uniform3fv`. Blank lines and `#define DROPS se_control0` stand where the pragma and the declaration were (the pragma would find nothing to annotate). No program has the uniform's name yet, and the author's name is never one: another pass may have a constant of that name, and the engine a value of its own (`light`, `micAmplitude`).
- A `#define` knows no scope, no field and no directive. So a control is a uniform only where, in every program that reads its file, every place its name is compiled means one declaration for sure, as Uses and Rename read names (`ShaderTree.references`), and none stands where GLSL needs a constant (an array size, a `const` initializer, `textureOffset`'s offset, `#if`). In a program too large for a tree (LANGUAGE.md 9.4) none is. `ControlValues.uniforms(plan)` says which, from the author's programs, before anything is built. Any other stands in the text and is built when the finger rests.
- The open panel of controls makes its build with `ControlValues.prepare(…, adjusting)` from the bytes the text's build read, so a drag builds nothing and opening and closing build once each (`Adjusting`). A build of the text that runs meanwhile, also that of a tuning session's end, replaces the panel's: the panel goes on for the same shader with that build's controls and values, and with what was changed in it (as the store may have been read before that was kept) except where the author's value or a choice's word is another now; a panel just closed hands its changes on the same way, with one build more. For another shader it closes, building and keeping nothing. It hears of a build only when the engine has that build's plan and speed, which for a shader of the library is later (its quality is read first), so what a finger did meanwhile comes last.
- A build that starts takes what is kept (FILES 5.1e) with `ControlValues.prepare(preparation, entry, values, builtins)`: the same replacements, in the bytes the author's build read, so no file has to be open. The builds of a tuning session take it the same way (`prepareTuned`); a control whose own number is tuned shows that, and a choice goes by its word, as the text may have changed since it ran.
- Text that no longer reads as the plan says (a value not at its span) is left as it is: the plan is of the text before an edit.

Nothing outside a temporary preparation ever holds a uniform's name: documents, the journal, saves and the wallpaper read the text (ARCHITECTURE 2, `Preparation.temporary()`).

### 2.7 The speed of the clock

`ShaderEngine.setSpeed(rate)` (any thread; 1 is the clock of the wall, 0 stands, below 0 or not a number is not taken) is the speed a shader's own control on `uniform float time;` has (SPEC 3.3). The host owns the value and hands it over again for every engine; the engine keeps it through builds, Restart and a pause, and has no setting of its own.

- **The frame rate shown is the rate drawn.** The frames of the last second are divided by the time they took (`FrameRateReport`); a mean of each frame's 1/dt read uneven frames too high. The uniform `frameRate` is counted apart (`EngineInputs`).
- **Time is counted, not computed.** `EngineInputs` holds `time` as a base at an instant and the rate since. A rate asked for is taken by the next frame that is drawn playing: that frame still ends at the old rate and the base moves to where it ended, so `time`, `ftime`, `second` and `subsecond` never jump, whatever the rate was and however long a picture that rested stood. Restart starts at 0; a pause and Play go on from the frame drawn last (Playback), and a Step moves by one frame of the speed it is drawn at.
- **What is scaled, and what stays.** `FrameInputs.timeDelta` is the time the wall took, `FrameInputs.speed` the rate that frame was counted with, and the uniform `timeDelta` is their product. `ftime` wraps where `time` reaches its period. `frame`, `frameRate`, `runtime`, the date and every pace of the wall stay: a pass with `fps=` or `steps=` runs at the pace it asks for (`PassClock` counts the wall), and is told the scaled `timeDelta` and `time`.
- **A stopped clock rests.** `time`, `timeDelta`, `ftime` and `subsecond` are `Change.CLOCK`: drawn in every frame while the speed is above 0, never while it is 0, so a picture that reads nothing else rests (`Change.rests`) and is drawn again when the speed changes (`setSpeed` asks for a frame, which tells the host's `Pacer`). `second` is due at the next whole second of `time`, sooner as the speed grows, never at 0.

## 3. What is deleted

| Before | Replaced by |
| --- | --- |
| `UNIFORM_*` constants, `has*` flags, `configure`/`apply`/`release` blocks | Uniform table and sources |
| `BuiltinUniforms`, `BuiltinSystemUniforms`, `BuiltinSensorUniforms`, `BuiltinCameraUniforms` | Table, sources, `FrameInputs` |
| `GlProgram` location maps, `ProgramBindings` | Reflected slots |
| `GlStateCache`, `markBindingDirty` | Explicit binds per draw |
| `PATTERN_SAMPLER`, `DiscoveredSampler`, `ShaderTextureResources` | Reflected sampler slots plus the plan's inputs |
| `Mesh`, `Geometry`, `VertexAttribute` | One full-screen quad |
| `RendererProgramManager`, the pass drawing of `ShaderRenderPipeline` | `PlanRuntime`; `ShaderRenderPipeline` now only presents the result and captures the thumbnail |
| `TextureParameters` as UI model, codec, and GL state | An immutable sampler-settings value (min, mag, mipmap, wrap per axis), `RenderPlan.Sampling`, applied by `GlSampling`; the `///` codec is in the converter (`LegacySamplerSettings`) |
| `BackBufferParameters` and its preset tiling | `se pass initial` and a generated seed shader |
| Reload by context teardown, `wait(1000)` thumbnail | Plan built beside, swapped on the GL thread, callback |

## 4. Improvements users see

These fall out of the design; none needs its own subsystem.

- A typo no longer blanks the preview: the last working shader keeps running until the new one links.
- Reload is faster, because the EGL context and unchanged textures survive.
- A uniform with the wrong type, or one that nothing provides, gets a warning with its fix instead of silent zeros. The shader still runs, so nothing that works today stops working.
- Builtin uniforms appear in editor completion with their types.
- Camera inputs say why they are unavailable instead of doing nothing.
- Per-input sampling and multipass (SPEC 4–7) build on the same runtime instead of a second one.

## 5. Rules for engine code

1. A builtin uniform exists in the table and nowhere else.
2. Nothing looks up a uniform or sampler by name after link.
3. Only the converter knows the old conventions. The runtime never asks where a plan came from, and nothing carries a legacy flag.
4. No database access, file access, bitmap decoding, permission request, or preference read on the GL thread.
5. Engine state changes on the GL thread only; other threads post. `PlanLink.run` alone may be on another, and touches nothing the GL thread does until it is done.
6. No cache without a measurement that shows it is needed.
7. A class that only forwards to another class is removed, not wrapped.
