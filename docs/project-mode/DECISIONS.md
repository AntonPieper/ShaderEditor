# Design decisions and alternatives

This records why the contract takes its present shape. SPEC.md and UX.md define the behavior. Earlier proposal spellings are design alternatives, not shipped syntax requiring aliases.

## Start with the user's tasks

| User task | Minimum useful model |
| --- | --- |
| Write a shader immediately | New creates a valid `main.frag` in a named folder at the displayed default location |
| Work in an existing repository/folder | Open the granted folder in place, then run a file; no initialization/import step |
| Edit in another Android app | ShaderEditor user files appear in the native picker through DocumentsProvider |
| Use an image or another shader's output | An adjacent annotation names its path; GLSL names the variable once |
| Reuse calculations | Literal includes and libraries copied into the project; wrapper shader files when distinct configured passes are needed |
| Keep previous state | Backbuffer for this pass; `frame=previous` for another pass |
| Send the result | Package the selected shader's dependencies, independent of whether it compiles |
| Apply wallpaper reliably | Explicitly install the current valid revision; source access can later disappear |

A folder is a permission/path boundary, not a container the application must import, classify, or own. A project need not be initialized before it can be browsed. The running entry is explicit and distinct from the file currently being edited.

## Pragma namespace spelling

Choose **`#pragma se input`** and **`#pragma se pass`**.

```glsl
#pragma se input "assets/noise.png"
uniform sampler2D noise;
```

The resource stem appears in the path and in the declaration, with no repeated binding target. They need not match: `"assets/blue-noise.png"` may feed a variable called `jitter`. Filter/wrap remain optional arguments on the same annotation.

| Form | Assessment |
| --- | --- |
| `#pragma se input` | Chosen. A simple namespace token and command token; no punctuation rule or implied expression syntax. Easy to extend completion after `se `. |
| `#pragma se.input` | Reasonable runner-up. Visually compact and familiar as dotted qualification, but introduces a punctuation convention without reducing repetition or semantics. |
| `#pragma se::input` | Readable to C++ users, but adds two punctuation characters and resembles a C++ namespace although the source is GLSL. No functional benefit here. |
| `#pragma se_input` | Easy to tokenize as one identifier, but flattens app namespace and command into a naming prefix. Equally implementable; less clear as a small family of directives. |

This is a language-design choice, not a claim that dots or colons are inherently invalid in a custom pragma. Host metadata is consumed before driver compilation. No candidate spelling magically makes resource bindings portable to tools that lack ShaderEditor's preparation step. Supporting several equivalent spellings would add documentation, completion, testing, and maintenance cost without another user capability.

Do not use `$`, `@`, `_`, or `this` placeholders. Adjacency already identifies the declaration, so a placeholder adds a token and a rule while conveying no additional information. The rule is deliberately local: one annotation, then one direct uniform declaration, with only comments/whitespace between them. A misplaced annotation produces a located error instead of searching for a later suitable variable.

Rejected shortcuts include deriving file paths from variable names, generating GLSL declarations from annotations, and putting host metadata in arbitrary comments. They save a line at the expense of hidden lookup rules, worse GLSL tooling, or accidental interpretation of prose. Ordinary GLSL remains explicit; insertion UI generates the short form.

## Storage architectures considered

| Architecture | Consequence |
| --- | --- |
| Import everything into an app-owned workspace | Simple internal paths, but creates duplicate files, export/sync decisions, and surprising external-edit behavior |
| Managed projects plus linked projects plus loose-document modes | Models Android details directly, but makes users learn storage categories and multiplies branches |
| Broad filesystem access with raw paths | Does not fit arbitrary Android document providers or current scoped-storage constraints |
| One native document workflow with own DocumentsProvider | Chosen. Own files are another picker location; grants/capabilities stay implementation details |

Termux provides the useful UX precedent: app-owned user files are visible through Android's provider system. It does not remove Android's directory restrictions or make every provider support rename, transactions, or filesystem watchers. The implementation handles those actual boundaries behind the same actions. No universal VFS or sync service is needed.

Keep the in-app file list scoped to the opened folder. Let the system picker navigate storage locations. Share/copy the dependency closure by default because the opened directory may contain unrelated files. Store only drafts, caches, recents, and installed wallpaper snapshots privately outside the exposed user-files root.

## Rendering architectures considered

| Architecture | Consequence |
| --- | --- |
| Extend the old texture-name/comment resolver indefinitely | Lowest initial disruption, but new features accumulate inference rules and compatibility branches |
| Manifest declares all assets, bindings, and graph nodes | Explicit, but duplicates source relationships and makes a simple shader require coordination across files |
| Rich shader DSL with generated declarations | Concise at first, but requires a new language/tooling surface and a growing translator |
| Native file annotations plus one resolved execution model | Chosen. Dependencies stay next to declarations; legacy translation stays at one fixed boundary |

Separate program source, input binding, and pass instance internally. File syntax creates one default pass per path. This supports a simple present model without making a future multiple-instance frontend require a different renderer. It does not justify implementing graph editing, override precedence, instance IDs in files, or a plugin system now.

The October contract kept DB shaders behind a permanent adapter. That was reversed on 2026-11-11: every old setting received an exact project form, so a converter replaces the adapter and the database is eventually removed (see the end of this file).

## Deliberate limits and remaining implementation choices

Literal include assembly and adjacent annotations require a lexer and source maps, not a complete GLSL preprocessor. Reject host metadata in conditional blocks/includes and cyclic includes even with guards. These constraints make dependency collection deterministic for rendering and sharing. Explain them at the relevant error and in help.

The graph follows both current and previous inputs for reachability, but only current inputs constrain execution order. Freeze previous outputs for the entire frame. This avoids order-dependent feedback and gives previous-only producers a clear meaning.

Sampling is an input property. GLES3 sampler objects implement that directly. GLES2 has no independent sampler state, so one program cannot sample one texture with two different settings there; that case is an error on GLES2 and is not emulated with copies (see the review below).

The implementation sessions choose concrete class names, reasonable admission limits, and the smallest correct backend strategy. They must preserve observable semantics and record actual test evidence. Do not implement deferred features to make the architecture look complete.

## Reusing code across shaders

The first request in issue #191 was a personal library of functions shared by many shaders. **Libraries are packages** (the owner's, 2026-12-23): a library is a project like any other and may be published as a pure library; who uses it has its files in the project's own `lib/noise/`, named with their version in `shader-project.json`, and writes `#include <noise/simplex.glsl>`. Building needs nothing outside the project, and a newer version is looked for only on a tap. SPEC 8 and 8.1 have the rules.

What the owner asked of it:

- A shared file that anybody can edit must not change other shaders unasked.
- A project is whole by itself, also after it was moved or copied to another device.
- Somebody can publish a pure library, and somebody else use it.
- Where the syntax of C++ is used, its rules hold.
- Nobody is forced online: one's own libraries need no connection and no account.
- For the user there is the open file and the frame of its project, no "opened folder" beside it.

It replaces two older rules: that `<...>` is an error (in SPEC since 2026-10-25), and that shared code belongs in a folder above all its shaders, reached by `../lib/`. The reason against include paths was that a project then depends on the state of the app; with the files in the project it does not.

| Rejected | Why |
| --- | --- |
| `../lib/` above the shaders, or a search upwards | Moving a project breaks it, and alone it is not whole |
| One shared `ShaderEditor/lib/` for `<...>` | One edit changes every shader; a project copied elsewhere lacks it |
| Symbolic links | They point out of the project again; Android's shared storage and picker have none |
| Equal copies the app keeps in step | Needs an index or a scan of all files, which remote files and the community make hard |

Decided by the owner on the drawings (2026-12-23):

- The manifest remembers where a library of one's own came from, as a path, `"glow": "../glow"`. Rejected: finding the folder again every time, in every shader.
- Adding a library in a single file makes it a project: `Sunset.frag` becomes `Sunset/main.frag`, said before, with one Undo. Rejected: not offering it there.
- "Add uniform/texture" is called **Add to shader**.
- **To library** makes a library of selected functions (UX 4). Since 2027-01 it is the second choice of **Extract…**, whose first is a new file beside the shader: one way to take code out, and what a library refuses is no matter in a file, which is read in the very place of the code. Not built: moving into a file that exists, since the order of names would change; cut and paste does that. Rejected while building: taking what the functions need along unasked, since a uniform or a constant with a control means something else in a library; a small `main.frag` as New makes it, since it cannot know how to call them. The picture of the library is the shader it came from instead, where that is one file.

Everything else in SPEC 8 and 8.1 was settled while writing and drawing, not by the owner; the main points:

- `<...>` looks in the project of the pass file, so libraries of libraries lie flat and in one version; those missing are added with the one that names them.
- The top of the app's own storage is no project, else its `lib/` would be the shared one rejected above. A file in no project has no libraries.
- A quoted path is not looked for in `lib/`, which C++ would do, and may still leave the project.
- A clash of names stays the compiler's error: prefixes added by the app would make the code mean something else elsewhere.
- What a copy leaves out; that Share sends a named library whole, with the manifest; versions as whole numbers from 1.
- An update asks and offers to keep the old folder. Between a copy and one's own library the app cannot know which is newer in meaning, so it shows both dates and the user chooses the direction.
- A path to one's own library is dropped from what leaves the app, and asked for again when the folder moved.
- Search shows the copies of a library's file in one line that opens.
- The bundled code becomes libraries named `shadereditor/...`.
- The site keeps the older versions of a published library while it is listed, at most 8 MiB a library, so an update can carry your changes over; it offers only the newest to add. Rejected: every version for good, which needs storage outside the site's build.
- The page of libraries shows the list on the phone and asks the site on a tap on its last row. Rejected: asking when the page opens, since nothing is requested before a tap.
- A library that was renamed on the site is told, not swapped, since every `#include <...>` of it would change.

The bundled examples follow the same model, without a rule of their own (EXAMPLES section 3).

## Review of 2026-11-11

A first-principles review before S1 kept the core of the October contract and changed the points below. The October text is in git history.

**Kept, and why.** Paths as the only identity removed pass IDs, asset IDs, basename collisions, and the override pragma that the original memo needed to resolve them. Sampling on the input removed asset sidecars. Copying library resources removed `global::` and made every project self-contained. The cost is one generated line per input, which is the right trade.

| Change | Reason |
| --- | --- |
| GLES2 texture variants removed; the one-program conflict is an error | The mechanism needed per-frame copies, refresh ordering, and memory budgeting to serve one case: two inputs of one program, same source, different settings, on a device without GLES3. The app already asks for a GLES3 context first, where sampler objects do this for free. The spec's own rule for unsupported combinations is to fail clearly. |
| Failed-frame recovery and the retained presentation copy removed | A draw in a linked, complete plan does not fail short of context loss, which has its own path. The clause could not be tested (R12 had no way to induce it) and implied per-draw error polling. |
| Old and candidate render targets no longer coexist | Activation resets all history, so the old targets are worthless the moment the candidate wins. Keeping both doubled peak GPU memory for full-screen float histories on phones. Programs and images still build as a candidate, so a broken edit keeps the old preview. |
| One running-shader rule | The October rule changed what "Run this file" did depending on whether an optional manifest existed, and reverted it silently at session end. Three sources of truth are now one ordered list. |
| A loose document is a one-file project | Proving that a document lies inside a granted tree needs provider-optional calls that do not exist on every supported API level, and it fails for documents from view/share intents. Opening the folder is one tap and always works. |
| Rename and Move change the lines of every file that names the file | The owner chose that rename changes the running shader's lines; in a library all shaders share `textures/`, so it holds for all of them. Rewriting needs every referencing file, which means reading the whole folder, which opening a folder never does; Uses, the search and Delete read it on request, while the row's menu is open, and Rename and Move use that same reading. Located missing-file diagnostics show what is not listed. |
| Paths are literal, without JSON escapes | Escapes were specified for `se input` and not for `#include`, so one path could need two spellings. No escapes means one rule and no JSON parser in the lexer. |
| NFC comparison of path segments | Archives made on macOS store decomposed names. Without this, a visibly identical path fails to resolve. |
| Format evolution rule | "No manifest means v1 permanently" and "unknown directives are errors" together left no stated way to add anything. Additions that old readers reject keep the version. |
| Engine-generated lines stated | "Do not inject declarations" left `SHADER_EDITOR`, the camera extension, and `FTIME_PERIOD` undefined for native files. |
| Three conversion outcomes (later replaced by exact conversion) | Legacy default sampling is nearest-min, linear-mag, repeat. `filter` sets both, so under the October text nearly every textured shader would have reported a conversion limitation. |
| Add texture fix for library-named samplers | Every ShaderEditor shader shared so far is written for the legacy dialect. Opening one as a file must lead to a working shader in one step, without guessing modes. |
| `ProjectFiles`, `prepare`, `PlanRuntime` fixed as seams | Nine sessions with fresh contexts need the same three shapes. One `prepare` result also guarantees that rendering, sharing, and wallpaper snapshots agree on what a shader depends on. A directory store makes storage logic testable on the JVM and lets a wallpaper snapshot be an ordinary project. |
| Multipass moved after storage, editor, and wallpaper | In the October order nothing was usable until S6, and S3 rerouted every existing shader through a new renderer first. The format still includes multipass; only the order changed. |
| Reference capture before the renderer reroute | The checkout has no tests. Without a baseline, "existing appearance preserved" (L01) cannot be shown. |

The open questions this review raised were decided with the maintainer on the same day; see Decisions of 2026-11-11 at the end.

## Engine and plan review of 2026-11-11

The first review changed the contract. This one changed how the work is cut, after reading the engine itself. ENGINE.md has the evidence.

| Decision | Reason |
| --- | --- |
| Clean the engine before building on it, as its own track | Multipass and per-input sampling would otherwise be added to code where one uniform is declared in seven places and one fact is tracked in five layers. Each engine PR also pays off for existing DB shaders, so it can be proposed upstream on its own merits. |
| One uniform table; programs reflect their uniforms at link | These two facts are the source of every duplicate today. With them, the `has*` flags, location caches, `ProgramBindings`, the sampler regex, and the Add Uniform list's own copy of names and types all become derived. |
| Remove the GL state cache | It saves nothing measurable at a few draws per frame, and it is the reason the camera texture needs a dirty flag. |
| `EngineHost` instead of casting `Context` | Rendering code requests permissions from the GL thread today, and the camera silently does nothing in the wallpaper service because the service is not a `LifecycleOwner`. |
| Swap plans on the GL thread | Reload currently destroys the EGL context. Keeping the context is what makes "the last working shader keeps running" possible at all, and it is required by SPEC 9. |
| Pull requests instead of nine sessions | A session such as the old S3 would have been a several-thousand-line change. The March renderer refactor (31 files, about 3,400 added lines) shows the size that results. The rules in IMPLEMENTATION.md cap each PR and separate refactoring from behavior. |
| The old S3 is split into E15, E16, and E17 | The runtime, its remaining input kinds, and the switch of existing shaders are three reviewable steps. |

Not done on purpose: no package renames, no Kotlin or Compose migration, no dependency injection, no generic render-graph library. Each would inflate diffs without removing a problem listed in ENGINE.md.

## Libraries and textures

An include may say `se input`, and so a library brings its own pass (the owner's, 2026-12-26: "Ja" to everything computed from the raw lists living in libraries, which may bring their own memory for it; SPEC 8). `#include <touch/touch.glsl>` is then all a shader writes. It was forbidden before, as it hides an input from the pass file; the passes sheet shows the pass, and `pass`, `output` and the other directives stay the pass file's.

A library that needs a texture should still not choose the image; the shader that includes it does:

```glsl
// lib/dither/dither.glsl: takes the sampled value, not the sampler
vec3 dither(vec3 color, float noise) { return color + (noise - 0.5) / 255.0; }

// main.frag
#pragma se input "textures/blue-noise.png" filter=nearest wrap=repeat
uniform sampler2D blue;
#include <dither/dither.glsl>
... dither(color, texture2D(blue, gl_FragCoord.xy / 64.0).r) ...
```

A library function should take the sampled value where it can. GLSL also allows a sampler as a function parameter, but the lookup call is `texture2D` in GLSL ES 1.00 and `texture` in 3.00, so a library that samples works for one language version only. The bundled library therefore contains pure functions with no texture lookups (EXAMPLES.md).

The library stays pure code, each shader picks its image and sampling, and the library can still ship a suggested image next to itself. This also keeps the rule that every input of a pass is visible in the pass file.

## Decisions of 2026-11-11

Made with the maintainer, one by one, after both reviews. The guiding principle he set: no regression that can be cleanly avoided, and no long-term cost from old decisions.

| Question | Decision | Why, and what was rejected |
| --- | --- | --- |
| How the running shader is scaled to the screen | `present=nearest|linear` on `se pass`, default nearest | Nearest is what every existing shader shows, and a default can never change later. The option ships now so smooth upscaling and exact conversion are both possible. Rejected: linear as the fixed rule. |
| Mipmaps | Supported for image inputs | The existing app has them. Rejected: deferring, because it would regress shaders that use them. |
| Spelling of sampling options | Orthogonal keys: `filter` or `min`/`mag`, `mipmap`, `wrap` with one or two values | Three independent GL choices get three keys; the common case stays one short key; all twelve old filter combinations and every wrap pair convert exactly. Rejected: `filter` plus `mipmap` only (the old default would still be inexact) and GL-style combined values (long and easy to get backwards). |
| Size of an input in GLSL ES 1.00 | Not provided | `textureSize` exists with `#version 300 es`. Rejected: a companion uniform found by name, which is the inference the format removed everywhere else. |
| Cubemaps | Supported: an image declared `samplerCube` is a six-face horizontal strip in GL order | The declared type decides, so there is no new syntax. One layout with a one-sentence rule; conversion repacks stored atlases. Rejected: keeping the old 2-by-3 atlas (odd face order forever), the cross layout (ambiguous orientation), and accepting several layouts. |
| Initial backbuffer content | `se output initial="..."` takes any source: an image, or an ordinary shader drawn once per reset | Exact conversion of presets without the old fit rule entering the format, and procedural initial state for new projects. The shader is unrestricted so there is no special kind of shader to learn. Rejected: a restricted seed shader, a `fit` key, and stretched images only. |
| Host directives in include files | `se control` and `se input`; no other | See Libraries and textures. A line said twice is one input, one uniform with two sources is an error. |
| Enabling project creation | At Gate A, before multipass | Includes and local textures reach users sooner and feedback arrives before the multipass work. |
| Existing DB shaders | Convert in memory, migrate to files, remove the database code | No second path in the engine and no legacy flag. Possible because every setting now converts exactly. Rejected: a runtime adapter, permanent or temporary, because the old conventions would then live in two places. Migration and removal need the upstream maintainer's agreement; without it the database view stays and nothing else changes. |
| Shape of migrated shaders | One library folder with a shared `textures/` folder; a new shader is a file | Each texture is stored once, the shader list looks as before, and shaders can share code at once. Rejected: one folder per shader, which duplicates textures and isolates code. |
| A uniform without a provider, or a builtin with the wrong type | Warning; the shader runs; not configurable | It reads zero by GL's definition. Ported, unfinished, and migrated shaders keep running, and the rule is unchanged when scripts become providers. A setting would make one shared shader behave differently on two devices. A per-project strictness key can be added later if asked for. |
| Proof that rendering is unchanged | CI for build, lint, and JVM tests; a named by-eye checklist for rendering PRs | Simplicity first. Rejected: a golden-image harness, because pixels differ between GPUs and nothing would run it. |
| Pixels a shader discards | Always cleared to opaque black; the converter warns on old shaders that use `discard` | The old renderer left what the buffer held two frames earlier, an accident of never clearing and of alternating two buffers. Nothing documents it and it flickers. Rejected: an opt-out that would make "whatever the texture last held" part of the format, and a new keep-previous-frame mode, which is a feature for later if anyone asks. |
| `GpuBitmapTransformer` | Rebased on the engine classes after the engine lands (E18) | Removes a second copy of compile and draw code once the shared pieces exist. |
| Agent files | `IMPLEMENTATION.md`, `HANDOFF.md`, `PROMPTS.md` moved to `docs/agents/project-mode/` | AGENTS.md keeps agent configuration out of upstream PRs; the design folder can now be offered upstream. |

## Target allocation before the swap (2026-11-12)

The first version of SPEC 9 released the previous plan's targets before allocating the new ones, so that the two never coexist and peak memory stays at one set. An independent review of the engine showed the cost: a candidate was swapped in before anyone knew whether its targets could be made, and a failure replaced a working picture with nothing. Targets are now part of the candidate and are allocated and checked before the swap. The price is two sets of targets for the moment of the swap. To keep the old guarantee for devices where two sets do not fit, a failed allocation releases the previous plan's targets and tries once more; only if that fails too is the error state shown.

## Decisions on upstream and distribution (2026-11 and 2026-12)

The owner's, kept here as they have no other place.

- **Upstream comes in chapters**, a few larger pull requests, each working on its own, with a meaningful history, sent after the fork has the feature. What Markus may refuse is its own small pull request. Order and contents as decided so far: the new editor behind a setting (merged 2026-12-05); 1b, the line-continuation fixes in upstream's `GlslLexer`; then what the editor knows about code, the syntax tree replacing `GlslLexer`, with dimming in its own pull request first and Look up's documentation shipped in release; the build (includes, `#pragma se`, passes, converter, no folders) before the engine; files and folders, with the plain browser, undo across restarts and `#include`. Database shaders are not moved into files before the last chapters. New examples' headings and order go beside 1b.
- **The web site** of the app is left as it is during those chapters and overhauled later, with new videos.
- **Visual changes go upstream as small pull requests first**, the theme only after asking the maintainer (STYLE S7).
- **A pull request for upstream brings its strings translated** (ru, uk, zh, zh-rTW) and says they are machine-made (the maintainer's remark, 2026-12-19).
- **Debug builds keep the notification listener**, because the notification uniforms must keep working. Play Protect blocks such an APK from a browser, so debug builds are installed with Obtainium (2026-12-19).

## A folder with a manifest is a project (2026-12-23)

The owner's. A folder with a `shader-project.json` is a project, and the main entry written there is that folder's main entry, wherever the folder lies (SPEC 1). Asked whether such a file in a subfolder should name what starts there, the owner said the rule is not about the Run button: it is about what the folder is, and how UI and UX use it stays open. The same day: for the user a project is the frame around the open file, the nearest folder upwards with a `shader-project.json` or a `main.frag`. It replaces "a `shader-project.json` deeper in the tree is an ordinary file".

## Explore is two places (2026-12-23)

The owner's: "A, zwei Orte". Explore holds Examples and Community, built alike, and the path says whose a shader is, on every level. Examples and other people's shaders were one folder from 2026-12-20 until then. Drawings: `reports/explore-design` in the work folder. NAVIGATION 6.2.2 says how it behaves.

Without a connection a shader that cannot be had is not listed, where it was grey before; only one that was listed when the connection was lost turns grey. A community shader on the phone says so with a mark. Whether there is a connection is Android's to say when somebody looks (`ACCESS_NETWORK_STATE`, debug only, granted without a question); guessing it from the app's own requests was tried and hid or showed shaders at the wrong time.

## The language of a pass (2026-12-23)

The owner's. A pass reads its own picture as `self`; `se target` is `se pass`, since its line says how the pass is drawn (size, pace, runs, levels) and not what it is drawn into; the format and the start stand at the output, also for `gl_FragColor`, and name no variable there. No older spelling stays beside the new one, nor a message of its own for it.

Passes that take turns say so with `#pragma se loop 8 "magnetic.frag"`: this file and those it names. The reads give their order, as for all passes, so the line does not repeat it, and `previous` has one meaning for a run, a turn and a frame (SPEC 5).

## Looking into a file (2026-12-23)

The owner's: "A, beide bleiben". Asked from a name or a path in the code, another file is shown over yours; chosen from a list or an error, it opens. At an include **Look up** stays beside **Open**: the one says what the file holds, the other shows it. Drawings: `reports/file-look` in the work folder. EDITOR 4.11 says how it behaves.

## The names only the fork has (2026-12-31)

One pattern: the source, then what a row or texel of it is (`touchEvents`, `gyroscopeReadings`, `microphoneSamples`), and `…Count` is how many came since the file was drawn last. `raw` + word was nobody's choice. The owner's: only they use the fork, so no old name is kept and none has an error of its own; upstream's names all stay (SPEC 3.2).
