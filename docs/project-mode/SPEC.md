# Project format v1

Status: proposed implementation contract. MUST, MUST NOT, and SHOULD describe requirements. No claim of current app support is implied.

## Terms

| Term | Meaning |
| --- | --- |
| Project folder | The folder of the project a file belongs to: the nearest one upwards, beginning with the file's own, that holds a `shader-project.json` or a `main.frag`. |
| Root | The top folder the app may read: its own storage, or a folder Android granted. It bounds every path. It is no concept for the user, who sees an open file and the project around it. |
| Library | A folder whose code projects include, each from its own copy in `lib/<name>/` (section 8.1). |
| Running shader | The one text file whose output is shown. Also called the entry. |
| Pass file | A text file compiled as its own program: the running shader, or any text file named by an input. |
| Include file | A file pulled into a pass file by `#include`, beside it or from a library. |
| Kind | What a file is, read from its bytes: a picture, text, or other (section 2.1). |
| Role | What a file does in a build: running shader, pass, texture, include. It comes from how the file is referenced, never from its name, its folder or a guess at its content (section 2.1). |
| Language | What a text file is written in. It comes from the file's name through one table; GLSL where the table says nothing (section 2.1). |
| Input | A texture a shader reads: an image, a pass output, or an engine sampler. In GLSL it is a sampler uniform. |
| Host directive | A line that carries `se ...` for ShaderEditor, in GLSL a `#pragma se ...` line. ShaderEditor consumes it; the compiler never sees it. |

## 1. Project and entry

A native project is an ordinary folder used as a bounded logical file tree. Any folder granted by Android can be opened, including an empty, mixed-content, or read-only folder. Opening/browsing does not require a manifest or a runnable shader. The portable default entry is `main.frag`. Only the selected entry and its dependencies participate in execution. Directory names such as `passes`, `include`, and `assets` are conveniences, not semantic namespaces; the one name with a meaning is `lib`, where `#include <...>` looks (section 8).

An optional UTF-8 `shader-project.json` in a folder supports exactly:

```json
{
  "projectVersion": 1,
  "entry": "main.frag",
  "libraries": {"noise": "anna/noise@3"}
}
```

All fields are optional. `projectVersion` and `entry` default to the values shown, `libraries` to none; what it says is in section 8.1. A missing manifest permanently means v1 with portable default `main.frag`; it never means the latest format. This default does not prevent explicitly running another file. The manifest must be a JSON object. Duplicate keys, unknown keys, a version other than integer 1, a non-string entry, or a `libraries` that is not an object are errors. The first library that is not written as section 8.1 says is a warning on its line, whatever JSON value it has, every such library is left out, and the rest of the manifest stays in force. The warning is told with the build of a shader of that manifest's project, wherever the project lies, and no other folder's is. Entry resolves relative to the folder that holds the manifest and may name any file, whatever it is called; what the file must be is decided when it runs (section 2.1).

A folder with a `main.frag` needs no manifest to be a project. The manifest exists to make another file than `main.frag` the portable default, and to say where the libraries in `lib/` come from.

`README.md` is an ordinary file; the format never reads it. The drawer may use it to order a listing (NAVIGATION 6.4).

A file belongs to the project of the nearest folder upwards that holds a `shader-project.json` or a `main.frag`, its own folder first and the root last. The top of the app's own storage is where projects and loose files lie, and is no project itself, whatever it holds. The `entry` of that manifest (`main.frag` where it names none) is that folder's main entry (DECISIONS, A folder with a manifest is a project). A file with no such folder above it belongs to no project: it runs, and has no libraries, until Add library moves it, a `.frag` with its `.vert`, into a folder of its own as `main.frag`. Only what lies below the root is seen: where Android granted `Rain/passes` alone, its files do not know `Rain`.

A project is whole when everything it reads lies in its folder: it can then be moved, copied and shared as it is. A `"..."` reference may still leave the project folder with `../`, as in C, up to the root; the app adds one only where it moves or copies a file away from what the file names, and code used by several projects is a library (section 8.1).

Not decided for a project below the root; until it is, the rule below and Set default shader speak of the root:

- what the UI and UX do with its entry, such as what a tap or Run starts;
- whether a remembered Run this file choice wins over its entry, and for which of the two folders it is remembered;
- which manifest Set default shader writes, and where an invalid manifest below the root is reported.

One rule selects the running shader, and it applies identically on open, reopen, and refresh:

1. the file the user last ran in this folder (by tapping it or with Run this file), if it still exists;
2. otherwise the `entry` of a valid manifest in the root;
3. otherwise `main.frag`, if present;
4. otherwise nothing runs.

The three sources are tried in this order and the first that names a file wins; there is exactly one default at any time. A folder that has both a manifest and a `main.frag` runs the manifest's entry, because the manifest is the explicit statement and `main.frag` only the convention. The only question the rule asks of a file is whether it exists. It never looks into a file, so the choice cannot change while a file is being edited: a remembered file that is no longer text, or has lost its `main`, is still the running shader, and that is a render diagnostic on it (section 2.1), not a reason to run something else. A remembered file that is gone falls through to the next line.

The Run this file choice is app metadata remembered per folder. It never changes portable files. Set default shader writes the manifest entry and clears the remembered choice, so the two agree afterwards. An invalid manifest is a render diagnostic for every running shader in that folder, because its version may be unsupported, and the diagnostic of the folder when nothing runs; a configured entry that does not exist is a render diagnostic too. Neither blocks browsing or editing.

An opened loose document is a one-file project: it is its own running shader regardless of filename, and it has no siblings. An `#include` or a file input in it is a diagnostic that offers Open folder, and the chosen folder then opens as an ordinary project. Select the same document inside that folder when the provider can identify it; otherwise leave the selection to the user. Do not infer a parent from URI text, and do not merge a document grant with a tree grant. Database shaders are covered in section 12.

Format evolution: `projectVersion` changes only when a project that is valid today would change meaning. An addition that every earlier reader rejects (a new `se` command, option, source type, or manifest key) stays within version 1; an older app reports it as unsupported and never misrenders it. This is what keeps "no manifest means v1" true permanently.

Project names, thumbnail caches, editor state, storage locators, quality preferences, permissions, and installed wallpaper state are app metadata outside the portable tree.

## 2. Paths and file contents

A path reference is the text between two double quotes or, for a library, between `<` and `>`, taken literally. There are no escape sequences, in `#include` and in `se input` alike, so `"` and `\` cannot appear in a path. The manifest is JSON, so its `entry` string is decoded by JSON's own rules first; the decoded text must then be a valid path. Spaces and Unicode are allowed. `/` separates segments. Reject empty paths, NUL/control characters, absolute paths, drive-qualified paths, and URI schemes. Normalize `.` and `..`, rejecting any escape above the root. Resolve an input or a quoted include relative to the file containing that directive; `#include <...>` is the one other lookup (section 8). Path identity is case-sensitive; require exact spelling. Compare segments in Unicode NFC, so a name stored decomposed (common in archives made on macOS) matches the same name typed composed. Do not derive paths from `content://` URI text: map logical directory entries to opaque provider locators.

Different spellings that normalize to the same path identify the same resource. A project snapshot must reject duplicate normalized paths. If a provider cannot represent a project's distinct paths, report the conflict rather than renaming silently. Filesystem links and archive links must not escape the root; initially reject links rather than inventing link semantics. Version-control administration directories are not valid dependency targets and are omitted from project export: a path with a segment `.git`, `.hg` or `.svn` is an error.

Shader/manifest text uses UTF-8. A file is its author's text and is never changed to suit a compiler: a character outside printable ASCII is handed to the compiler as a space, at the last step before it and on its own line, in comments and in code alike. In a comment that changes nothing. Outside a comment it is a warning at its line, which says so; the shader is still built. One place is not a space: such characters at the end of a line of code, right behind a backslash, are left out, so that the line goes on in the next as it was written to, and the warning says that. A backslash in a comment is not meant by this. Accept an initial UTF-8 BOM and normalize CRLF/CR to LF while retaining original source locations. Parse host paths before any driver-facing ASCII sanitization. Do not strip Unicode characters out of filenames or mutate tokens to make invalid shader text appear valid. Preserve raw driver logs for diagnostic fallback.

An unreachable source file is not compiled; a broken experiment does not prevent the selected entry from running.

### 2.1 What a file is: kind, role and language

Three questions are asked of a file, and each has one answer from one place. A file's name answers only the third.

**Kind comes from the bytes.** A file is a *picture* when it starts with the signature of a supported image format, *text* when its bytes are valid UTF-8 within the size limit of a text file, and *other* in every remaining case. The signatures are one small table; adding a format is adding a row:

| Format | The file starts with |
| --- | --- |
| PNG | `89 50 4E 47 0D 0A 1A 0A` |
| JPEG | `FF D8 FF` |

The signature is looked at first, so a picture is never text. The name plays no part: `noise.png` holding GLSL is text, and `photo.txt` holding a JPEG is a picture. A build learns the kind of each file from the bytes it reads for that file anyway, the one read of section 10; telling a picture needs only its first bytes, and nothing is decoded to plan a build. Every file whose kind was looked at is one of the build's dependencies. Where a file is not read whole, a store reads its first bytes alone.

**Role comes from references.** Nothing is a shader, a texture or an include because of what it is called or where it lies:

- The running shader is the file the rule of section 1 selects.
- A file named by an input (`#pragma se input "..."`, or `initial="..."` of an output) is a texture when it is a picture and a pass when it is text. Anything else is an error on that line: `data.bin is neither a picture (PNG, JPEG) nor text`.
- An include is whatever `#include` names; it must be text.

A pass must have an entry point, which in GLSL is a function `main`: an input that names a text file whose source, with its includes, never mentions `main` is an error on the input line that names the file, `lib/noise.glsl defines no main, so it cannot be an input; include it instead`, because nothing could be drawn and the driver's message would point at no line of the user's. The same holds for the running shader, reported on the file. Text that mentions `main` is left to the compiler, which is the only judge of whether it defines one.

Options are checked against the kind once it is known: `frame=` on a picture, `mipmap=` on a camera, and a sampler type the source cannot be read as (section 3.1) are errors on the input line.

**Language comes from the name, through one table.** A text file's language is looked up by its name; GLSL is the language of every text file the table does not list. The table has one language that runs today:

| The name ends in | Language |
| --- | --- |
| `.frag`, `.glsl`, `.fs`, `.fsh` | GLSL |
| `.wgsl`, `.agsl`, `.sksl`, `.hlsl`, `.slang` | another shading language, which v1 does not run |
| `.json` | JSON, which is no shader |
| `.md`, `.markdown` | Markdown, which is no shader |
| anything else | GLSL |

The names other shading languages are known by are reserved, so that a file so named never means GLSL. As the running shader, as a pass or as an include, such a text file is an error that says so and how to fix it: `fx/blur.wgsl is named as a shader in another language than GLSL, which ShaderEditor does not run; rename it if it is GLSL`. Run this file is not offered on it. It is still text: it can be browsed, edited and shared, and a picture with such a name is a picture, because kind comes first. A text file named as JSON or Markdown is refused the same way, `data.json is named as JSON, which is not a shader; rename it if it is GLSL`. This is what lets a later version add a row for such a language without a new `projectVersion` (section 1): no project that is valid today changes its meaning.

One more name is kept for a later version, for the same reason: a file named `.obj` that an input or `initial` names is an error at that line (`fish.obj is a model, which this version does not use yet; it cannot be an input`), whatever it holds or whether it exists; an `.obj` nothing names is a file like any other. A `.vert` beside a pass is its vertex shader (section 5); one that no pass of the build stands beside or names is a file like any other. Whether `X.vert` is beside `X.frag` is looked up without reading it, so a pass without one does not depend on that name.

This table is the only place where the ending of a file name has meaning, and it is consulted only for text. Endings are compared without regard to case; path lookup stays case-sensitive (section 2). The endings of shading languages are also what the app offers itself for when another app opens a file, and what the folder list may use as a hint. The editor colours, completes and indents a file as the table's language says: GLSL as GLSL, JSON as JSON, and Markdown and the shading languages v1 does not run as plain text, never as GLSL.

**Names by convention.** None of this is enforced: a fragment shader that runs or is a pass is named `*.frag`, and code meant to be included is named `*.glsl`. The default name, the examples, the converter and the New sheet follow it. It matches what the common tools do: `.frag` is the stage extension of the Khronos tools and of most editors, and `.glsl` is what shader libraries use for files without a stage.

**A hint is not the truth.** A list of files may show an icon from the type a provider reports or from the name, because reading the first bytes of every listed file is too slow on document providers. That hint decides nothing: when a file is opened or used, its kind is read from its bytes. A picture named like a shader shows a text icon in the list and opens as a picture.

**Run this file** is offered on every text file whose own text defines an entry point, `main` in GLSL, whatever its name: a function `main` with a body where the text is compiled, so not one in an `#if 0` or another arm that is off. One in an arm that only the device decides counts; the build says whether the device compiles it.

## 3. GLSL and host directives

This section and section 8 describe GLSL, the one language of v1 (section 2.1). They keep two things apart. **The format** is what a host directive says: the command, the quoted path and the `key=value` options that follow `se`, what they mean (sections 3.2 to 7), and the rules of including (section 8). It does not depend on the language of the file. **GLSL's way of writing it** is the rest: that a directive is carried on a `#pragma` line, that an input attaches to a `uniform` sampler declaration, that an include is written `#include`, that a shader declares the engine's uniforms itself, and the rules about `#version`, conditionals, comments, line continuation and ASCII. A text file in another language would say the same things in that language's way (section 13).

Keep ordinary GLSL declarations, precision statements, functions, and version directives. Do not inject declarations for `time`, `resolution`, or other engine uniforms. Preserve the existing engine's supported language versions and builtin uniform API; never silently translate GLSL ES 1.00 to 3.00. A shader requiring an unavailable GLSL version fails with a capability diagnostic.

The engine generates only the source lines it generates today: `#define SHADER_EDITOR 1`, and the external-image extension that a camera sampler needs. Both follow `#version` and map to the generated-source origin of section 8. `#define FTIME_PERIOD` keeps its existing meaning for `ftime` and is read from each pass's assembled source: the first `#define FTIME_PERIOD` directive whose value is digits and dots counts, and comments mean nothing there, as for the compiler (`#define FTIME_PERIOD 4.0 // seconds` is 4; a definition inside a comment is none).

Seven host directives exist in v1; `se draw` belongs in the vertex shader of a pass (section 5):

```glsl
#pragma se input "assets/noise.png" filter=nearest wrap=repeat
uniform sampler2D noise;

#pragma se pass scale=0.5 fps=30

#pragma se output format=rgba16f
out vec4 speed;

#pragma se loop 8 "magnetic.frag"

#pragma se control min=0 max=1
const float DROPS = 0.5;

#pragma se draw points vertices=3000 blend=add

#pragma se sound "Tone.frag"
```

Every option has a default, so the short forms above are the common case. Sections 3.1, 3.3, 4.1 and 5 list all options.

The canonical spelling is `#pragma se input`, `#pragma se pass`, `#pragma se output`, `#pragma se loop`, `#pragma se control`, `#pragma se draw` or `#pragma se sound`: `se` is a complete namespace token, followed by a whitespace-separated command. `se.input`, `se::input`, and `se_input` are not aliases. Diagnose these recognizable unsupported ShaderEditor spellings with the canonical replacement. Match namespace boundaries: unrelated pragmas such as `sequence` must not be captured.

Whitespace may precede `#`, appear between `#` and `pragma`, and separate tokens as in preprocessing directives. Each host directive occupies one physical line. The quoted path follows the literal rule of section 2. Spaces/tabs separate arguments. Permit trailing `//` comments after the final argument. A line that holds a host directive or an `#include` is consumed whole, so it may carry one trailing `//` comment and no other comment: a block comment that starts, ends or lies anywhere on such a line is an error that says so. Nothing may stand between `pragma` and `se`: a `#pragma` with `se input`, `se pass`, `se output`, `se loop`, `se control`, `se draw` or `se sound` behind other text, a comment included, is an error that says to write the host directive right after `#pragma` (the compiler would read the line as an unknown pragma). Do not support macro expansion or line continuation in host directives: a `#pragma` line that ends in a backslash and would continue into a `se` directive is an error, never silently ordinary GLSL. Whitespace/comments between a completed annotation and its declaration are allowed.

Line continuation follows GLSL ES 3.00 in every file, whatever its `#version`: a backslash directly before a line end joins the next line to the current one before comments and directives are recognised. So a `//` comment or a `#define` that ends in a backslash continues on the next line, and a `#` on that next line starts no directive, no `#include` and no host directive. The editor colours text by the same rule, because both read the same tokenizer. A GLSL ES 1.00 compiler without continuation may read such a line as code; the app does not try to guess that.

Keys are case-sensitive. Reject unknown commands in the `se` namespace, unknown/repeated keys, malformed values, and trailing tokens. Preserve unrelated vendor/compiler pragmas for the GLSL compiler. Consume recognized host directives and replace them with mapped blank lines before compilation.

Use a comment-aware lexer. A pragma-looking string inside a comment is not a directive. The minimal declaration parser recognizes the grammar below; it is not a replacement GLSL compiler.

**Versions of the language.** A program is written in GLSL ES 1.00, 3.00, 3.10 or 3.20, as the `#version` of its running shader says, and runs where the context is of OpenGL ES 2.0, 3.0, 3.1 or 3.2 or newer (`CompiledSource.compiles`). The engine refuses a newer text than the context has before compiling it, with an error at that `#version` line that names what is needed and what the device has; any other number is the driver's to refuse. Each program has its own version: passes of 3.00 and 3.10 mix in one project, each reading the other's textures. Inside a program GL has one: a pass with a vertex shader says the same version, 3.00 or later, in both files, and the other file's line gets the error; a vertex shader the app makes starts in its pass's version. An included file is in the version of the shader that includes it (section 8). GLSL ES 3.10 gives a fragment shader `textureGather`, the bit functions and `gl_HelperInvocation`, among others. Its compute shaders, images, storage buffers and multisample textures are not offered: the app binds nothing to them, so a declaration of one outside a conditional block is an error at its line (inside one the driver alone judges). `textureGather`'s component and offset are constants, so they are no tuned numbers or controls.

### 3.1 Input attachment

```text
input-directive := #pragma se input [quoted-path | word] [input-option ...]
word            := self | microphone | sound
input-option    := frame=current|previous
                 | output=NAME
                 | filter=nearest|linear
                 | min=nearest|linear
                 | mag=nearest|linear
                 | mipmap=none|nearest|linear
                 | wrap=MODE | wrap=MODE,MODE
MODE            := clamp|repeat|mirror
declaration     := uniform [lowp|mediump|highp] sampler-type identifier ;
```

The sampling options are three independent choices, as in GL: the base filter, the mipmap mode, and the wrap mode. `filter` sets minification and magnification together; `min` and `mag` set them separately and cannot be combined with `filter`. `wrap` with one value sets both axes; with two values it sets the horizontal axis, then the vertical one.

For a pass, sampler-type is `sampler2D`, or `usampler2D` when what it reads is whole numbers (section 5); for `microphone` and `sound` it is `sampler2D`. For a picture it is `sampler2D`, or `samplerCube` to read the image as a cubemap (section 4). For source-less engine samplers, use their existing supported GLSL type (the supported camera sampler type). Validate capabilities through existing engine providers.

An input annotation applies to exactly one immediately following direct uniform declaration in the same file. Allow comments, whitespace, and a multiline declaration, but not another declaration, another directive, or a file boundary in between. Do not support annotated comma-separated declarations, arrays, structs, layout qualifiers, or macro-generated declarations in v1. Give a targeted error explaining the supported shape. Unannotated GLSL may use ordinary legal constructs independently of this attachment grammar.

There may be only one input annotation per declaration. `input` and `pass` are allowed only in pass files and at conditional-preprocessor nesting depth zero. They are forbidden in include files, by design and not as a temporary limit: a library function that needs a texture takes the sampler as a parameter, and the shader that includes it declares the input (DECISIONS, Libraries and textures). A control (3.3) names no file, so nothing is hidden: it may stand in an include. All three are forbidden inside `#if`/`#ifdef`/`#ifndef` blocks, except that a control may stand inside the guard of the include file it is in (3.3). They cannot attach across such a boundary. The lexer tracks conditional structure without evaluating GLSL expressions.

The variable name appears only in the GLSL declaration. Named-target syntax, `se bind`, `se sampler`, placeholder targets, and generated uniform declarations are invalid native v1 syntax.

### 3.2 Sources

A quoted path that names a picture supplies an image texture. A quoted path that names text supplies that file's default pass output (section 2.1). A shader output defaults to the current frame. `frame=previous` selects its previous completed frame. The `frame` key is invalid for images and where no source is said.

**The pass itself.** `#pragma se input self frame=previous` reads its picture before; `self` alone, or `self frame=current`, what its run just before drew in this frame, black in the first run (section 5), so in a pass that runs once it is an error that says to write `frame=previous`. In a `.vert` `self` is the pass the file belongs to, in a sound its block before. The sampler's name is the author's. There is one way to say it: a file that names itself by its path is an error at its line, `life.frag reads itself by its name: write se input self frame=previous`, with the button of section 5 that writes the project's files anew. So a file can be renamed or copied and still reads itself.

A uniform `backbuffer` without a line is the one default: it reads what `#pragma se input self frame=previous` above it would, at location 0. Shaders of the app's database have it, and it goes on working for good; completion, Add uniform and the examples write the line. Held by `SelfTest`.

**Outputs.** A pass writes to several textures when its text declares several `out` variables (`#version 300 es`): `layout(location = 0) out vec4 flow; layout(location = 1) out vec4 ink;`. The names and locations are GLSL's own; nothing is declared twice. `output=ink` on an input reads the texture of the variable `ink` of that pass, and an input without `output=` reads the only one there is. Where a pass has several, a read without `output=` is an error that lists them, whether of `self` or of another file, so that a number changed in another file never changes silently what is read; `backbuffer`, which has no line to say it, is the picture at location 0. `output=` applies to a pass only, like `frame=`, and composes with it: `frame=previous output=ink` is the `ink` of the frame before. `self` reads its own outputs the same way. Every output of a pass belongs to the same run, so what one input reads of several is always one frame of the pass, whichever of `steps`, `fps`, `initial`, Step, Restart, a turn or a lost context made it.

Only what is read gets a texture: a variable nobody reads is drawn to nowhere, and a pass whose only read output is `ink` holds the texture of `ink` alone. The running pass is the exception: with several out variables it keeps each of them, so that the passes sheet can show them all. When an edit changes which outputs are read, the pass starts again, as it does for any change of its targets, so that no output ever holds the frame of another run. The screen shows the output at location 0 of the running pass, also as a wallpaper; the passes sheet can show another. A pass with several outputs asks for each of them to be a `vec4`, or a `uint`, `uvec2` or `uvec4` for whole numbers (section 5); a pass with one output may write fewer floats, with or without `layout`. `int`, `ivec2` to `ivec4` and `uvec3` are errors at their line in both, which say what to write: what GL draws then is undefined, and it says so to nobody. Conditions are not judged, except that one location is floats or whole numbers of one size in every branch, since its texture is made before a branch is chosen: the names and locations of every branch of `#if` are the pass's (a name at a location written twice is one), an output without `layout` in a condition is at location 0, and nothing that stands in a condition is checked as above; what the driver says of the branch it compiles stands. An include may guard its outputs with `#ifndef`.

Each of these is an error at its own line, in the words below or the compiler's own: an array of outputs (`out vec4 c[2]` or `out vec4[2] c`); an output without `layout(location = n)` where the file has several; a location that is not a number (a name, an expression; `0x1` and `01` are numbers, as in GLSL) or does not fit; two outputs at one location; a location beyond what the device writes (`MAX_DRAW_BUFFERS` and `MAX_COLOR_ATTACHMENTS`, the lower); an output that is not a `vec4`, `uint`, `uvec2` or `uvec4`; `output=NAME` where the file has no such variable, which lists the names it has; and a read without `output=` of a pass with several. Each output has the `format` said of it (section 5).

With no quoted path, the attached uniform must be a recognized engine-provided sampler. Its source remains that engine provider; the annotation only customizes legal sampling settings. A bare input directive with neither path nor options is an error. That is a camera, or `backbuffer`, where `self frame=previous` is understood; under any other name the line has to say what it reads, and the error offers a file and `self`. A file, or a word other than `self`, cannot be bound to the name of an engine sampler (`backbuffer`, `cameraBack`, `cameraFront`). The name of any other builtin is free for it, `uniform sampler2D level;` for a picture of a level: the engine writes a value only into a uniform of its type.

Examples:

```glsl
#pragma se input "passes/state.frag" frame=previous
uniform sampler2D previousState;

#pragma se input self frame=previous filter=linear
uniform sampler2D before;
```

A word without quotes names what is no file: `self`, or what the engine makes the texture of; `"microphone"` in quotes is still a file. The words are `self`, `microphone` and `sound`; any other is an error that says the word is unknown and that a file goes in quotes. `#pragma se input microphone` is complete as it stands, and takes `filter=`, `min=`, `mag=` and `wrap=` as for an image. `frame=` and `mipmap=` are errors that say they do not apply, and so is a sampler type other than `sampler2D`, or a uniform of a builtin's name, as for a file. The sampler's name is the author's.

```glsl
#pragma se input microphone
uniform highp sampler2D samples;
```

`samples` is a texture of 2048x1 half floats: the newest 2048 samples of the microphone, the newest at the right (x = 1), from -1 to 1, the same in `.r` and `.g` (and `.b`); the older the further left, and before the first sample 0. `highp` belongs on the declaration: without it GLSL makes the sampler `lowp`. The new uniform `int soundRate` is the samples a second, of the microphone and of the shader's own sound alike: the phone's own rate (mostly 48000), or 44100 where its microphone does not give that; a shader that has a uniform of that name follows the rule of every builtin name: an `int` is the builtin, another type is warned about and reads zero. The engine gives samples, never a spectrum: a pass makes one of them from the samples. Two passes of one frame read the same numbers; a pass with its own `fps` reads the newest at its draw. A pass that reads it is drawn in every frame, so the picture never rests, and nothing is recorded, uploaded or allocated per frame when no pass reads it. While the microphone is off (no permission, another app records, the picture is paused, a wallpaper stands still) the samples are the last ones, and silence before the first; a Step while paused shows the samples of the pause. A device without half-float textures refuses the input on its line, as for `rgba16f`; `filter=linear` needs half floats that filter (`OES_texture_half_float_linear` on OpenGL ES 2.0).

`backbuffer` and `self frame=previous` read the same history texture. Other engine uniforms continue to work under their existing names and types. An unannotated arbitrary sampler does not trigger file/library lookup.

Each declared input path is a required static dependency, even if the GLSL compiler optimizes the uniform away. Missing files and graph cycles remain errors. After linking, warn for an annotated input absent from active-uniform reflection; do not prune its declared dependency. Every active uniform should have a provider: the builtin table, or an input. A uniform without a provider reads zero (GL defines that; an engine on another API binds zeros; a sampler reads an empty texture of its kind: opaque black for a float sampler as before, 0 for an integer one, and a shadow sampler's comparison never passes) and is reported as a warning with its fix (Add texture for a sampler, the nearest builtin name for a likely typo). A builtin declared with the wrong type is a warning as well. The shader runs in both cases. The rule is stated in terms of providers so that it does not change when a later version lets a script provide values. Missing files, cycles, and malformed directives are errors, because then nothing can be built. A scalar a person can turn is a control (3.3); v1 has no other scalar-value directive: use GLSL constants or builtins.

### 3.3 Controls

A control is a value its author lets others turn, such as how much rain there is, a colour, or how fast the shader goes. The text keeps the author's value, so the shader runs unchanged where nothing reads the line: a compiler ignores a pragma it does not know. What somebody chose is kept beside the shader and handed to the build, never written into the text. A shader held back after the app ended on it offers no Adjust until Run, since every build of the panel runs it.

```text
control-directive := #pragma se control [quoted-name] [control-option ...]
control-option    := min=number | max=number | choices="WORD, WORD, ..."
declaration       := const [lowp|mediump|highp] float|int|vec3 identifier = value ;
                   | uniform [lowp|mediump|highp] float time ;
```

1. The line applies to the one declaration that follows, by the rules of 3.1 for what may stand between: comments and blank lines. The name is literal text of 1 to 40 characters. Without one it is the constant's name in lower case with `_` as a space and the first letter large (`GLOW_SIZE` is "Glow size"), and "Speed" for `time`. `min`, `max` and a choice are numbers and words in the form written for them: a number as GLSL writes it, `1.`, `.5`, `1e-3`, `-2.0`, with an `f` behind a number that has a point or an exponent; anything else is an error that says what to write.
2. The declaration is one line with nothing else on it, so that a value can take the place of the author's without moving a line. A `float` needs `min` and `max`. An `int` needs them, whole, or `choices`, counted from 0, each word 1 to 40 characters, no word twice, at least two. A `vec3` is a colour, its parts 0 to 1, and takes neither option. `min` is below `max`; the author's value lies within them (within the choices; a `float` is written with a point, an `int` as a whole decimal number, a `vec3` as `vec3(r, g, b)` or `vec3(v)`).
3. Or the declaration is `uniform float time;` with `min` at least 0 and 1 within the range. It is the speed of the clock, set once in a shader however many passes and includes it has, and it sets how fast `time`, `timeDelta`, `ftime`, `second` and `subsecond` go for all passes; `frame`, `date` and `fps` stay (ENGINE 2.7). A sound (4.1) that is heard keeps the phone's rate, so the speed does not change it.
4. The host builds the declaration with the chosen value in place of the author's, on the same line, as a literal GLSL of both versions takes there (a float always with a point and every digit it has, never `1e-7` rounded to `0.0`, a whole number as it is, a colour as `vec3(r, g, b)`). While somebody adjusts, it is a uniform instead, with a name no program has, and a `#define` from the constant's name to it takes the place of the pragma and the declaration, each line staying where it was; except where the language needs a constant there or the name means something else as well (a local, a field, a macro, `#ifdef`): then the value stays in the text (ENGINE 2.6). A value that is handed in is never trusted: not a number, or of the wrong length, it is the author's; else it is brought into the range, a whole number rounded. Tune changes the author's value in the text, as typing does, and on a control's own number stops at its `min` and `max` (a choice at its first and last, a part of a colour at 0 and 1), dragged or typed; the `#pragma` line widens the range. Speed stands on no number, so it has no Tune.
5. It may stand in a pass or in an include. Never in an `#if`, except the guard of an include file: its first directive `#ifndef NAME`, the next `#define NAME`, and the `#endif` that closes the first the last. A control is its file and its constant: an include read by two passes, or twice by one, is one control, and the same constant in two files is two. A file nobody reads has none.
6. Controls are listed in the order of the text: the running shader's, then those of its inputs in their order, each file's in the order its assembled text has them, and then those of the files that only start a pass; those of its sound (4.1) come last, and are adjusted as any other. The list carries file, constant, name, kind (float, int, choice, colour, speed), range, the author's value, the line of the pragma and of the declaration, and where the declaration and its value stand in that line. A control read only by a shader for `initial` shows at the next restart.

7. **What leaves has them as its own numbers**, so others see what was seen: Save a copy, Share, as text or ZIP, and Set or Update wallpaper write each chosen value that a build would use into the place of the author's, by rule 4, and change no other byte. The original, and what is kept beside it, stay. A value the author's number was typed over since goes along nowhere. Where Save a copy would use a file the library has and a value goes into it, the whole copy goes into a folder of its own. The speed has no number in the text, so a copy and what is shared have the author's; the wallpaper's snapshot keeps it beside its files. From then on the wallpaper has its own: what is chosen in the app does not move it. Held by `OwnNumbersTest`.

Held by `ControlLineTest`. `projectVersion` stays 1: a build of an app from before this section reports the line as an unknown command; one that never read `se` ignores it.

## 4. Image and sampler semantics

PNG and JPEG are the v1 image formats, told by their signatures (section 2.1). The import UI may decode other formats and copy a PNG into the project. HDR images, video files, and asset sidecars are out of scope. Camera inputs keep their existing engine contract.

Decode to RGBA8 numeric channel values with straight alpha; do not implicitly linearize sRGB. JPEG alpha is 1. Honor supported image orientation metadata. Normalize upload orientation so `(0,0)` denotes the image's lower-left corner consistently with pass textures. Do not silently resize or reduce precision to fit GPU limits; report the limit and offer explicit user action. Imports may offer a deliberate resize before copying.

| Source | filter | mipmap | wrap |
| --- | --- | --- | --- |
| Image | linear | none | clamp |
| Pass output, backbuffer | nearest | none, of another pass with `levels` nearest | clamp |
| Microphone and sound samples | nearest | not available | clamp |
| Other engine sampler | existing provider default | not available | existing provider default |

`clamp` means clamp-to-edge. Unsupported combinations (including GLES2 non-power-of-two images with `repeat`, `mirror`, or mipmaps, and external-texture constraints) fail clearly rather than changing sampling silently. The one exception is a pass output read with mipmaps where GLES2 cannot make them (below): it is read with its base filter and a warning, so the picture does not turn black.

**Mipmaps.** `mipmap=nearest` and `mipmap=linear` select the nearest level or blend between two levels; together with the minification filter they cover the four GL mipmap modes. An image's mipmaps are generated once at upload, when at least one input of the image asks for them. A pass output's, the backbuffer's included, are generated again after every draw of the pass, before anything reads it, when at least one input reads it with a mipmap filter; an output nobody reads with mipmaps has none and costs nothing, and of a pass with several outputs only those read with them do. GLES3 makes them for every target. GLES2 makes them only for a target whose size is a power of two (any size where the device names `OES_texture_npot`), for a half-float target only where half floats filter (`OES_texture_half_float_linear`), and for a 32-bit float target never; where it cannot, the input reads with its base filter and the build warns why, for example "a reads a.frag with min=linear instead of mipmaps: OpenGL ES 2.0 makes mipmaps only of a size that is a power of two, and the target is 1080x2424". `mipmap` on a camera is an error: the camera's texture has no mipmaps.

**Cubemaps.** An image input declared as `samplerCube` is a horizontal strip of six square faces, in the order +X, −X, +Y, −Y, +Z, −Z. The image width must be exactly six times its height. Square *i* from the left is face *i*; rows are stored top to bottom, which is the orientation GL expects for cube faces. `wrap` does not apply to cubemaps and is an error there. The import UI assembles the strip from six picked faces or repacks other layouts; the format has this one layout.

Sampling belongs to the input, not to the image or pass it reads. One source may have several consumers with different settings. On a GLES3 context use sampler objects; they are a context feature and work for every shader language version. On a GLES2 context apply each input's settings to the texture before the draw that uses it. Two inputs of one program that name the same source with different settings cannot be honored on GLES2: report a capability error that names both inputs. Do not copy textures to emulate sampler objects.

Library resources, including bundled noise, are inserted as project-local copies. There are no global references, implicit aliases, or background library updates. Export contains independent logical files. Bundled include files and bundled examples follow the same rule: what a user keeps is a copy, and an app update never changes a copy (EXAMPLES.md).

### 4.1 Sound

```text
sound-directive := #pragma se sound quoted-path
```

The shader that runs may name one other shader that makes its sound, at conditional depth zero and not in an include. The line has no options. A pass that the running shader reads keeps its own line for when it runs itself, unless it is the sound too; only the running shader's is heard, and Add pass writes it into the new pass, which then runs. The sound is no pass of the picture: nothing reads it as an input, and Uses, Rename, Share and the wallpaper's copy treat its file as that of an input.

Each pixel is one sample, from -1 to 1, `.r` left and `.g` right, 256 of them in a target of 256x1 `rgba16f`. The new uniform `int soundSample` is the first sample of the block, so a pixel's own is `soundSample + int(gl_FragCoord.x)`; in a pass of the picture it is the sample heard as the frame is drawn. Nothing is left out of a sound while it is made, because the block before would be missing: one made too slowly goes on from where it is and may stay behind `time`, so a picture that follows the sound reads `soundSample`, not `time`. `self frame=previous` is the block before. Where a sound that reads it has none, as after a time in which it was not made, or when an edit adds the line, it begins anew at sample 0; a sound that does not read it goes on from the picture's time. A sound reads pictures as a pass does, and the uniforms. These are errors on their line, each with its fix: a second `se sound`; one in a sound or in a vertex shader; `se pass` in the sound's file, `steps=` among it, because a sound is drawn once a block; the microphone and the camera as inputs of a sound, and `micAmplitude` and the camera's uniforms where the linked sound reads them, as GL says, so a `#define` hides none and a declaration in `#if 0` is none; another shader as its input; a file that is no shader.

`#pragma se input sound` in a pass of the picture reads what was heard last: the 2048 samples up to `soundSample`, as the microphone's, but left in `.r` and right in `.g`. It is made while silent too, as long as a pass reads it, and goes by the picture's time then. Where the running file has no `se sound` it is silence, with a warning on the line.

## 5. A pass and its target

Each independently compiled shader file may contain at most one `se pass` directive, at conditional depth zero. Included files cannot configure targets.

```text
#pragma se pass [scale=number | size=WIDTHxHEIGHT |
                 size=quoted-path [scale=number]]
                [present=nearest|linear]
                [fps=integer]
                [steps=integer]
                [levels=integer] [order=down|up]
                [orientation=portrait|landscape]

#pragma se output [format=r8|rg8|rgba8|r16f|rg16f|rgba16f|r32f|rg32f|rgba32f]
                [initial=quoted-path]
```

At least one property is required when the directive is present. `scale` and `size=WIDTHxHEIGHT` are mutually exclusive. Defaults are `scale=1` and `present=nearest`; those of an output are `format=rgba8` and no `initial`. Scale is a decimal greater than zero and no greater than one, written with at most six digits after the decimal point; no exponent, expressions or macros. It is compared and applied as that exact decimal. Size dimensions are positive decimal integers. Reject overflow and resource-limit violations.

Project render size is the engine's existing quality-scaled surface size (`round(surfaceDimension * quality)` at the inspected base), at least 1 per axis, so converted shaders render at the size they always had. Scaled pass size is `max(1, floor(projectRenderDimension * scale))`. Fixed sizes are independent of quality. The running shader's output is presented across the output surface. `present` on the running shader chooses how it is scaled when its size differs from the surface: `nearest` keeps pixels crisp and is the default, `linear` smooths. On any other pass file `present` has no effect. Texture orientation is consistent with the input rules. Existing wallpaper crop/offset behavior must be accounted for in the input-coordinate transform rather than independently guessed by every pass.

**Which way up.** `orientation` on the running shader says how the screen is held where the picture is alone on it: in Full screen and in the preview activity, from the moment the build draws until it is left. `portrait` is the one upright way, so that on a phone `gravity`, which has the device's axes, always fits the picture; `landscape` allows both sides, as the system's rotation settings let it. The editor turns as ever, and a wallpaper is as its launcher shows it. A shader without it holds nothing, and on any other pass file it has no effect. Android ignores the wish in multi-window mode, so in split screen ([activity element](https://developer.android.com/guide/topics/manifest/activity-element#screen)), and on screens with a smallest width of 600 dp or more, tablets and opened foldables, for apps that target Android 17 as this one does ([Android 17](https://developer.android.com/about/versions/17/behavior-changes-17)); a device maker may also letterbox the activity in place of turning it. The turn that entering asks for is a turn like any other: in Full screen the shader starts anew, in the preview every turn, also one without the line, is only a new size: the shader is not built again, and only what depends on the size of the picture starts again (section 7).

**How often it is drawn.** `fps` is a whole number from 1 to 240: the most often the pass is drawn a second; without it, it is drawn in every frame. On the running shader it is the whole picture: the host asks for frames only that often, the screen and the GPU rest in between, and a limit the user chose holds in its place, higher or lower than the file says; without a choice the file's holds. On any other pass it is that pass alone. On the frames between, nothing is drawn or copied for it: who reads it gets the picture it drew last, and with `frame=previous` the one it drew before that, not the one of the frame before. It is due by its own clock, counted from when it was due and not from when it was drawn, up to a quarter of a frame early: `fps=20` on 60 Hz is every third frame, `fps=25` is 25 on average; what was missed by a whole period is not caught up. A pass that has not been drawn since a reset is always due.

To a pass with `fps` its own draws are the frames, because a simulation steps once a draw: `timeDelta` is the time since it was drawn last, `frame` counts its draws, `frameRate` is at most its `fps`, and a touch that began between two draws begins in the next one (`mouse.w`). `time` is the time of the frame. Paused, its clock stands; a Step moves the clock by one frame and draws the passes that are then due; a frame drawn again while paused draws every pass again at the time it was drawn. Held by the tests `PaceTest` and `PassFpsTest`.

**The size of another pass.** `size="matter.frag"` takes the size of the pass in that file, and `scale=` beside it is a share of that size instead of the screen's, rounded as there: `size="matter.frag" scale=0.25` is a quarter of its width and height. So the size of a world is written once, in one file, and a shader asks `textureSize` for it. The other pass may take its size from a third; the size is that of its level 0. Only the line is asked: the file is not drawn for it and nothing is read of it, so a pass opened alone, without the one it is named after, keeps its size. A file that is missing, a picture, one without an entry point, and a circle of sizes, this file itself among them, are errors at the line. Held by `PassSizeTest`.

**What is said of an output.** A `#pragma se output` line says in what an output is kept (`format`) and what it starts as (`initial`); the `se pass` line says what holds for the whole pass, since GL draws all outputs at once. With one `out` variable, or none in a file that writes `gl_FragColor`, the line is of that picture and may stand anywhere at conditional depth zero, so it still holds when the shader gets its `out` later. With several, or inside a condition, it stands right above the one it is of, only comments and blank lines between; branches that declare one location say the same of it, or only one of them says it: so one pass writes colours in `rgba8` and a speed in `rg16f` in one draw. Above none of them it is an error that names them; a second line for one output, and one in a vertex shader, are errors that say where it belongs. An include says it of an `out` of its own, right above it. What is said below of a format, how it is read, whether it filters or has mipmaps, holds for each output by itself; `blend` is refused as soon as one output is of 32 bits, and `present` is of the output at location 0. `format=` and `initial=` stood on the target's line once: there they are an error, whose button writes the project's files anew in one Undo step (`OldLines`). A file whose lines cannot say what the old one did (an output of several declared in an include, a start from an output of another name) stays as it is and is named with that output; a wallpaper's copy is written the same way, once, when it is read. Held by `OutputFormatTest` and `OldLinesTest`.

**Format.** The nine formats are GL's own names: how many numbers a pixel has (`r` one, `rg` two, `rgba` four) and what each is (`8` bits, `16f` half float, `32f` full float). `rgba8` is the default. A pass that holds one number, a height or a density, needs a quarter of the memory in `r8`; the floats hold a simulation's places and speeds: 16 bits stand still where a step is less than a thousandth of the number (a point at 0.75 moving 0.012 a second never arrives in 60 frames), 32 bits arrive. What a pass reads of the channels it does not have is what GL gives: `(r, 0, 0, 1)` for one, `(r, g, 0, 1)` for two, and the sheet shows a one-channel pass in red. What the device draws into is asked, once for each format a build uses, never for all of them at start: the 8-bit formats and the whole numbers on OpenGL ES 3.0 by themselves, `rgba16f` and the half formats `r16f`, `rg16f` with the extension that gives `rgba16f`, and the three 32-bit ones with `EXT_color_buffer_float` alone. OpenGL ES 2.0 has `rgba8` and `rgba16f` only; the others are refused by name, never drawn as something wider. A format the device cannot draw into is refused at its `out` variable, or at its line where there is none, with the nearest it can: `use format=rgba16f`. A 32-bit format is read with `filter=nearest` only and never blended: a linear read of it (an input's `min`/`mag`, `present=linear` on the running shader, `initial` stretching it) is an error at that line, also where half floats filter; a `mipmap` input reads it with its base filter and the build warns why.

**Whole numbers.** Whoever writes `out uint`, `out uvec2` or `out uvec4` gets a texture of one, two or four whole numbers a pixel; the type says it and there is no word for it. It holds all 32 bits of each number, which no float does: bits of a rule, counters, hashes, packed colours, floats by `floatBitsToUint`. Who reads it declares `uniform highp usampler2D cells;`, its own `backbuffer` too, best with `texelFetch`; GLSL gives that sampler no precision by itself, so `highp` is written. A whole number in the shader itself is `mediump` too, which may be 16 bits: `precision highp int;` keeps all 32. The kind is GL's own and never converted: a sampler of the other kind is an error at its line, and a picture is never read as whole numbers. As for 32-bit floats, a linear read and blending are errors, and a `mipmap` input reads them with its base filter and a warning; a pass draws `levels` of them as of any. A target starts every draw, and its history, as zeros, alpha too. `initial` names a pass that draws whole numbers too, whose pixels are copied to the nearest ones, never a picture. The screen, the thumbnail and the passes sheet show the lowest 8 bits of `r`, `g` and `b` as a colour, opaque: small numbers are seen as they are, and whoever wants another picture of them reads the pass in one that draws it. The state that goes on over a pause (section 7) keeps every bit. OpenGL ES 2.0 has none and refuses them by name. Held by `WholeNumbersTest`.

**How many times it runs.** `steps` is a whole number from 1 to 64: how many times the pass is drawn each time it is drawn, so that a simulation which carries something one pixel further in a run can carry it 32 pixels in a frame. With `fps`, all runs come each time it is due. **`previous` is the picture before, in the smallest repetition that the reader and the file it names share: for its own file the run, for a file of its loop (below) the turn, for any other the frame.** So each run reads in `self frame=previous` what the run before drew, and the first run what the last run of the draw before drew. `self` without `frame=` reads the run before too, but is black, `(0,0,0,1)`, in the first run of a frame, so each frame starts anew. Others read the last run. A build draws at most 256 runs a frame, all passes together, `fps` not counted: the pass that goes over is an error at its line. Both numbers are `HostDirective.MAX_STEPS` and `MAX_RUNS`, and the messages name them.

As with `fps`, to the pass **its own draws are the frames**, here its runs: `frame` counts them (0 is the very first run), `timeDelta` is its share of the time since its last draw, the time of the frame divided by `steps`, `frameRate` is that of the frame, at most its `fps`, times `steps`, and a touch that began begins in the first run of the next draw only (`mouse.w`); `time`, fingers and sensors are the frame's. It is the one clock of `fps`: the running shader has it too when it has `steps`, though it is never held. Step while paused draws a whole frame, all runs, and a frame drawn again draws all runs again from what the frame started from. `initial` is what the first run reads, and a restart, new targets or a context lost start the count at 0, unless the state goes on (7).

A pass that reads itself and runs more than once holds three textures: the runs take turns in two, and the one the frame before ended in stays, for passes that read it with `frame=previous` and to draw the frame again. Where nothing reads that frame, as when it reads `self` without `frame=`, it holds two. A pass that reads no run of itself holds what it did, one texture or two; `steps` on it is a warning at its line, because each run draws what the one before did. A pass that draws the same picture in every frame (section 7) runs once. `frame` declared without `highp` may be 16 bits and wrap after 32767 runs, 17 seconds at 32 runs and 60 frames a second: a pass with `steps` that reads it so is warned, at the declaration, and so is nobody else. Held by `PassStepsTest`.

**Which levels it draws.** `levels` is a whole number from 1 to 16: the pass draws at most that many mip levels of its own target, one after the other, so that a pyramid is one pass and one file. `levels=1` is the same as a pass without it. Level 0 is the whole target, and each next one has half the size, rounded down and at least 1, as in GL: 9x5, 4x2, 2x1, 1x1. With `size=`, more levels than it halves down to is an error at the line, which says how many fit. A target that follows the screen has the levels of its size, on a small screen, in a small window or at a low quality fewer than were written: it draws those, and a frame is counted with the number written. `order=down`, the default, draws level 0 first and the smallest last; `order=up` goes from the smallest to level 0. A V-cycle is two passes: one down, and one up that reads it (`examples/levels`).

To the pass **the level is its target**: `resolution`, `gl_FragCoord` and the fingers are those of the level. `uniform int level` says which it is, 0 in every pass without `levels`. With `steps`, each level is drawn that many times before the next one, and `frame % steps` is the run of a level: `frame` counts the runs of one level, the same numbers in each. Each level of each run counts as a run of the 256 a frame has, and draws the vertices of a vertex shader again.

**The last level** is therefore not `levels - 1`. The smallest there can be is one pixel, `resolution == vec2(1.0)`: whoever wants the pyramid down to it writes a number that is large enough on any screen, such as `levels=16`, and asks for that. A pass that goes up often need not ask: in its first run its own input is black, `(0,0,0,1)`, so adding its colour adds nothing.

As any pass that runs more than once, such a pass may read `self` without `frame=previous`, and reads there **what the run just before drew**: in the first run of a level the level before, in a later run this level. It is black in the first run of a frame. With `frame=previous` it reads this same level of its picture before. Either is one level alone, a texture of that size whose lod is 0, whatever its number in the pyramid. So a run cannot read two levels of what its own pass draws, nor a later run the level before: which levels of a texture are read is one setting of the texture in GL, not one of each reader, and the level drawn into must never be among them. Another pass can be read beside it, and what is needed longer can be carried in a channel or a second output.

**Others read the whole pyramid** by its real numbers, `texelFetch(a, p, 3)` or `textureLod(a, uv, 3.0)`, also a pass that goes up and reads one that went down. GL reads no level but the first without a mipmap filter, so an input that names a pass with `levels` has `mipmap=nearest` unless its line says otherwise. The device never makes mipmaps over levels a pass drew. A 32-bit float pyramid is read with `mipmap=nearest` or none: blending two of its levels is an error like any linear read of it. The screen, the thumbnail and the passes sheet show level 0.

All outputs of the pass have all levels, `initial` is stretched into each, and the state that goes on over a pause has them all (section 7). It holds one texture for each output, one more when its frame before is read, and one more when `steps` is above 1 and it reads itself. OpenGL ES 2.0 cannot draw into a level but the first, and refuses `levels` above 1 at its line. Held by `PassLevelsTest`.

**Passes that take turns.** `#pragma se loop 8 "magnetic.frag"` in a pass file draws this file and those it names, one after the other, 8 times in a frame: what one pass alone does with `steps`, several do together, a field and the other that answers it, or a pressure and its border. The number is a whole one from 2 to 64, one or more quoted paths of other pass files follow it, and one file of the loop says it for all. The reads give the order within a turn, as they do for all passes, so the names are in no order; two that read each other only with `frame=previous` are the same in either. In a turn a file reads the others' picture of this turn, or with `frame=previous` of the turn before; the first turn reads the last one of the frame before. Who stands outside reads the last turn, and with `frame=previous` the last of the frame before.

`steps` and `levels` go on in each turn: a pass with `steps=4` in a loop of 8 runs 32 times a frame, and `self` without `frame=` is black in the first run of each turn. As with `steps`, its own draws are its frames: `frame` counts all its runs, `timeDelta` is its share of the time, and they all count into the 256 runs a build has. One clock holds the loop, so all its files have the same `fps` or none. A loop costs a texture only where a turn before is read: a pass holds at most four for each output, the fourth only with `levels` where its first run reads both the level before and its picture before.

What is drawn between two files of a loop belongs to it: a pass that reads one and is read by another is an error that says to name it too, or to read one of them with `frame=previous`. A file it names that is missing is an error; one that nothing reads is not drawn, and the others take turns without it, so a file run alone still runs. A file is in one loop only; a file that names itself, or none, is told to write `steps=`; a `.vert` and a sound take no turns. A loop in which nothing reads a turn before is warned, because every turn draws the same. Held by `LoopTest`, which compares random graphs with this paragraph's rule.

**What it draws.** A pass covers its target, unless it has a vertex shader of its own: `X.frag` with `X.vert` beside it in the same folder, both endings spelled so, and no other file. Passes that share a vertex shader share it as code: each `X.vert` includes it. An `X.vert` that is there but cannot be read is an error of the pass, never a pass that covers its target. A shader opened alone, without its folder, reaches nothing beside it and so has none. A file the app makes as `X.vert` beside `X.frag`, from New, Add pass or a line that names it, starts as the smallest vertex shader that runs: twelve points in one wave across the picture, each placed by its `gl_VertexID` (`NewVertex`), without a uniform, which its pass may declare in another precision. A `.vert` is never a pass of its own nor read by an input: Add pass takes the name `X.vert` only beside `X.frag`, writes no `se input` for it, and refuses it elsewhere (`Naming.checkPass`). Run on either file runs the pass. Rename and Move of either file take the other along, with the lines that name either, in one Undo step; a name already taken stops both before anything moves. Both are `#version 300 es` or both a later one (section 3); a device below refuses it with the message of any such shader, and never draws it as something less. The vertex shader is part of the pass: it may have inputs and includes, reads every uniform, and an input of the same name in both files is one input (written twice, it must read the same, or the second is an error). Its target, `se pass`, stands in the fragment shader. One line of the vertex shader says what it draws, and without it there is an error whose fix is that line:

```text
#pragma se draw MODE vertices=N [copies=M] [blend=add|mix]
```

`MODE` comes first and is GL's own name of what it makes of the vertices: `points`, `lines`, `line_strip`, `line_loop`, `triangles`, `triangle_strip` or `triangle_fan`. `vertices` is what GL counts, 1 to 1,000,000, and each gets its number from GLSL, `gl_VertexID`, from 0. `copies` draws all of them that many times, 1 to 1,000,000 and 1 without it, in one instanced draw, each copy numbered by `gl_InstanceID` from 0. All passes of a frame together, vertices times copies, each as often as it runs, and once more where another starts as it (`initial`), as the first frame draws them, draw at most 1,000,000 (`HostDirective.MAX_VERTICES`), and the pass that goes over is an error at its line. Every mode is the same one draw call with GL's constant for it. The pass's row in the passes sheet says what GL makes of it: `2,000 triangles × 64`, with `line_strip` one line fewer than vertices, `line_loop` as many, strips and fans of triangles two fewer. A point's size is `gl_PointSize`: 1 pixel is promised and the largest is the device's (`GL_ALIASED_POINT_SIZE_RANGE`), which the row says beside the count, `3,000 points, up to 64 px`; a larger one is cut. Such a pass starts every draw as `(0,0,0,0)`, so its alpha says where something was drawn, and its history starts so too. `blend=add` sums what is drawn, `mix` covers what is there by its alpha (`src * a + dst * (1 - a)`, its alpha `a + dst.a * (1 - a)`), in the order of the numbers, into every output. A target of 32-bit floats or whole numbers is never blended: `blend` into one is an error at the draw line. Without `blend` a later version draws what is nearer over what is behind, with a depth buffer; so that this changes no project that runs, it is an error in this one. `model` and `fit` are kept for later and say so. Each compiler message goes to the file it is about, one without a line to the start of that file. What the driver says when both compile and do not link, a stage that reads more textures than the device gives it among it (OpenGL ES 3.0 promises 16 a stage, some devices have none for vertex shaders), stands in its own words, its line numbers naming no file: at the declarations, where each file compiles them, of the first `in`, `out` or `uniform` it names, in both files (the words `vertex` and `fragment` name a stage, not a variable); else at the vertex shader when it names that stage; else at the fragment shader. The engine guesses none of it from the text.

Every pass has its color outputs and no depth attachment; only a pass with `blend` blends. Clear every draw destination to `(0,0,0,1)` before drawing, or `(0,0,0,0)` for a pass with a vertex shader, so discarded or unwritten pixels have defined contents.

**Initial content.** An output's history starts as `(0,0,0,1)` unless `initial` names a source. `initial` takes a path exactly as an input does:

- An image is stretched over the target, sampled linearly.
- A text file is an ordinary pass file, with no restrictions: it may use inputs, includes, and its own `se pass`. It is drawn once at start and after every reset (section 7), with `time` and `frame` at zero, and its output is stretched over the target; of several, the one with the name of the output that starts, and a shader without it is an error at the line. Whatever it reads from other passes shows their initial content, which is what "before the first frame" means.

Initial sources that are shaders form a graph of their own: a shader that is an initial source may read passes that have initial sources themselves. That graph must be acyclic, by the same rule as current-frame inputs (section 6). An initial source is a static dependency like an input. A shader reached only as an initial source is drawn at reset and not once per frame; if it is also a shader input, it is an ordinary per-frame pass as well. `initial` on a pass whose history nobody reads has no effect and is a warning; a reset-time read of the pass by another initial shader counts as a read. Whether a pass reads its own history through an unannotated `backbuffer` is only known after linking, so this warning is given then, not from source text. Each output starts by its own line; one without `initial` starts empty.

RGBA8 is baseline. RGBA16F requires actual renderability and the requested sampling capability; support must not be inferred from GLES version alone. Check framebuffer completeness. Never silently fall back to RGBA8 or another size. Query device texture-size and texture-unit limits; do not rely on the current hardcoded texture count. Include internal draw needs in allocation planning.

## 6. Default pass identity and graph

File authoring creates one default pass per normalized shader path. Multiple references to that path share its execution and output. The program/source and pass instance remain separate internal records; a future graph frontend can create additional instances without a new renderer. Native v1 exposes no instance IDs or override syntax. Reuse algorithms with includes and small wrapper shader files when different configured instances are needed.

Reachability starts at the running shader and follows ALL explicit shader-input edges, both current and previous, and every `initial` source. Do not discover/execute unrelated files by folder scanning. Create graph nodes before recursively traversing dependencies so previous-frame cycles terminate during discovery.

Current-frame edges must form a DAG. Use only those edges for scheduling; use normalized path ordering to break ties deterministically. Previous edges do not impose same-frame order, but their producers still execute once per project frame, or as often as their `fps` says. What a pass reads of itself its runs before drew (section 3.2), and that is no edge. Cross-pass previous cycles are valid. Report cycle paths with the input source locations that caused them.

A previous edge requires history of its producer, whatever the producer itself reads. The text of a pass that names `backbuffer` without a line gets the edge of section 3.2, and linking takes it away again where the program has no such sampler; nothing else asks for the name.

## 7. Frame, history, and uniforms

One project frame has one input/time snapshot and one frame number; a pass with `fps`, `steps` or a loop counts its own draws (section 5). Sensor and camera sampling must not advance independently per pass. Reuse existing builtin meanings; do not replace the time API with a new clock design. Existing wall-clock versus persistent-runtime behavior, when present in the implementation base, remains distinguishable.

`resolution` is the current pass's target dimensions. Transform pixel-based touch/pointer positions from the displayed project area to that target; preserve the existing origin convention. Normalized coordinates remain consistent across passes. Builtin types and feature permissions remain the existing documented API. Collect builtin demand across the whole graph and own shared listeners/providers at graph-runtime scope rather than registering one listener set per pass.

Frame procedure:

1. Freeze references to all previous-frame outputs and capture shared inputs/time.
2. Draw reachable passes that are due (section 5, `fps`) and do not stand (below) in current-edge order, each as many times as `steps` and `levels` say, one run after the other, and those of a loop in turns, using fixed previous references and freshly produced current references.
3. Complete the entry output and present it. While playing it draws into the screen itself when the screen holds all it would draw into its texture: nothing reads that as a pass, `rgba8` of the screen's size, one output, one level, drawn once in the frame, no brightness limit, no fit. What asks for the picture after all (pause, a thumbnail, the passes sheet) has that frame drawn into the texture first.
4. Publish the frame and advance histories/frame number together.

Do not swap individual pass histories immediately after their draws. Never sample the level of a texture attached as the current draw destination. A pass needs two outputs if any consumer needs its history; otherwise one is sufficient. There is no partial-frame recovery. Programs are linked and targets are complete before a plan becomes active, so a frame of an active plan either runs to the end or the context is lost, and context loss triggers the normal rebuild and reset. Do not poll GL errors per draw or keep a separate retained presentation copy.

Restart, successful activation of a new project revision, changed render-target dimensions, and GL context recreation reset all project histories and frame number, except where the state goes on (below). Restart also restarts ordinary animation time as the existing restart/reload contract requires; do not accidentally reset separately persisted wallpaper runtime contrary to its existing contract. One exception, off in the app: a host that changes the size by itself may ask for the picture to go on over it (`ShaderEngine.setGoesOnOverResize`); time and frame number then run on, and each history is stretched into its new target. No selective history preservation in v1. Pausing stops frame advancement. If the context survives, preserve history; existing time providers retain their documented pause behavior. Do not implement catch-up simulation steps on resume.

**A shader with a past goes on over a pause.** A past is a previous frame some pass reads, and every picture of a loop. When the view pauses (the app leaves the front, the screen goes off, a dialog covers it, an app covers the wallpaper), the engine reads back the pixels of those passes, `time`, `frame`, `startRandom`, `runtime` and each pass's own clock, and puts them into the next context's build of the same files of the same picture: the next frame follows the last one drawn, and hidden time does not count. A paused picture is shown as it was, with or without a past: the engine then also keeps the picture of every pass that could not be drawn again the same, one that reads more than the clock, as a camera, touches or a sensor, or that has `fps` or `steps`; only the others are drawn anew. It goes on only when every pass with a past has the size, format and outputs it had, else all start anew; so after a turn or in split screen a `size=` world goes on and a `scale=` one starts anew. Playing, passes without a past are drawn at once, and a shader without one starts at 0. Paused, a pass whose size or format changed is drawn once at the time it stood at. A screen made again, as after a turn, stays paused. A shader that reads the camera is not drawn there, as the camera is closed: its kept pictures are stretched to the new sizes, a past's too, and until Play neither Step nor a tuned value draws it while the camera has given nothing since it was built. A size that comes in two steps goes on when it arrives: until the picture that started anew has run for a second of its own time, then the state is dropped. Edit, Run, Restart and another file start anew, as does a context lost without a pause, and a device that cannot read a format back exactly. The bytes are kept in memory and count into the bound on last pictures (ENGINE 2); only a person's Save writes them into a file (below). The sound has no state of its own to keep: it goes on at the first block not before the sample heard last, and one that reads its `backbuffer` has none, so it begins anew at sample 0 (4.1) while the picture goes on.

**A state is a file.** The same state, taken between two frames while the shader runs on, can be written into a file (Anton, 2026-12-23), as many as one likes, and any shader it fits starts from it, as often as one likes. It fits when the passes with a past are the same files, each with the size, format, outputs and levels it had, so also after an edit; a pass more or less without a past changes nothing. Where the edit was of `fps=` or `steps=`, the pass counts its `frame` on, and never begins at 0 again. All or none again. Else it is refused with a sentence that names the file and what differs, and what ran runs on; so are a file that is none, one cut short or damaged, one of a newer format, and one too large for the memory, which is refused as it is saved already. Only where the device fails to put the pixels back is what ran lost: the shader starts anew, and the sentence says so. The file names the shader it was saved from. Two shaders with the same passes would fit each other, so a state is refused where that name is another shader's that is still there, beside the one that runs or where it was; one that is gone was renamed, moved or deleted, and its states open, with its name said. It names its passes as the running file sees them (`sim.frag`, `../common/sim.frag`, `.` for itself), so it still fits once the folder is renamed, moved or copied, or the running file renamed in its folder. Opened while paused, the picture is the one of the frame saved; but a pass that reads another's previous frame shows that pass's newest one until Play. Where the camera has given nothing since the shader was built, as after a turn, a pass without a past that reads it keeps what it shows. A saved state of another size is refused, paused or not. A state holds only the passes with a past, and is the same whether it was saved paused or not.

**A picture rests until something it reads changes.** When no pass drawn in the frames reads anything that changes by itself from frame to frame, the host asks for no frames; one comes when something it reads changes, and for what asks for one anyway (a new build, new targets, Restart, a thumbnail, a pass shown). What counts is what the linked programs use, not what the text declares. Every builtin says in `UniformTable` when it changes (`Change`), and one that says nothing changes always:

- in every frame: `time`, `runtime`, `subsecond`, `ftime`, `frame`, `timeDelta`, `frameRate`, the camera, the microphone, the motion sensors, `lastNotificationTime`, and any read of a previous picture;
- when a second turns: `second` with `time`; `daytime` with the clock on the wall; `mediaVolume`, which Android does not announce, is looked up then. `date` too where only its year, month and day are read (`date.xyz` or fewer, by name): its last component goes on in every frame with its fraction;
- when it is told: the touch, `offset`, `light`, `pressure`, `proximity`, `battery`, `powerConnected`, `nightMode`, `notificationCount`;
- never while it runs: `resolution`, `level`, `startRandom`.

The limit, the user's else the running file's `fps`, holds for these frames too. A pass with `fps` that was not due when something changed gets another frame when it is. Where the battery is low and *Save battery* is on, a wallpaper that moves by itself stands, also when it is touched or swiped, and one that rests goes on. Held by `ChangeTest` and `RestingPictureTest`.

A pass that reads only `resolution`, `level`, `startRandom`, images and other passes of which this is true draws the same picture in every frame. It is drawn once, also while other passes go on and whatever its `fps`, and again after a reset, with a new build and when a paused frame is drawn again. A painted background is a plain pass. One whose previous picture is read is drawn every frame.

## 8. Includes and source maps

Two literal forms name an include, and each has one place to look:

- `#include "relative/path.glsl"` looks beside the including file, and nowhere else.
- `#include <noise/simplex.glsl>` looks in `lib/` of the project folder, and nowhere else: the file is `lib/noise/simplex.glsl`.

The project folder is that of the pass file being compiled, also for a line inside an included file; in a file that nothing runs, it is that file's own. The editor always takes the file's own, as one text may serve several passes: colour, completion, Go to and Uses follow that folder, also where a build that includes the file from another project looks elsewhere. This is `glslc -I lib`, one include path for one program, so what builds here means the same there. Less is accepted than there: a quoted path is not looked for in `lib/`, and a `<...>` that leaves `lib/` is an error. The message for a missing file names the full path and the project folder. In a pass file of no project, `<...>` is an error, `This shader has no folder of its own yet: Add library makes one where the storage can move files`; in a document opened alone it is the diagnostic of section 1, which offers Open folder.

The file that marks the project folder is a dependency of the build; every build looks for it again. Share, Save a copy and a wallpaper's snapshot keep the marker (and have the chosen values of its controls, 3.3 rule 7); where it is a `main.frag` that is not read, the copy has a manifest instead.

Macro-generated include operands are errors. An included file must be text in the language of the file that includes it. Includes may be nested.

Include expansion is static source assembly before driver preprocessing: every literal include must resolve even inside `#if 0`. Ordinary include guards control the resulting GLSL, but do not make files optional. Reject include-stack cycles even if guards would terminate them. Repeated acyclic includes are expanded repeatedly; no implicit include-once behavior. `#pragma once` is not supported: warn where it appears and point to include guards, because the driver would ignore it and report confusing redefinitions. Document this intentionally smaller contract in editor help.

Track conditional nesting in each physical file and reject unbalanced conditional boundaries across include files. Includes do not supply or replace `#version`: reject version directives in included files. An included file is therefore in the version of the shader that includes it, also where the editor reads it alone: the highest of those that include it in the programs of what runs, else GLSL ES 1.00. The entry retains ownership of version and extension requirements; do not hoist extensions silently. Existing engine-injected extension directives must retain valid GLSL ordering.

Map every prepared line back to original file and line, preserving an include stack where useful. Map engine-generated lines to an explicit generated-source origin, not an arbitrary user line. Retain raw compiler logs and show them when a driver log cannot be mapped reliably. Native host metadata in an included file is an error with that file's location.

### 8.1 Libraries

A library is an ordinary folder, and may be a project like any other. Writing one's own, using it and updating its copies needs no connection, no account and no author name. An id such as `anna/noise` exists only once it is published; a connection is needed only to fetch from the community or publish to it.

A project that uses a library holds a copy of its files in `lib/<name>/`. Its manifest says where each came from, a published one by its id and version, one's own by the path to its folder:

```json
{"libraries": {"noise": "anna/noise@3", "glow": "../glow"}}
```

The key is the folder in `lib/`: one path segment without `>` or a dot at its start; keys that differ only in case are one folder. A key or value that is not as said here, the value of any JSON type, leaves that library out and no more, and the first of them is a warning on its line, so that a manifest a later version writes still runs. The value is the id, `@`, and the version, a whole number from 1; or a path that begins with `../`, from the folder of the manifest. **A build never asks for it**: it reads the files in `lib/`, and a folder there that the manifest does not name works the same. Only adding a library, looking for a newer version and comparing with one's own read the value, when the user taps, one library at its own source. Nothing is searched, indexed or fetched otherwise.

- **What is copied** is the library's folder without its manifest, its `main.frag` and its `lib/`, and with its `LICENSE` and notices, also where they lay above the folder. A library whose files name one outside what is copied cannot be added; the message names the line.
- **Inside a library** its own files name each other with `"..."`.
- **A library that uses a library** says `<sdf/shapes.glsl>` and holds `sdf` in its own `lib/`, from where it is copied, with the source its manifest names, if any; one whose `lib/` lacks a library it includes or names cannot be added, and the message says what to do. All of them lie side by side in the `lib/` of the project that is built, so there is one copy and one version of each name. Adding or updating a library adds those it names that are missing, and says which; one that is there in an older version than named is reported and stays. Where the name is taken by a library of another source, the new one is not added, and the message names both.
- **Two functions of one name** and the same parameters are a compile error, as in C, and the message names both places. The app renames nothing; the way out is another name, in one's own code or in the copy. A file included twice without an include guard gives the same error.
- **The copy is the project's own file** and may be edited, so what somebody chose for a control in it is written into the copy of it that leaves (3.3 rule 7). A newer version replaces the folder: the app first names the files that would change or go, and offers to keep the old folder beside it (`lib/noise 2/`).
- **A copy of one's own library** is compared with it on a tap. Where they differ, either one can be put into the place of the other: the app shows when each was changed, preselects the later, and offers to keep the old files as above. The library's own manifest, `main.frag` and `lib/` stay. Where the path leads to no folder any more, the app asks once for the folder and writes the new path.
- **Before anything is replaced the app says which calls no longer fit** (the owner's, "B, vorher"): every shader of the opened folder that reads the files is put together with the old and with the new ones, and each function, macro, variable, struct or field of the library they use is told, by file and line, when it is gone, is now in another file, or takes or gives something else; an included file that goes is told too. "Used the same way" is said only in the plain case: a call of a function by its own name, which has a body and takes numbers, vectors and matrices as before, or a constant used as a value and not as the size of an array, both in a statement without a macro. Everything else that is still there is "Could not be checked", by file and line; so is, by name, a file no shader includes. Of a shader that reads no file that changes nothing is told. A new function, macro or variable with the name of something of one's own is told too, but for one that only a function of one's own declares inside itself. It does not promise the same picture, nor that the driver accepts the new files. The calls are looked at beside the queue that saves and builds use, and Cancel ends it between two shaders. The other way round the files that use the library itself are looked at, its `main.frag` first of all.
- **What was cut off is finished, never turned round.** A hidden `.updating` in the folder says that its files are being replaced, and from which folder, or, empty, that they are being put back; it goes with the last file, and where the folder is renamed, moved or deleted it goes along. While it is there the sheet says that some files are old and some new, and chooses the same update again, or none where another library is compared or an Undo was cut off; the dates say nothing then, as every written file has the date of today. Old files are kept whenever that is ticked, twice if need be. An Undo that fails is offered again.
- **A folder chosen for a library that moved** goes into the manifest with Take or Put, or when both are the same, not before.
- **Unsaved text counts** in both folders. Replaced, it stays within reach of Undo in the editor, and the message's Undo brings all back, unless a file was changed since. A licence that lay above the library goes into copies, never from a copy into the library.

## 9. Diagnostics and revision activation

Diagnostics carry project revision, source path/line when available, severity, message, and pass identity when relevant. Report structural errors before GPU compilation where possible; report linked-uniform type/capability errors afterward. Native unknown metadata is an error, never silently ignored.

Prepare a candidate revision without destroying the last valid executable plan. Compilation, resource upload, and validation must succeed before activation at a frame boundary. A candidate consists of linked programs, decoded and uploaded images, and target requirements checked against the context's capabilities. Render targets belong to the candidate: they are allocated and checked before activation, while the previous plan still draws, so a candidate whose targets cannot be made is rejected like any other failed candidate and the previous plan keeps running. Old and new targets therefore coexist until the swap. If the allocation fails while a previous plan holds targets, release the previous plan's targets and try once more before giving up; only then report it and show the error state, since the previous plan can no longer draw. Stale results cannot replace a newer requested revision. On failure retain the prior preview and label it as showing the last successful build. If no valid plan exists, show an explicit error/empty state. Persistence success and render success are independent.

## 10. Persistence and sharing

Follow UX.md for the native picker, saving in place, external edits, drafts, and recovery. All project file access goes through one small store interface keyed by logical path (ARCHITECTURE 2). A read has three outcomes that callers can tell apart: the content with its revision, absent, or failed with a reason (permission lost, I/O error, a link, two entries with one normalized name). A revision changes whenever the bytes do. It has two storage implementations: a directory on the app's own storage, and a SAF tree. ShaderEditor's DocumentsProvider exports the own-storage directory to other apps; ShaderEditor itself reads that directory directly and not through its own provider. Installed wallpaper snapshots and archive staging are directory stores as well. A fourth, temporary implementation is a view over the database (section 12). The store kind is not a language or user-visible project mode. Never expose app-private databases, drafts, caches, or installed wallpaper state through the user-files root.

Render immutable snapshots of the selected dependency closure, overlaid with current drafts. Do not clone or recursively read an entire folder on open. Capture each required file once for a build; all consumers of it use those bytes. Check available revisions/content on acquisition and before publishing when practical. Retry/report observed concurrent changes. Providers need not offer a transaction across files, so do not claim a globally atomic external snapshot. Once acquired, candidate bytes remain immutable: no lazy read of newer provider content midway through preparation/drawing.

Share and Save a copy gather the selected entry plus the transitive closure of shader inputs, literal includes, and local images, following both current and previous edges. Where that closure holds a file of a library the manifest names, its whole folder goes along, its licence with it, and so does the manifest of each project whose libraries are read. Never implicitly copy unrelated files. Preserve root-relative paths so relative references remain valid. A dependency-free shader may be shared as a single shader document only when no manifest metadata is required to preserve its meaning. Otherwise use a ZIP in which every project lies in a folder; one that is the root itself gets a folder of its name; include a minimal v1 manifest when needed to make the selected entry portable. Where a manifest goes along, that of the selected entry's project names it, at the top or below; another folder's says what it said. Adjust the manifest only in the copy, never as a side effect in the source folder. A copy, by Share, ZIP, Save a copy or About, leaves without the entries of paths to libraries of one's own, while their files in `lib/` come along. Share gives this at once. Share… in a folder's menu lists the folder first: what its shader needs is ticked and stays so, what is missing is shown as missing, and every other file can be ticked, saved worlds too; what is hidden, such as a `.git`, has a line of its own wherever it lies and never goes along with the folder around it; at most 100 MB and 19,999 files. A shader ticked there that reads a file which would not go along is told before it is sent. Save a copy omits app state and VCS administration directories. Save a copy uses the same collection rules and switches to the copy only on successful completion.

Sharing does not require successful compilation. Dependency collection is a tolerant use of the same lexer/path rules, not a second guessed language. If malformed directives, missing files, or unreadable resources prevent complete collection, identify them and allow explicit extras or an acknowledged incomplete source package. Never describe that package as self-contained. Invalid/unsupported existing manifests are not silently downgraded; an incomplete source export retains that file as-is, with the limitation shown.

ZIP import rejects unsafe paths, duplicate normalized entries, links, and bounded-size/count violations before publishing. If every entry lies under one top-level directory, as in archives produced by code-hosting sites, that directory is the root. Extract into a new unused folder at the chosen destination, using app-private staging for validation where necessary. A structurally safe archive with invalid/unsupported shader configuration may still be extracted and browsed; preserve its manifest and report the render error. Never overwrite unrelated destination files. Local publication can be atomic; arbitrary document providers cannot promise atomic multi-file writes. On failure retain drafts/staging as needed for retry and report partial destination writes without selecting them as a successful copy/import.

Wallpaper application captures the selected dependency closure from the current valid requested revision and its selected entry. Publish its installed app-private snapshot reference atomically. Never apply an older successful preview by accident. The installed snapshot must survive source permission loss and process recreation without depending on the provider.

## 11. Limits and feature scope

Enforce explicit bounds on expanded source bytes, include depth, include expansions, files per build, and decoded pixels per image. A limit is an admission bound: it is checked before the read, expansion or allocation it guards, in one place per resource, and a limit of zero is a usable policy that yields the same diagnostic, not a crash. GPU limits come from the context's reported texture size and unit counts; do not estimate GPU memory. The defaults are include depth 16, 16 MiB of assembled source per pass, which is what the editor opens (EDITOR D7), 20,000 include expansions per pass, 256 files per build, and 16,777,216 decoded pixels per image (4096 by 4096). A file counts toward the files of a build once, whether it turns out to be a picture, a pass or an include. Passes have no limit of their own: every pass is a file, and what a frame draws is bounded by the 256 runs of `steps` (section 5). They are the same on every device. A device without the memory for a build below them says that the shader is too large to run there, and the text stays editable; how long a driver takes over a large text is its own. Keep limits in one documented policy location. Report the exceeded limit and avoid silently truncating input. Limits may be implementation/device-dependent; they are resource admission policy, not alternate format semantics. Choose conservative values from Android memory constraints and record them in HANDOFF plus user-facing diagnostics.

V1 includes file projects, includes, local 2D and cubemap images, mipmaps, engine uniforms, basic multipass, history with initial content, targets, diagnostics, native editing/persistence, sharing, and wallpaper snapshots. It excludes generated declarations, source-name inference, asset sidecars, implicit global resources, arbitrary graph overrides, a graph editor, a script runtime, compute, SSBOs, multiple outputs, input-size uniforms (use `textureSize` with `#version 300 es`), and live cross-project package updates. Unsupported features fail explicitly.

## 12. Existing DB shaders

The engine has no second dialect. Everything it renders is a project as defined above. Existing database shaders reach it through a converter, and in the end they become files.

### 12.1 The converter

The converter is a pure function with no Android or GL dependency: given a DB shader's text and a way to look up library textures by name, it returns project files and a source map back to the original lines. The shader is written as `main.frag`, and a shader it generates for a backbuffer preset as `<preset>.frag`, following the names of section 2.1. It is the only code that knows the old conventions.

| Existing convention | Project form |
| --- | --- |
| `uniform sampler2D name;` matching a library texture | `#pragma se input "textures/name.png"` before the declaration; the image is the library texture |
| Trailing `///min:..;mag:..;s:..;t:..;` | `min`, `mag`, `mipmap`, and `wrap` options; `filter` when min and mag agree. An untouched texture has the old default and becomes `min=nearest mag=linear wrap=repeat`. |
| `uniform samplerCube name;` | The same directive; the stored atlas is repacked into the strip of section 4, pixel for pixel |
| Settings on `backbuffer` | `#pragma se input self frame=previous` with the same options. Its magnification filter also becomes `present` on `se pass`, because the old renderer scaled the output with it. |
| Backbuffer preset `p:name` | `#pragma se output initial="..."` naming a generated shader that reproduces the old fit (scale to width, mirror-repeat vertically) with the image's dimensions written in |
| Camera samplers, builtin uniforms, `FTIME_PERIOD` (`0` still makes `ftime` NaN) | Unchanged. When a shader declares both camera samplers, the one declared first in the text gets the camera, as before. |
| `uniform sampler2D name;` matching a library texture whose name is a builtin uniform's (`time`, `mouse`, …) | The uniform is renamed `name_texture`, or `name_texture2`, … when that name is taken, in every use outside comments, and gets the directive of the first row. Compiler messages use the new name. |
| Characters other than printable ASCII, tab and line feed | To render a database shader in place, removed before conversion, as the old renderer removed them before it read the text. A shader that becomes a file keeps every one of them (section 12.2) |

Every row is exact. A sampler whose name matches no library texture stays without a provider and gets the ordinary warning of section 3.2.

"Exact" includes the effects of how the old renderer found declarations, wherever they change what a shader shows. It matched a pattern against the raw text, comments included, took the first match on each line, considered at most 32 samplers besides `backbuffer` (and read no `backbuffer` settings after the 32nd), and when a name matched more than once applied each match's settings in order, so the last one won. A commented-out declaration therefore still chose the settings, and bound the texture, of a real declaration of the same name that the pattern itself did not match (for example one with a precision qualifier). The converter reproduces these outcomes on the real declaration. The library texture names it writes become file names; a name that cannot be a file name gets a safe one, with a warning.

A few old behaviors have no exact form. Each was an accident of the old renderer, not a feature; the converter still produces a shader that compiles, and reports a warning that names what changed:

| Old behavior | After conversion |
| --- | --- |
| `discard`. The old renderer never cleared, so a discarded pixel showed what that buffer held two frames earlier. | Opaque black, as section 5 defines for every pass |
| Different minification and magnification filters on `backbuffer`, at a quality above 1, where the output is scaled down. | `present` uses one filter in both directions |
| `backbuffer` with `repeat` wrap and linear magnification: edge pixels of the output blended with the opposite edge. Mirrored repeat is unaffected. | Edges are clamped |
| A sampler declared inside a conditional block. | The declaration moves in front of the outermost block; if the name is declared more than once, or the declaration spans several lines, it stays as written, without its texture |
| A library texture named like a camera sampler, on a sampler that is not a camera. | Not bound |
| A sampler declaration produced by a macro (`#define DECL uniform sampler2D noise;`). The old pattern found the name in the macro body. | The source is left as written and the texture is not bound |
| A sampler whose name the old pattern last matched with another sampler type, for example `uniform sampler2D noise;` and then `// uniform samplerCube noise;`. The old renderer bound a texture of the other type, so the sampler read whatever its texture unit held from earlier drawing. | Not bound: it reads black |
| A camera sampler that the old pattern found more than once, comments included. The old renderer gave the camera to the first binding and replaced it with an empty one. | The camera image |

Three differences carry no warning, because one would appear on nearly every shader of that kind or cannot be known when converting: a cubemap's wrap setting is dropped (it only ever affected face seams on GLES2); a backbuffer preset is resampled once per pixel instead of being pre-scaled, which can differ by a fraction of a pixel; and a preset image so wide that its tile, scaled to the target width and rounded, is zero pixels high starts as opaque black, where the old renderer used no preset (whether that happens depends on the render width).

Text in a database shader that is project syntax is read as project syntax: an `#include`, a `#pragma se` line or a `#pragma once` that was a driver error or an ignored pragma before now gets the project format's own error or warning, which names it. On a GLES2 context, `#version 300 es`, and below OpenGL ES 3.1 `#version 310 es`, is a capability error reported before compilation instead of a driver error.

### 12.2 Three phases

1. **Convert in memory.** A DB shader is stored and edited as it is today. To render it, convert it and run the result through `prepare` like any project; a `ProjectFiles` view over the database supplies the converted text and the textures. Diagnostics map back to the stored text through the converter's source map. From this point every existing shader exercises the converter and the one pipeline.
2. **Move.** Write every DB shader and every library texture a shader reads into the library folder in ShaderEditor's own storage: shaders as `<title>.frag`, textures once in `textures/`. Carry thumbnails, quality and the default for new shaders into app metadata. The rules are below (The library, The move).
3. **Remove.** Delete the database shader and texture code and the database view. The converter stays, for old shader text that arrives from outside.

**Save as files** applies the converter to one shader on request at any time before the move, through the ordinary Name/Location flow, and leaves the original in place.

#### The library

The library is one ordinary project: the app's own user files (`files/user-files`), read and written as a directory store without a grant or a prompt. Other apps see the same folder as `ShaderEditor` through the app's document provider. Earlier debug builds had it one level lower, in `Shaders`; it is moved up once (FILES 5.1b). Nothing about it is special to `prepare`: the rules of sections 1 to 11 apply as in any folder.

- **A shader is one text file in the library's root**, `<Title>.frag`. Shaders share the folders beside them: `textures/` holds every image once, and `presets/` the shaders the converter generates for backbuffer presets (section 12.1). A shader does not get a folder of its own, so the files the converter writes (`textures/noise.png`, `presets/noise.frag`) are valid as written, relative to the root. Folders the user makes in the library are ordinary folders.
- **A file name is made from a title by one rule**, the one that says what a new name may be (`Naming`): characters no folder may hold in a name (`/ \ " : * ? < > |` and control characters) become `_`; white space at both ends and dots at the start go; an ending the language table lists (`.frag`, `.glsl`, `.fs`, `.fsh`) is taken off, so `plasma.glsl` does not become `plasma.glsl.frag`; a title is cut to 100 characters and to 200 bytes of UTF-8, between characters, because the storage of a phone takes names of 255 bytes; what is then empty, and a shader without a title, is `Untitled`. The file is `<stem>.frag`. A name that is taken, compared without regard to case, gets a number: `Plasma 2.frag`, `Plasma 3.frag`. Shaders are named in the order of their database ids, so the same database gives the same names.
- **App metadata of the library** lies beside the user files, in `files/library/`, where the document provider does not reach and which is backed up with the files it describes. It holds the note of the move (FILES 5.1b), the settings files have no place for, and the preview pictures.

| What the database held | After the move |
| --- | --- |
| Shader text | The file: the user's text with what the file form needs (below) |
| Title | The file name |
| Thumbnail | The file's preview picture: one PNG per path in `files/library/previews/`, stored with its path and the revision of the content it shows. A picture made from other content is still shown, until a new one is rendered. The move keeps the old app's picture as not captured here (it may be the template's, or a sample's before the change): it is shown until the shader has run once here, then replaced It goes with its file when the app renames or deletes it, also inside a folder |
| Quality | A setting of the path in `files/library/settings`; a file without one has quality 1. It goes with its file like the picture |
| Last modified | The file's modification time, so a list ordered by date keeps its order |
| Created | Dropped; nothing showed it |
| Default new shader (a database id in the preferences) | The file that shader became, in `files/library/settings`. It must be a file in the library's root: a copy in the root of a shader in a folder would look for its includes and textures in the wrong place, so a file in a folder is refused where the default is chosen. The role follows the file when it is renamed in the root; a file that is renamed or moved into a folder is not the default anymore, and New uses the built-in template. New copies that file's text, quality and picture, the picture with the revision it was made from; when the file is gone or is not text, New uses the built-in template, as it did when the id was gone. A file that is there and cannot be read now is reported, and nothing is made |
| Last opened shader (a database id) | The file shown and run in the library's session, settled once by the move (FILES 5.1b, L8) |
| Wallpaper shader (a database id) | Unchanged: see below |

**The wallpaper.** The wallpaper service reads what it read before: the database row whose id the preference holds. The move does not touch that row, so a wallpaper that is set shows the same shader afterwards. That row is now the wallpaper's installed snapshot in the sense of section 10: it shows the shader as it was moved, and later edits of the file reach it only when the user sets the wallpaper again. The note of the move says which file the id became, so a list can mark that file. Setting the wallpaper from a file installs a snapshot of its own (section 10) in `files/wallpaper/`; from then on the service reads that snapshot and the id is no longer looked at. A shader that does not build is not installed, and never set.

#### The move

The move runs by itself at the first start of a build that has project mode on, and again at every later start, where it finds nothing to do. It only reads the database: the database stays as it is, a backup nothing writes to and nothing deletes. It writes through the library's store with the store's rules: a file is created only where none is, and no file is ever written over.

- **The file holds the text the user wrote.** The move changes only what the file form needs: the directive lines and renamed samplers of section 12.1, and line ends, which become line feeds. Comments, characters outside ASCII and everything else stay as they are; what a compiler cannot read is seen to where the shader is compiled (section 2), for these files as for any other. The old renderer dropped such characters where a file reads a space, which is the same shader unless one stands between two characters of code. A shader with one there, with one inside text the conversion rewrites or a comment it takes away, or with one behind a backslash at the end of a `//` comment (the old renderer read the next line as comment too), cannot be written as a file that says the same. The reason names the character and the line. What lies between two places the conversion rewrites on one line is kept. Such a shader fails with that reason, stays in the database, and is never noted as moved. So does a shader whose text is larger than a file may hold (16 MiB).
- A shader is moved once. Whether it was moved is a fact about its database row, kept in the note, and not about the file: a file the user renamed, edited or deleted afterwards is never made again.
- A shader's textures and preset shaders are written before the shader, each once. A file that is already there is reused when it holds the same bytes, and when the note says the move wrote it with those bytes, whatever the user made of it since. A different file under that name, which two library textures with unusable names can cause, fails that shader with the reason; it stays in the database and is tried again at the next start.
- A shader that cannot be moved (a texture or a row that cannot be read, a store that refuses, a file of another content under its name) is reported with its reason, and the others go on. The result lists what was moved, what had been moved before, and what failed, for the app to tell the user once. A run that cannot begin (the database cannot be listed, the note of earlier runs cannot be read, a redo is unfinished) is one reported failure and moves nothing.
- What the converter could not convert exactly (section 12.1) is reported with the shader, as its warnings.
- A library texture that no shader reads is not moved. It stays in the database, where Add texture still finds it and copies it into `textures/` when it is used (UX 4). Before the database code is removed (phase 3), those have to be written too.
- The process may die at any point. The note is written before a name is used and after a shader is complete, so a second run continues where the first stopped, makes no second copy and loses nothing (FILES 5.1b lists every step).

#### The archive

**Export library** writes the library as one zip file, and **Import library** reads such a file back into the library, adding to what is there and never changing or removing a file. It is the backup of a build in which shaders are files: the database export of older builds holds none of them. FILES 5.1c says how both stay safe; UX 8 what the user sees.

```text
ShaderEditor-library-2026-11-15.zip
  .shadereditor/library.txt
  Clouds.frag
  Größe.frag
  Ink/main.frag
  Ink/paper.frag
  README.md
  ideas/
  presets/noise.frag
  textures/noise.png
```

- **The user's files, as they are.** Every file and folder of the library's folder, under its path, with its bytes: shaders, the folders of shaders of several files, `textures/`, `presets/`, READMEs and whatever else lies there. A folder is an entry of its own only when it is empty. Unzipped anywhere, it is a folder ShaderEditor opens like any other.
- **Not in it:** names that begin with a dot, at any depth, which the app shows nowhere and makes only for its own temporary files (the result says how many were left out); links; the text of a file that is not saved yet (the file is written as it was saved last, and the result says how many files have such text); the shaders that are still in the database (the result says how many); the folders a redo put aside, the examples, and folders opened from elsewhere, which are not the library.
- **What the app keeps beside the files goes along in one small text file,** `.shadereditor/library.txt`, the first entry. Its name begins with a dot, so it can never be a file of the library, and whoever unzips the archive by hand can ignore it. It is written like the library's settings: one fact a line, the fields apart by a tab (shown as a space here), a path last.

| Line | Says |
| --- | --- |
| `format 1` | The version of this layout. Import reads 1 and refuses a higher number, naming it; lines it does not know are skipped, so a later version can add facts without a new number |
| `app 2.36.3` | The version of the app that wrote it, for a report of a problem |
| `exported 2026-11-15T14:03:22Z` | When, in UTC |
| `template Plasma.frag` | The shader new ones are copied from, when one is chosen |
| `quality 0.5 Clouds.frag` | The quality of a file where it is not 1. A value that is not above 0 and at most 2, the sizes the app draws at, is skipped |

- **Preview pictures are not in it.** They are made again when a shader runs, they would make the archive several times larger than the shaders, and a picture in an archive somebody edited would show another shader than the file holds. After an import a shader shows the empty frame of one that never ran until it ran once. The folder `.shadereditor/` is kept for what a later version adds; an import skips what it does not know there.
- **The same library gives the same archive.** The entries are in the order of their paths, compared character by character, behind the text file. Each has the time its file was last changed, as a zip keeps it: to two seconds, in the time zone of the phone. Only the `exported` line and the time of the text file differ between two exports of an unchanged library.
- **An archive made by hand is read the same way.** Without the text file every file in it is imported with quality 1. Names are taken in either Unicode form and stored as NFC; an entry whose name begins with a dot is skipped, which leaves out what a Mac adds to an archive (`__MACOSX/._name`, `.DS_Store`). A single folder around everything is not taken off: it becomes a folder of the library.
- **Limits, the same for writing and reading:** 20 000 entries and 1 GiB of file content. Export refuses a library beyond them with the reason (its folder can still be copied with the Files app, where it is `ShaderEditor`), and for the same reason a file whose name Import would refuse (FILES 5.1c) fails the export with that name, to be renamed first. So every archive Export writes is one Import reads. A library without files is not exported. There is no limit of its own for one file, and so none for a text file: the editor refuses to open a text above 16 MiB wherever it lies, and an export that Import refused because of one would be a backup that cannot be restored.

### 12.3 Old shader text from outside

A file is always a project file; never choose a dialect per file at render time. Shader text written for the old conventions is helped by its diagnostics instead: an unprovided sampler whose name matches a library texture, or a trailing `///` sampler comment, offers **Convert**, which applies the converter to that file. Without that action the text is read as written, and a `///` comment is only a comment.

## 13. Notes for later

Nothing here is part of v1. These notes say where two likely additions attach, so that what v1 builds does not stand in their way.

**A vertex shader.** A pass today is one fragment shader drawn over a full-screen rectangle with a vertex shader the engine supplies. A user's vertex shader would belong to a pass, and the pass file would name it, never the other way round: by default the sibling with the same stem (`X.vert` beside `X.frag`), or the file a line in the fragment shader names. The consumer names the producer, in one direction, as an input names its source. Nothing is found by scanning a folder, and a `.vert` file that no pass names has no role. What this needs from v1 is already there: role comes from references (section 2.1), a pass is identified by its fragment file's path (section 6), and an ending has meaning only through the language table, so a stage is not read out of a name anywhere else. The stem rule would be the one new place a name is looked at, and it only says where to look by default.

**A second language.** A text file's language comes from the one table of section 2.1, so another language is a row there. A pass is compiled in the language of its file, and an include is in the language of the file that includes it (section 8). What a host directive says is the same in every language (section 3); how it is written is the language's. A language without a preprocessor, which WGSL and AGSL are, would carry the same `se` text in a line comment of the pass file, not in the manifest, and say a control's declaration in its own form (3.3 asks for a constant of a number, a whole number or three parts, alone on its line): a folder needs no manifest, an opened loose document has none, and a directive belongs next to the declaration it describes. GLSL keeps `#pragma se` as its only spelling. Such a language also brings its own entry point where GLSL has `main`, its own declaration for an input to attach to, and, where it has no loose uniforms, declarations of the engine's uniforms that the host generates. A build would have to say which languages a device can run. Kind, role, the entry rule, what inputs, sampling and targets mean, and the pass graph do not ask about language. NEUTRALITY.md lists where the implementation assumes GLSL ES or OpenGL ES, and what would have to move.

**Sound, in and out** (owner, 2026-12-20; not built). A shader reads sound and a shader makes sound. The source is named and never switched silently; own sound and the microphone can be read side by side, so that a visualizer of the shader's own music is not disturbed by the room. The delay between finger and sound is kept low. Frequency analysis should work on pictures as well as on sound; whether it is a pass with an include or part of the format is decided by proof.

**Wanted together** (owner, 2026-12-20): sound, a shader's own controls (3.3), stronger simulations (section 5) and vertex shaders. A pass's geometry is to be general (points, triangles, strips), composing with the other features, not a special case (owner, 2026-12-21). Scripts that control the rendering, the loop and the uniforms are a possible later addition to plan ahead for (owner, 2026-11-11).

