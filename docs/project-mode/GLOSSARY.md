# ShaderEditor

ShaderEditor is an Android shader authoring environment. Its domain centers on editing, previewing, saving, and sharing shaders and shader projects.

The Project Mode contract is [SPEC.md](SPEC.md). This glossary follows it; where they differ, the SPEC is right and this file needs fixing.

## Language

**Shader Project**:
A folder used as a bounded file tree: shader files, images, and an optional manifest. A file belongs to the nearest folder upwards that holds a Shader Project Manifest or a `main.frag`, the Project Folder.
_Avoid_: Sketch, folder shader, workspace

**Root**:
The top folder the app may read: its own storage or a folder Android granted. It bounds every path and is no word for the user.
_Avoid_: Project root, opened folder

**Project Location**:
The user-facing place where a Shader Project lives. ShaderEditor's own storage is the top of the drawer and appears as the ShaderEditor location in Android's system picker; other folders are opened through that picker.
_Avoid_: Local project, managed project, linked project, raw path

**Project Mode**:
The file-based workflow where ShaderEditor opens, edits, previews, and saves files in place instead of a Legacy Shader record.
_Avoid_: Folder mode, file mode

**Shader Project Manifest**:
The optional `shader-project.json` in a Shader Project's folder. It holds exactly `projectVersion`, `entry`, which names that folder's main entry, and `libraries`.
_Avoid_: Root config, project config, lock file

**Project Version**:
The integer format version. A folder without a manifest is version 1 permanently, not "the latest".
_Avoid_: App version, semantic version

**Running Shader**:
The one text file whose output is shown, by convention a `.frag`: the remembered Run this file choice, else the `entry` of the manifest in the Root, else `main.frag`. Also called the entry.
_Avoid_: Main shader, root shader, render target, session entry

**Pass File**:
A text file compiled as its own program: the Running Shader, or any text file named by a shader input. Its identity is its path.
_Avoid_: Buffer, channel, Pass ID

**Include File**:
A file inserted into a Pass File through a literal `#include "relative/path"`, beside the including file, or `#include <noise/simplex.glsl>`, from a Library.
_Avoid_: Header, include root

**Library**:
A folder whose code Shader Projects include, each from its copy in `lib/<name>/`; `anna/noise` once it is published, `../glow` in a manifest for one's own. Not the Library Folder.
_Avoid_: Dependency, module, shared folder

**Host Directive**:
A `#pragma se ...` line. ShaderEditor consumes it and the GLSL compiler never sees it. Version 1 has seven, SPEC 3 lists them.
_Avoid_: Comment directive, bind pragma

**Input**:
A sampler uniform bound by `#pragma se input` to an image, to a pass output (current or previous frame), or to an engine sampler. The directive sits directly before the uniform declaration.
_Avoid_: Texture Binding, resource binding, sampler mapping

**Sampler Settings**:
The sampling options of one Input: `filter` (or `min` and `mag`), `mipmap`, and `wrap`. They belong to the Input, not to the image or pass it reads.
_Avoid_: Texture parameters, asset settings, Asset Sidecar

**Control**:
A value the author lets others turn, declared by `se control` above a constant or the clock. What somebody chose is kept beside the shader, not in its text.
_Avoid_: Parameter, tweakable

**Kind**, **Role**, **Language**:
What a file is (picture, text, other) comes from its bytes; what it does (running shader, pass, texture, include) from who refers to it; what it is written in from its name.

**Target**:
The output texture of a Pass File, configured by `#pragma se pass`: scale or size, the mip levels it draws, and how the Running Shader is scaled to the screen.
_Avoid_: Render target when you mean the Running Shader

**Loop**, **Turn**:
Pass files that are drawn one after the other several times in a frame, said by `se loop` in one of them; each time through is a turn. One pass alone has `steps`, its runs.

**History**:
A pass's picture before, that of the last run, turn or frame (SPEC 5), read with `frame=previous`: another pass's by its file, its own as `self`, or as `backbuffer`.
_Avoid_: Feedback buffer

**Initial Content**:
What a pass's History holds before the first frame and after a reset: black, or the image or shader named by `initial`.
_Avoid_: Preset, seed shader as a special kind

**Cubemap Strip**:
An image of six square faces side by side in the order +X, −X, +Y, −Y, +Z, −Z, read as a cubemap when its Input is declared `samplerCube`.
_Avoid_: Cubemap atlas

**Project Asset**:
An image file inside the Shader Project, referenced by path. Library textures are copied in; there are no global references.
_Avoid_: Asset ID, Global Texture, resource

**File-Aware Diagnostic**:
A validation, preparation, or compile message that carries the file path and source line when known.
_Avoid_: Error string, info log

**Legacy Shader**:
An existing database-backed shader record written with the old conventions (texture names, `///` sampler comments). It is rendered by converting it to project files, later migrated to the Library Folder, and has no path of its own in the engine.
_Avoid_: Saved shader, legacy mode, legacy flag

**Converter**:
The pure function that turns a Legacy Shader's text and texture names into project files. It is the only code that knows the old conventions.
_Avoid_: Legacy adapter, compatibility layer

**Library Folder**:
ShaderEditor's own storage itself, which holds migrated and newly created shaders as files, with one shared `textures/` folder.
_Avoid_: Default project, workspace

**Loose Shader File**:
A single document opened without its folder. It is a one-file Shader Project with no siblings.
_Avoid_: Imported shader, shared shader

## Retired terms

The June 2026 design used these. They do not exist in the current contract: Pass ID, Asset ID, Asset Sidecar, Global Texture, Include Root, Shared Include Root, Vendored Include File, Texture Binding. The October 2026 contract used Legacy Adapter; it was replaced by the Converter.
