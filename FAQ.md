# Frequently Asked Questions

## How do I use GLES 3.0 (or 3.1 / 3.2)?

Declare requested GLES version in **very first line** of shader:

```glsl
#version 300 es
```

You can also use `310 es` or `320 es` if your device supports it.

In GLES 3.x, fragment output changes from `gl_FragColor` to your own `out vec4` variable.
ShaderEditor detects version directive and creates matching GLES context automatically.

Do not put comments or blank lines before `#version ...`.

## How many FPS do I need for a live wallpaper?

Some devices limit GPU usage to consume less power when not plugged in.
Always check performance with soft keyboard hidden and power cord off.

As rough rule, shader should make at least around **30 FPS** to avoid slowing down UI.
If it does not, lower render quality with quality spinner (`1/2`, `1/4`, etc.).

## How much battery does a live wallpaper use?

Live wallpaper should only consume battery when you actually see it.
So real impact depends on how often and how long you look at it.
With normal use, you usually should not notice much difference.

A shader is drawn only as often as something it reads changes. One that reads
`time` is drawn in every frame. One that reads only `daytime`, `offset`,
`nightMode` or the touch is drawn once a second, for every step of a swipe, or
while it is touched, and costs next to nothing in between; the app then says
"on change" instead of a frame rate. `date` counts as once a second where only
`date.x`, `date.y` and `date.z` are read, since `date.w` has the fraction of the
second. A shader that reads its previous frame is drawn in every frame. A pass
that reads only `resolution`, such as a painted background, is drawn once.

When **Save battery** is enabled, a wallpaper that moves is drawn a third as often as
otherwise on low battery or in Battery Saver: 20 times a second instead of 60, 5 instead
of 15, but never held below 5. One drawn only on change goes on as ever.

## What do the two lines under **Update wallpaper** say?

Open a shader that is or was your wallpaper and pull up its sheet: "58 fps · GPU 26%
· 1 h 42 min in sight". They come after a minute in sight, and where your shaders are
files. Android tells no app how much battery a shader costs, so they do not either.
The GPU's share is the nearest to it: 9% against 71% says that one shader works the
phone much harder, 20% against 25% says nothing, and two phones cannot be compared.
What is not known, as on a phone that does not time its GPU, is left out.

## What if errors are not highlighted?

Unfortunately error information is disabled on some devices and GPU drivers.
Error highlighting and reporting are not possible on those devices.

Shader can still compile and run normally even when driver does not report useful error logs.

## `Set wallpaper` does not work

You need to set ShaderEditor as live wallpaper first.
Go to system **Settings → Display → Wallpaper → Live Wallpapers** and choose **Shader Editor**.

As soon as Shader Wallpaper is active live wallpaper, you can change what shader is running from app menu with **Set as wallpaper** and **Update wallpaper**.

## Can the lock screen show another shader than the home screen?

Yes, where your shaders are files. Open the shader and tap **Use on lock screen**
in its menu (⋮), or choose it in **Settings → Wallpaper → Lock screen**. For one
on both again, choose **Always same as wallpaper** there. If the lock screen keeps
another picture, set ShaderEditor for it, too, on the screen Android opens.

## Why can’t both cameras be opened at same time?

This is system limitation.
Android only allows one camera to be opened at a time.
No app can use both front and back camera simultaneously.

## Which time is `date`, and can a shader tell the lock screen apart?

`date` and `daytime` are your local time. `uniform highp int utcOffset;` is how many
seconds it is ahead of UTC, summer time included (3600 in Berlin in winter),
so `date.w - float(utcOffset)` counts from midnight UTC, for a sun or a moon.

`uniform int screenLocked;` is 1 while the lock screen shows, so a live wallpaper can
draw another picture there. It needs no permission. Right after unlocking with
a fingerprint the first frames may still say 1.

## How does a shader know whether the camera or the microphone brought something new?

Declare `uniform int cameraBackFrameCount;` (or `cameraFrontFrameCount`), and beside
`uniform highp sampler2D microphoneSamples;` a `uniform int microphoneSampleCount;`.
Each says how much is new since the file was drawn last: pictures of the
camera, samples of the sound. It is 0 where nothing is new and -1 where there is no camera or microphone, or no permission. So a
motion detector compares pictures only when a new one came.

## How does a shader read every touch or sensor reading?

Declare a list by its name, no line needed: `uniform vec4 touchEvents[32];`, or
`accelerometerReadings`, `gyroscopeReadings`, `magneticReadings`, `lightReadings`, `pressureReadings`,
`proximityReadings`. It holds what came since the file was drawn last, the oldest
first, and the row after the last has `w = -1`. `uniform int touchEventCount;`
says how many rows there are, -1 where the device has no such sensor. The
plain `vec3 gyroscope` and the like stay the newest value.

Android corrects the gyroscope and the magnet by a guess of its own, which can
take away a magnet you hold to the phone. `gyroscopeUncalibratedReadings` and
`magneticUncalibratedReadings` are what the sensors said before that. Not every
phone has them; then the count is -1. The guess is the difference to
`gyroscopeReadings` and `magneticReadings`.

## How does a shader see single notifications?

`uniform vec4 notificationEvents[32];` lists those that came and went since
the file was drawn last: `x` is the colour as 0xRRGGBB (0 for none), `y` is 1
for an ongoing one, `z` is 4 * number + what (1 comes, 2 is there, 3 goes, 0
this number has none), `w` the seconds since the row before. `uniform int
notificationEventCount;` says how many rows there are, -1 without
notification access. No text, title or app name is ever given.

## How does a shader know how the camera exposed a picture?

`uniform vec4 cameraBackExposures[32];` (or `cameraFrontExposures`) beside the
camera's sampler has a row for each picture: `x` is the exposure time in
seconds, `y` the ISO, each -1 where the phone does not tell, `z` how many
pictures came since (0: it is the one shown now), `w` the seconds since the
row before. A picture's light divided by `x * y` stays the same while the
camera brightens or darkens by itself. The colour you read has the camera's
curve on it, so undo that first, roughly with `pow(color, vec3(2.2))`.

## How does a shader know what a picture costs the battery?

`uniform vec4 batteryReadings[32];` has a row a second while the shader is
drawn: `x` is amperes, positive into the battery, `y` volts, `z` degrees
Celsius, `w` the seconds since the row before. `x * y` is watts. The current is
what the phone says, not corrected: Android asks for microamperes and positive
for charging, and some phones give milliamperes (a thousandth of the value) or
the other sign. It is what the whole phone draws, so compare two pictures at the
same brightness, and unplugged. `uniform int batteryReadingCount;` says how many
rows there are, -1 where the phone does not tell the current.

## How does a shader know the weather?

In debug builds, once a place is set: in Settings, Weather, or with **Set place**
where a shader that shows the weather offers it. `uniform float weatherRain;` and
`weatherSnow` are millimetres an hour, `weatherTemperature` is in degrees Celsius,
`weatherCloudCover` goes from 0 to 1, `uniform vec2 weatherWind;` is in metres a
second and points where it blows to, `uniform highp float weatherVisibility;` is in
metres, `uniform int weatherThunder;` is 1 in a thunderstorm. Without weather
they read a dry, calm day of 15 degrees, and `uniform highp float weatherAge;` is
-1. `uniform vec3 location;` is the latitude and longitude, with `z` 1 if the
place is known. The weather comes from [Open-Meteo.com](https://open-meteo.com/)
([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)).

## How does a sound follow what the picture works out?

In the file `#pragma se sound` names, write `#pragma se input "hero.frag"` and
`uniform sampler2D hero;`, as in any pass. It reads the picture that pass
finished last, black before the first. At most 64 KB of a frame can be read:
128x128 pixels of `rgba8`, or 64x64 of a format with more bits. If the error
says it is more, put a small pass between that reads the large one, say by
its mipmaps, and let the sound read the small one. On Android 6 a sound
reads black.

## How does a shader keep its text clear of the bars?

`uniform vec4 coveredEdges;` holds how many pixels of the picture something lies
over at the left, bottom, right and top: Android's bars while they show, a
camera cutout, the keyboard and the app's own bars and sheets. Put what must
be seen inside `coveredEdges.x` to `resolution.x - coveredEdges.z` and `coveredEdges.y` to
`resolution.y - coveredEdges.w`. It is 0 where nothing is in the way.

## `time` uniform loses accuracy / framerate drops over time

Most probably `time` is medium precision float in fragment shader.
That is default on many devices and it eventually loses precision.

Try high precision if hardware supports it:

```glsl
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
```

Or use `second`, `subsecond`, or `ftime` uniforms instead.
See issue [#10](https://github.com/markusfisch/ShaderEditor/issues/10#issuecomment-160463706) for details.

## How can a shader that changes its picture every frame run at the same speed on every screen?

A shader that reads its own previous frame (`backbuffer`) and moves or fades
it a little in every frame runs twice as fast on a screen that draws 120
frames a second as on one that draws 60.

Use `uniform float timeDelta;` and move by what the frame took:
`position += speed * timeDelta;`. `timeDelta` is the time between the frame
before and this one in seconds. It is 1/60 on the first frame and on the
first after a pause, and never more than 0.5 (or than the time of two
frames, where the shader asks for fewer than four a second, see below).

`uniform float frameRate;` is the number of frames per second, counted over
half a second, and 60 until it was counted for the first time. Use it where
whole frames matter, such as "every fourth frame at 60 frames a second".
It is not `1.0 / timeDelta`, which jumps from frame to frame.

`#pragma se pass orientation=portrait` (or `landscape`) in the running file
holds the screen that way up in Full screen and in the preview. Android ignores
it in split screen and on tablets and opened foldables.

In a shader file, `#pragma se pass fps=20` draws at most 20 times a second
(1 to 240). In the file that runs it is the whole picture, which saves
battery; in a pass it is that pass alone, and whoever reads it gets its last
picture in between. A simulation that steps once a frame so runs at the same
speed on every screen that draws at least that often.

`#pragma se pass steps=32` draws a pass up to 64 times each time it is drawn,
so that a simulation that carries a value one pixel per run reaches 32 pixels
in a frame. Each run reads what the run before drew, with
`#pragma se input self frame=previous` above its sampler or in `backbuffer`;
the other passes see the last run. In a pass that runs several times, `frame`
counts the runs, so declare it `uniform highp int frame;`, or it may wrap
after seconds. A build draws at most 1024 runs in a frame.

`#pragma se loop 64 turns="count.frag" "b.frag"` draws this file and `b.frag` in
turns, as often as `count.frag` says: a pass with
`#pragma se pass size=1x1` and `out highp uint`, from 0 to 64. The number holds
two or three frames later, so a turn too many must change nothing. With 0
nothing of the loop is drawn and its last picture stays; tiles that `where=`
marks in such a frame are not gathered for later.

`#pragma se pass where="busy.frag"` draws a pass only where it is needed:
each pixel of the small pass `busy.frag` stands for one tile, which is drawn
where its red is not 0 and keeps its picture elsewhere, so a world that rests
costs little. `#pragma se pass size="life.frag" scale=0.0625` in `busy.frag`
makes tiles of 16 by 16 pixels. Mark whatever may change next, a tile beside
a moving one too, and give the small pass no lower `fps` than the large one.
It needs `#version 300 es`.

A line above a constant makes it a control, a value others can turn without
touching your code:

```glsl
#pragma se control min=0 max=1
const float DROPS = 0.5; // how much rain there is
#pragma se control choices="Street, Neon, Harbour"
const int LIGHTS = 0;
#pragma se control "Mist colour"
const vec3 MIST = vec3(0.48, 0.60, 0.80);
#pragma se control min=0 max=2
uniform float time;
```

The name in quotes is optional (`DROPS` is "Drops"); a `float` needs `min` and
`max`, an `int` those or `choices`, a `vec3` is a colour and takes neither.
Write the declaration on one line, with a plain number such as `0.5`, `.5`,
`1e-3` or `-2.0`; your value stays in the code. `uniform float time;` is the
speed: it must range from at least 0 to above 1. A control may be in an
include, once for each file and constant, but not inside `#if`, except the
`#ifndef` guard of the include.

## How do I use a shader as the screensaver?

In the app, open **Settings** and, under **Screensaver**, tap **Turn on in
Android**: switch the screen saver on there and choose **Shader Editor**. It
shows the shader of your wallpaper. To show another one, choose it under
**Screensaver → Shader**. It keeps a copy, so choose it again after you change
it; the row then says "changed since". Android starts it while the phone
charges or sits in a dock; a touch ends it.

## How can wallpaper animations continue after a pause?

Use `uniform highp float runtime;` instead of `time` for animation time.
`runtime` counts seconds between rendered frames and excludes pauses.
The first frame after a pause uses the same value as the last frame before it.
Unlike `time`, it survives surface and OpenGL context recreation.

The active wallpaper saves its runtime per shader when hidden, changed, or
stopped, and restores it when loaded again. Editor and wallpaper previews
have separate, temporary runtimes which reset when a shader is loaded.
An abrupt process termination can lose time since the last save.

This preserves animation time, not backbuffer contents, random values, or
sensor input. Where your shaders are files, a wallpaper also goes on with what
it marks `keep=yes`, with the `runtime` of that moment, after a restart too.
It is saved less often, so the last seconds, for a large picture minutes, can
be lost. **Update wallpaper** sets it back to the state in the editor. As with `time`, floating-point precision decreases over time;
use high precision where supported.

## How does backbuffer work?

Declare backbuffer like this:

```glsl
uniform sampler2D backbuffer;
```

Then sample previous frame with something like:

```glsl
vec4 prev = texture2D(backbuffer, uv);
```

This enables stateful effects like trails, blur, feedback, and cellular automata.

If you add `///p:noise` after declaration, backbuffer starts with noise texture instead of black:

```glsl
uniform sampler2D backbuffer;///p:noise
```

## Can I paste ShaderToy code directly?

Yes.
If pasted code contains `mainImage()`, ShaderEditor automatically converts common ShaderToy names:

- `iResolution` → `resolution`
- `iGlobalTime` → `time`
- `iMouse` → `mouse`
- `iDate` → `date`

A wrapper `main()` is generated automatically.

## Which keys does the editor know?

With a hardware keyboard, on Android 7 and later, **Meta+/** shows the keys that
work right now.

| Key | Does |
|---|---|
| Ctrl+S | Save |
| Ctrl+Tab | Back to the file looked at before |
| Ctrl+F | Find |
| Ctrl+H | Replace |
| Ctrl+G | Go to a name or line |
| Ctrl+Z | Undo |
| Ctrl+Shift+Z, Ctrl+Y | Redo |
| Ctrl+/ | Comment out or in |
| Alt+Up, Alt+Down | Move lines up or down |
| F12 | Definition of the name at the caret |
| Shift+F12 | Uses of the name at the caret |
| F2 | Rename the name at the caret |
| Ctrl+Q | Look up the word at the caret |
| Alt+Left | Back to where the last jump came from |
| Alt+Enter | The first fix of the caret's line |

Where your shaders are not files, there are only Ctrl+S, Ctrl+Z, Redo, Ctrl+Q
and Alt+Enter.

## How do I import or export shaders?

Use **Settings → Import/Export Database** to back up and restore entire shader collection, including textures.

On older Android versions (below 10), you can also export individual `.glsl` files to `Downloads/ShaderEditor`.

## Can I use custom textures?

Yes.
Open **Menu → Add Uniform → 2D Textures** or **Cube Maps** tab.
Pick image, crop if needed, set sampler parameters like wrap and filter, and ShaderEditor inserts uniform declaration into code.

## What is `#define SHADER_EDITOR`?

ShaderEditor injects this line automatically into every shader:

```glsl
#define SHADER_EDITOR 1
```

Use `#ifdef SHADER_EDITOR` when you want code that only runs inside ShaderEditor.
Useful for portable shaders shared with other GLSL environments.

## What fonts are available?

Several popular coding fonts are built in, including **JetBrains Mono**, **Fira Code**, and **Source Code Pro**.
Ligature support can be toggled independently.

Choose font in **Settings → Editor → Font**.

## How do I change render resolution?

Use quality spinner in toolbar.
Values range from `1/32` up to `2×`.

Lower values render at fraction of screen resolution and can greatly improve performance or battery life.
Each shader remembers its own quality setting.

## Where can I learn more about shaders?

### Basics

- [The Book of Shaders](https://thebookofshaders.com/)
- [An Introduction to Shaders](https://aerotwist.com/tutorials/an-introduction-to-shaders-part-1/)

### Advanced

- [The OpenGL ES Shading Language](https://www.khronos.org/files/opengles_shading_language.pdf)
- [OpenGL API documentation](https://docs.gl/)
- [GLSL Programming](https://en.wikibooks.org/wiki/GLSL_Programming)
- [Best Practices for Shaders](https://developer.apple.com/library/content/documentation/3DDrawing/Conceptual/OpenGLES_ProgrammingGuide/BestPracticesforShaders/BestPracticesforShaders.html)
