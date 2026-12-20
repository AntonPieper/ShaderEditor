# Folder-first authoring UX

This revision incorporates the user's native-picker/Termux feedback. A shader is an editable file in an ordinary folder. ShaderEditor exposes its own user files as one location in Android's native file picker. The same open, save, create, and copy actions work in that location and other document providers.

Keep the existing Android editor and preview styling. This is a workflow simplification, not a replacement file manager. The one part that is redesigned is the drawer: it becomes the place where folders and files are browsed. NAVIGATION.md is that design and decides wherever this document speaks of the drawer, the file list or the toolbar.

## 1. One filesystem workflow

The main actions are **New**, **Open folder**, **Save**, and **Run**. The drawer is one column: the app's own storage (its files and folders, among them the library **Shaders** and the read-only **Examples**, then what was opened from elsewhere), then a folder, then its files. A tap goes in, a part of the path at the top goes out; there is no tree. A path/location subtitle is enough where needed; do not introduce managed, linked, imported, virtual, or isolated project modes in the UI.

ShaderEditor publishes a `DocumentsProvider` root named **ShaderEditor** containing user-created folders, GLSL, assets, and other user documents. Other editors and Android's Files UI can open and edit those same files. Provider access does not expose the DB, preferences, draft journals, caches, or installed wallpaper snapshots.

**Examples** is a folder at the top of the drawer, and the menu entry is a shortcut to it. It holds the bundled examples, one read-only project inside the app. It is listed like any folder; its README gives the sections. Tapping an example opens and runs it in place; edits stay local until the user chooses Save a copy, exactly as for any read-only folder (section 5). An app update replaces the bundled examples and never touches a copy. EXAMPLES.md describes the set and its sections.

Use the native picker to choose folders, standalone documents, new locations, and external resources. The drawer shows the folders the user has opened and, inside each, its files. It never shows storage the user has not granted; choosing a location stays with Android's picker. Do not build a second device-wide storage browser. Android/provider restrictions still apply: accept any directory the picker grants, including empty folders and folders with unrelated files. A manifest or `main.frag` is never required just to open/browse a folder. Handle read-only folders without rejecting the open action.

Opening a folder edits its files in place. There is no `import versus link` question and no automatic copy into private storage. Expose copying as the familiar explicit **Save a copy** action. Archive opening extracts to a user-chosen folder; it is an operation, not a persistent project type.

## 2. Create in the default location or anywhere else

Global **New** uses one small creation sheet:

- Name, prefilled with an unused `Untitled` name.
- Location, defaulting to the folder the drawer shows.
- A **Change** location action that opens Android's native directory picker.
- **Create**.

Location defaults to the folder the drawer shows, and on first use to the library folder `ShaderEditor / Shaders` (section 8). Show the result succinctly, for example `ShaderEditor / Shaders / Untitled.frag`. Create that file from a valid template, make it the running shader, and focus the editor. A new shader is a file, not a folder, so shaders in one folder can share textures and included code. No project-type, renderer, manifest, or storage-mode choices. A separate folder is one step away: Change opens the picker, which can create one, and any writable provider folder works with the identical flow. Remember the last explicitly selected creation parent as a convenience; first use defaults to ShaderEditor, and an unavailable remembered parent returns to that default with a visible location row.

**New** in the drawer offers **Shader** or **Empty file** in the same sheet. A shader has `main` and runs; an empty file opens beside what runs, for include files and passes. Keep optional templates in that action rather than a required wizard. Existing content is never overwritten silently. Suggest an unused name automatically.

Export library in Settings says that uninstalling the app deletes its shaders, there where they can be saved first. Do not add a repeated warning/confirmation to every create or save action. Files selected in other providers retain those providers' lifecycle behavior.

## 3. Open and decide what runs

Open folder uses `ACTION_OPEN_DOCUMENT_TREE`. It shows the folder in the drawer, listed lazily. Entering a folder, from the picker or from the drawer, starts nothing: looking is free. The shader that the one rule in SPEC 1 picks (the file last run in that folder, else a valid manifest entry, else `main.frag`) is the first row, and a tap opens and runs it. If none applies, the folder says **Nothing here runs yet. Tap a shader to open and run it.** Do not recursively scan/compile every GLSL file to guess an entry.

**Open file** remains available through the system picker and incoming Android open/share intents. It opens the document directly as a one-file project, which is enough for a standalone shader. When the shader references another file, the diagnostic says **Open this shader's folder to load its other files**, with one **Open folder** action. That folder then opens like any other; the same document is selected in it when the provider can identify it, and otherwise the user picks it from the file list. Unsaved edits to the document carry over. There is no conversion/import wizard for this permission boundary, and no attempt to prove which granted folder a lone document belongs to.

The toolbar's title is the file in the editor. Its second line names the running shader when that is another file, `▶ main.frag`, and otherwise the folder, `aurora`; while a pass is shown full size the frame rate leads it, `60 fps · ▶ main.frag`. Otherwise the frame rate sits in the quality control, which opens the passes sheet: Pause, Step, Restart and the quality as a row of seven chips under a line that says the picture's size in pixels ("Quality 1080 × 2424"), then a row for each pass, which says its size in pixels at its end (`135 × 240 ▾`, plain text in the colour of the second line), and that is a menu, whose entries give each fraction from 1/1 to 1/32 with the pixels it makes at this quality, and never shows the pass alone; a choice writes `scale=` into that pass's `#pragma se target` line, in its file's text as one step to undo, and runs, while the sheet stays. **Other…** goes to the line. A project that cannot be changed, as the examples, takes the change as a typed one, in memory, with the message and Save a copy once. A pass with an error and a first frame have no size menu. The row of the pass shown, or of the output once it is tapped, grows by **Open**, **Add input** and **Fit**, and that of the running shader also by **Add pass**. **Add input** opens Add uniform/texture, with its tabs, for the file of that pass, and one Undo takes back what it added there; a shader of one pass has it once at the end of the sheet, and a project that cannot be changed has it nowhere. **Add pass**, beside it, goes the other way: it asks for a name in the New sheet, without its kinds and Change, and makes a shader in the folder of the running one that reads it and draws it unchanged, in the same GLSL version and, in the library, at its quality and frame rate limit, then opens and runs it. It is absent where no shader can be made beside what runs: in a project that cannot be changed, a single file, and while an include of what runs is in the editor. The manifest stays as it is. The code is set aside while the sheet is open. A tap on a file that can run and that the running shader does not use opens it and selects it as the running entry, remembered locally for that folder. A tap on a file the running shader uses, an include or another pass, only opens it; the shader keeps running. The usual Run button rebuilds the running shader. **Run this file** does the same selection on request for any file, in the row's menu. It does not silently rewrite `shader-project.json`.

If a manifest has an unsupported format or invalid content, opening/browsing still succeeds; rendering gives a located config error rather than ignoring that file. The remembered Run this file choice wins over the manifest entry, on every open and refresh, until the user picks another file or uses Set default shader. **Set default shader** is an optional advanced action that writes the minimal manifest when the user wants a portable default, and clears the remembered choice. Most users never need it.

A single-file open has its selected file as the running shader. A file can run when its own text defines `main`, or `mainImage`: that is Shadertoy's form, whose error row offers to convert it (section 8). That is read from the one file being opened, never from a scan; a file without it opens for editing only. Failed compilation of an include-only file explains that it has no entry function. There is no other heuristic that classifies source text as a complete shader.

## 4. Keep common authoring actions short

| Action | Normal flow |
| --- | --- |
| Add texture | Pick image/library item (for a file of a folder the page Textures lists the folder's pictures first, the nearest first, all the way up to the root, and a tap on a texture of the app inserts it with the defaults; a long press opens its parameters); insert generated annotation and uniform; return to code |
| Add shader input | Select a shader from the open folder or create one; insert input; return to code |
| Add a pass that reads the running shader | Add pass in the passes sheet; confirm the name; the new shader runs and draws the same picture |
| Add include | Select/create a source file, or pick a bundled library file, which is copied to `lib/` at the project root (an existing file is reused, never overwritten); insert its relative include |
| Change sampling | Edit optional settings beside the input or in its contextual properties |
| View pass output | Choose a reachable output in the preview selector; keep the same running graph |

Texture insertion uses an existing project-local file in place when it is within the selected folder. An outside/library resource is copied once into `textures/` at the project root, also a texture or cube map of the app chosen in Add uniform/texture or Add input: the same bytes there already are used as they are, other bytes are never written over (the copy takes the next free name, `noise 2.png`), and one Undo takes back the lines while the copied picture stays; a folder that cannot be changed does not offer them; imported unsupported image formats are converted to PNG. Suggest a collision-free name and valid unused variable, then insert:

```glsl
#pragma se input "textures/paper.png"
uniform sampler2D paper;
```

Calculate the path relative to the edited file. Do not ask users to type the same name into several fields. Default option values are omitted; advanced controls edit the same directive, never hidden settings. The cubemap picker assembles six faces into the strip of SPEC 4. Explicit replacement is the only operation that overwrites a colliding resource. A local same-file selection must not produce unnecessary copies.

Shader inputs default to current frame; a shader that needs the edited one drawn first is inserted with `frame=previous`, as the same frame would be a circle (SPEC 6). Previous frame is a contextual option, not a compulsory decision dialog. A newly created file executes only after it is referenced. Shared include files hold code, not input/target metadata; explain the restriction at the relevant annotation error rather than on every include action.

Output inspection shows a texture from the existing frame/graph and never runs a separate simulation. Hide output selection when only the final image is relevant. Restart is a secondary preview action. Keep per-file text/undo/selection independent.

## 5. Saving and outside edits without storage modes

**Save** means save changed files to their current locations, consistently across ShaderEditor's provider and other providers. Keep existing auto-save/save-on-run preferences; give new native folders the same configured behavior instead of another location-specific policy. Do not introduce a separate save mode just because the provider authority changes.

Use a small unsaved dot and concise failure feedback. Do not expose snapshot IDs, store types, or revision machinery. Retain recoverable drafts internally. Switching files must preserve drafts; opening a folder must not copy its entire contents into a hidden workspace.

Refresh visible files/dependencies on return from an external editor or explicit Refresh. Reload clean files automatically. Ask only when both the user and external storage changed the same edited file. Explain the conflict with **Reload from file** and **Keep my edits**, with **Save a copy** available for preserving both. Keeping edits is not an automatic overwrite until the user's next explicit save/confirmed save action. Preserve recoverable drafts through any choice; no automatic merge engine.

For read-only/unavailable storage, keep editing locally and offer **Save a copy** or **Choose folder again** as appropriate. Save a copy uses the same creation/destination picker flow. It copies the selected running shader and its dependencies to a new folder; it does not silently duplicate the entire opened directory. After successful copying, switch to the copy and show its location. If there is no running shader, save the selected document; extra files require explicit selection.

Handle failed writes honestly: retain unsaved files and report them, with Retry. Do not claim multi-file atomic save for all providers. The implementation may keep a draft journal and in-memory build snapshot, but those mechanisms are not a user-visible project lifecycle.

## 6. Errors, files, and preview

A syntax error leaves the last working image visible. Show **Preview needs fixing** or **Showing last successful build** and an error count; selecting an error opens its actual source file at the line, and shows the code when the eye had hidden it. Save remains available for invalid source. No successful build means a clear error/empty preview, not an unexplained black rectangle. Ignore stale diagnostic completions.

Rename a file from its row's menu in the drawer using one name field. The lines of the running shader that name the file, as its last build read them, are listed under the field in one check box, checked: "Also change line 17 of main.frag". Rename then changes those lines too; a file not in memory is loaded and its change is unsaved text, saved as any other. The rename is not saved into those files by itself: they may hold other unsaved text, which only the user saves. A rename is one action of the user, so its lines are no undo steps of their own: one Undo in any file whose lines it changed takes back the whole rename, the file's name and the lines in every file, and says "Renamed back to wide.frag"; or, when one of those files was changed since or the old name is taken now, it does nothing and says why. Redo does not rename again; the user renames again. Over a restart the app does not remember the rename, so Undo stops in front of it instead of taking back its lines alone. A code rename of a symbol that changes several files follows the same rule (`Document.Link`). A listed line that no longer names the file is left alone. A folder is renamed the same way, by the same code: the lines that name a file under it are listed, and say each file once with its lines ascending, "Also change lines 6, 7 of mine.frag", and at most three lines in all, then "and 4 more", in the one check box. The files under it that the last build read keep what they name: a line that names a file beside it stays true, and one that leaves the folder and comes in again (`../bits/x.glsl`) changes with the rename, unasked, as the own lines of a moved file do; a name that only starts alike (`bits2/`) is no line of it. No other file is read or changed: finding every reference would mean reading every file in a folder that may be a whole repository, which the lazy-open rule forbids. A line elsewhere that still names the old file gets the ordinary missing-file row, which offers **Use** with the new name, because the app remembers the renames and moves of the project while it is open. When the running shader depends on the file through no such line, the dialog says so before renaming. **Move…** in the same menu moves a file to another folder of its project, chosen in the drawer's own list (NAVIGATION 6.6.1); nothing is asked, as a file moved without its lines is broken. The lines that name it change as for a rename, and so do the lines in the file itself that name others from its folder: each names the same file as before, whether that is there or not. The message says where the file went, with **Undo**, which takes back the place and every line, as Undo in any of those files does. A folder has no such entry, since its files may name files outside it that only reading the whole folder would find; moving one is left to the native file explorer, with a refresh afterward.

A uniform that nothing provides is a warning, and the shader still runs (SPEC 3.2). The warning carries its fix: for a sampler in a shader of a folder that can be changed, **Add input** in the list of errors, as a warning has no row in the code (its line there then says only that the sampler reads black), which opens the screen of Add uniform/texture, titled Add input, on Textures (the app's too, where the folder takes a copy; Cube maps for a `samplerCube`) and Shaders for that sampler and puts the picture or shader chosen there above its declaration as `#pragma se input`, the name unchanged, one step to undo; a tap on a picture of the app is that choice at once, with the defaults of the parameters screen (Add uniform/texture keeps its views and parameters); where no button stands (a file that cannot be changed, an include, a declaration inside `#if` or of an array, a shader of the database) the words give the directive; for a likely typo, the nearest builtin name (`touch` for a `u_mouse` of two components, which is in pixels), with **Use time** in the list of errors where the file can be changed, no `#include` is in it, it is no include and the builtin's name stands nowhere in its code: it renames that uniform everywhere in the file outside comments, whole words only, as one step to undo; the row goes at once and the list stays for the others, so a shader with three such names takes three taps; a row with the button drops its "did you mean" (a shader of the database is such a file; the tap decides by the text as it is then). Shader text written for the old conventions offers **Convert**, which rewrites that file's sampler comments and library texture names into directives (SPEC 12.3).

The list of errors says a mistake once: the same message on the same line of the same file, reported by every pass that includes the file, is one row, one mark and one count, in the order of its first report (two messages on one line stay two). A row of the file shown starts with its line (read "Line 51"), the message has the rest of the width; a row of another file starts with its path.

Delete uses the provider capability and warns about known dependent files. Removing an item from Recents only removes the shortcut. Do not equate it with deleting a folder. Native Files operations are ordinary outside edits; they go through the same refresh/conflict handling.

## 7. Share the shader, not unrelated folder contents

**Share** in the toolbar's menu shares the file in the editor, also a read-only or unsaved one, with the texts as they are now. If that file is the running shader or is read by it, the running shader goes out with everything it reads: shader inputs, literal includes and local images. Any other file goes out alone with what its own lines read. Nothing else of the folder goes along: it may be Documents, a repository, or another broad user directory. The source folder is not changed.

- **One file** that reads nothing goes as text, with tabs or spaces as "Export tabs" says. A text of more than 100,000 characters is too large to hand to an app and goes as a ZIP.
- **More files** go as one ZIP named after the shader (a `main.frag` after its folder). It keeps the relative paths and the bytes, holds the quality, and Import library takes it as it is (SPEC 12.2). What an import would refuse, such as two names that differ only by case, is not shared, and why is said.
- **Something missing:** a file that is not there, cannot be read or is too large for a build, and a file whose name begins with a dot, are not sent. A dialog asks **Share without what is missing?**, lists the paths under "Missing, or cannot be sent:" and offers **Share anyway**. A line whose path is no path, such as one that leaves the folder, is an error in the editor and not named here.

Sharing does not require successful GLSL compilation. The ZIP lies in the app's cache, the app chosen may only read it, and the next share removes those older than a day. Turning the phone or leaving the app while a share is prepared ends it.

Left for later:

- The manifest is not in the ZIP. If the shared entry differs from the folder's portable default, generate/adjust the entry manifest IN THE COPY. Preserve an invalid/unsupported manifest in an explicitly incomplete source export; do not silently replace it with a supported one. Until then a shader not named `main.frag` is run with Run this file where the ZIP is unpacked as a folder.
- **Include more files** lets users explicitly add unused experiments or documentation. General whole-folder copying belongs to the native file explorer; no second project-export mode is necessary.
- A ZIP reaches the app through Open file or as a share target; today only through Import library. Do not register ShaderEditor as a default viewer for every ZIP on the device. Opening a ZIP offers a destination using the same location picker, extracts into a new folder without overwriting unrelated files, then opens that folder normally. A portable-default override exists only in the extracted manifest; there is no imported-project mode.

## 8. Wallpaper and existing shaders

**Set wallpaper** applies the current valid shader. Internally store a durable dependency snapshot, so an unavailable source provider cannot break the wallpaper after the editor closes. Keep this mechanism invisible. Current invalid edits cannot silently apply an older preview. Later edits use **Update wallpaper**; no live-sync preference or provider-dependent behavior in v1. Keep separately persisted legacy/runtime behavior where supported.

Existing shaders go through three steps (SPEC 12.2), and users notice only the second.

1. At first nothing changes. DB shaders are listed, edited, and saved as today. Underneath they are converted on the fly, so they already run on the same engine as files.
2. Then they move, by themselves, at the first start of a build that has project mode on. All shaders become files in the library folder, which is in the app's own storage, and the library textures they read go into its `textures/` folder once:

```text
ShaderEditor/
  Shaders/
    Plasma.frag
    Clouds.frag
    Untitled.frag
    textures/
      noise.png
    presets/
      noise.frag
```

There is one list afterwards, the files of that folder, with the same pictures and in the same order by date, and the wallpaper keeps showing the same shader. Say once, plainly, what happened and where the files are, and name the shaders that could not be moved with the reason. A shader without a title is `Untitled`, a repeated title gets a number (`Plasma 2.frag`), and a character a file name cannot hold becomes `_`. If anything fails, the affected shader stays in the database and the move tries it again on the next start. Do not ask the user to choose anything. The database is not changed and nothing is deleted: it stays as a backup.
3. Removing the database copy is a later, separate step. It is invisible, and it is not part of the move.

After the move, **New shader** creates a file in the library, `Untitled.frag` or the next unused name, from the shader chosen as the default for new shaders or else from the built-in template, and opens and runs it. The wallpaper is chosen among the files of the library, and the default for new shaders among the files of its root. Renaming the default keeps it the default; moving it into a folder ends that, and new shaders start from the built-in template until another is chosen. A moved shader's file holds the text as it was written, comments and all. A wallpaper set before the move keeps showing what it showed; editing the file does not change it until the wallpaper is set again (section 8, first paragraph).

A shader in the library's own folder is converted from ShaderToy's form exactly as a shader of the database was: text put into it that defines `mainImage` and no `main` is wrapped and its uniforms renamed, in one replace that Undo takes back. Opening a file never converts it. Files in the library's folders and in other folders stay as they are, since a ShaderToy port of several files has Common and Buffer files that must not be rewritten one by one. Where such a file has `mainImage` and no `main` and cannot run, its error row, at the line of `mainImage`, offers **Convert from Shadertoy**: one file, by a tap, written as the import writes a tab (SHADERTOY.md 2.5), one Undo. A whole shader with its buffers is imported from its JSON instead, into a folder of its own (SHADERTOY.md).

A shader pasted into the template: where the text is still exactly the template of a new shader and one paste brings a text that defines `main` or `mainImage` (the syntax tree says; a word in a comment or a string is no definition), the pasted text takes the place of the whole text, wherever the caret was, and one Undo brings the template back. What follows is as after Select all and Paste: converted by itself in the library's root, offered in a folder. A piece without either, or a template changed by one character, is a plain paste.

On screen (NAVIGATION 11): the move runs at every start before the library opens, and only a start that moves something says so, once, with one line at the bottom. The library is the drawer's **Shaders** folder and where it opens; shaders that could not move are listed at the end of it under **Not moved**, each with its reason, and open as before.

A debug build has **Move shaders again**, which puts the library aside under another name and moves everything from the database into an empty one. It deletes nothing, and it asks to close the library first.

**Backup.** Once the shaders are files, the settings offer **Export library** and **Import library** in place of the two database rows; a build without project mode keeps the database rows as they are. The old **Export shaders to files** row, which wrote the database's shaders, goes with them.

- **Export library** ("Save all shaders, textures and folders as one zip file") opens Android's own save dialog with the name `ShaderEditor-library-<date>.zip`, in Downloads unless the user goes elsewhere (from Android 8; before that the dialog opens where it was used last). That dialog needs no storage permission on any Android version, it is the same code from Android 6 to 16, and the user can save straight to a cloud folder. Writing into Downloads directly, as the database export does, would save one tap, and would need the storage permission below Android 10, which that export never asks for. The result says how many files were written, and, only when it is so, how many shaders are still in the database and are not in the file, how many files have text that is not saved and were written as saved last, and how many hidden files were left out. A failure says why, and the file that was begun is removed.
- **Import library** ("Add the shaders of a zip file or an old database backup") opens Android's file chooser. What was chosen is told by its first bytes, not by its name: a zip is read as a library archive (SPEC 12.2), a database backup of an older build is imported as before and its shaders then move into files, and anything else is refused by name. Leaving the chooser without a file does nothing and says nothing.
- **An import only adds.** It never changes or removes a file of the library, and importing the same archive twice adds nothing the second time. A shader whose name is taken by another shader comes in beside it under the next free name (`Plasma 2.frag`; a shader in a folder of its own as `Ink 2/`). A shared file, such as a texture or included code, that the library has already with other content stays as it is, and the result names it, exactly as Save a copy does. Qualities come back for the files the import made. The result says how many shaders and other files were imported, how many were already there, and lists what came in under another name and what was kept as it is.
- **An archive is imported whole or not at all.** One entry that cannot be a file of the library (a name that leaves the folder, a character no folder holds, two entries a phone cannot keep apart) refuses the archive with that entry's name, and so does an archive that is cut off, damaged or larger than the limits. Then nothing was imported and the library is as it was.
- While either runs its two rows are disabled; the result is always told. One plain sentence is a line at the bottom. A failure, which names its reason, and a result with more to say are a dialog, because a line at the bottom is cut after its second line. When the settings were left meanwhile, it is a short system notice with the first sentence.

Before step 2, **Save as files** converts one shader on request with the usual Name/Location flow and keeps the original. Do not display internal terms such as compatibility mode or converter in normal navigation.

## 9. Acceptance and implementation restraint

Use the existing Android components and localization/accessibility conventions. Long filenames retain a way to see the full path (the drawer's header shows it, and rows under Running show each file's folder), focus returns to the editor after insertion, and save/error state is not color-only. Do not add an onboarding tour for concepts that the actions already explain.

Native authoring stays behind one temporary development gate. The gate lifts for single-pass projects once M14 is validated (Gate A); shader inputs then report that they need a newer version until Gate B. No public claim before rendering, provider access, file recovery, and wallpaper cases work. Provider failures and conflicts still need correct handling; simplify their frequency and presentation instead of hiding data loss.

Primary references: [Android document-provider guide](https://developer.android.com/guide/topics/providers/create-document-provider), [Android document access](https://developer.android.com/training/data-storage/shared/documents-files), and [Termux's DocumentsProvider](https://github.com/termux/termux-app/blob/master/app/src/main/java/com/termux/filepicker/TermuxDocumentsProvider.java). Use Termux as a UX/API reference, not code to copy verbatim.
