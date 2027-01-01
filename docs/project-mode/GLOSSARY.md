# ShaderEditor

ShaderEditor is an Android shader authoring environment. Its domain centers on editing, previewing, saving, and sharing shaders and shader projects.

The Project Mode contract is [SPEC.md](SPEC.md). This glossary follows it; where they differ, the SPEC is right and this file needs fixing.

## Language

**Shader Project**:
A folder used as a bounded file tree: shader files, images, and an optional manifest. A file belongs to the nearest folder upwards that holds a Shader Project Manifest or a `main.frag`, the Project Folder.
_Avoid_: Sketch, folder shader, workspace

**Last opened** (de Zuletzt geöffnet, ru Недавно открытые, uk Нещодавно відкриті, zh 最近打开, zh-rTW 最近開啟):
The shaders the person opened, newest first; a shader is opened when it runs because the person opened it.
_Avoid_: Recent, history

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
A text file compiled as its own program: the Running Shader, or a text file that a shader input takes as a shader. Its identity is its path.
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

**GLSL Version**:
The version of GLSL ES a program says in its `#version`: 1.00 without one, 3.00, 3.10 or 3.20. It asks for that much OpenGL ES of the device. Each pass has its own; the two files of a pass with a vertex shader share one.
_Avoid_: Language level, language (which is GLSL itself, from a file's name)

**Target**:
The output texture of a Pass File, configured by `#pragma se pass`: scale or size, the mip levels it draws, and how the Running Shader is scaled to the screen.
_Avoid_: Render target when you mean the Running Shader

**Loop**, **Turn**:
Pass files that are drawn one after the other several times in a frame, said by `se loop` in one of them; each time through is a turn. With `turns=` a pass of one pixel says how many. One pass alone has `steps`, its runs.

**Tile**:
A part of a target that is drawn or rests as a whole, said by a pixel of the small pass that `where=` names, the target's **mask**.
_Avoid_: Block, chunk

**World**, **Window**:
A picture larger than the pass that is drawn, said by `world=`, and the part of it that the pass and all passes of its size are at the moment (SPEC 5). It moves by whole **steps**. What is kept of it lies in square **pages**.
_Avoid_: Map, viewport, camera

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

## Words in the app's languages

One word per thing in every translation. German says "du"; words of GLSL and Git that developers use in English stay as they are (Shader, Uniform, Pass, Commit, Pull, Push, Merge).

| English | de | ru | uk | zh | zh-rTW |
|---|---|---|---|---|---|
| shader | Shader | шейдер | шейдер | 着色器 | 著色器 |
| uniform | Uniform | uniform | uniform | uniform | uniform |
| pass | Pass | проход | прохід | 通道 | 通道 |
| input (of a pass) | Eingang | вход | вхід | 输入 | 輸入 |
| frame | Frame | кадр | кадр | 帧 | 影格 |
| picture (what is drawn) | Bild | картинка | картинка | 画面 | 畫面 |
| image (a file) | Bild | изображение | зображення | 图片 | 圖片 |
| texture | Textur | текстура | текстура | 纹理 | 紋理 |
| library | Bibliothek | библиотека | бібліотека | 库 | 著色器庫 (the user's collection), 函式庫 (GLSL libraries) |
| folder | Ordner | папка | папка | 文件夹 | 資料夾 |
| file | Datei | файл | файл | 文件 | 檔案 |
| wallpaper | Hintergrundbild | обои | шпалери | 壁纸 | 桌布 |
| run | ausführen | запустить | запустити | 运行 | 執行 |
| look up | Doku | справка (button: Инфо) | довідка (button: Інфо) | 查阅 | 查詢 |
| open | öffnen | открыть | відкрити | 打开 | 開啟 |
| save | speichern | сохранить | зберегти | 保存 | 儲存 |
| copy | Kopie | копия | копія | 副本 | 副本 |
| delete | löschen | удалить | видалити | 删除 | 刪除 |
| remove | entfernen | убрать | прибрати | 移除 | 移除 |
| add | hinzufügen | добавить | додати | 添加 | 新增 |
| insert | einfügen | вставить | вставити | 插入 | 插入 |
| create | erstellen | создать | створити | 创建 | 建立 |
| undo | rückgängig | отменить | скасувати | 撤销 | 復原 |
| redo | wiederholen | повторить | повторити | 重做 | 重做 |
| replace | ersetzen | заменить | замінити | 替换 | 取代 |
| settings | Einstellungen | настройки | налаштування | 设置 | 設定 |
| preview | Vorschau | предпросмотр | перегляд | 预览 | 預覽 |
| error | Fehler | ошибка | помилка | 错误 | 錯誤 |
| warning | Warnung | предупреждение | попередження | 警告 | 警告 |
| example | Beispiel | пример | приклад | 示例 | 範例 |
| Explore | Entdecken | Обзор | Огляд | 探索 | 探索 |
| Community | Community | Сообщество | Спільнота | 社区 | 社群 |
| drawer | Seitenleiste | боковая панель | бічна панель | 侧边栏 | 側邊欄 |
| line | Zeile | строка | рядок | 行 | 行 |
| GPU time (what the passes cost) | GPU-Zeit | время GPU | час GPU | GPU 时间 | GPU 時間 |
| memory (what the textures take) | Speicher | память | пам'ять | 内存 | 記憶體 |
| quality | Qualität | качество | якість | 画质 | 畫質 |
| read-only | schreibgeschützt | только для чтения | лише для читання | 只读 | 唯讀 |
| Adjust (the author's controls) | Anpassen | Настроить | Налаштувати | 调整 | 調整 |
| Tune (a number in the code) | justieren | подобрать | підібрати | 微调 | 微調 |
| uses (of a name) | Verwendungen (button: Nutzung) | использования (button: Ссылки) | використання (button: Посилання) | 使用处 | 使用處 |
| merge (Git) | Merge | слияние | злиття | 合并 | 合併 |
| conflict (Git) | Konflikt | конфликт | конфлікт | 冲突 | 衝突 |
| phone, device | Gerät | телефон, устройство | телефон, пристрій | 手机、设备 | 手機、裝置 |
