# Importing from ShaderToy, offline

Status: design for the offline import decided on 2026-11-15. Nothing here uses the network, a key or a new permission. Opening a shader by its link and browsing wait for the answer of ShaderToy's operators and are not part of this.

## The short version

- **What you can do.** Get a shader out of ShaderToy yourself, as JSON, and hand it to the app: share it, open the file with the app, or paste it. The app makes a folder in the library with one file per tab, wired as passes, and opens it.
- **What it becomes.** Image is `main.frag`. Buffer A to D are `bufferA.frag` to `bufferD.frag`. Common is `common.glsl`, included by every pass. The author's code is not edited: the import puts its lines above it, as ShaderToy does.
- **What it is honest about.** Whatever cannot be carried over is named three times: in a dialog right after the import, in the folder's `README.md`, and in a comment at the line. Nothing is replaced by a guess. A missing texture reads black and says so.
- **What is not supported.** ShaderToy's own pictures, cubemaps, volumes, music and videos (the app does not ship or fetch them), the keyboard, cubemap and volume passes. The webcam, the microphone and the Sound tab are not carried over: the app has a camera, a microphone and sounds of its own, which the import does not attach or write. A tap at a channel's line connects the microphone, or what the phone plays, to it (2.8); the import alone never makes a shader listen.
- **Pasting or sharing a single tab** writes what the import writes for a tab; a channel is not connected until a tap says what it reads.
- **Frame time.** `iTimeDelta` and `iFrameRate` are two builtins of the app, `timeDelta` and `frameRate`, with ShaderToy's rules; every shader may use them.
- **Checked against the site itself.** The mapping was read in the script ShaderToy's own pages run, in a browser, without a login or a key (2026-11-15). Section 7 says what that covered and what is still unverified.
- **Several tabs without JSON** (copying each tab's code on the phone) need a small form in the New sheet. The converter for it is built and tested; the form is not wanted (section 8).
- **GLSL.** An import is always `#version 300 es`, as ShaderToy is. A phone with OpenGL ES 2.0 only cannot run it and the app says so.

## 1. What a person can get out of ShaderToy

Three forms exist. Each line says how sure it is.

### 1.1 One tab's code

Select all in the editor on the site, copy, paste into a shader of the library. This works today for a shader that has only the Image tab and stays as it is (UX 8).

It cannot carry a shader with buffers: the code of a tab does not say what `iChannel0` reads. That is set in a panel under the editor and exists only in the JSON.

### 1.2 JSON

Two shapes were found as real files, and both are accepted. They hold the same things under slightly different names.

| | The API's answer | The site's own shape |
| --- | --- | --- |
| Outside | `{"Shader": {…}}` | `[{…}]`, a list of one |
| Inside | `ver`, `info`, `renderpass` | the same |
| An input | `ctype`, `src`, `id` a number | `type`, `filepath`, `id` a string |
| Buffer A to D | ids 257 to 260 | ids `4dXGR8`, `XsXGR8`, `4sXGR8`, `XdfGR8` |
| Checked on | four real files | one real file |

In both, `info` has `name`, `username`, `id` and `description`. A pass has `type` (`image`, `buffer`, `common`, `cubemap`, `volume`, `sound`), `name`, `code`, `inputs` and `outputs`. An input has `channel` (0 to 3) and `sampler` with `filter` (`linear`, `mipmap`; anything else is nearest), `wrap` (`clamp`; anything else repeats), `vflip` and `srgb`, the last two as the strings `"true"` and `"false"`. A buffer's `outputs[0].id` is the id that inputs name to read it.

Also accepted, because it follows from the two: the object alone, without `Shader` around it and without the list; and either spelling of a key in either shape.

Where this was checked:

- The API's shape: four files of `GabeRundlett/shadertoy-api-shaders` on GitHub, which are saved API answers, read 2026-11-15. It matches the type definitions of two open-source clients (`repi/shadertoy-browser`, `ivoleitao/shadertoy_api`).
- The site's shape: the site itself. The script of a public shader's page (`https://www.shadertoy.com/view/4cVSRw`, read in a browser on 2026-11-15) loads a shader with `Effect.Load`, which wants `ver` to be `"0.1"` and reads `renderpass[]` with `type`, `code`, `inputs[]` (`channel`, `type`, `id`, `filepath`, `previewfilepath`, `sampler`) and `outputs[]` (`channel`, `id`), and writes the same with `Effect.Save`. The four buffer ids were seen on that page's own data. A file in this shape in a public repository (`CreativeCodeBerlin/creativecode.berlin`) agrees.

How a user gets JSON, honestly:

- **Anyone's shader, with an own API key:** open `https://www.shadertoy.com/api/v1/shaders/<id>?key=<key>` in the browser and share or save the page. This works on a phone. The site's how-to says: a key is free but "requires a Shadertoy account with Silver or Gold status", "API use is limited to 1500 requests per month", and the shader's privacy must be "Public + API".
- **A visitor on a shader's page gets no export.** The page of a public shader offers Share (a link and an embed), Render Image and a recording, and nothing that hands out the shader. Checked on the page named above, not signed in.
- **One's own shader:** the site has a control that "exports this shader" on the signed-in user's profile. It was not opened, because that needs a login; what it writes is not verified. `Effect.Save` suggests the site's shape.
- **From a desktop:** a browser's developer tools show the page's own data in the site's shape. The file then has to reach the phone.

So on a phone, someone else's shader comes as JSON only through the API with one's own key. That is why the tab form below matters, and why browsing waits for the operators.

### 1.3 Several tabs, as code

The user copies each tab in turn. Three ways to hand them over were compared for a shader with Common, Buffer A and Image and two channels to wire:

| Way | What the user does | Where it goes wrong |
| --- | --- | --- |
| One text, tabs separated by a line the app knows | 3 copies, 3 pastes into one text, 3 separator lines typed exactly, channel lines typed by hand | A mistyped separator; tabs in the wrong order; the app can only refuse the whole text |
| One paste per tab into files | Per tab: New file, type its name, paste. Then type the `#pragma se input` lines by hand | Wrong names; a forgotten `frame=previous` on a buffer that reads itself, which is a cycle error |
| A form: **From ShaderToy** in the New sheet | Per tab: copy on the site, tap **Paste** beside the tab's name. Per channel the code uses: pick what it reads from a list | A tab pasted into the wrong row; the row shows its first line to check |

**Chosen: the form.** It needs no typing, and what the code cannot say (the channels) is asked for, one tap each, only for the channels the code names. It lists Image, Common, Buffer A to D; a tab left empty does not exist. Until a channel is picked it reads black and the result says so.

The form lives in the New sheet, which is being rebuilt elsewhere right now. The converter takes "a name and the text of each tab" today and is tested with it; the form is the remaining step.

## 2. The mapping

Semantics marked **site** were read on 2026-11-15 in the site's own script, as the page of a public shader loads it in a browser (`https://www.shadertoy.com/view/4cVSRw`), and in its how-to page. No login, no key, no API call. The script is minified, so names of its locals are not quoted here; the text that matters (shader headers, type names, numbers) is readable. Semantics marked **engine** are this app's and were read in its code. Section 7 lists what is still unverified.

### 2.1 Tabs become files

| ShaderToy | File | Role |
| --- | --- | --- |
| Image | `main.frag` | the running shader |
| Buffer A to D | `bufferA.frag` to `bufferD.frag` | passes |
| Common | `common.glsl` | included by every pass, before its code |
| Cube A | `cubeA.glsl` | kept, not run; a warning |
| Sound | `sound.glsl` | kept, not run; a warning |
| (none) | `empty.frag` | what a buffer holds before the first frame |
| (none) | `README.md` | title, author, link, licence note, the list of files, the warnings |

A buffer's letter comes from its output id (table in 1.2), then from its name ("Buffer A", "Buf A"), then from its place among the buffers.

### 2.2 Which frame a buffer read sees

**Site:** in each frame the script collects the passes by type, volume, buffer, cubemap, image, sound, each type in the order the passes stand in, and draws them so: the buffers in their order, then Image. Every buffer keeps two pictures; a pass draws into the one that was not drawn last and then makes it the last, and a read gets the last one finished. So a read of a buffer drawn earlier in the frame sees this frame, and a read of the buffer itself or of a later one sees the frame before.

The import writes exactly that:

| The pass reads | Line the import writes |
| --- | --- |
| a buffer drawn before it | `#pragma se input "bufferA.frag"` |
| itself | `#pragma se input self frame=previous` |
| a buffer drawn after it | `#pragma se input "bufferB.frag" frame=previous` |
| any buffer, from Image | `#pragma se input "bufferA.frag"` |

The app orders the passes of a frame from these lines (SPEC 6), so it draws them as the site does without being told an order.

### 2.3 How a buffer is read

| ShaderToy | The input line | Note |
| --- | --- | --- |
| `filter` linear | `filter=linear` | |
| `filter` mipmap | `filter=linear mipmap=linear` | the buffer's mipmaps are made after every frame, as on the site (SPEC 4) |
| any other `filter` | nothing (nearest, the app's default for a pass) | **site:** what is neither linear nor mipmap is nearest |
| `wrap` clamp | nothing (the default) | |
| any other `wrap` | `wrap=repeat` | **site:** it has two ways to wrap; what is not clamp repeats |
| `vflip`, `srgb` | nothing | **site:** only textures, videos and the webcam can be flipped |

**Site:** a buffer may be read with mipmaps, linear and repeating; a cubemap never repeats; the keyboard is always nearest. Where the browser cannot filter 32-bit float textures, the site reads a buffer with nearest whatever the setting says; the app's 16-bit targets are filtered as the line says.

One pass may read the same buffer once with nearest and once with linear. The import writes both lines. A device with OpenGL ES 2.0 cannot do that, and the engine refuses it when it builds, with its own message. The import never refuses it.

### 2.4 What a buffer holds

**Site:** buffers are `RGBA32F`, the size of the picture, and both pictures of each are cleared to (0, 0, 0, 0) before frame 0. There are at most four of them. When the picture's size changes, the site keeps what a buffer held; the app starts every buffer again (SPEC 7).

- **Format: `#pragma se output format=rgba16f` on every buffer.** The app also has `rgba32f`, which the import does not write: it cannot be read with `filter=linear` or mipmaps and needs `EXT_color_buffer_float` (SPEC 5). The other alternative, 8 bits, would silently break every shader that keeps positions, speeds or negative numbers in a buffer, which is most of them. On a device that cannot draw into half-float pictures the engine refuses the build and names the fix: "format=rgba16f needs … which this device does not have; use format=rgba8". The user can then decide; the import does not decide for them.
- **16 against 32 bits** is not detected. A shader that packs data into the bits of a float, or counts above 2048 in one, can differ. The README of every import with buffers says this in one line.
- **Size:** the default, the size of the picture. Equal.
- **Start: `initial="empty.frag"`**, a file that draws (0, 0, 0, 0), on every buffer whose earlier frame someone reads. The app's own start is (0, 0, 0, 1), and shaders test the alpha of a buffer to see whether they have run before. A buffer whose earlier frame nobody reads gets no `initial`, as that would be a warning of the engine.

### 2.5 The inputs every shader has

The author's code is left as it is. Above it the import declares the app's uniforms it needs and ShaderToy's names as ordinary variables, and a function that fills them; `main` calls it first. Only what the code names is declared.

```glsl
uniform vec2 resolution;
uniform float time;

vec3 iResolution;
float iTime;

void shaderToyInputs() {
	iResolution = vec3(resolution, 1.0);
	iTime = time;
}
```

Why variables and not a renaming of the text, as the single-tab paste does: a shader may have a local `time` of its own, and after a renaming `iTime` would silently mean that one.

| ShaderToy | Becomes | How exact |
| --- | --- | --- |
| `iResolution` (vec3) | `vec3(resolution, 1.0)` | equal (**site:** z is 1) |
| `iTime`, `iGlobalTime` | `time` | equal |
| `iTimeDelta` | `timeDelta` | equal, see below |
| `iFrameRate` | `frameRate` | equal, see below |
| `iFrame` | `frame` | equal |
| `iDate` | `date` | equal (**site:** year, month from 0, day, seconds of the day with their fraction) |
| `iMouse` | `mouse`, as a vec4 | equal, see below |
| `iChannelResolution[n]` | the size of what channel n reads, from `textureSize` | equal for a buffer (**site:** its size and 1) and for sound (512, 2, 1); a missing texture is 1 × 1 |
| `iChannelTime[n]` | 0 | equal for everything the import supports, a live microphone too (**site:** only a video and music have a time); for what the phone plays the app is not told where in the song it is |
| `iSampleRate` | `soundRate` | equal (**site:** the sound card's rate, "typically 44100 or 48000") |
| `fragCoord` | `gl_FragCoord.xy` | equal |
| `HW_PERFORMANCE` | 0 | **site:** 0 where the browser says it is a phone or tablet, else 1 |
| `mainImage` | called by the `main` the import adds | equal |
| `mainVR` | left alone | the picture is the one without a headset |
| `mainSound`, `mainCubemap` | not run | a warning |

`iTimeDelta` and `iFrameRate` are two builtins of the app, `timeDelta` and `frameRate`, made for every shader and with the site's rules (**site**):

- `timeDelta` is the time between the frame before and this one in seconds. It is 1/60 where there is no frame before: on the first frame, after a restart, and after a pause. It is never more than 0.5, or than two frames' time where the running file asks for fewer than four a second. In a pass with `fps=`, both are of the pass's own draws (SPEC 5).
- `frameRate` starts at 60. Frames are counted, and each time more than half a second has passed since the last count, the rate becomes the frames counted by the time they took. It is not `1.0 / timeDelta`. The app does not count a pause into it; on the site a hidden tab makes one low value.

`iMouse` (**site**): x and y are where the pointer is while it is down, and stay; z and w are where it went down. z is positive while it is down and negative after. w is positive only in the first frame after it went down and negative in every other, also while it is held. The app's `mouse` as a vec4 is exactly that: the engine tells one frame that a touch began.

The `main` the import adds, **site:**

```glsl
out vec4 shaderToyColor;

void mainImage(out vec4 c, in vec2 f);

void main() {
	shaderToyInputs();
	vec4 color = vec4(1e20);
	mainImage(color, gl_FragCoord.xy);
	shaderToyColor = vec4(color.rgb, 1.0); // a buffer: = color
}
```

It stands above the code, as on the site, so that a macro of the shader (`#define color …`) cannot change it. The order in a file is: version and precision, the `se pass` line of a buffer, the channels, the inputs, `main`, the include of Common, the code.

**A shader that already defines `main`** is not ShaderToy's form. That file is written as it came, with a warning, as today's paste leaves such text alone.

**A name of its own that is also one of the app's uniforms.** A shader that declares its own global `time` (or `resolution`, `frame`, `mouse`, `date`) and uses `iTime` would declare `time` twice. The import sees a declaration of that name outside every function and adds one line, `#define time shaderToyOwn_time`, after its own lines, so the shader's name is another one throughout. Its meaning does not change. A shader that says `#define time iTime` itself needs nothing and gets nothing.

### 2.6 Channels that are not buffers

The app neither ships nor fetches ShaderToy's media: their licence is not known (the research could not read it), and fetching is network use.

Such a channel is declared without an input. The engine then gives it an empty texture that reads black, and warns by itself: "iChannel1 is not connected". The project builds and runs.

Above the declaration the import leaves what it knows and a line ready to be switched on:

```glsl
// iChannel1 read a texture of ShaderToy (/media/a/52d2….jpg),
// which is not part of the shader. It reads black until you attach a picture; the file says how.
// Put a picture into this folder and take the "//" off the next line:
// #pragma se input "channel1.png" wrap=repeat
uniform sampler2D iChannel1;
```

The bundled noise is not used as a stand-in: it would be a different picture presented as the shader's, which is a silently wrong result.

Every warning starts with the file and the channel: "bufferA.frag: iChannel1 read …".

| Channel reads | Declared as | The warning goes on |
| --- | --- | --- |
| a texture | `sampler2D` | "a texture of ShaderToy (/media/a/….jpg), which is not part of the shader. It reads black until you attach a picture; the file says how." |
| a cubemap | `samplerCube` | "a cubemap of ShaderToy (…), which is not part of the shader. It reads black until you attach a picture; the file says how." |
| a volume | `sampler3D` | "a volume texture of ShaderToy (…), which the app cannot load. It reads black." |
| the keyboard | `sampler2D` | "the keyboard, which the app does not have. It reads black: no key is down." |
| the webcam | `sampler2D` | "the webcam, which the import does not attach the app's camera to. It reads black." |
| the microphone | `sampler2D` | "the microphone. It reads black until you connect yours at its line." |
| music, a music stream | `sampler2D` | "music (…), which is not part of the shader. It reads black until you connect the microphone or what the phone plays at its line." |
| a video | `sampler2D` | "a video (…), which the app does not play. It reads black." |
| Cube A | `samplerCube` | "Cube A, a pass that draws a cubemap, which the app cannot do. It reads black." |
| a buffer the shader lacks | `sampler2D` | "a buffer, which this shader does not have. It reads black." |
| a kind the import does not know | `sampler2D` | "something of the kind "…", which the import does not know. It reads black." |
| nothing, but the code names it | `sampler2D` | no warning: it read black on the site too |

A texture's settings go into the prepared line: `mipmap` becomes `mipmap=linear`, linear is the app's default for a picture, anything else becomes `filter=nearest`; a `wrap` that is not clamp becomes `wrap=repeat`. `vflip` false is noted in the comment, because the app always reads a picture upright (**site:** `vflip` true, the default, uploads the picture flipped, which is upright in GL). A cubemap's comment says which layout of the six faces the app reads.

The other warnings, word for word:

- "The Sound tab makes sound, which the import does not carry over. Its code is kept in sound.glsl and is not run."
- "The Cube A tab draws a cubemap, which the app cannot do. Its code is kept in cubeA.glsl and is not run."
- "The Volume A tab draws a volume texture, which the app cannot do. Its code is kept in volumeA.glsl and is not run."
- "main.frag defines main itself, so it was kept as it is, without ShaderToy's inputs."
- "The text holds 3 shaders; the first was imported."
- For tabs given as code: "main.frag: iChannel0 is not attached, because the code does not say what a channel reads. It reads black; the file lists the lines to choose from."

A channel the JSON attaches and the code never names is left out. The site draws such a buffer anyway and nobody sees it.

### 2.7 GLSL version

**Site:** the site compiles every tab as `#version 300 es` with `precision highp` for `float`, `int`, `sampler2D`, `sampler3D` and `samplerCube`.

The import always writes those six lines. The samplers matter: their default precision is low, which a device may take at its word and then cannot read what a float buffer holds. Emitting the older language "when the code allows" would need a judgment about the code that a text scan cannot make safely: `texture()`, `texelFetch`, integer operations and loops that the older language lacks are everywhere in ShaderToy code.

On a device with OpenGL ES 2.0 only, the engine says: "#version 300 es needs OpenGL ES 3.0, but this device only has OpenGL ES 2.0". The import itself works there; the project is ordinary files.

### 2.8 A channel that is sound

**Connect…** at the line of a channel nobody wired opens Add to shader; its page **Sound** has **Microphone** and **Playback** (what the phone plays). A tap adds the libraries `spectrum` and `fft` as **Notes** does (UX 4), writes one short pass beside the tab, and one line above the channel (Anton, 2027-01-02):

```glsl
#pragma se input "microphone.frag" output=sound filter=linear
uniform sampler2D iChannel0;
```

`microphone.frag` (`playback.frag`) reads the library's pass `fft.frag` and only lays its result out as ShaderToy does, so the tab's text stays as it is: 512x2, the spectrum in row 0, the wave in row 1, in red alone (green and blue 0, alpha 1). The language and the engine do not know ShaderToy. A second channel or tab of the folder reads the file that is there, also once it was changed by hand; a file of that name that is another stays, and the new one is `microphone 2.frag`. One Undo takes back the line and the files that came with it. Beside a `spectrum` older than version 7 the tap names **Look for an update**. Android's question comes with the first frame that reads it, as for every shader that listens; without the permission there is no tone and a wave at its middle.

The library gives the window exactly: `fft.frag` has a Hann window over all 2048 samples, and `evenLevel()` of `even.glsl` makes ShaderToy's Blackman window of it with the two neighbours of a tone.

| Number | Where it is from |
| --- | --- |
| 512x2, one channel of 8 bits, linear, clamped; spectrum in row 0, wave in row 1 | the site's player `effect.js`, in the copies of three public repositories (below) |
| the 512 lowest of 1024 tones, `soundRate / 2048` hertz apart (23.4 at 48000) | the same: 512 texels are filled of `frequencyBinCount` |
| the wave is the first 512 of the newest 2048 samples | the same: an array of 512 is given to `getByteTimeDomainData`, which starts at the oldest |
| `iChannelResolution` 512, 2, 1; `iChannelTime` 0 for a live microphone | the same |
| 2048 samples, smoothing 0.8, -100 to -30 decibels | the player sets none of the four, so they are the defaults of `AnalyserNode` (Web Audio API 1.1, section 1.8) |
| Blackman window, 1 / 2048, `floor(255 / 70 * (dB + 100))`, `floor(128 * (1 + x))` | Web Audio API 1.1, 1.8.3 and 1.8.6 |

The copies: `DustinBrett/daedalOS`, `liriliri/luna`, `CreativeCodeBerlin/creativecode.berlin`, which agree in this (read 2027-01-02; the site itself refuses a script's request, so its player of today was not read). Two differences. The site smooths once a frame; the app smooths by time, as the site does at 60 frames a second, so that the picture falls alike at 120 and in a wallpaper of 20. Where the site has no microphone it draws an invented sound; the app is silent. A tab converted before 2027-01 says 44100 for `iSampleRate`; converting it again gives the phone's rate.

## 3. Where it lands

```text
ShaderEditor/
  Ink Drop/
    README.md
    main.frag
    bufferA.frag
    bufferB.frag
    common.glsl
    empty.frag
```

- A folder in the library, named after the shader, like a saved copy of an example with several files. A name that is taken gets a number (`Ink Drop 2`), as New shader does it; characters a name cannot hold become `_`. A shader without a name is `ShaderToy`.
- Nothing existing is written over, ever.
- `main.frag` is written last, so a folder that was cut short has nothing that runs and does not look finished.
- **Undo:** an import makes files. It is undone by deleting the folder. There is no other undo, and the dialog after the import does not offer one.

The README:

```markdown
# Ink Drop

By wyatt on ShaderToy: https://www.shadertoy.com/view/4cVSRw

This shader is its author's work. The import found no licence at the
top of its code, so it is under Creative Commons
Attribution-NonCommercial-ShareAlike 3.0 Unported
(https://creativecommons.org/licenses/by-nc-sa/3.0/), ShaderToy's
default for shaders without a licence of their own: name the author,
no commercial use, share changes under the same terms.

## Files
- [main.frag](main.frag) Image: what you see
- [bufferA.frag](bufferA.frag) Buffer A
- [common.glsl](common.glsl) Common: code every pass includes
- [empty.frag](empty.frag) What a buffer holds before the first frame

Buffers keep 16-bit floats here; ShaderToy keeps 32-bit ones. A shader
that packs data into the bits of a float may differ.

## Not carried over
- bufferA.frag: iChannel1 read a texture of ShaderToy …
```

The licence is stated as the site's terms state it (read 2026-11-15): "If you do not place a license on a shader, it is protected by our default license: This work is licensed under a Creative Commons Attribution-NonCommercial-ShareAlike 3.0 Unported License." Authors place theirs in the comment the code begins with. When that comment, of Image first, then Common, then the buffers, speaks of a licence, the README repeats it instead ("Its code begins with this licence:" and the comment as a quote, at most 24 lines); it does not judge what the licence allows. The link is only written when the JSON has an id. The drawer orders the folder by this README (NAVIGATION 6.4).

## 4. What the user sees

**Starting an import**

| From | How |
| --- | --- |
| Another app | Share text or a file to ShaderEditor, or open a `.json` file with it |
| The clipboard | Paste the JSON into a shader of the library's root. The app asks, once: **Import from ShaderToy?** "This text is a shader from ShaderToy with its passes. Import it as a folder of its own? The text stays in this file; Undo takes it out again." **Import** makes the folder. JSON that is already in a file when it is opened is not asked about. A question that is open when the screen is made again (the device is turned) is asked again by the new screen |
| Several tabs | **From ShaderToy** in the New sheet (1.3), later |

What a text is, is told from its content (SPEC 2.1), never from a name: it is ShaderToy's JSON when, after any comments and blank lines, it starts with `{` or `[` and has a list `renderpass`. Any other text is handled as before.

**After it**

- The folder's `main.frag` opens and runs. The drawer shows the folder with its picture once it has run; **Running** lists its passes with their roles.
- If anything was not carried over, a dialog **Imported from ShaderToy** lists it, once: "The shader is a folder in your library now. Not carried over:", the items, and "This list is also in the folder's README.md." Each item is also a comment at its line, and a channel that reads black is in the engine's warnings while the shader runs.
- With nothing to say, the project just opens.

**When it cannot be imported**, one message says why and nothing is made: "Not imported from ShaderToy: it has no Image pass". The reasons, word for word: "the JSON is cut off or broken (line 12: …)", "ShaderToy answered with an error: Shader not found", "the list holds no shader", "it is not a shader of ShaderToy", "it has no list of passes ("renderpass")", "it has no passes", "pass 2 is not an object", "Buffer A (pass 2) has no code", "the inputs of Image are not a list", "an input of Image is not an object", "it has no Image pass", "it has two Image passes", "two passes write Buffer A". Several Common tabs are one `common.glsl`, in their order, as the site puts every Common above a tab's code. A folder that cannot be written whole is removed again and the reason is told.

**While it is made**, the screen behaves as for a shared text: nothing blocks, and a screen that is made again (turned, or brought back) shows the result or the failure. Parsing the JSON, converting and writing happen on the projects' queue, off the main thread. Taking the text out of the other app's file is today's read of a shared text, which is on the main thread; that is the same for every shared file and is not changed here.

The app is offered for `.json` files (types `application/json`, `text/json`) only in builds that have project mode on.

**Paste or Share of one tab.** In project mode, text that defines `mainImage` and no `main` (pasted into a shader of the library's root, or shared) is written as the import writes a tab (2.5): `#version 300 es`, its precisions and inputs, the code untouched, one Undo. A `mainImage` typed by hand is converted once its `{` stands, and the caret stays where it was in the text. The error row's **Convert from Shadertoy** writes the same, with `common.glsl` included where it stands beside the file. Release builds keep their old wrapping in GLSL ES 1.00. A `#version` line of the tab's own is dropped; `texture2D` and `textureCube` of older tabs are defined as `texture`.

**A channel nobody wired** reads black and draws. Its row says "iChannel0 is not connected" and offers **Its own last picture** (`#pragma se input self frame=previous filter=linear`; on ShaderToy only a buffer reads that, so where the lines of the conversion still stand the file is written as a buffer too: `format=rgba16f` and the alpha as drawn, which the screen and the thumbnail ignore) and **Connect…** (the pages of Add to shader: a picture, a shader, or a sound, 2.8), each one Undo. The row of every other sampler without an input says and offers the same, but has no page Sound. A picture chosen for a channel of a tab repeats (`wrap=repeat`), as ShaderToy does unless told otherwise; a `samplerCube` only offers **Connect…** (a pasted channel is one where only `textureCube` reads it). The format is written only where the phone draws `rgba16f`. A channel the tab declares itself is not declared again. Nothing is asked at the paste.

Such a picture starts as (0, 0, 0, 1), not ShaderToy's (0, 0, 0, 0): another start needs a second file (`initial="empty.frag"`), which a tap does not make.

## 5. Not done, and why

| Not done | Why |
| --- | --- |
| Anything over the network: open by link, search, browse | Decided: wait for the operators (key, limits, media) |
| ShaderToy's textures, cubemaps, volumes, music, videos | Licence unknown; not shipped, not fetched |
| The tab form | Needs the New sheet |
| The Sound tab | The app has sounds (`#pragma se sound`); the import does not make one of `mainSound` |
| Cubemap and volume passes | The engine has none of them |
| Keyboard, webcam, microphone, music, video as inputs | A phone has no keyboard; the camera is another kind of sampler here; sound is connected by a tap and never by the import (2.8); no video files |
| 32-bit float buffers | Written as `rgba16f` (section 3) |
| A buffer that keeps its content when the picture's size changes | The engine starts every history again on a new size (SPEC 7) |
| `st_assert`, the `iCh0` structs | Rare; they fail to compile with the compiler's message |
| Converting a tab pasted into a file of a folder | Unchanged rule (UX 8): files of a port are not rewritten one by one |

## 6. Open questions, with the default taken

1. **File names.** `bufferA.frag`, not `Buffer A.frag`: letters only, easy to type in an input line. Default taken.
2. **Buffers as `rgba16f` always.** A device without it gets the engine's refusal instead of a wrong picture. Default taken.
3. **The dialog after an import with warnings.** A dialog, not a bottom message, because the list can be long and must not vanish. Default taken.
4. **The pasted JSON stays in the file it was pasted into.** The app does not delete the user's text; Undo removes it. Default taken; the alternative is to take the paste back automatically after the import.
5. **A frame-time uniform in the engine.** Decided by the owner on 2026-11-15: yes. `timeDelta` and `frameRate` are builtins of the app (2.5).
6. **The JSON's `description`** is not copied into the README. It is the author's text and often long; the link leads to it. Default taken.

## 7. How this was checked

- **The converter** is a unit without Android in the project layer, with JVM tests on five shaders written for them in ShaderToy's JSON, in both shapes; none is from the site.
- **Every converted fixture prepares** with the engine's own preparation, the code that plans a build, without a diagnostic, as the bundled examples do. A buffer that reads itself has the same plan shape as the bundled Ink example.
- **Every converted pass compiles** as GLSL ES 3.00 with Mesa's standalone compiler on the desktop, after the engine's assembly (includes put in, host lines blanked): sixteen programs, no message.
- **On a device** (emulator, Android 16, OpenGL ES 3): JSON shared as text, a `.json` file opened with the app, a file shared, and JSON put into a shader each made the folder; the drawer listed it with its picture, and Running listed the passes with their roles. A buffer that reads itself drew the same trail as the same logic written by hand as a project, and its first frame showed that it started as (0, 0, 0, 0). Two buffers that read each other, with negative numbers, drew spreading waves. The shader with every unsupported input ran, listed its sixteen items in the dialog, and the engine warned at each channel that reads black. With a picture put into its folder and the prepared line switched on, the missing texture was read. A shader whose buffer moves by `iTimeDelta` kept pace with the clock at 59 and at about 28 frames a second, where one that moves by a fixed step fell to less than half, and `iFrameRate` read 60 and about 28. The paste question came back after a turn of the device. A share during a turn of the device arrived on the screen made again. A process killed during an import left no folder and nothing half-written; the share has to be repeated.
- **Against the site** (2026-11-15, in a browser, no login, no key, no API call; four pages: the how-to, the GitHub account the how-to names, and one public shader with three buffers and a Common): the order of the passes, which picture a read gets, the lines the site puts above a tab and its `main`, the buffers' format and start, every `i…` input with its values, what each kind of channel accepts, the site's JSON shape and the buffer ids, and that a visitor is offered no export. Five things the first version had from a copy were wrong or missing and are corrected: the precision of samplers, `wrap` (two values, not three), `filter` (what is not linear or mipmap is nearest), the volume pass, and several Common tabs. Two were inexact and are exact now: `iMouse.w` and the fraction of `iDate`'s seconds.
- **Still not verified:**
  - The how-to says "Official Shadertoy app: see our GitHub" and links `https://github.com/beautypi`, which says "This organization has no public repositories." No official source exists to read.
  - What the profile's "exports this shader" writes: it needs a login.
  - The API's answers were not requested; their shape rests on saved answers in a public repository and on the how-to's example.
  - The licence of ShaderToy's own textures, cubemaps, volumes, music and videos. The how-to documents how to fetch them through the API and says nothing of their licence.
  - Whether a 16-bit buffer is enough for a given shader.

## 8. Decisions of the owner after the offline import

- 2026-11-15: import offline now, and ask ShaderToy's operators before anything uses their API.
- 2026-12-06: with internet access the integration can be better; build it without waiting for their answer (built as opening a link through the documented API with the user's own key).
- 2026-12-19: very few people have the status that grants a key, and copying code by hand is "an awful way for mobile": it does not work well with several passes, and opening the shader's page can make the phone lag.

So a way in is good enough only when a link suffices, every pass comes along and the shader's page is never opened. Only the documented API does that, and the site's own endpoint stays unused, because it would pass over the authors' choice of "Public + API". The link import with a user's key is not landed; this is parked until the operators answer or somebody holds a key for the app.

