# Navigation once the app has projects

Status: proposal of 2026-11-12, for the owner to decide. No production code was written. The pictures named below are not part of the repository.

## Summary

**Recommendation.** Rebuild the drawer as one column that leads from the folders the app knows, through a folder, to its files: tap goes in, an arrow goes out, no tree. Add one section on top of it, **Running**, that lists the shader that runs and the files it is built from, so the files being worked on are one tap from the open drawer at any depth. Make the toolbar say what is edited and what runs, and let a tap on a shader run it, so that "what runs" needs no menu entry.

Three things in it are new compared with the accepted `UX.md` and need a decision before anything is built (section 9): what a tap does to the running shader (D1), what entering a folder does (D2), and where the frame rate goes in the toolbar (D3).

**The frequent trips, in taps.** A tap is one touch on a control; scrolling, typing and Android's own picker are not counted.

| Trip, made many times per session | Today | First attempt | Recommended |
| --- | --- | --- | --- |
| Open another of my shaders | 2 | 2 for a database shader; 5 for a shader file in a folder (menu, Files, row, menu, Run this file) | 2 |
| Back to the file I had before (main.frag ⇄ lib/common.glsl) | not possible; 2 between two shaders | 4 into `lib`, 3 back out; +1 per folder level | 2, at any depth |
| To another file of the folder while the shader runs | not possible | 3 at the root, +1 per level | 2 if the running shader uses it; else 2 at the same level, +1 per level |
| From seeing an error to standing on it, in a file that is not open | 2 (one file only) | 2 | 2 |
| Read which file runs | 0 | 0, but the text is cut off ("Preview: main.…") | 0 |

"Today" was counted on the emulator, "First attempt" from its code and screenshots, "Recommended" from the mock-ups. None of the recommended numbers has been tried in a running app.

Contact sheets, in reading order:

| Sheet | Shows |
| --- | --- |
| `sheet-0-today-and-first-attempt.png` | Real screenshots: today's drawer, menu and Examples; the first attempt |
| `sheet-model-a-drawer-is-the-folder.png` … `sheet-model-e-one-list.png` | The five compared models, four frames each |
| `sheet-recommended-1-everyday.png` … `-4-wide.png` | The recommended design, 29 frames; each also alone at twice the size as `r-NN-*.png` |
| `sheet-decisions.png` | The alternatives for decisions D3, D4 and D8 |

---

## 1. Who uses this and for what

Evidence used: the store text (`fastlane/metadata/android/en-US`), `FAQ.md`, the file names of `docs-site/src/content`, the bundled examples and `docs/project-mode/EXAMPLES.md`, the project documents, and the upstream tracker `markusfisch/ShaderEditor` read through `gh` on 2026-11-12 (all 216 issue titles; 23 issues in full). There is no usage data. How large each group is, is not known; the order below is my estimate from how often each need appears in the tracker and the documents.

| Persona | What they come to do | How often, how held | How much they have | Evidence |
| --- | --- | --- | --- | --- |
| **Wallpaper owner.** Wants a moving wallpaper and changes an example until it fits | Open an example or one of a few shaders, change a colour or a speed, set it as wallpaper | A burst, then weeks of nothing. One hand | 1 to 10 shaders, one file each, mostly without names | The store's one-line description is "Create GLSL shaders and use them as live wallpaper". Five of the fifteen FAQ entries are about wallpapers. Issues 7, 36, 72, 79, 113, 159, 170, 184. EXAMPLES has a section "Wallpapers" |
| **Couch author.** Writes shaders from scratch on the phone | Open the shader from last time, type, watch, fix errors; start a new one | Long sessions, several a week. Two thumbs while typing, one hand while looking | 20 to 100 shaders. One file each today; wants shared code | #182: "I have over 50 shaders now and when I open the application I always have to scroll down to the latest one". #68: "losing tens of minutes of coding time". #43 (rename "to organize them"). #191, a user: "Having to copy and paste useful functions that I want to reuse across different shaders is just a bad user experience". #57 (include, open since 2017) |
| **ShaderToy porter** | Paste a shader, repair it, run it | Now and then. Two hands | A ported multipass shader is 2 to 6 files (Common, Buffer A…, Image) | #39 (open since 2016, 7 comments), #67, #249, #166, #28 (multipass); FAQ "Can I paste ShaderToy code directly?" |
| **Folder keeper.** Keeps shaders in a synced or versioned folder and also edits on a desktop | Run on the phone what was written elsewhere, adjust, save back; the folder may be a whole repository | A few times a week. One or two hands | 5 to 50 files in nested folders, next to files that are not shaders | #5 (2015, 10 comments): "Dropbox/Drive/Syncthing syncing, Git versioning, file transfer, backup archives". #84: "do my work from my PC with an actual keyboard". #125, a user: "edit with a faster editor and import to this app". #104, #277 (moving and backing up). #191 is the owner's own request |
| **Learner** | Open an example, change numbers, keep the ones that worked | Short sessions, often. One hand | Under 20 shaders, mostly kept examples | #48 (tutorial), #6, #280 ("I have no other resource"); FAQ "Where can I learn more about shaders?"; EXAMPLES is built in learning order |
| **Tablet or keyboard user**, including emulators on a desktop | The same as the couch author, on a wide screen | Long sessions. Keyboard | As the couch author | #123 and #122 (Nox: the maintainer answers "the app really needs to improve for desktop use"), #54, #127 (Tab key), #244. The manifest allows resizing; the app has no landscape or wide layout at all (no `layout-land`, no `sw600dp` resources) |
| **Screen-reader user** | Any of the above | Unknown | Unknown | No issue mentions it; I assume the group is small. It is a requirement all the same: EDITOR decision D6 asks for full parity checked with TalkBack, UX 9 for state that is "not color-only". On the emulator, two of today's toolbar buttons announce only their resource id (`…:id/toggle_code`, `…:id/menu_btn`) |

Three observations that shape the design:

1. **Most people have one flat list of single-file shaders and will keep it.** After the migration that list is the folder `ShaderEditor` (SPEC 12.2). Folders with several files serve three of the seven personas. A design that puts a "projects" level in everybody's way taxes the majority for the minority.
2. **Shaders are known by their picture.** A shader without a name is listed by the date it was made; on the emulator the drawer shows "2026-11-12 00:57:51" and six pairs of "Back camera" and "Mirror" that only the 24 dp thumbnail tells apart.
3. **Opening must not be the same as running, for one case.** #32, #226, #237 and #257 are people locked out of the app by a shader that freezes it: "I managed to work around it by switching to a shader through the slow UI". Navigation has to work while the picture is broken, and looking at a folder must not start anything.

## 2. User stories and the navigation tasks behind them

★ marks the four that happen many times per session; the design is judged on those first.

| # | Story | Frequency | Cost today |
| --- | --- | --- | --- |
| 1 ★ | Find and open one of my shaders | Several per session, every persona | 2 taps (menu button, row), plus scrolling a list of 24 dp thumbnails and dates |
| 2 ★ | Switch back to the one I had before | Many per session once a shader has more than one file; a few per session between two shaders | 2 between shaders; the app has no notion of "before" |
| 3 | Start a new shader | Once a session or less | 2 (menu, New shader); it is created at once, unnamed |
| 4 | Open a folder from elsewhere | Once per folder, then it is in the list | Impossible. On Android 10 and later only a whole database can be imported, in Settings |
| 5 ★ | Move between the files of a project while a shader runs | Many per session for the porter, the folder keeper and anyone with an include | Impossible |
| 6 | See which file runs, and change it | Seeing: all the time. Changing: a few per session | Nothing to see: the open shader runs |
| 7 ★ | See what is unsaved and what has errors, and get there | Errors: every few minutes while typing. Unsaved: before leaving | Errors: 2 taps to the line (error button, row), one file. Unsaved text is not shown at all; auto-save on leaving is the default (since 2026-12-24 always, UX 5) |
| 8 | Add a file or a texture | A few per project | Texture: 4 or more (menu, Add uniform/texture, tab, picture, …). File: impossible |
| 9 | Find an example and keep a copy | Often for the learner, seldom otherwise | 3 (menu, Examples, row). Every look inserts a copy, which is why the emulator has six "Mirror" |
| 10 | Pick a wallpaper | The wallpaper owner's main story; rare in absolute numbers | 4 (menu button, row, menu, Set as wallpaper), or in Settings |
| 11 | Rename, duplicate, delete | Rare | Rename: menu button, long press. Duplicate: 2. Delete: 3. Duplicate and delete only for the open shader; another one must be opened first |
| 12 | Get back after the app was killed | Every session | 0: the last shader reopens |

## 3. Principles

Each is followed by its reason. They are numbered because the comparison refers to them.

1. **The picture and the code own the screen; navigation appears when asked for.** With the keyboard up about 30 lines of code remain on a 412 × 915 dp phone (mock-up `r-26-keyboard.png`; the soft keyboard did not appear on the emulator, so this is not measured). A permanent bar or tab row costs three of them, on every screen, for everybody.
2. **One column, one direction.** Every level is the same list: a tap goes in, the path at the top goes out. No tree, because indentation eats a narrow column, targets shrink, and what is expanded becomes state to keep. No second list in a second place, because then "where am I" has two answers; that is what the first attempt did.
3. **What I am working on is one tap from the open drawer, at any depth.** The trips made most (stories 2 and 5) must not get longer as folders get deeper.
4. **A shader is known by its picture, a source file by its name and place.** Thumbnails for what has a picture: a shader that has run, an image, a folder by its default shader; a pass saved while it is read by what runs gets the picture of that pass as it draws then. A picture is kept with the revision of the text it shows, and a file whose text was written, by Save or by itself when the file or the screen changes, gets a new one when what draws is made of the texts written (a new file or a refresh changes no text, a key does); a Save on request takes one also when nothing was to write; none is taken for an edit, for a text that did not build, or for the file left once another is drawn. A file saved with another that could not be written still gets its picture; "Saved" is said only when every write was made. Nothing is rendered to fill a list. An image is its own picture and is read small for the rows on screen. Images are read on threads of the drawer's own, never on the queue projects save on, one at a time, cancelled when their row, level, sheet or drawer goes and after five seconds; only what shows is decoded (the middle of a strip for a row, the screen's size for the sheet).
5. **Looking changes nothing.** Only a tap on a file changes what is edited. Browsing a folder, the examples or the folder list never stops or starts a shader. Reason: observation 3, and it makes exploring free.
6. **What runs and what is edited can both be read without opening anything**, and every mark is an icon with a spoken text, not a colour. Reason: story 6 and 7, UX 9.
7. **A folder is shown as it is, one level per look.** Its own `README.md` says its first words over it; nothing is hidden. Nothing is scanned or guessed (SPEC 1, UX 3). What the app knows by itself (what runs, what is unsaved, where the errors are, what was open last) comes from memory and is there at once, before storage answers.
8. **An action lives on its object.** On a file: long press. On the file in the editor: the toolbar menu. On the list: the drawer. A fixed menu of actions that apply "sometimes" was one of the first attempt's patch sites.
9. **Back closes the thing on top (keyboard, sheet, search, drawer) and then leaves the app. It never changes the file, except after a link in a Markdown page: then it shows that page again, page by page.** Unsaved text is always kept, so leaving never asks.
10. **The same thing on every width.** A wide screen keeps the column open; it does not get a different design.
11. **What is temporary is fenced in.** Database shaders that were not moved are listed at the top through one list source and one adapter for "what is open". Removing the database later deletes those two and changes no screen.

On thumb reach: the drawer's trigger is top left, the worst corner for a right thumb, as today. I accept that (see weak points) instead of spending screen on a bottom handle, and compensate inside the drawer: what is needed most is directly under the header.

## 4. Designs compared

Five models. A to E are drawn pure, so that each shows what it is good and bad at; the recommendation (section 5) is A with parts of the others.

### What the first attempt shows (`sheet-0-today-and-first-attempt.png`)

It is the baseline of what not to do, concretely:

- **One flat list holds three kinds of thing.** An action (Open folder), folders, database shaders, with no heading between them (proto-03). A folder row opens a project but shows none of its files.
- **The files are a second list in a second place**, a bottom sheet behind the first entry of the toolbar menu (proto-14, proto-04). Its author counts three taps to switch files and notes that "the sheet always reopens at the folder root". The sheet cannot leave the folder; the drawer cannot enter it.
- **Run this file is the second entry of a fourteen-entry menu**, beside database actions that do not apply to a project.
- **The toolbar cannot say what it has to.** "common.… / Preview: main.…" (proto-09): what is edited, what runs and the frame rate share about 150 dp, less when the error button shows. The folder's name is never visible.
- **A tap on an image answers with a toast** ("image.png is an image").
- **An empty editor accepts typing that goes nowhere** (proto-13).
- **Marks stop at the file.** An unsaved file has a dot; the folder it is in shows nothing.

Section 6.10 says, lesson by lesson, how the recommended design avoids each or why it accepts it.

### Model A: the drawer is the file browser of the open folder (`sheet-model-a-drawer-is-the-folder.png`)

The owner's first idea taken literally, everything else as today.

- **Hierarchy in one column:** drill-in. The drawer lists the folder of the edited file; the first row leads up; above a folder's root are the folders.
- **Database shaders and later the library:** the top level itself. **Examples:** a folder there.
- **What runs versus what is edited:** a word "Running" on the row; in the toolbar, the second line.
- **Marks:** on file rows.
- **Actions:** New and Open folder as rows; Run this file, rename, delete on long press.
- **Thumbnails:** as today (24 dp), for shaders.
- **Back and the drawer gesture:** Back closes the drawer; swipe as today.
- **One hand:** trigger top left; rows from the top.
- **Tablet, landscape:** the drawer can stay open on a wide screen.
- **Accessibility:** one list, read top to bottom; good.
- **Cost on the existing activity:** the smallest. The drawer exists; its list and adapter are replaced.
- **Worst at:** the trip back. From `lib/common.glsl` to `main.frag` is three taps, one more per level (frame A3), and closed it says no more than today's toolbar can hold.

### Model B: a home screen; the editor is the second level (`sheet-model-b-home-screen.png`)

- **Hierarchy:** three screens: home (shaders as a grid, folders, examples as tabs), a folder's file list, the editor.
- **Database shaders, library, examples:** tabs on the home screen.
- **What runs versus edited:** in the editor's toolbar, as in A.
- **Actions:** New as the home screen's main button; file actions in the file screen.
- **Thumbnails:** 132 dp; the best of all models for finding by picture.
- **Back:** editor → file list → home. Back no longer leaves the app from the editor, and the app must decide whether it starts at home or in the last shader.
- **One hand:** good on the home screen (grid under the thumb), bad for files.
- **Tablet:** home and editor side by side would be a third layout.
- **Accessibility:** good; ordinary screens.
- **Cost:** the largest. A new screen or two, the preview stopped and started on every visit (the GL surface belongs to the editor), a back stack, state restore for three levels.
- **Worst at:** stories 2 and 5. Every look at the files leaves the running shader (frame B3), so in practice the editor needs its own file switcher, and then that is the navigation and the home screen is a launcher.

### Model C: a bar and sheet at the bottom for files; the drawer for folders (`sheet-model-c-bottom-sheet.png`)

- **Hierarchy:** split. Folders and shaders in the drawer, the files of the open folder in a sheet with drill-in.
- **What runs versus edited, marks:** always visible on the bar (frame C1). The only model with both state and trigger under the thumb.
- **Actions:** New in the sheet; Open folder in the drawer.
- **Back:** closes the sheet. No conflict with the system's edge gesture.
- **One hand:** the best.
- **Tablet:** a bottom sheet on a wide screen is wrong; it would need a side panel there, a second design.
- **Cost:** medium. Sheet, bar, and their behaviour above the keyboard and the extra keys.
- **Worst at:** typing. The bottom of the screen is taken by the keyboard and the extra-keys row; the bar either stacks on them (27 lines instead of 30, frame C3) or hides while typing. And it keeps the first attempt's split: two lists for one hierarchy (frame C4).

### Model D: open files as tabs (`sheet-model-d-tabs.png`)

- **Hierarchy:** none; tabs are a set of open files. Finding a file needs a list behind a plus button, which is one of the other models.
- **What runs versus edited, marks:** the best: every open file shows its marks all the time (frame D1).
- **Back:** leaves the app; tabs are closed by hand.
- **One hand:** the tabs are at the top.
- **Tablet:** natural.
- **Accessibility:** a tab row is a known pattern; closing adds actions.
- **Cost:** medium, on top of whatever list finds the files.
- **Worst at:** space and upkeep. 40 dp for good (frame D2); three names fit, the rest scroll away with their marks (D3); a single-file shader gets a row for one tab (D4); closing tabs asks about unsaved text.

### Model E: one searchable list of everything (`sheet-model-e-one-list.png`)

- **Hierarchy:** none shown; the path is a second line under each name.
- **Everything in one list:** shaders, files of opened folders, examples, actions; most recent first; typing narrows.
- **What runs versus edited:** toolbar; marks on rows.
- **Back:** closes the list.
- **One hand:** poor; it opens with a keyboard.
- **Tablet and keyboard:** the best for a hardware keyboard.
- **Cost:** medium for the list. The index is the problem: knowing every file means reading whole folders, which SPEC 1 forbids on open; without it the list only knows what was opened before.
- **Worst at:** recognising. Half the library is named by a date (frame E4). And a folder has no place to be seen, so "where does a new file go" has no answer.

### Comparison

Taps for the frequent stories; then the principles each model keeps (✓), bends (~) or breaks (✗).

| | A drawer | B home | C sheet | D tabs | E one list | Recommended |
| --- | --- | --- | --- | --- | --- | --- |
| 1 ★ open another shader | 2 | 2, with a screen change | 2 | 2, and a tab more | 2 if recent, else typing | 2 |
| 2 ★ back to the file before | 3, +1 per level | 3, two screen changes | 2 to 3 | **1** | 2 | 2 |
| 5 ★ another file, one folder down | 3 | 3 | 3 | 3 | 2 and typing | 2 if in use, else 3 |
| 7 ★ to an error elsewhere | 2 | 2 | 2 | **1** if open | 2 | 2 |
| 6 read what runs, closed | cut off | cut off | ✓ | ✓ | cut off | ✓ |
| 7 see marks, closed | no | no | ✓ | ✓ | no | count in the toolbar |
| 3 new shader (with UX 2's sheet) | 3 | 2 from home, 3 from the editor | 3 | 3 | 3 | 3 |
| 9 an example, kept | 3 + copy | 3 + copy | 3 + copy | 3 + copy | 2 + copy | 3 + copy |
| Lines of code lost | 0 | 0 | 3 | 3 | 0 | 0 |
| Hundreds of unrelated files | scroll | scroll, full width | scroll in half a screen | — | **best** | filter; own files on top |
| P1 screen for picture and code | ✓ | ✓ | ✗ | ✗ | ✓ | ✓ |
| P2 one column | ✓ | ~ three screens | ✗ two lists | ✗ | ✓ no levels | ✓ |
| P3 work in one tap at any depth | ✗ | ✗ | ~ | ✓ | ✓ | ✓ |
| P4 known by picture | ~ small | **✓** | ~ | ✗ | ~ | ✓ 40 dp |
| P5 looking changes nothing | ✓ | ✗ leaves the shader | ✓ | ✓ | ✓ | ✓ |
| P7 no scan | ✓ | ✓ | ✓ | ✓ | ✗ needs an index | ✓ |
| P10 same on a tablet | ✓ | ✗ | ✗ | ✓ | ✓ | ✓ |
| Cost to build (my estimate) | small | large | medium | medium, plus a finder | medium, plus an index | medium |
| Worst at | the way back; closed it is mute | switching files | typing; two lists | finding; space | finding by picture; structure | reach of the trigger |

## 5. Recommendation

**Model A's column, with three additions taken from the others.**

1. **A section "Running" on top of the list** (from D: the files in use, one tap away, without a permanent row). It lists the shader that runs and the files its last build read. The set comes from the build, so nobody manages it and nothing is read for it.
2. **A toolbar that states both files** (from C and D: readable when closed). The frame rate moves into the quality control so that the second line can say what runs and in which folder.
3. **A filter in the drawer and "Last opened" on top of a folder that is not the open one** (from E: recent things first; narrowing by typing; both without an index).

And one rule that removes a menu entry: a tap on a shader runs it, unless the running shader already uses that file (decision D1).

Why the others lose:

- **B** spends the most code on the level used least (folders), stops the preview to show a file list, and still needs a switcher in the editor.
- **C** is the best for the thumb and the worst for typing, the one thing people do longest here; and it keeps two lists.
- **D** is the best switcher and no navigation. Its good part, the files in use at a glance, is kept as the Running section; its cost, a permanent row and tabs to close, is not. It stays on the table as an addition (decision D4 c).
- **E** needs an index the format forbids, and serves the people who recognise a shader by its picture worst. Its good parts are kept as the filter and "Last opened".
- **A alone** is right in structure and wrong on the frequent trip and on what the closed screen says.

**Weak points of the recommendation, plainly.**

- **The trigger is at the top left**, as today. Every switch starts with a reach. Tapping the title also opens the drawer, which is a larger target but no closer. Decision D4 offers a key in thumb reach.
- **A switch is two taps, not one.** Tabs do it in one.
- **Running is a second section and a second concept.** The same file can show twice, once under Running and once in its folder. People with one file per shader never see the section.
- **The tap rule has to be learned once**: a tap sometimes changes the picture and sometimes not. The toolbar says which, immediately, but it is a rule.
- **The open drawer covers four fifths of the code.** It is 328 dp of 412; today's is 240. That is the price of readable rows.
- **"Last opened" for a folder that is not open** shows unsaved files from the draft journal and the shader that ran last from app metadata; anything else there would need storage and is left out.
- **The location line depends on the provider.** For a folder from Android's picker only the provider's label is certain (first-attempt lessons). The path shown in the mock-ups ("Documents / code") needs `DocumentsContract.findDocumentPath`, which exists from Android 8 and which a provider may not answer. Where it does not, the line is the provider's name and the folder's name.
- **Thumbnails for shader files need a store that does not exist yet.** Until it does, a shader file shows a file icon.
- **The edge swipe competes with the system's back gesture**, as today's drawer does. On gesture navigation the drawer is opened by its button or the title.

## 6. The recommended design in detail

### 6.1 The parts

**The drawer** is 328 dp wide on a phone (the standard maximum is the screen minus 56 dp), under the toolbar as today, with a background dark enough to read on; today's shows the code through it.

```text
┌ header ─ the whole path, levels above as buttons ─────────┐   56 dp, taller
│          second line: where the folder is                │   with more lines
├ list ────────────────────────────────────────────────────┤
│  Running                (only in the open folder)        │
│    the shader that runs                                  │
│    the files it uses, with their folder                  │
│  Folders, Shaders       (this folder, one level)         │
│    then whatever is neither                              │
├ bar ─ New │ Open │ search │ menu ─────────────────────────┤   60 dp
```

**A row**: a 40 dp place, chosen in one place (`navigation/Face`). A picture stands on a tile: a shader that has run, edge to edge; an image, whole on a mat (STYLE 6.4), read small while its row is shown, its line "PNG · 256 × 256"; a folder, by the pictures of what it holds (below); one that shows a single picture, as in the folder chooser and in what a search finds, has the folder mark on it at the picture's lower end (STYLE 6.4), so that a folder and a file differ by more than the chevron; the examples and a place opened from elsewhere, by the picture of what runs there. Anything without a picture gets a stock 24 dp icon without a tile, so it never looks like a missing picture: `code` for GLSL to include, `tune` for the manifest (line "Runs main.frag"), `data_object` for other JSON, `description` for Markdown, `draft` for anything else, the folder icon for a folder. A shader that never ran is the one exception: an empty outlined frame where its picture will be, with nothing in it; the play symbol means only "this runs now". Nobody compiles a folder to find out, so a folder of 50 shaders shows 50 frames until they are opened. One that ran in this session and failed, and still has the text it failed with, shows the warning icon in the place of the frame and speaks "shader, failed to build"; it goes when the shader draws or its text changes, and is not kept across a restart (the project's open state only). A shader that has a picture keeps it. A pass of the running shader or its first frame never shows a picture of its own, so it shows `code`, as an include does, and speaks "shader pass". Another shading language is dimmed `code`; a file the editor cannot open (larger than 16 MiB) is dimmed, says "Cannot be opened here · 17 MB", and a tap says why. Every row, tile and link speaks in one order: its kind ("shader", "image, 256 by 256", "include", "project settings", "folder"), its name, what it holds or its day, where it lies, how it is ("not run yet", "failed to build", then the marks: unsaved, changed outside, wallpaper, read only, "Running", "On this phone"): "shader, Xenon.frag, Thu, in Four, not run yet"; an empty folder is "folder, Empty"; the link at the end of a heading says what it opens and is a button ("All 62 shaders, button"); no cue is colour only. The face is chosen from a hint, the type the provider reports or the name, and never from the file's bytes (SPEC 2.1: a hint is not the truth; what a file is, is read when it is opened); the name; a file listed from deeper down than the folder shown (what a search finds) is named by its path from that folder, `Ink/main.frag`, `lib/noise.glsl`, the part that tells it bright (the file's own name, for a `main.frag` its folder) and the rest dim, and where that does not fit it takes another line and is never cut, TalkBack says the whole path once; any other name, where it does not fit, is cut in its middle by the width it has, as Finder does: its start, "…", and its end, the last part of the stem with the whole ending, about half and half, "A very long ske…at sunset.frag", so that two names that differ only at their end ("…sunset v1.frag", "…sunset v2.frag") stay apart; where not even one letter of the start fits beside the ending, the ending goes and the first letters stay ("Glacier…", never "….frag" alone, which tells no shader from another; only where no letter fits at all, the ending is what is left) (under a tile's picture a name that does not fit on one line stands on two, parted at its last space where both lines fit, "Electric" and "Fade.frag", else before its ending, "Quartz" and ".frag", else it is cut so; a word is never broken, and the line of Explore hides its pictures, the last first, before its name breaks); a folder in front of the name shrinks first; nothing is cut inside one character (an emoji, a letter with its marks). One rule (`navigation/NameCut`) for rows, the toolbar's title, the image sheet's title and the New sheet's location line. TalkBack hears the whole name; a long press on the toolbar's title or the image sheet's title shows it whole, and Rename in a row's menu holds it whole; an optional second line, for a folder what it holds; marks at the end. Sizes are said one way everywhere and on every Android version, in units of 1000: "88 kB", "1.5 MB", "17 MB" (`navigation/Sizes`). 48 dp high, 56 dp with a second line, 44 dp for the files under the running shader.

**Names** are shown with their ending, but for a shader where it is a picture, and in the row over the code: there it is "Aurora", not "Aurora.frag", and a screen reader still says the whole name. A long one keeps a bit of its start and of its end, as macOS does, not only the ending (owner, 2026-11-15), everywhere a name stands on one line (`navigation/NameCut`).

**Pictures**: the drawer has one form (owner, 2026-12-24). A shader is a tile, its picture a little less high than wide (43:50), so that many are seen at once, with its name under it, and runs at a tap; a folder with a main shader is that shader: one picture without a frame, under it the folder's name; a tap runs it, and its files stand in the row over the code (EDITOR, "The files of the shader"); **Show files** in its long press goes into the folder, to rename, move or delete one of them. Any other folder is a tile of the same height with a frame (its sign in it until something in it has a picture), its name and what it holds under it, and goes in. Three to a line, two from a font scale of 1.5 on; a line is as high as its highest tile. A shader without a picture is a tile too: the empty frame, with the warning or the code sign in it where its row shows one. Whatever is neither folder nor shader is a row, under the tiles (`navigation/Tiles`). A tile's marks stand together on a plate in the lower corner of its picture, and it speaks what its row does, in the same order. What a search finds, the folder chooser, Examples, files not in the folder and shaders that could not be moved are always rows.

**What a list reads of its pictures**: which there are, by one listing of the app's own folder, and never what is in them. A row's picture is read and decoded when the list makes the row: first the rows in view, the one that came last before the others, then those made ahead; nothing for rows that left. The grey square of the old database is no picture: it is sorted out once, where a shader is moved into the library, and once at a start for those moved before (`project/Shot`, `Previews.settle`). A picture that is kept changes the rows that show it; Last opened is not read again for it.

**What a folder holds** stands in its frame and in its line. Several shaders: the pictures of the four changed last, of those that have one, and "14 shaders", those in its folders counted in. One shader, a folder with a main shader (6.4): the picture of that alone, and "7 files"; it counts as one shader in the folders above, as when its newest part was changed, by its folder's name. A project without its main shader, as the manifest is not valid or names a file that is not there, is drawn as a folder and says "No main shader"; a library needs none. Any other says "4 files" or "Empty". TalkBack says the names too: "14 shaders · Waves.frag, Ripples.frag, …". A shader is told by its name, as in the list, so that the numbers inside add up to the one outside; a pass beside a shader in a folder without a main shader therefore counts as a second one. In a folder that is one shader that file says "Main shader".

All folders of the place are read for this in one walk of its listings that opens no file but the manifests, each again only when it changed, off the main thread, once a level is listed (`ContentsReader`, `navigation/Contents`): when the place is first shown, each time the drawer opens, as another app may have changed files, and after a file was made, renamed, moved or deleted here. Until it ends the folders say what was read before, or at first nothing, in a frame and a line that have their place already; what comes then moves nothing (`navigation/Holdings`). A tap on a folder before that asks for its main shader alone, so it runs a project all the same. A folder chosen through the system's picker is not read before it is entered, as its provider may be slow: its folders are framed, show the picture of their `main.frag` and when they were changed, and go in. So do all where there are more than 50,000 files, and in the folder chooser.

**Marks**, in this order at the end of a row, each with a spoken text:

| Mark | Means | Spoken |
| --- | --- | --- |
| ▶ | a picture of this file is being drawn now, as the engine reports; a file chosen to run that draws nothing (its build failed, or it is held after a crash) has no ▶, and its errors show on the error button | "running" |
| ● | text no save takes by itself (UX 5); on a folder: in it. Also in a folder that cannot be changed, as the examples: the edits stay there, kept, until they are undone or Save a copy takes them along (UX 5) | "unsaved" |
| error icon and a number | errors of the last build in this file, for a file with no face of its own (an include, a pass); a shader that failed says so by its face (above) and not again here; on a folder: in it | "3 errors" |
| warning icon and a number | the same for warnings | "1 warning" |
| two arrows with an exclamation mark | changed outside while it has unsaved text | "changed" |
| lock | cannot be changed | "read-only" |
| wallpaper icon | this shader, or the project it is the main shader of, is the installed wallpaper, while the system shows this app's wallpaper; the menu says **Update wallpaper** under the same condition | "wallpaper" |
| › | a folder; a tap goes in | (the row says "folder") |

The file in the editor has the selected background and is announced as selected.

**The bar at the foot** (the owner, 2026-12-24; `BarFrame`, `BarFoot`). The code reaches up to the status bar; one bar, 64 dp high and 48 in a window under 480 dp high, names what is open: **Code**, `</>` over its word (a tap takes the code away, the next brings it back), its name, a main file's as its folder's (`PathName.called`), with one line under it (a tap or a pull: the sheet), its state, and **Shaders** (the list of all, below). The line says one thing at a time: a message, "Fails", "Paused", the frame rate, and only without any of these the folder or, for a file beside the one that runs, "▶ that file". The state is there only when the shader needs something: "Line 19" for one error in a known line, "5 errors", the same for warnings, Run where the text waits to be run or is held back after a crash, Play while paused, and Show rendered or Show text for a Markdown file. A text that cannot be saved is told there before all but a message: "unsaved changes". `Code` is lit while the code is shown and only its sign while it is away; it says nothing else, whatever fails or waits, and TalkBack reads it as a switch (`CodeSwitch`). The code fades as a whole over the shader that runs on, 200 ms away and 250 ms back (`CodeLayer`). The foot is one place and never two: while one types, the row at the keyboard stands there (EDITOR.md: Undo, a list, the signs and words, the state), Find takes that place while it is open, over the keyboard, and while a tuned number, the passes or the controls are open the bar is gone. Find, Go to and Add stand in the sheet's list too, for every file: one that cannot be changed gets no keyboard.

**The speaker** (the owner, 2026-12-25: "Ja, Tonschalter in der Leiste so bauen"; `SoundSwitch`, `SoundSign`). For a shader with a sound that this phone can make, a speaker over the word **Sound** stands in the bar left of **Shaders**, in Full screen and beside the code. Crossed out is silent. It is never lit, as that says where one is; TalkBack reads a switch, speaks the new state after a tap, and has the same as an action of the picture in Full screen. A tap lets the sound out, the next silences it.

- **It is silent** at every start, for another shader, when the sound's line is taken out, and after the app was out of sight or the shader covered (by a note, or by the list of all shaders where that does not stand beside it), all without a word. While it is covered the speaker is not there; afterwards it is crossed out until a tap. Edits, a build that fails, another file while the same shader runs, a pause, Restart and a turn leave it as it is.
- **What else silences it is said**, with **Turn on**: "Sound off: another app is playing" (a call too, and also for a moment only), "Sound off: headphones unplugged" (also while paused, so that Play does not open the phone's loudspeaker), "Sound off: the phone cannot play it now" (also when the GPU fails). It never comes back by itself.
- **At media volume 0** the switch goes on, Android's own slider comes and the message says "Media volume is 0". The volume keys mean media in this screen, also before the first sound.
- A sound that does not compile can be switched on: it stays silent, with its error at the line.
- While one types it stands in the row at the keyboard as long as it is heard (EDITOR). Under the controls, Find and the passes there is no bar, and beside the page a narrow one (under 320 dp) has no room for it next to a state: Back and a tap, or the volume keys.

**The sheet** (`ShaderSheet`) is that bar pulled up. It is as high as what it offers and rises with the finger; over the first half of the way the code gives way, and **the running shader itself is the large picture**: it moves up behind the sheet to the middle of what that leaves free. Its one surface is only moved, never resized, copied or restarted. A shader too slow to share the GPU with it (under 40 frames a second, and not by a limit) stands while the sheet moves and goes on once that stands, while its sound is heard on (`ShaderView.yieldTo`). `Code` goes first, the name moves to the edge and grows, the sheet's upper end melts into the shader. `BottomSheetBehavior` leads the finger, the speed and Back, and everything moves by translation, scale and alpha, without a layout (`SheetPath`). Android 6 moves a surface some frames after what is over it; from 7 on both go together. Only a tap on the shader above the sheet puts the sheet down and leaves the shader without its code. The arrow, Back and a pull down, also one that begins on the shader, go back to what was there before the sheet: the code, or the shader alone; one that hardly pulled springs back. In the open sheet: the folder (a tap shows it in the list of all shaders; for a main file, called as its folder already, it says "Files"), Share and then Wallpaper, both large (Anton: in ⋮ a new user would not find the wallpaper), **Last opened** with the way to all, and behind ⋮ the list of the rest, each with what it stands at: Rename, Save a copy, Move…, Run this file; Find, Go to, Add to shader (the last two for a shader); Resolution (the passes sheet), Save state, Open state… (below); of a shader of somebody else what the site has of it (6.6); Delete. Only what is offered now is there (`OpenShader`), nothing twice. What shows something over the code (the folder, all shaders, Find, Go to, Add, Resolution) ends Full screen first (`BarFrame.overCode`). While the sheet is open, or the shader is alone, the code gets no key and no shortcut and is not read out, and its focus comes back with it (`CodeLayer.isInFront`). "Remove animations" sets every state at once. A turn keeps the sheet and its list open; after the end of the process it is closed.

**What the file says of itself** stands under its name in the open sheet (owner, 2026-12-25), on three lines at most; **more** ends it where it is cut or more follows, and a tap shows all of it in a sheet of its own, each comment as its own Markdown, with **In code** to where the first stands. It is the first paragraph of the first doc comment of the file (LANGUAGE 8.4), without its title. A `main.frag` in a folder without one says the first paragraph of the README beside it (6.4), and **more** shows that page; with both, the comment, and the sheet ends with **Read the README**. An example says the line its folder's README gives it in the reader's language where there is one, since a comment has one language. A shader of Community without either says the sentence of the site's list. A link to a file in a comment opens it, as one of a README does, and a picture it names shows. The line is read off the main thread when another file is shown, so that it has its place before the sheet opens, again when the text changes (with the sheet closed once typing rests), and of at most 64 KB of comments (`navigation/Description`, `Describing`).

**Writing it** (owner, 2026-12-25). The description is written in the editor itself, never in a text field: a sheet (`widget/WritingSheet`) with a `CodeView` on the Markdown of one comment, wrapped, in the reading font, its marks pale. Where nothing says anything, **Describe** stands in the place of the line; ⋮ has **Describe** or **Change the description**; a tap on the words in the sheet that reads opens that comment at the character touched. A read-only shader is only read. At the keyboard stand Undo, the tools (`editor/MarkdownTool`: heading, bold, list, link, code; each shows when it is on and takes itself off when used again) and **Done**, a sign at large text. Link offers the folder's files, then an address; Code offers the controls' names where no word is. Enter begins a new paragraph, the next item, or ends a list at an empty one. **Done**, Back and leaving the app all keep the text, as one step of the file's Undo: `DocWriter` leaves unchanged paragraphs as they are, and the picture goes on. A comment somebody changed meanwhile, or a README changed anywhere, is not overwritten: what was written is added as one of its own, at the README's end, and said so. The README beside `main.frag` is written the same way, on all of its text, from the sheet that shows it.

**The sheet is one page with the list of all shaders** (`SheetPage`, `PageRows`; variant C, the owner, 2026-12-24). It stands in one of two places. At **the shader** it is as said above, and under Last opened the first of the list is seen. Scrolled on it is at **the list** (6.2), with its path on top and Last opened above it on the first level, there once. The bar stands at the foot again, now with the picture of the open shader (not at large fonts), "Shaders" lit and "Code" not. Only one thing is lit: where one is.

- **The top row** has the arrow one folder up (not on the first level), the path, search and ⋮. Open has no button there: its entries stand in ⋮, first after Git's, as one opens seldom. The path is one line, however deep, scrolled to its end and faded where it goes on, so that the list keeps its height; where the level shown does not fit between the arrow and the signs, as at large fonts, the path stands below them. While one searches, the field has the whole row.
- **New** floats above the bar at the end, where the thumb is, as the only filled button (`PageNew`). It gives way while one scrolls down and comes back on the way up and at both ends, where the list keeps room for it; for a screen reader and for keys it stays, and comes back as they take over. It is not there while one searches and where nothing can be made, as in Explore.
- Examples and Community are reached by Explore's rows as before.
- **Ways:** "Shaders" in the bar goes to the list, where it was left; there it goes to its beginning. The name goes to the shader, Code to the code. In the sheet, "All" goes to All shaders and the folder to that folder, on the same page. Back ends the search, goes one folder up, then leads to the code.
- **One stop:** a pull or a throw down within the list ends where that begins, and only the next one goes on to the shader. One that is let go between the two goes on, unless it was hardly begun; it may begin anywhere on the shader's part. One that begins while a folder slides in stays in the list. A screen reader and the keys stop where the list begins too, and find nothing that is scrolled away over it; they come to the shader by its name in the bar, which is read with New after the rows.
- **The shader rests** while the list hides it, and goes on where it stood. The list keeps its place over Code and the name; another file in the editor leads to its folder. After a start the first level stands at its beginning, by "Shaders" as by a pull: Last opened shows the open shader there. Marking does not move the list.
- Nothing of the page is seen under Android's bar. A touch that follows a tap on the bar or the name within the time of a double tap is ignored: something else stands there by then. So is a tap made while the page moves by itself, held or not.
- Reload is in ⋮; pulling down leads to the shader, so it reloads nothing. There is no swipe from the edge.
- **Beside the shader** (the owner, 2026-12-25): in a window wider than tall and at least 600 dp wide the page has three fifths of the width at the end and the full height, at the shader as at the list, and the shader two fifths with the bar under it. The page comes in from the side and pushes the shader, by translation alone; nothing covers the shader, so it runs on beside the list, and a tap on it at the list leads to the shader. Everything else is as upright. Every other window, also a wide one that is taller, has the upright page.
- **Pictures in a line:** as many as fit the page at 88 dp each (138 from 1.5 times the font size), at least two (`Tiles.perLine`).
- A turn, a fold and a dragged split keep the page's place, the folder, the search with its field and the first picture of the list, between the two forms as well.

**The list a shader was opened from** is kept with it. It is the one the shader was tapped in (a tap in the Recent block of the first level is in Recent, all of mine by last change, as the section of the tile says, also where the same shader is listed again among the loose ones below the folders; a tap on that one is in the level's own list, which has it once), in the order it had then: a folder, Recent and All shaders (all of mine by last change), a search with its words, a folder of Explore; only shaders stand in it, one with parts counts once, by its main shader. It is kept with the open file (`OpenedFrom`, in `OpenState`), with the level it was tapped on, which the drawer opens on again: the shaders in order, each by the folder it lies in and its path, at most 400 around the open one. Files are not read to keep it, and a save does not reorder it. A shader of somebody else (6.2.2) stands in the list of its level or of the search among the examples, known by what the site calls it, as it may not be on the phone. One tapped under "New since your last visit" has the list of all new ones, one tapped under All the list of All. A shader opened any other way (New, shared, a jump, the start) has none. The list is kept with the screen's state.

**Full screen** is one tap on `Code` in the bar, or a tap on the shader above the open sheet: the one way to see a shader's picture without its code (the owner, 2026-12-24: "Warum nicht nur full screen?"). It is there wherever a picture runs behind the code and something is open: not where the settings run shaders in a screen of their own (`PreviewActivity` is full screen already), and not with "No file open". The code or the page, the drawer, the sheets, the extra keys and Android's bars go; the picture keeps its size and its time, and every touch is the shader's. With gesture navigation only the status bar goes: the navigation bar, there only a thin line, stays on the picture in Android's own colour, with nothing behind it. So the first stroke from a side is Back; with all bars away it would only bring them, and go to the shader, and only the next would be Back (the owner, 2026-12-25). With buttons all of Android's bars go, as they would cover the picture. Which it is the insets say (`tappableElement`), also after the user changes it while the app is open. The only thing of ours that can be over it is the same bar at the same place, `Code` now not lit, the way back; right above it stand Adjust for a shader with controls and, at the start, "Touch to play. Back brings this bar back." (not where nothing was drawn yet); both go as the sheet opens. Back or Escape shows it; Back or Escape again ends Full screen and shows exactly what was there, the place in the text and the keyboard too. It goes with the next touch on the picture, and the shader gets that touch whole; no time of ours takes it away. It stands there on entering, until the first touch, at every entry until it was called once (remembered over restarts); from then on Full screen starts empty. An error brings it by itself and keeps it as long as the error lasts; its state, "Line 19", ends Full screen and leads to that line. The controls of a shader open over the picture, and Done, Back or Escape brings the bar again. A turn keeps Full screen. In Full screen with gesture navigation, and nowhere else, a touch that begins in Android's strip at the left or right (`systemGestures` insets, above its bottom gesture area) is held back while Android may still take it for Back, so that a Back stroke leaves no mark in the shader. It goes on, from where it began and with the path walked, as the finger lifts, at a second finger, at a mostly vertical move past three quarters of the touch slop, or after 250 ms or the long press time, whichever is less, as Android itself decides (SystemUI, `EdgeBackGestureHandler`); one that went sideways in that time waits 100 ms from then for Android's cancel. The bar goes only then, and not at all for one that went sideways: a Back that a busy phone sends after such a stroke ends Full screen (`EdgeHold`).

**The state of a shader** (`StateActions`, `StateOpening`). Where what runs remembers something, **Save state** stands in the sheet's list, also in Full screen: it saves the state at once, without a question, as a file beside the shader under the first free name ("Tinderbox 3.state"; a `main.frag` is called as its folder), and a message says "Tinderbox 3 saved" with Rename, over the shader too. Where it fails it says why ("Not saved: the phone is full"), and what runs runs on. Beside an example, or a file opened alone, nothing can be put: it says so ("Examples cannot be changed") and offers Save a copy, which goes on from the same state and has it as a file. A shader may have buttons of its own for both (`#pragma se ask`, SPEC 3.4): a tap on one does the same, at once and in Full screen too; a shader's Save saves once for each tap, as soon as the save before is done, and the new message takes the old one's place, so that Rename is the newest's, and its Open says "No saved states yet" where there is none. **Open state…** stands below it where there is something to open, which is looked for as the sheet opens: it shows the shader's own states beside it in a sheet, by their pictures, the newest first; one of another shader in the same folder is not among them, and one that names a shader that is gone, renamed or deleted, says so ("Reef 1, saved from Reef"), in the sheet and once it is opened. A tap starts one, and the message says "Tinderbox 2 opened" with Undo. What ran until then stands first in the sheet as "Before", with "Not saved" before its time, also after the app was ended. What ran is always kept, as it may have run on by itself or by a tilt: of what was touched the last two, and of what was not the last one, which takes the place of no other. So looking through one's worlds, or starting the app and opening one, costs none that was changed. Touched is a finger on the picture, Restart or a control; a short tap that only takes the bar away is not, nor a stroke for Back, nor a tap on a shader's own Save or Open. What starts, by an edit, another shader or Open, begins as not touched. Undo brings back what ran, until another shader runs, and a tap on a Before does so later. The one opened stays there until the next is opened, as the app may end meanwhile. They lie in the app's own storage, for the ten shaders of a folder opened in last, never in the folder and in no cloud backup; they follow a rename and go with their shader. A turn in the middle loses nothing: the next screen opens the state. In the drawer a `.state` file is a file as any other, with its picture; a tap runs the shader it was saved from, if that is beside it (a pass by itself), and starts the state. What another shader showed until then is put aside first, as that shader's "Before", as Open does it; the answer has no Undo then, as Undo stays in one shader. One that is refused says why in a dialog, which a turn keeps until it is read (it does not fit, it is from another shader, it cannot be read, with Delete, or a newer app saved it), and what runs runs on. TalkBack hears the answer at once.

**A Markdown file** (`.md`, `.markdown`, any case, or one said to be Markdown, SPEC 2.1) has its text and the rendered page, in the editor's place over the same bar; the bar's state switches between them, also where nothing runs behind the code, and also while the file itself runs: its errors are then said in the line under the name, and the sheet lists them first ("2 errors"), as the state's place is taken. The text has the picture behind it only while the file is taken as GLSL; the page stays opaque. It is named for what it does, "Show rendered" or "Show text"; a screen reader's focus stays on it and hears the new name after a press. The page is the one the README sheet shows, with the same links and pictures, on the sheet's opaque surface. The text of the file stands on that surface too, coloured as the page renders it (STYLE 6.2): no picture is in sight, so it does not run. **Code** fades the ground with the text, and the shader is there. Back in its shader it goes on where it was, time, frame, passes and a pause of the user's own: a file that no build reads changes nothing of what runs, also when it is typed in; a changed text of the shader, another shader and Run start anew. It shows the text as it is in the editor, unsaved changes too, and is read again when the file is reloaded; nothing is parsed while the text shows. Underneath, the code is hidden, so caret, selection, scroll place and undo wait there, and what needs the code goes back to the text first: Find, Go to, Undo, Redo, Add uniform, a jump to a line. The extra keys and the keyboard are not there. A rotation and a return to the app keep the page and its place; another file starts as text, but a Markdown file that a link of a page leads to shows rendered (`Eye`). Every shader opens with its code, on every start but the very first: that shows the first shader's picture, in Full screen with its bar, once it draws, so the way to the code is on screen (Back, or the sign for leaving). It is so once, for somebody who never showed a file; nothing of it is kept, a touch or a key typed before the picture is there leaves the code, and a first shader that does not draw opens with its code. What an older version kept as hidden code opens with the code shown. Only tuning a number and adjusting controls set the code aside, and give it back. While a number is tuned the eye shows and hides the code ("Show code", "Hide code"; EDITOR, "The code on request").

### 6.2 Levels

| Level | Header | List | Bar | Picture |
| --- | --- | --- | --- | --- |
| **The top**: the library, which is the app's own storage | "ShaderEditor", no arrow | The root of the app's own storage (`files/user-files/`), listed like any folder: **Explore**, Last opened, then under **My shaders** the user's folders and shaders and what was opened from elsewhere, each with where it is, from A to Z, then every other file. 6.2.1 says what is special about it, section 11 what the library adds | New; Open | `r-03`, as it was before |
| **Explore** | "ShaderEditor / Explore"; no lock, nothing under the path, but at the first start of somebody without a shader "Any of them can be your live wallpaper" | Its two places (6.2.2), each a row with its sign, its name, what it is and how many it has, above its first three pictures: **Examples** ("Official · on this phone") and **Community** ("Shared by people · online"). A place is a segment of the level's path (`Explore.EXAMPLES`, `Explore.COMMUNITY`); the files of the examples keep their paths, and `Explore.shown` puts a level of them into their place, so that levels and places kept by an older version still lead there | Only the Search field and ⋮: nothing can be made there | `reports/explore-design/a1` |
| **Examples**, **Community** and their subjects | "ShaderEditor / Explore / Examples" (or Community), under it its sign and what it is | Both built alike: **Folders**, the six subjects of EXAMPLES 2 in the order of the examples' `README.md`, each with four pictures and "%d shaders", only those that hold one; then **All** with its count and the order. A subject lists "%d shaders" and the order. Community has **New** above its folders. An example is a folder with a `main.frag` two levels down; here it is one shader, named by its folder, and runs at a tap | the same | `a3`, `a4` |
| **A folder's root** | its name; where it is | Its list (6.4) | New | `r-04`, `r-29` |
| **A folder inside** | the path from the root, last part bold, shortened at the start | the same | New | `r-06`, `r-07` |

#### 6.2.1 The top

The drawer is a file browser on every level, and the top is no exception: it is the root of the library, an ordinary project over the app's own storage. New, the order, a README, the unsaved text listed first, rotation and reading again work there as in any folder, and by the same code. Two kinds of rows lead into another project instead of a folder of this one:

- **Explore**, above everything, a heading over two rows (`FolderListing.Facts.mounts`, `navigation/Explore`): Examples and Community, each with its sign, what it is and two pictures (none at large text). Nothing of it is asked for: the examples' pictures are the app's resources, Community's are those stored; a tap before the examples' session is known waits for it. TalkBack says it as every row does, "folder, Examples, Official · on this phone". Where other people made something new since the last visit, Community's row says how much, "3 new". Somebody without a shader of their own finds the drawer in Explore at the first start, with "Any of them can be your live wallpaper" under the path until a shader of their own exists.
- **What was opened from elsewhere**, folders and single files, after the user's folders and before the files (`Facts.places`), the one opened last first. Its line is where it is, its menu removes it from the list.

A folder of the user's named `Explore` stands beside the block, which comes first. The user's has the time it was changed as its line, and its menu. Each has a key of its own: the block's key is no possible file name, and its level is the examples' own project, while the user's is the folder `Explore` of the storage. So a tap, the path at the top, the selected row and a rotation never take one for the other.

**One file is listed in one project.** A folder or file of the app's own storage that is picked with Open folder or Open file opens where it is in the library, and not as a project of its own. Builds before this could open one as a project of its own: it stays listed while it has unsaved text, and is not listed once that is saved or discarded. Its session is not deleted. One that was removed from the list with unsaved text opens again when its folder or file is picked again; once the text is saved or discarded, the next pick opens the folder or file where it is.

Until the library is open, while the shaders move or when it cannot be opened, the top lists Explore and the places alone, and says what it waits for, or why it lists no files, with Try again.

#### 6.2.2 Examples and Community

Community is in debug builds only, for now: they alone have the permission to use the network. The list comes from the Community site in one file and is kept (FILES 5.1d says what is asked when).

- **Whose a shader is, the path says.** An example is under Examples, what other people made under Community, never the other way round; the sheet, search results, a link and a restart name the same place. The site knows the examples too: one that comes with the app is the app's own and is not in Community; one only the site has is in Community, "by shadereditor".
- **The order** is chosen at the heading of All or of a subject, one for both places: **By name**, **Newest**, and **Most liked** once somebody liked one. Where none was chosen, a place's own All and every subject of Examples start by name (under New the same three would stand twice), a subject of Community by the site's order.
- **Nothing that stands moves.** What was known when the level was entered or the drawer opened stands in its order. What comes in while somebody looks goes below it, and a tap on a shader that stands runs its newest version known. The line under the path has its room in these levels also while it says nothing. A screen made anew (a turn, another text size or language) is not a look: it shows what stood before it, the same rows in the same order at the same place, until the next look; a start after the process was ended is one.
- **Remove** frees one shader from its menu (**Remove from this phone**, with its size) or all from ⋮ of "On this phone" (**Remove all**; the message then says what that frees): every version, with what was typed and chosen. It loads again when opened. One with unsaved text or chosen values is asked about, and Remove all leaves it, and the open one, and says so. Removing the open one shows "No file open". Both offer Undo, and nothing is deleted until that message goes; a process that ends before leaves the shader there. The wallpaper has files of its own and runs on.
- **Reload** is in ⋮ wherever that reads something anew: not on the levels of the app's examples, which never change while it runs. A folder is read again. In Community, and on Explore, the site is asked at once; what it answers stands, and the line under the path says it: "1 new, 1 update", or "Nothing new", until somebody looks anew. No connection and no answer look as they do without it.
- **New** stands above Community's folders: the newest three; where there is something nobody was shown yet, **New since your last visit** with the newest three of those and their count, "All 38" showing all of them there. It and the "3 new" on the first level are one list: both stay until the drawer is opened again after Community was shown. The first visit finds nothing new. The first level asks the network for nothing, so what is new is what was brought by going in, or by a drawer that stood in Explore. Without an answer Community's row stands there without count and pictures.
- **A tap** runs one, as an example. **An update:** where only an older version is on the phone, "Update" stands in place of the author. A tap runs the newest and says "… was updated", with **Previous version**. If the version opened last holds unsaved text or chosen values, that one runs, "… has an update. Your changes are in this version", with **Open update**. The sheet has **Open the update** or **Open the previous version**. Without an answer from the site the version on the phone runs. The open shader and the wallpaper never change by themselves. What is not on the phone is fetched first ("Loading Low tide…" under the path); another tap (the README's too), another level or the drawer closed lets it go, and the line goes with it however the load ends. The drawer comes back to where it was tapped. What goes wrong is said with the shader's name: it needs a connection, is not there any more, arrived damaged, is too large, the storage is full.
- **On this phone.** A shader of Community of which some version is on the phone, an older one too, carries a mark, a check over a line, and Community's first row, "On this phone" with their count, lists them (`Community/Kept`, under the path "Shared by people · on this phone"); where none is, there is no row. An example needs no mark. The mark appears as soon as a shader is fetched, and goes at the next look when its files were let go (`Catalog.recount`).
- **Without a connection** only what works is listed: Community and its subjects show "On this phone" with those shaders and, under them, "No connection. 10 more need one." with Try again; the first level and Explore count and picture only them. Without a list at all, Community says "No connection." with Try again. Whether there is one is Android's to say, not the app's to guess: the active network has `NET_CAPABILITY_INTERNET` or is a VPN, which up to Android 8 may not say so (not `VALIDATED`: a network that blocks the server asked for that would count as none), read when somebody looks (enters a level, Try again, opens the drawer there). What is hidden is decided then and stays so until the next look; nothing that ends later hides or brings back a tile.
- **A site that does not answer** is given 10 s to be connected to (`Site.TIMEOUT_MS`): from Android 8 on for all of its addresses together, before up to 10 s for each (7 as far as the source tells); a name that is not resolved is not covered by it. It hides nothing: a tap says why it failed, and what is not on the phone turns grey, "No connection. The grey ones need one.", until the next look. A network that answers in the site's place counts as a connection. Without a list the level says why it is empty, with Try again.
- **From the web.** The address of a shader's page on the site (`https://antonpieper.github.io/shadereditor-community/shaders/mira/Low%20tide/`) opens that shader as a tap on it does, with no list behind it: from the page's "Open in app" on an Android phone (an `intent:` address that names this package, which Chrome opens only on a tap and which falls back to the page and its download when the app is not there), or as an address shared to the app, which is otherwise a new shader whose code is the address. `community/ShaderLink` is the one place that decides: https, this site's host and path, `shaders/<author>/<name>/`, an id of the build's form, and nothing else in the text; any other text is what it was. The list is read and, if it lacks the shader, the site is asked once for it (`community/Arrival`); then the shader is fetched and opened as above, and what goes wrong is said as above, also with the drawer closed. What was typed and not saved is saved or kept as when a file comes from another app. One main screen takes it, cold or running; a turn while it waits goes on with it, and a level left in the drawer does not let it go (`community/Link`). Where nothing could be opened and nothing else is open, the screen shows what the start shows. Only the debug build's manifest takes the address.

### 6.3 What a tap, a long press and Back do

| Gesture | Where | Effect |
| --- | --- | --- |
| Tap | menu button, the bar's empty part, or the title where no list stands beside the shader | Opens the drawer where it was left, level and place in the list. Another file in the editor since then is where it opens instead: on the folder of that file (a file tapped in a list: on that list), its row selected and scrolled into view, once; not on the first level after a start, which stands at its beginning, with the open shader in Last opened. A level read again while it is shown (after a rename, a delete, a new file, a saved README) keeps its rows until the new ones come, and its place in the list; so does a rotation, and the drawer left open over one stays where it was looked at, also when it is then closed and opened. What was read of the folders (what each holds, Recent) belongs to the place and is there after a turn, so that no folder changes its kind or its place on the level; after the process was ended nothing is known until it is read |
| Tap | the title, where a list stands beside the shader (6.1) | Opens or closes the row of pictures; every other gesture of 6.1 closes it too |
| Tap | a part of the path | That level; the part before the last is one level up. The path is always there whole, from the top: it takes as many lines as it needs, breaks after a separator, and breaks a name that is longer than a line inside itself; nothing is cut. Up to half of the drawer's height (in landscape less, so that the list keeps two whole rows); beyond that it scrolls, at its end. TalkBack reads each part as a button "name, 2 of 5" |
| Tap | a folder with a main shader | Runs that, as a tap on its file does |
| Tap | any other folder | Into that folder. Nothing else changes (principle 5) |
| Tap | a file the running shader uses | Opens it in the editor; the shader keeps running. The drawer closes |
| Tap | another file that a tap runs: a `.frag`, `.fs` or `.fsh`, or a `.glsl` or unlisted file that defines `main` or Shadertoy's `mainImage` (SPEC 2.1) | Opens it and runs it; it becomes the folder's running shader (SPEC 1, rule 1). The drawer closes; where the file is not read by then, "Loading name…" stands at the bottom until it shows. Until its first bytes are read, another tap (a file in the row over the code, New and Undo too), something opened from outside, another level or the drawer closed lets it go; a file tapped in the row goes the same way, but for the drawer closed |
| Tap | another text file | Opens it; the shader keeps running |
| Tap | a folder's `README.md`, or **Read the README** | Its rendered page in a sheet over the drawer, its text as it is in the editor, unsaved changes too. **Open as text** opens it in the editor. A link to a file opens that file as a tap on its row does; a link to a folder goes into that folder in the drawer. Back after a link to a file shows the page again, in its sheet over the drawer too. The sheet stays over a rotation and the end of the process, where it was scrolled to. Other Markdown files open as text. A picture from the web shows its name and address; loading it on a tap is for later, as a step of its own, since it needs the internet permission (owner, 2026-12-06) |
| Tap | an image | A sheet with the image, its size, and **Add to shader** (`r-23`) |
| Tap | a file the editor cannot open | Nothing; the row is dimmed and says "cannot be opened here" |
| Long press | a shader, folder or file of the list, or a picture of Last opened | Marks it (6.3.1); from then on a tap marks |
| Tap | the search button, "Search" | The field takes the whole top row, in the place of the path and its buttons; one sentence says what is searched. Typing finds what is mine and what is in Explore, from whichever level (6.7.1) |
| Swipe left on the drawer, tap beside it | | Closes it |
| Back | | In Full screen it shows the bar first, and ends Full screen where the bar is there (a sheet or the drawer left open under it is closed by the next Back). Otherwise closes, in this order: the keyboard, a sheet or menu, the search, the drawer, the row behind the name (one callback of its own, enabled only while it is open). Then leaves the app |
| Edge swipe from the left | | Opens the drawer where the system leaves the gesture to the app (three-button navigation) |

Transitions: a level change slides the list by its width, in the direction of travel, 200 ms, and is instant when the system's animations are off. The header and the bar do not move. Opening a file closes the drawer; opening a folder does not.

After Android's picker returns a folder, the drawer is open on that folder's root. If it was open before, "Last opened" is on top; if the rule of SPEC 1 finds a shader (a manifest entry or `main.frag`), it is first in the list; otherwise the hint of 6.8 (`r-10`). Nothing runs until a file is tapped (decision D2).

With a hardware keyboard: Ctrl+F finds, Ctrl+H replaces, Ctrl+G goes to a name or line in the file and Ctrl+S saves at once what would be saved by itself a moment later; Escape does in Full screen what Back does, or closes what Back would close, Find, the drawer or the passes, but goes back to no page and never leaves the app. Where the drawer or the passes closed with keys in use, the focus is in the code. The first key after a start, or after a file opened with Enter on its row, goes to the code. Escape, then Tab or Shift+Tab, leaves the code for the toolbar, the passes and the menu, which Tab, the arrows and Enter then reach. Tab in Find stays in the bar: past its last control it comes to the first, Shift+Tab the other way. Enter in the search field goes to the path typed (6.7.1). In the drawer the focus belongs to the level shown: it stays on its row while others come, go or move, goes to the nearest row when its own goes, wholly in sight, comes back to its row with the place after a turn, starts at the first row of a level gone to, up or down, and is the list's own where a level has nothing to press (`KeptFocusLayout`); while the drawer is open, the code takes it from no row. The drawer has no shortcut of its own.

#### 6.3.1 Choosing one or several

One that is held is marked, and nothing opens; each tap marks one more, or no longer (`Choosing`, `navigation/Chosen`; the owner's drawings `mix/07` and `13`, 2026-12-25). There is no menu of a row beside it: whatever is done with one is done with ten, by the same buttons.

- **At the top**, in the place of the path, stands the name of the one marked with a pencil that renames it, or "10 chosen", and ✕. TalkBack hears the count for one as well.
- **At the foot**, in the place of the bar, stand **Wallpaper** and **Share**, large, over **Save a copy**, **Move**, and, apart, **Delete**. A button that does nothing with what is marked is dimmed in its place and says why in one line, to a tap and to TalkBack. **GitHub** (13) stands before Delete only for one folder that is a repository, and **Hide**, with one Undo, there for shaders of somebody else, so that none need be opened to be hidden; Report is in the sheet of the open one. Without either the others share the width. Sideways all are in one line where their words fit, and at large fonts they stand two by two; no word is cut (`ChoosingFoot`).
- **A folder is one** and goes with all in it; one marked inside it goes with it and is not counted twice by what is done. The main shader of a folder that is called as it means the folder.
- **What is offered** is what every one of them allows: Wallpaper and Rename are for one; Move, Delete and Share of several for those of one opened folder, as each has its own storage and its own Undo. An example can be the wallpaper, shared and copied, a shader of somebody else too, and removed from the phone where it is kept; Save a copy of the one that is open takes the text as it is in the editor, also of a Community shader that the site changed or has no more; what was opened from elsewhere is shared or leaves the list. The button says **Remove** then, as its files stay.
- **Done at once:** ten that are moved or deleted are one question and one Undo. Where a name is taken in the folder, none is moved and the chooser says which. Undo of a move moves nothing where one is gone since, or its old name is taken, and says which. Where storage refuses one half way, it says which and offers Undo again for the rest. A screen turned while files move tells it once they moved.
- **It ends** with ✕, Back or Escape, before Back does anything else, with the last one unmarked, on another level, on the way to the shader and once something was done. Search results are marked where they stand. A turn and Home keep the marks; the end of the process drops them. One that another app deleted meanwhile is marked no longer.
- **Without holding:** "Choose" in the list's ⋮ begins with none. TalkBack reads each as a checkbox and names its long press "Choose"; Space marks the one with the focus.
- While one marks, Explore, "All" and the order are dimmed: they lead away. New is not there.

### 6.4 The sections

**No Running section** (owner, 2026-12-06; it replaces the section this proposal had). The drawer shows only the folder you are in, so that the path on top always names what is below it and an open example does not list its files twice. What the running shader reads besides its passes is listed in the passes sheet, under the passes, as **Also reads**. Where this document still speaks of Running, it is the proposal before that date.

**The main shader** of a folder, the one the rule of SPEC 1 finds (the manifest's entry, else `main.frag`), stands first in it, whatever the order, and says "Main shader"; an entry in a folder below, as `passes/main.frag`, is named by its path. On the first level a `main.frag` is one shader of many. The manifest's row says what it runs, "Runs main.frag", or why it is not valid, "Not valid: …".

**A folder's README orders nothing** in one's own folders (owner, 2026-12-24): they go from A to Z. Only Examples are listed in the order of theirs: each list item (`- `, `* `, `+ `, `1. `) that begins with a link `[text](target)` to an entry directly in the folder (`Tilt.frag`, `Ink/` or `Ink`, percent-encoded or in `<…>`) names that entry, and the text after the link, without a leading `-`, `–`, `—` or `:`, is its line; where nothing follows the link, the next line that is not empty is its line when it is text (no heading, list item, link or code fence). Everything else is ignored: links to the web, to deeper paths or to files that are not there, images, text, and whatever a fenced code block shows, up to a fence of its character at least as long as the one that opened it. An entry linked twice counts where it is first linked. What it does not link comes after, under **Other files** (`navigation/Readme`).

**A README in the reader's language** (owner, 2026-12-24), in any folder: a `README.ru.md` beside `README.md` gives the folders it links the name in the link's text and every entry its line in that language, and its own first paragraph. The file is that of the language the app runs in, its region first (`README.pt-BR.md`, then `README.pt.md`, then another region's); traditional and simplified Chinese never stand in for each other (`zh-TW`, `zh-HK` and `zh-Hant` against the rest); `nb` and `no` are one; of two that fit alike the first by name counts. Without one it is `README.md`; a translation alone counts only for its own readers. In Examples the order is that of the translation; what only `README.md` links comes after it, and a line or first paragraph the translation lacks is said as `README.md` says it. Shaders and libraries keep the names of their folders, and a folder keeps its file's name until what it holds is read and it is known to be neither: a folder opened through Android's dialog, which is not read below, and one with too much to read always do. The name is plain text and is shown wherever the folder is read of: tile, path, title, the list a shader was opened from; it stands where that name comes from A to Z. Rename and Delete, which act on the file, name both, "Skizzen (Sketches)". The names are read with the walk that reads what the folders hold (`ContentsReader.called`), so again on coming back to the app; no folder is listed for its name. Beside a `README.md` the translations are no rows of their own, but for one with unsaved text: a tap on the row of `README.md`, and Read the README, show the reader's page, whose links lead to the very file they name; a `README.md` with unsaved text shows itself. Search, copy, share and Git treat them as plain files, and Go to finds folders and what is in them by either name and shows both. A two-letter code that is no language, as in `README.qa.md`, makes no README (`Readme.of`, `Readme.page`, `Readme.called`).

**The line stands whole** under a tile, on as many lines as it takes (up to seven), under a shader as under a folder; every other line under a tile is cut at one.

**What the README says first** stands over the list: its first paragraph before any list or heading below the title, as plain text on at most three lines at any font size, then the button **Read the README** (6.3). Pictures (such as a line of badges), code, quotes, HTML and tables before it are passed over; a heading may be underlined. It is taken from the first 64 KB, read with the listing, and again when its time of change differs and when it is saved in the app, which lists its folder again. Without such a paragraph nothing stands there and the README's row is the way to its page. Not in landscape, where a file shows at once instead, and not where a folder is chosen to create in, where `README.md` is dimmed like every file (`Readme.intro`, `Listing.Intro`).

**Last opened** takes its place in a folder that is not the open one: the shader that ran there last and the files that still have unsaved text.

**The folder shown** is one list: folders and shaders together from A to Z, then whatever is neither, from A to Z too. The order of names is that of the user's language, great and small letters alike, a number by its value, so "Aurora 2" stands before "Aurora 10" (`navigation/NameOrder`); it is made where the folder is read, off the main thread. The list has no heading where it stands alone. Below something else it has one: **My shaders** on the first level, with the number of all shaders, those in folders too; **Other files** in Examples, below what their README links; **All files** below files that are not in the folder. There is no other order; what was opened last stands above (Last opened). Names that start with a dot are left out.

**Last opened** (the block was called Recent) stands on the first level under Explore, where a folder of mine holds a shader or a shader was opened: the three opened last, newest first, and only those (what an import brought and nobody opened is not "opened"); while none is known to have been, as after an update, mine by last change. A shader counts as opened when it runs because the person opened it (a tap in the drawer, a search result or Last opened, Explore, a link, a new shader, a file from another app), also one left for the next before it ran, not by a build, a save, a Pull, the start of the app or a picture made for a list. Examples, Community shaders and files of added folders count too; their line says where they are from. The times are app data beside each folder's pictures (`OpenTimes`), 20 to a folder, and follow renames, moves, deletions and Undo as the pictures do; a time still to come counts as long ago. A tap runs one and goes into nothing. Its line says "in Water" (the folder, by its path) where the shader lies in a folder and nothing where it lies loose; a folder that is one shader stands with the folder's name and "main.frag" under it. A `main.frag` that lies loose beside the folders makes the first level no shader: it is one like the others. **All 39**, in blue at the heading's end (on the heading's line at any text size, on a line of its own only where both do not fit), opens the level `ShaderEditor / All shaders`: every shader of mine, the one changed last first, under **This week**, **Last week** and then the months (a month of another year with its year), each with its day: "Today", "Tue, in Cloth", under a month "Mar 5". The week begins as the region says; a time in the future is now; a file without a time stands last under **No date**. Both come from the one reading of all folders (`Contents`, `Latest`), so All shaders is the loose shaders and those of the folders added up, a project counted once. Until it is read, the block keeps its place as three empty tiles if there is a folder; a reading that ends while the drawer is in view, or a save, changes nothing there until the drawer comes into view again (`Holdings`). All shaders reads the pictures of 60 rows, and 60 more at each Show more. All shaders leaves out what was opened from elsewhere (a change is known only by asking its provider), and a library behind the system's provider, whose folders nothing reads below the level shown. The drawer comes back to the level a shader was tapped on (Recent, All shaders, Explore, a folder) while that shader is the one in the editor.

### 6.5 Every label

The speaker: `Sound` · `Turn sound on` and `Turn sound off` (spoken) · `Sound off: another app is playing` · `Sound off: headphones unplugged` · `Sound off: the phone cannot play it now` · `Media volume is 0` · `Turn on`.

Drawer: `ShaderEditor` (the name of the app's storage, not translated) · `Explore` · `Any of them can be your live wallpaper.` · `Running` · `Last opened` · `All files` · `Read-only` · `%d shaders` · `No main shader` · `Show files` · `%d items` · `single file` · `Ran here last` · `Show all %d` · `New` · `New shader` · `Open folder` · `Open file` · `Save a copy` · `Search` (spoken for the button, and the field's hint) · `Close search` (spoken) · `Searches your shaders and Explore: names, folders, and words such as rain, touch or sound.` · `My shaders` · `Folders` · `Still searching…` · `Stopped searching` · `Up` (spoken) · `In %s` · `%1$d of %2$d`.

First level: `Last opened` · `All %d`. All shaders: `All shaders` · `This week` · `Last week` · `Today` · `in %s` · `No date`. Order, in Explore only: `Most liked` · `Newest` · `By name`. Explore: `Examples` · `Community` · `Official · on this phone` · `Shared by people · online` · `New` · `Folders` · `All` · `by %s` · `New since your last visit` · `%d new` · `Loading what other people made…` · `Shared by people` · `Shared by people · on this phone` · `On this phone` · `No connection.` · `%d more need one.` · `No connection. The grey ones need one.`

Choosing: `Choose` · `%d chosen` · `Stop choosing` (spoken) · `Wallpaper` · `Share` · `Save a copy` · `Move` · `GitHub` or `Hide` · `Delete` or `Remove` · `Copies saved: %d`. A dimmed one: `Mark a shader first` · `Only for one at a time` · `These lie in different places` · `Only a shader can be the wallpaper` · `Open it first` · `Only your own can be moved or deleted` · `Nothing can be changed in this folder` · `This file has to stay where it is` · `It is not on this phone`.

The bar: `Code` · `Shaders`. The sheet of the open file: `Share` and `Wallpaper` (under them, `Set Glow.frag as wallpaper` when what runs is not the file open) and, behind ⋮, `Rename` · `Save a copy` · `Move…` · `Run this file` | `Find` · `Go to` · `Add to shader` · `Language: …` | `Resolution` · `Save state` · `Open state…` | `Like or comment` · `Hide %s` (6.6) | `Delete`. Settings stands in the drawer's ⋮, Extra keys in Settings, Explore and New in the drawer.

New sheet: `New` · `Shader` · `Library` · `Empty file` · `Folder` · `Name` · `Location` · `Change` · `Cancel` · `Create`.

Chooser: `Cancel` · `Use this folder` or `Move here` · `Another folder on this device…` · `Nothing can be created in this folder`.

Image sheet: `Add to shader` · `Rename` · `Already used by %s`.

Conflict (section 12): `The stored %s was changed; it has unsaved text here` · `%s was deleted and has unsaved text here` · `%s was deleted` · `ShaderEditor cannot read %s anymore` · `ShaderEditor cannot read %s anymore; its unsaved text is kept here` · `Reload from file` · `Keep my edits` · `Save a copy` · `Save` · `The stored file was changed, and there is unsaved text here: %s`.

Delete: `%s deleted` · `Undo` · `%1$s is not put back: %2$s`.

Move: `%1$s moved to %2$s` · `Undo` · `%1$s moved back` · `%1$s cannot be moved: %2$s` · `The move of %1$s is not undone: %2$s was changed since` · `Moving…` · `The move is not undone: %1$s is gone` · `The move is not undone: there is another %1$s now`.

Errors: `Showing the last picture that worked` · `Details`.

All of them need the Russian, Ukrainian and both Chinese files (AGENTS 15); until translated they carry the English text, as EXAMPLES 7 decided for examples.

### 6.6 Where every action is

| Action | Place | Notes |
| --- | --- | --- |
| New | Drawer bar; on the page (6.1) the button above the bar | The sheet of UX 2 (`r-22`): name, location, Create. From the drawer the location is the folder shown, at the top the root of the app's own storage, and there is a choice **Shader** or **Empty file**; a shader has `main` and therefore runs, an empty file opens beside what runs. That is UX 2's "New" and "New file" as one sheet |
| Change, where New creates | The New sheet, beside the location, which is the whole path ("ShaderEditor › Aurora") | The drawer's own list in a sheet over it (6.6.1) |
| Open folder, Open file | Drawer bar, **Open**; on the page (6.1) ⋮ | Android's picker. What is picked in the app's own storage opens where it is (6.2.1). A ZIP is unpacked into a new folder, chosen in the chooser of 6.6.1 (UX 7) |
| Run this file | The sheet's list, only when the file in the editor is not the running one and has a shader's ending or is taken as GLSL (SPEC 2.1) | Mostly replaced by the tap |
| Language | The sheet's list, "Language: Text", for a file whose name does not say a shader or another shading language; a tap chooses Text, Markdown, JSON or GLSL (SPEC 2.1) | As VS Code's language mode; holds while the file is open or runs |
| About: who made it, liking, reporting, hiding it | Rows of the sheet's list of the open one (`AboutShader`) | Only for a shader of somebody else or an example: "Community · by mira" with "MIT licence" ("its own licence" where the list says `other`, nothing where it names none or its entry is of another version), which only tells; Open the update or the previous version; Like or comment (only where the list gives a `talk` address; opens it); apart, Report the shader Low tide on GitHub (where `index.json` gives `report`; opens it), Hide Low tide, Hide everything by mira; last, Remove from this phone, with what it frees. An example has no Hide, Report or Remove. Wallpaper, Share and Save a copy are the sheet's own, and its folder shows its files; of one that is not open they are the buttons while choosing (6.3.1). There an example is its own folder, and one of somebody else is its ZIP, kept or fetched, found by its id or an id it had (`was`); the line under the top runs while it is fetched, and where it cannot be had it is said why. Hidden is gone from every list, New, the search and the row of pictures at once, with Undo, once it is written ("Low tide cannot be hidden now" where it is not), and stays hidden when its author renames it: each entry of the list names the ids it had (`was`), and one hidden under any of them is hidden, in either list, so is an old row of it still shown; only Hide, Undo and Settings change what is hidden; the one running runs on. **Settings, Hidden in Explore** shows it again: its list asks "Choose what to show again" and names a hidden author "Everything by mira". A hidden author is told as "Shaders by mira are hidden". Only https addresses leave the app |
| Rename, Move, Save a copy, Delete, of one or of several, folders too | Choosing (6.3.1) | **Save a copy** puts a copy beside the original: of a file with its unsaved text, of a folder that is one shader with everything in it (also offered for a folder of a system provider, whose content is not read). The copy has the texts, the tuned values, the quality and the frame limit of the original; `.git` stays behind. It is whole or not there: a file that cannot be read, is over the limit or has a name the app cannot write stops it, and the message names it. A folder is written under a name that is not listed and named at the end, what a stopped app left of it is removed at the next start (as an unpacked ZIP; a provider that refuses the mark for that can keep a half copy). **Move…** is for files and folders, where the storage can move them (a folder not into itself), and shows the chooser of 6.6.1 with **Move here**: what is outside the file's project is dimmed, the button waits for another folder than the file's own, and a name that is taken there is said above it. Not for the manifest, which is one only where it is. All of them also in the sheet's list for the file in the editor, with the same questions. Where the last build read what is deleted, the shader is built again and its error shows; any other deletion leaves it running. Delete, Rename and Move ask at once, however large the folder (the one exception: Delete of a single file that goes without a question, below): who uses the file is told in the same dialog as it is known, or that nothing else does, and only confirming waits, for a rename or a move, and for Delete only where Undo cannot bring the thing back (its storage cannot rename it; the question says so). Where Undo ends between the question, or the look that found none needed, and the deletion, nothing is deleted: that file is asked about once more, with "This cannot be undone." Of several, those that went before have one Undo with it, whose time begins once that is answered. A rename confirmed early goes on by itself where no line changes; otherwise the lines are shown and Rename is tapped again. A new choice, another level, Cancel and a turn end the reading. A tap beside the question does not close it. Delete looks through 5,000 GLSL files or 32 MiB; beyond that it says that the folder is too large to look up and goes ahead, while a rename or a move reads them all, to change the lines. A deleted file or folder can be had back with Undo for ten seconds, also after a turn of the screen (FILES M6); until the user does something, no message that comes by itself takes the place of that one, and an error is told by the error button and its line alone |
| Share, Set as wallpaper; Save a copy | The sheet: two buttons; its list | They act on what is edited and what runs |
| Full screen | **Code** in the bar, and a tap on the shader above the open sheet | Where a picture runs behind the code and something is open; Back shows its bar, Back again ends it |
| Save state, Open state… | The sheet's list, below Resolution | Only where what runs remembers something: a pass with a past, or one a loop draws (SPEC 7). A message answers, with Rename, Undo or Save a copy |
| Add to shader, for a picture or a shader of the folder | The image's sheet; the page **Textures** of Add to shader, which lists the pictures of the whole folder, the nearest first (beside and below the file in the editor, then beside and below its parent folder, and so on to the root, each once, so `textures/` at the root, where the app puts what is added, comes with the root), before the app's own textures (not those whose copy, the same name and the same bytes, the list above holds already, as the move wrote it: they come back once that file is renamed or deleted; the cube maps' page lists all of its), each with its name, its size in pixels and a picture read only while its row shows (one the file reads already is dimmed and says so; a database shader and the cube maps see only the app's); for a shader the page **Shaders**; for a file of a folder a tap on a texture of the app inserts it at once with the defaults, as Add input does, and a long press shows the whole picture (to rename, remove, or set the parameters first). Replace opens on Shaders for a path that names a shader, on Textures for a picture | The shaders of the whole folder in the same order, the file itself first of them ("This shader's last frame, for feedback"); one that needs this file drawn first, and the file itself, is read with `frame=previous`. UX 4's "existing project-local file in place" |
| Remove from list | Choosing (6.3.1), in Delete's place, for what was opened from elsewhere | UX 6: only the shortcut. If the folder has unsaved text the question says so; when its journal cannot be read at that moment, it says that there may be some |
| Refresh; sort order | Drawer menu (`r-25`) | Refresh also runs when the app returns to the front |

#### 6.6.1 Choosing where New creates

**Change** shows the drawer's list in a sheet over the New sheet: the same levels, rows, headings, order and path (`FolderBrowser`, which both show). It opens at the folder the New sheet creates in. What differs is the same on every level (`FolderChoice`):

- A tap on a folder goes in, a part of the path goes up. Files are dimmed and do nothing; they are there so that the folder is recognised. TalkBack says that such a row is disabled.
- Explore is not listed at all: nothing is created or moved there. A folder nothing can be created in is dimmed: a single file, the library while its shaders still move, and every folder of one that is read-only.
- A folder that can no longer be opened is dimmed but goes in, as in the drawer, where **Choose folder again** starts Android's picker at it.
- No search, no menu and no long press.
- At the end of the path is **New folder** (`ic_new_folder`, no fill), in a folder where something can be created and nowhere else: it asks for a name as Rename does, with the same check and the same "is already here", and **Create** makes the folder in the folder shown and goes into it, so that **Use this folder** or **Move here** is the next tap. Nothing is made before the name is confirmed; Cancel of the sheet afterwards leaves the folder, as one made with New stays. The name is asked in a dialog, which a rotation closes as it closes Rename's.
- The bar has **Cancel** and **Use this folder**; there is no other way out besides Back and a swipe. For Move… the file's name stands above the path, cut in the middle when long, and while a library is chosen the title **Add a library of mine**, for a ZIP **Unpack Low tide.zip** with **Unpack here**; the New sheet's chooser has no such line. The second waits until the folder is read, and is disabled where New could create nothing (`OpenProject.offers`), with "Nothing can be created in this folder" above it.
- The last row of the top is **Another folder on this device…**, the one way to Android's picker from here. The folder picked there is used at once; one of the app's own storage is used where it is (6.2.1).

Back closes the chooser, as it closes the drawer; it does not go up. While what was asked for is being done (moving, unpacking), only **Cancel** ends it: not Back, not a swipe, not a touch beside it. The New sheet under it keeps the name typed, the kind and whether its keyboard was open, over Cancel, Use this folder, Back and a rotation, which keeps the chooser open at its level too.

### 6.7 Empty states and how it degrades

| Situation | What is shown | Picture |
| --- | --- | --- |
| No shader in the library | "No shaders yet. A new shader is saved here, in ShaderEditor." · New shader · Explore | `r-19` |
| No file in the editor | The editor is replaced by "No file open. Create a shader or open one from Explore." It is not a text field, so nothing can be typed into nowhere. Nothing open is a state of its own, not a shader without a name: the toolbar says **ShaderEditor**, its menu offers New shader, Explore, Settings and the help, and nothing that needs a text (no Save a copy, Delete, Share, Set as wallpaper or Add uniform; Undo and Redo are off). The quality and the extra keys are not shown: there is nothing that runs and no text to insert into. Run and the code button answer "No file open". Where the shaders are files, the editor has no way to make a shader of the database, so nothing typed or saved in any state can turn up later as a file nobody made | `r-19` |
| An empty folder | "Nothing in this folder" · New | — |
| A folder where nothing runs | "Nothing here runs yet. Tap a shader to open and run it." | `r-10` |
| The search finds nothing | "Nothing found for “…”" | — |
| The listing takes long | The header, Running and the bar are there at once. Under All files a spinner; after two seconds "Still reading this folder…" and **Stop**. Stop leaves the level usable with what is known | `r-18` |
| The listing fails | The reason in one line and **Try again** | — |
| Access to the folder is lost | "ShaderEditor can no longer open this folder. …" · Choose folder again · Save a copy · Remove from list. Files with unsaved text stay listed and editable | `r-17` |
| A very large folder | Rows arrive in pages of 200 with "Show more" and "%1$d of %2$d". What the search finds comes in the same pages | `r-08`, `r-09` |
| A file over the editor's limit (16 MB, EDITOR D7) | Dimmed, with its size; needs the size from the listing, not a read | — |
| No thumbnail | The file icon | — |
| The provider gives no path | Second line: the provider's name and the folder's name only | — |
| A single file opened from another app | A level with that one file and **Open folder** | `r-20` |
| Read-only folder | Lock in the header; one sentence and Save a copy; New is replaced by Save a copy; choosing offers no Rename, Move or Delete | `r-15` |
| A conflict | A bar in the file itself with the three actions of UX 5 (section 12); the row carries the mark | `r-16` |

#### 6.7.1 Search

A search button in the top row of every level, beside ⋮, puts a field in the place of the whole row (6.1). Until a word is typed one sentence stands where the list was and says what is searched (my shaders and Explore: names, folders, and words such as water, touch or sound). The search looks through everything, whichever level it is opened from. The close button is a cross.

The words typed are looked for each by itself, in any order, ignoring case: `rain glass` finds the example whose sentence says "Rain on the glass", and `lib/no` finds `lib/noise.glsl` (a word with a slash is a piece of a path). In Explore an example (a folder two levels down with a main shader) is one shader: whatever of it matches, its name, its sentence, its folder or one of its files, the result is that shader, once, a tile among the pictures as any shader, with its picture and its sentence; an exact path still goes to the file. Among my own shaders a file is what is looked for. Of a library copied into several shaders what is found of the nearest copy is there: that of the project the drawer is in, else the one with the shortest path, else by the alphabet. Under it one line stands for all the others, "Also in 9 other shaders", which opens and closes; its second line says how many of them are different, by the names and sizes of their files, as no file is read for it: another text of the same length is not told. Opened, it shows 20 rows and offers more by itself, so that what is below stays near, and in pictures its shaders are rows too and stay under it. While more is read the copy that stands stays, but that of the project the drawer is in takes its place. A `lib/` in no project holds no copies. A file or folder is found when every word is in its path (its name and the folders above it), in the tags of its shader or, for an example of Explore, in the sentence its subject's `README.md` gives it. Letters with accents and Cyrillic are matched by case as any others; nothing is matched by sound or spelling.

**Tags** (`navigation/Tags`, `TagWords`). A line of nothing but `#words`, separated by blanks or commas, in any doc comment of a shader's files is its tags; no tag is `#define`, a colour (`#0af`, `#ffffff`; `#fade` is a word), a number, a heading `# Title`, a line in a code fence, or a line with other words. The code adds `touch`, `tilt`, `microphone`, `camera`, `clock` and `feedback` by the uniforms a file declares (`feedback` also by `input self` and `frame=previous`), `controls` and `vertices` by their pragmas, and each library it includes as `<name/…>`. A project is one shader with the tags of all its files but its `lib/`; one inside another has its own, and the outer has them too. A table of about sixty common words in the app's six languages makes `#water` and `#wasser` one word, shown in the reader's language; `3D` and `3-d` are one, as `Ray Marching` and `raymarching` are; any other word stays as written. A word typed finds tags by their beginning, in any of the table's languages, from two letters on (one Chinese sign is enough); `#wasser` looks only through tags; several words must all fit. The reason stands first under the name: "#Wasser · Wisch die Scheibe frei". Tags are read with the walk, off the main thread and after the names, the first 256 KB of each `.frag`, `.vert`, `.glsl`, `.fs` and `.fsh`. What a file said is kept with its place (`Kept.tagged`) until the app ends, so the next search reads only files whose size or time is another, or that were saved here since they were listed; of a folder opened through Android's dialog, which is slow to read, only the shaders in the folder shown are read. Community has no tags yet.

It is the drawer's own list that shows the result (`FolderBrowser`), in pictures, under three headings, **My shaders** (the library, and the folder shown where that was opened from elsewhere), **Examples** and **Community**, the last two each with its sign and line (`Explore.heading`); a heading with nothing found is not there. A shader is a tile and what is no shader, a folder, an image, `lib/noise.glsl`, a Markdown file, stays a row under the same heading, after the tiles. Each is named as it is, with its ending; a folder with a main shader, by its manifest too, is one shader, called as its folder, and `main` finds it where that is its file. Under the name stands why it was found: the folder ("in Water", cut at its beginning where it does not fit, so that the nearest folder stays), or, for an example, the sentence it says of itself; the words found are marked there and in the name, never in "in " nor on an ellipsis. The order: what is in the folder opened from elsewhere that is shown, a name that begins with a word, a name that holds it, a folder, a sentence; then the nearest, then by path. Nothing that stands moves while more is read: for the same words what stands keeps its place and what comes is put below; other words, and Try again, rank anew.

- **A tap** goes to the folder the file is in, which ends the search, and does there what a tap on its row does; a shader of Explore runs, though it is a folder. A folder goes in. The rows have no menu.
- **Enter** goes to the path typed when exactly one file or folder has it, in this case of letters, and else to nothing. While the folders are still read it waits for that path, until another key.
- **Nothing is read before something is typed.** Then the folders of the library, of Explore and of the folder shown, where that was opened from elsewhere, are read once, the one shown first, off the main thread and beside the reading of the list; a place the drawer read already (`Kept`) is not read again, but counts towards the 50,000. Every key only asks what was collected (`Finding`, `OpenProject.walk`; the files for tags through `ProjectStore.walk`, which lists each folder once). Results show as they come, with "Still searching…" and **Stop** under them, which keeps what was found and offers **Try again**. Folders that could not be read are counted there. After 50,000 files and folders no other folder is read, and "Too many files: only the nearest were searched" says so: 90,000 ended the app on a heap of 48 MB. Names that start with a dot are left out. Explore's READMEs (one for each subject, 64 KB at most) are read with them.
- **Back** ends the search, and the list is where it was. So does closing the drawer or going to another level. A rotation keeps the field, its text, whether the keyboard is open and the place in the results, and reads the folders again.
- TalkBack says the number of results when the folders are read and it changed.

Community's shaders are found too, by their name, by who made them and by the sentence they say of themselves; each is one result, with its sentence under the name, else "by mira". They are those of the list on the phone (6.2.2). Opening the search asks the site for the list as going into Community does (FILES 5.1d), once for an opening of the drawer and only with a connection; what is typed never leaves the phone. The search does not wait for it: what is on the phone is found at once, and Community's shaders join when the list is there. Without a connection nothing is asked. The release build has no Community and asks nothing. A tap on one goes to its subject in Community and runs it there.

Not searched: what was opened from elsewhere but is not shown. There is no search online, no filter and no order to choose.

This is no index and nothing it found is kept: principle 7 excludes a scan nobody asked for, not this one.

### 6.8 Every screen and state

| State asked for in the brief | Picture |
| --- | --- |
| First run with only examples | `r-01-first-run` |
| Several database shaders and no project | `r-02-library`, `r-03-folders` |
| One open project with five files and a subfolder | `r-04-project-root`, `r-05-editing-include`, `r-06-subfolder`, `r-29-browse-other` |
| A deep folder | `r-07-deep-folder` |
| A folder with hundreds of unrelated files | `r-08-many-files`, `r-09-filter` |
| Nothing running | `r-10-nothing-running`, `r-19-empty-library` |
| An error in a file that is not open | `r-11-error-elsewhere`, `r-12-error-list`, `r-13-error-drawer` |
| Unsaved files | `r-14-unsaved` |
| A read-only folder | `r-15-read-only` |
| A conflict | `r-16-conflict` |
| A lost folder grant | `r-17-lost-grant` |
| Slow storage, a single file | `r-18-slow-folder`, `r-20-single-file` |
| Actions | `r-21-row-menu`, `r-22-new`, `r-23-image`, `r-24-toolbar-menu`, `r-25-drawer-menu`, `r-26-keyboard` |
| Landscape | `r-27-landscape` |
| A tablet width | `r-28-tablet` |

Not built: in a wide window the page stands beside the shader (6.1), and nothing stays open beside the code.

### 6.9 What happens to each thing in today's drawer and menu

| Today | Becomes |
| --- | --- |
| Drawer: list of database shaders, 24 dp thumbnail and title | The top: 40 dp thumbnail, title, date of last change |
| Drawer: tap opens and runs | The same |
| Drawer: long press renames at once | Long press marks it (6.3.1); the pencil renames it. One tap more for rename; in exchange copy, move and delete work on any shader without opening it, and on several |
| Drawer: "No shaders" text | The empty state of 6.7 |
| Drawer: sorted by last change when the setting says so | From A to Z; Last opened stands above. The setting "Sort by last modification" leaves Settings |
| Toolbar: title, frame rate below | Title; below it what runs and the folder; the frame rate joins quality (D3) |
| Toolbar: quality spinner | The control that also shows the frame rate opens the passes sheet, low, where the resolutions and the frame rate limits are steps: two taps, then one per change while the sheet is open (owner, 2026-12-25; it was a box with a menu). Each pass's row says its size at its end, and a tap on it changes it in place. The sheet lies over the code; Back closes it and shows the code, as do Find, Go to and an error of the list |
| Toolbar: error button, Run, eye, menu | The error button gains the count; for a shader Full screen takes the eye's place. Both and the menu get spoken names, which they lack today |
| Menu: Undo, Redo | Unchanged |
| Menu: New shader | Stays, and is also the drawer's New. Opens the sheet of UX 2; that sheet costs one tap more than today's immediate creation, which is UX 2's decision, not this proposal's |
| Menu: Save shader | Gone: it saves by itself (UX 5) |
| Menu: Save as new shader | "Save a copy" (UX 5); choosing it copies beside the original |
| Menu: Delete shader | "Delete", for the file in the editor; also for any that are chosen |
| Menu: Share shader | "Share" (UX 7) |
| Menu: Set as wallpaper / Update wallpaper | Unchanged; it applies what runs |
| Menu: Add uniform/texture | "Add to shader", for a file with a fourth page, Shaders; beside it "Add include" from Gate A |
| Menu: Examples | Stays as a shortcut: it opens the drawer on the level Examples. The separate Examples screen goes when examples become a folder (X10) |
| Menu: Settings, FAQ, Show extra keys | Unchanged |
| Settings: wallpaper shader, default new shader | Unchanged by this proposal |

### 6.10 The first attempt's lessons, one by one

| Lesson | Here |
| --- | --- |
| The title area is crushed; "Preview: main.frag" and the error count are cut off; the project's name is never visible | The frame rate leaves the second line (D3). The second line is "▶ file · folder" and is cut from the end, so the folder goes first and the running file last. The error count is on the error button |
| Switching files takes three taps and the sheet reopens at the root | Two taps for the files in use, at any depth. The drawer opens on the folder of the edited file |
| Run this file is buried in the menu | A tap on a shader runs it (D1). The entry remains, when it applies, in the sheet's list |
| With no file shown the editor is empty and swallows typing | The editor is replaced by an empty state that is not a text field. And it is rare: entering a folder does not empty the editor (D2) |
| Folders and shaders share one scroll list | Levels: the library is one folder among the others |
| "Local storage" says nothing about where a Downloads folder is | The second line shows the provider's name and, where the provider answers, the path; otherwise the provider's and the folder's name. Accepted as a limit of Android |
| A tap on an image shows a toast | A sheet with the image and Add to shader |
| The conflict dialog cannot be dismissed and asks one file at a time | A bar in the file concerned; other files with a conflict carry the mark and are listed under Running |
| Removing a recent folder warns that unsaved changes are lost | Kept; the question names how many files |
| `ShaderManager` defines "what is open" as a database row; ten "is a project open" branches | One adapter for "what is open" with two implementations, built first (N1 in section 8). The activity asks it for title, text, save, delete; it never asks "is this a project" |
| `ShaderListManager` is a `ListView` of rows addressed by long ids; folders only fit into a header view | A new list with its own row model (N2), fed by a library source or a folder source. The old manager is not extended; it is deleted at the end |
| The menu is a fixed set of database actions in XML | The menu is built from what the open item can do |
| One `UndoRedo` on a process-wide history; setting the text fires "modified" and "edit paused", which rebuilds and repeats the error message on every switch | Needs the editor to show a document without those side effects; the merged `editor/Document` is the per-file state. Listed as a dependency of N6 |
| `ErrorListModal` cannot survive rotation | Out of scope here; noted for M6 |
| No thumbnails for projects, no sizes or dates, writability not exposed, one listing per folder level on each read in picker folders, `load` reads before it can refuse | Section 8 lists these as what the object must gain. Until then: file icons, no size limit shown, no "last changed first" outside the library, and New and Rename offered and refused with a reason |
| "Showing last successful build" and an empty preview are not available from the engine | The error list's first line and the empty state need both; listed in section 8 |
| Provider change notifications are not used | Not needed: refresh when the app returns and from the drawer menu |
| Reload from file drops the draft | Not a navigation matter; noted for M9 |

## 7. Pictures

The mock-ups and the scripts that render them are not part of the repository.

The mock-ups use the app's own material: colours from `colors.xml` and `syntax_colors.xml`, the editor font `jetbrains_mono.ttf`, icons from the app's vector drawables (the folder, file and image icons from the first attempt's branch), thumbnails from `drawable-nodpi/thumbnail_*.png`, and the list style of today's Examples screen as seen on the emulator. Icons the app does not have (arrows, lock, pencil and a few more) are standard Material shapes. The pictures behind the code are gradients or blurred thumbnails, not running shaders. The three screenshots of today's app and the five of the first attempt on sheet 0 are real.

## 8. Consequences

### 8.1 Sentences of `docs/project-mode/UX.md` that would change

| Where | Now | Would become |
| --- | --- | --- |
| UX 1 | "The existing recent/library surface gives quick access to previously opened shaders/folders and existing DB shaders." | The drawer is one column: the library with "Examples" and what was opened before among its folders, then a folder, then its files |
| UX 1 | "The in-app file list only navigates the currently open folder." | The drawer shows the folders the user has opened and, inside each, its files. It never shows storage the user has not granted; choosing a location stays with Android's picker |
| UX 2 | "Location, defaulting to the open folder." | Location, defaulting to the folder the drawer shows |
| UX 2 | "**New file** in the file list does the same without changing the running shader, for include files and passes." | New in the drawer offers Shader or Empty file. A shader runs; an empty file opens beside what runs |
| UX 3 | "It loads the file list lazily and picks the running shader by the one rule in SPEC 1 … If none applies, open the folder with nothing running and show **Open a shader, then Run**." | It shows the folder in the drawer. The shader the rule picks is the first row; a tap opens and runs it. Nothing runs before that (D2) |
| UX 3 | "Keep the running shader visible in the preview title, for example `Preview: main.frag`." | The toolbar's second line names the running shader when it is not the file in the editor: "▶ main.frag · aurora" |
| UX 3 | "**Run this file** is a file/editor action that selects a different GLSL file as the running entry, remembered locally for that folder." | A tap on a file that can run and that the running shader does not use selects it as the running entry, remembered for that folder. Run this file does the same on request for any file that can run (D1) |
| UX 3 | "For a folder with nothing running, opening a GLSL file can focus the file; Run then selects it. … No hidden heuristics that classify arbitrary source text as a complete shader." | A file can run when it defines `main`. That is read from the one file being opened, never from a scan; a file without it opens for editing only |
| UX 6 | "Rename a file in the open-folder list using one name field." | Unchanged; the place is choosing (6.3.1) |
| UX 9 | "Long filenames retain a way to see the full path" | The drawer's header shows the path; rows under Running show each file's folder |

SPEC 1's rule for the running shader keeps its four steps. Step 1 ("the file the user last chose with Run this file") would read "the file the user last ran in this folder".

### 8.2 What the open-project object must provide

It has today (`project/OpenProject`, merged): `list(folder)`, `load`, `text`, `shown`, `show`, `unsaved`, `conflicts`, `refresh`, `running`, `findRunning`, `runThisFile`, `prepare`, `diagnostics(file)`, `errors`. The design additionally needs, in the order the pull requests need them:

| Need | For | Cost |
| --- | --- | --- |
| Entries with size and time of last change, from the query that lists them (`ProjectFiles.Entry` has name and folder only) | Dimming files over the limit without reading them; "last changed first"; the library's date line after the migration | Columns of the same query; none extra |
| The ids of listed children kept, so that opening a listed row is one read (today each read lists every folder on the path) | Opening a file three levels down without three listings | Memory |
| **What the last build read**: paths in order, each with its kind (text, image). `Preparation.dependencies` has it; the object has to keep and expose it, and answer "does the running shader use this path" | The Running section; the tap rule | None; the build happened |
| **Can this file run**: does its text define `main`, from the lexer, for one loaded file | The tap rule; when Run this file is offered | One pass over a text already in memory |
| Marks for a folder: how many files under a path are unsaved, have errors, have a conflict | Marks on folder rows | Memory |
| What the store can do: write, create, rename, delete | Read-only state; which row actions exist | The store knows; expose it |
| One listener, called on the main thread when unsaved, diagnostics, running, used files or conflicts change | Drawer and toolbar redraw from one event instead of being pushed from many places | Small |
| The folder's name and where it is, on the object (today only in the recents model) | Header, toolbar | Small |
| A thumbnail per shader file, kept as app metadata by session and path, captured when the shader has run: 288 x 360 (4:5), the middle of what is on the screen, cut and never squeezed, lossy WebP; a picture of before (144 x 144 PNG) stays and is shown cut, until the shader runs again | Row pictures outside the library | A new small store |
| From the engine: whether an earlier build succeeded; an operation that clears the picture | "Showing the last picture that worked"; the empty state | Done: `onLastPicture`, also after a turn, and `showNothing` (ENGINE 2.5) |

### 8.3 What the recents model must provide

It has (`ProjectSessions`): sessions by id, `Recent(id, locator, name, location, opened, unsaved)`, `recent()`, `remember`, `touch`, `running(id)`, `remove`. It needs:

- **For a folder that is not open**: the file shown last, beside the running choice it already keeps; and the paths with unsaved text, which its draft journal can list without opening the folder.
- **Two fixed entries** that are not sessions the user can remove: the library and the examples.
- **Where it is**, as good as the provider allows: its label, plus the path where the provider answers.
- **The last open folder and file**, to restore after the process died (story 12).
- **Whether it can still be reached** is not stored. It is found out when the folder is entered, and shown then.

And one seam outside both: **the library as a list source**. Before the migration it reads the database (id, title, thumbnail, date); afterwards it is the folder source like any other. The drawer has one adapter over one row model and never asks which.

### 8.4 A path of small pull requests

All behind the existing gate `@bool/project_mode` (on in debug builds only). This path takes the place of the screen parts of M10 and M11 in the plan; their non-visual parts are merged. "Emulator" means the change has to be looked at in the running app.

| # | Change | Check |
| --- | --- | --- |
| N1 | One adapter for "what is open" (title, second line, text, unsaved, save, delete, copy, share, wallpaper), implemented for a database shader with today's behaviour. `MainActivity` and the managers use only it. No visible change | JVM; emulator once, for no change |
| N2 | The navigation model in plain Java: levels, the row model, sections (Running, Last opened, All files), order, filter, marks for folders, and the tap rule as a function. Tests for each | JVM |
| N3 | What 8.2 asks of the object and the store, each with tests | JVM |
| N4 ★ | The new drawer view, showing the library only: wider, header, rows with date, long press menu, order in the drawer menu. Old and new drawer chosen by the gate in one place | Emulator |
| N5 ★ | The Folders level, Recent, Open folder and Open file through the picker; entering a folder lists it; loading, failure and lost access | Emulator |
| N6 ★ | Opening a file of a folder: the second implementation of N1's adapter; the tap rule; the toolbar's title and second line; frame rate with quality; Running and the marks. Depends on the editor showing a document without firing "modified" | Emulator |
| N7 ★ | The New sheet; the row menus for files and folders; the toolbar menu built from what the open item can do | Emulator |
| N8 ★ | The image sheet: a tap on an image shows it fitted, with a checkerboard behind the picture only, "256 × 256 · PNG · 86 KB", its folder, and the shader that runs now when it reads the image ("Aurora.frag, which runs, uses this file", left out where the box below says the same of the same file; only that one: which other shaders read an image is not known without reading them all), from its folder and from Running alike; **Insert as texture** adds UX 4's two lines (path from the edited file, a sampler name that is no GLSL keyword and not used yet outside comments and strings) as one Undo step, after the last uniform outside any `#if` block (also `# if`), else after `#version`, `#extension` and the precision lines, where comments count as nothing and a uniform ends at its semicolon, and in place of a line that declares the same name as a whole word (`time` never takes `timeScale`), shown before the tap; Add uniform in project mode follows the same rule with either editor; offered to the file in the editor when the sheet opens; the sheet goes when another file is shown (an import opens the shader it made), and a tap on Insert adds only to that same file, by the rule for its text then, else one message says why; offered only while the editor has a GLSL shader of the same folder that can run (also in a folder that cannot be changed, where the lines stay in memory as typed ones do), never an include of the running shader, JSON or Markdown, and not one that reads the image already ("Aurora.frag reads this picture already"), else one sentence says why, except that where the file reads the image and Add input can change the line, **Replace** stands there and the sentence says what it changes, as it stands beside Rename and Delete of the file ("Replace picks another input for paper in main.frag", the first sampler that reads it, if two do): it opens Add input for the sampler and the choice takes the place of the path (and the sampler's name, where it is the one the app gave the old file); Rename and Delete where the folder can be changed (with M12), else one dimmed line says why (it cannot be changed, or its folder was not opened yet) | Emulator |
| N9 ★ | Read-only, the conflict bar, Save a copy through the New sheet (with M13) | Emulator |
| N10 ★ | Examples as a folder (with X10): the drawer lists the examples' folder like any other, ordered by its README; their pictures come with the app and fill their store; the Examples menu entry opens the drawer there | Emulator |
| N11 ★ | Filter; landscape; the drawer kept open from 840 dp; keyboard shortcuts; spoken names and row actions | Emulator; TalkBack on the phone |
| N12 | Thumbnails for shader files, in every folder: a picture is taken when a shader of any folder runs, and the top level shows the picture of what runs in each place | Emulator |
| N13 ★ | With the gate lifted: delete `ShaderListManager`, `ShaderAdapter`, `drawer.xml`, `row_shader.xml`, the fixed `main_menu.xml`, the "Sort by last modification" setting, and after X10 the Examples screen with its fragment and adapter | Emulator |
| — | With M21: delete the database list source and the database implementation of N1's adapter | JVM |

N1 to N3 change nothing a user sees and can go first, in parallel with the editor track.

## 9. Open decisions for the owner

Each with my recommendation first.

**D1. What a tap on a file does to what runs.** This decides whether the most frequent story costs two taps or five.
- **a (recommended).** It runs the file, unless the running shader already uses it or it cannot run. Opening a shader shows that shader; opening a part of the running picture keeps the picture. Costs one rule to learn and the test "defines `main`".
- b. A tap only opens; Run this file is always explicit, as UX 3 says now. Simple to state; then every shader opened from the library shows its code over another shader's picture until a second action.
- c. A tap always runs the file. Today's behaviour; breaks editing an include or a pass, which would replace the picture by an error.

**D2. What entering a folder does**, from the list or after the picker.
- **a (recommended).** It shows the folder. The shader that ran there last, or the default shader, is the first row; a tap runs it (`r-29`, `r-10`). Looking is free; a folder that is huge, slow, broken or holds a shader that freezes the phone can be inspected first. One tap more to resume.
- b. It opens the folder and runs its shader at once, as UX 3 says now. One tap less; entering Examples or the library just to look would replace what is open.
- c. The picker runs it, a row in the list only shows it. Follows UX 3 to the letter; two behaviours for one act.

**D3. Where the frame rate goes.** Picture: `sheet-decisions.png`, first row.
- **a (recommended).** Into the quality control ("58 fps · 1/2"), which opens the passes sheet with one tap; a step there sets the resolution (it opened the quality list before the sheet was built). Frees the second line for what runs and the folder.
- b. It stays in the second line, after the running file. Nothing moves; the folder has no place, and with the error button or longer names the line is cut off as in the first attempt.

*Added 2026-12:* above the rows the passes sheet, pulled up, says "GPU time 13.1 of 16.7 ms", all passes against the time the fps limit or the screen leaves for a frame, and each row has its own time under its size. One stacked bar is between the two, in the place of the line there (owner, 2026-12-24; a line per row, each beginning where the one before ended, was not understood): its whole width is the time for a frame, each pass that takes 4 % of it or more has a part in a colour of its own, six at most, in the order of the rows, all smaller ones share a grey part after them, and what is free is empty. A mark of the same colour is in front of the time in the row, also in a pale one. A colour stays with its pass while the sheet is open. When the passes take more than a frame has, the bar is their sum and a mark says where the frame ends. A tap on a part is one on its row; the other parts are paler while a pass is chosen. The bar is not spoken: the rows are. 0 ms is a pass that did not run, a dash one that ran and whose time the GPU does not tell; a first frame has no time.

*Changed 2026-12:* with more than one row in the passes sheet the control names what it opens, "[layers] 4 passes", and the frame rate leads the second line ("58 fps · Bloom"), as it does while a pass is shown. Without room it is the icon and the number; the frame rate still leads the second line as long as at least half of the name stands behind it, cut at its end ("120 fps · Tinder…"), and otherwise the line is the folder alone. Room is judged with three digits, so the form does not change with the rate. One pass, a shader of the database or nothing running: as above.

**D4. A faster way back to the file before.** Picture: second row.
- **a (recommended for the first version).** None: two taps through Running. Nothing is added to the screen; decide again after using it.
- b. A key at the start of the extra-keys row that names the previous file. One tap, in thumb reach while typing, no line of code lost; absent when extra keys are switched off.
- c. A tab row for the files in use, shown only when there is more than one. One tap and all marks in view; three lines of code and a second place to look.

Decided again on 2026-11-15, after following references made going back frequent: b, but only after a file is opened from a line: **Open** from a line that names a file, or **Open file** in Look up's sheet, which go the same way. The key ("‹ main.frag", `colorSecondaryContainer`, 36 dp tall, the name cut in the middle at 160 dp) returns to the line Open was tapped on, once, and goes when it is used or another file is shown.

Decided again on 2026-12-23, once the drawer trip between the files of one shader was the frequent one: c's row, but only while reading, so that no line of code is lost while typing, and without tabs to close; b's key while typing (EDITOR, "The files of the shader").

Since 2026-12-24 **Open** at a line, and Definition, show the other file in a sheet over yours instead (EDITOR, "Looking into another file"); the key back comes with its **Edit**.

**D5. What Back does.**
- **a (recommended).** It closes what is on top, then leaves the app.
- b. With the drawer open it goes up one level first. Familiar from file managers; leaving the drawer from a deep folder takes several presses.
- c. It also returns to the previous file. One-tap "back to main.frag" for free; leaving the app then takes as many presses as files were visited.

**D6. Where Examples is reached.**
- **a (recommended).** A folder at the top of the drawer, and the menu entry stays as a shortcut to it. Two taps as today.
- b. Only in the drawer. One entry less; three taps.
- c. It stays a separate screen. No change for the learner; a second list design to keep.

**D7. Wide screens.**
- **a (recommended).** From 840 dp the drawer stays open beside the code (`r-28`).
- b. Always the phone's drawer. Nothing to build; a tablet shows a third of a screen of list over an empty rest.

**D8. The library's rows.** Picture: third row.
- **a (recommended).** A list: 40 dp picture, name, date. Eleven per screen, one row design for everything.
- b. A grid of 108 dp pictures. Eight per screen, better for recognising, a second list design.

**D9. File names in the library after the migration.**
- **a (recommended).** As files are named: "Plasma.frag". The same everywhere.
- b. Without the ending in the library only. Looks exactly as before the migration; two rules for showing a name.

## 10. Not verified

- **Nothing was built.** The design has not been used in a running app. Its tap counts come from the mock-ups.
- **The first attempt was not run by me.** Its taps and behaviour are from its code (`FileListSheet`, `ProjectManager`, `MainMenuManager` on `origin/proto/project-ui-slice1`), its twenty screenshots and its author's lessons file.
- **Lines of code with the keyboard up** (30; 27 with a bar or tabs) are from the mock-up's geometry with a 290 dp keyboard. On the emulator the soft keyboard did not appear when the editor was focused.
- **How the drawer's edge swipe behaves under gesture navigation in this app.** I describe the platform's usual behaviour; I did not try it.
- **Whether `TouchThruDrawerLayout` can be kept open on a wide screen** with the preview behind it without a new layout.
- **`DocumentsContract.findDocumentPath`**: that it exists from Android 8 is from memory; which providers answer it, I did not test. The location lines in the mock-ups show the good case.
- **The cost of listing on slow providers.** No measurement; the two-second message is a guess at a threshold.
- **TalkBack was not run.** The spoken texts are specified, not heard.
- **Persona sizes.** There is no usage data; the tracker shows who writes issues, not who uses the app. `docs-site` was read by file name only.
- **The size of N1.** How much of `ShaderManager` can move behind one adapter without behaviour change is an estimate from reading it, not from doing it.
- **That a shader file "defines `main`" is always decidable from its own text.** A `main` that comes from an include would make a file runnable that the test calls not runnable. A ShaderToy `mainImage` counts as one: the file runs, and its error row offers to convert it.

## 11. One library on screen

Where project mode is on, the shaders of the database have moved into the library (SPEC 12.2, UX 8), and the screens show the library only. Nothing on screen reads the list of database shaders any more, except the one section below for the shaders that could not move. This section says how the parts of section 6 apply to that.

### 11.1 Where the library sits

- **The library is the top** (6.2.1). It has no row of its own: removing it from a list would mean nothing.
- **The drawer opens where it was left, and for another file where that file is** (6.3), and every shader is a file of the library now, so the library's root is where it opens nearly always: it is the home level in practice. A folder the user opened from elsewhere stands on it, after the library's own folders.
- **The library's root is listed like any folder** (6.4): folders and shaders from A to Z, then other files. Its folders `textures/` and `presets/` are shown like any folder: they are the user's files, and hiding them would make the store a special case. A file has its preview picture (40 dp) where it has one; a file without one shows the empty frame of its picture until it has run once. Marks as in 6.1, among them the wallpaper mark on the file the wallpaper shows.
- **A row's name is the file's name** (D9): `Plasma.frag`, `Untitled 2.frag`. Long names are cut at the end with "…"; the extension is part of the name and is cut with it.

### 11.2 The shaders that did not move

The library's root ends with a section **Not moved (N)**, only while there are any. Each row is a database shader the move could not write as a file: its title (or `Untitled`), and as its second line the reason, cut to one line ("a character outside ASCII stands between two characters of code"). The picture is its database thumbnail. A tap opens it as before the move: read, run, edit, and Save writes it to its row of the database; it never makes another row. Save a copy makes a file of the library from it. Delete removes its row, and then the file the library showed last is shown, or nothing: never another shader of the database. The section goes when a later start moves the last of them. Nothing asks about it at start; the section is where it is said.

### 11.3 New, from each place

| From | What it does |
| --- | --- |
| The drawer's **New**, with a library file, a "not moved" shader or nothing open | The New sheet (6.6) at the library's root, Shader chosen. Create makes the file from the shader chosen as the default for new ones, or the built-in template (UX 8), and opens and runs it |
| The drawer's New, with a file of another folder | The New sheet at that file's folder, as before |
| **New** (drawer bar, or the page's button), at the library's root | The same sheet at the root, Shader chosen; Empty file and Folder as in any folder |
| New, in a folder of the library or of another folder | The sheet at that folder; Shader there writes the built-in template |
| Passes sheet, **Add pass** | The sheet at the folder of the shader that runs, titled Add pass, with the name only: no kinds and no Change, as it reads that shader beside it. Create writes a shader that draws that one unchanged, also at the library's root, and opens and runs it (UX 3) |

The sheet's name check (`Naming`) refuses at the library's root the names `textures` and `presets` for a folder or a file without an ending, which the library keeps for itself, so it never suggests them.

Code pasted into a shader of the library's root that defines `mainImage` and no `main` is converted from ShaderToy's form, as in a shader of the database, in one replace that Undo takes back (UX 8). In any other file that has `mainImage` and no `main` and cannot run, nothing is converted by itself; its error row offers **Convert from Shadertoy** for that file, written as the import writes a tab (SHADERTOY.md 2.5): ES 3.00, the code untouched, its channels declared; a file that another shader reads as a pass keeps the colour's alpha, any other gets alpha 1.

### 11.4 Start

At every start, in this order, without asking anything:

1. **The move** (SPEC 12.2) runs on the projects' queue. On most starts it finds nothing to move and takes milliseconds. While it runs the editor shows nothing (the picture behind the code is empty, the code view is empty and not editable) and the toolbar says **ShaderEditor** with the second line **Moving shaders into files…**; that line appears only when the move takes longer than half a second, so a start that moves nothing does not flash it. The old picture is not shown meanwhile: it would be a database shader, and showing it means reading the database list on screen, which this design ends. A big database (300 shaders) takes a few seconds once, on the first start of a build with project mode; then never again. Nothing is open meanwhile (6.7), so the menu offers nothing that needs a text.
2. **The library opens**, and its session's file is shown and run: the file last shown, which the move set to the shader that was last opened. A file that is gone shows the newest file of the library instead. The same holds while the app runs: when the library's file in the editor is deleted, or goes otherwise, the newest file of the library is shown and runs, and "No file open" only when none is left; a file of another folder that goes leaves "No file open". An empty library opens the drawer on it with its empty state (6.7). A library that cannot be opened is said in the bottom message with its reason, and the screen shows "No file open": the drawer, the examples and the settings stay within reach.
3. **Once, after a start that moved shaders**, a message at the bottom: **"%d shaders are now files in ShaderEditor"** (singular "1 shader is now a file …"), for 4 s, no action. Shaders that failed are not in the message; they are in the section Not moved. A move that could not begin at all is the only failure told at start, by the same bottom message with its reason; the list then shows what the library holds.

**A screen that is made again** (the device is turned, or the system took the app's process while it was in the background) comes back to what it had open. One thing is kept for that, written in one place: a file, told by the session of its folder and its path, whether it is the library's, another folder's or an example; a shader of the database that was not moved; a file that was asked for while the old editor was in use; nothing; or a start that has not shown a file yet. The start reads it:

- A file or a shader comes back itself, with its unsaved text, and the move and the library's opening go on behind it. What depends on the library (the quality kept for the file, whether pasted ShaderToy code is converted) is settled for it once the library is known.
- Nothing open comes back as nothing open (6.7): no file is opened in its place.
- A screen whose start had not shown a file yet is treated as a cold start: the move, then the file the library shows. A screen made again while the shaders move shows **Moving shaders into files…** at once, stays without an editor, and still gets the message of what was moved, also when the move ended for the screen that is gone.

**A shader that is still being made when the screen is made again** (a new shader or file from the New sheet, shared text, a copy of a shader that was not moved, a copy saved from an example) is shown, or its failure told, by the screen that comes in its place; nothing is lost, and nothing has to be asked for twice. While it is on its way the start shows no other file.

**A file the app ended on does not run by itself again.** A start runs the file it shows without being asked, so a shader that ends the app when it starts would end it at every start. The file that runs is therefore noted from the moment it is handed to the engine until its first frame is drawn, or the screen leaves the front. An end the shader cannot have caused drops the note before anything reads it, as it does the database's (`CrashMarks`): from Android 11 the system says why the process ended, and only a crash, a hang, a kill by signal, for memory or for processor time, an exit of its own or one it cannot tell count, and a swipe or force stop only after 5 seconds without a frame; before Android 11 only an update is told apart, by when the app was updated. A start that finds the note holds that file: it is shown with its text, nothing runs behind it, and a message that stays says **"Shader Editor closed while %s was starting. It does not run again by itself."** with the action **Run code**. The hold lasts over starts and screens made again, and while other files run, until the user taps **Run code** in the message or the run button of the toolbar; typing does not lift it, where the app runs on every change, and brings the message back. A shader of the database keeps what it had: its text is commented out.

**A file the app ran out of memory on does not open by itself again.** Opening alone can take what a small device has not got, so holding the run is not enough: `MemoryGuard` notes the file open when an `OutOfMemoryError` ends the app, unless it is small (under 256 Ki characters): then another took the memory, and the start is as any. The next start opens nothing in its place and says why, at every start, until the user opens a file.

### 11.5 The bar for a library file

As for any file (6.1): the name is the file's, `Plasma.frag`; the line under it, where neither a rate nor a message has it, is the folder, **ShaderEditor**, and with another file running, **▶ Other.frag**. A "not moved" shader keeps its database title, and its line says **Not moved**, so it is never taken for a file.

### 11.6 The two worlds of the main screen, in code

The main screen is in one of two worlds: the shaders are rows of the database, as release builds have them, or they are files, of the library and of other folders. Which one it is is decided **once**, where the screen is made, from `@bool/project_mode`. Nothing in the activity asks again.

The two worlds stand behind one interface, `ShaderScreen`. The activity tells the screen what happens to it: it is started (with what was kept of the screen before, and with text another app shared), its state is kept and taken back, it starts, stops, resumes and pauses, it is destroyed, it gets a new intent. Each world answers in its own way; where one has nothing to do, it does nothing.

Where the shaders are rows of the database the screen is `DatabaseScreen`. It owns the `ShaderManager` that loads, saves and inserts rows, the list of rows in the drawer, and the start that shows the shader open last; one shader is open at all times. From the activity it asks only what no world owns (`ShaderScreen.Host`): to run the editor's text, and to pick the live wallpaper.

Where the shaders are files the screen is `LibraryScreen`. The folders held open (`ProjectHolds`, over `Projects`) belong to the screen's `ScreenModel`, a ViewModel: a screen made again after a configuration change finds them open, and they close when the screen is left for good. It owns everything else that is started for files, and its lifetime: the file in the editor (`ProjectFileManager`), the drawer, the start (`LibraryStart`), what adds shaders to the library (`LibraryAdd`), what the library keeps of a shader's looks (`LibraryLooks`), the guard against a file the app ended on (`RunGuard`), and what is open and how it is kept (`OpenState`): a file, a shader of the database that was not moved (through a `ShaderManager` that cannot insert), or nothing (`NothingOpen`). Every answer from the projects' queue arrives at one of these, which the screen destroys when the activity is destroyed; an answer that arrives later is handed to the one the next screen made, as 11.4 says. From the activity it asks what `DatabaseScreen` asks, and to forget what a run reported.

The list of all shaders, with what its rows and folders do, is `NavigationDrawer`; what holds it on the screen, its views, its way in and out, the keys and Back, is `PagePanel`, in the page of the open sheet. There is no drawer in project mode any more: where this document still says "the drawer", it means that list.

Which folder is the library is known in one place, `Projects.isLibrary(key)`: what the library keeps of a file, the ShaderToy conversion and the New sheet ask there instead of being handed the library's session to keep in step. It answers from the first opening of the library in the process, so a screen that is made again knows at once. The drawer alone is still told (`setLibrary`, `closeLibrary`), because for it this is a place to go to, not a question about a file.

The activity keeps what no world owns: the views, the editor, the frame round the code, the picture behind the code and what a run reports of it, the live wallpaper picker. Review keeps it so, no test: the activity names no class of either world besides the two screens where it makes one, and reads `project_mode` once.

The activity also hands the screen what the user asks for, without looking at what is open: a new shader, a copy, Delete (after the question), Set as wallpaper, the examples, Run, the code button, Add uniform, a quality, and what the editor and the engine report (typing paused, a frame drawn, what a run reported). What needs no world, the activity does on what the screen says is open (`open()`): Save, Share, Run this file, the unsaved mark, and which entries the menu offers.

## 12. The conflict bar

What happens to the file in the editor when another app changes it: a synced folder, a folder on the SD card, Termux, or a file manager. Decided on 2026-11-15 from UX 5, FILES 1.3 and D4/D6 of FILES, STYLE 6.12, and what the app did before the bar (no way to save a file in place once it changed elsewhere; the conflict was told as a message at every Save and every return to the app, and nothing offered Keep or Reload).

**When it is seen.** Storage is looked at when the app returns to the front (every file in memory or with unsaved text, FILES 1.4 "check") and when a save finds the file not as it left it. Nothing watches the provider while the app is in front, so a change made then is seen at the next save or the next return. A save runs at the latest when the app leaves the front, so in the common case (edit here, switch to Termux, edit there, come back) the text here was saved before the other app wrote, and the file just reloads.

**Where it is.** A solid bar under the toolbar, above the code, on `colorSurfaceContainerLow` with a hairline under it: `ic_sync_problem` in `se_warning`, one `BodyMedium` sentence in `colorOnSurface` that TalkBack reads when it appears, and text buttons at the end, stacked one under another, each at the end, when they do not fit side by side (the largest text size). It belongs to the file in the editor: it goes when another file is shown and comes back with the file. It is drawn from what the open project knows of the file, in one place, on every change the project announces; nothing about it is kept anywhere else, so a rotation or a process death shows it again exactly when the file is still in that state. The drawer covers it like the rest of the screen. The passes sheet lies over the code only, never over the toolbar or the bar: in portrait it is at most 70 % of the screen and never reaches above the code's top; in landscape the side sheet starts at the code's top, measured in the layout the sheet is in; both follow the bar when it comes or goes while the sheet is open. A pass shown full size changes the toolbar's chip and second line, not the bar. No dialog: a dialog would stop the user from reading their own text or the other app's before deciding.

| State of the file in the editor | The bar says | Buttons |
| --- | --- | --- |
| Changed outside, no unsaved text here | nothing: the stored text is taken as one step Undo can take back (UX 5, "Reload clean files automatically") | – |
| Changed outside, unsaved text here | `The stored %s was changed; it has unsaved text here` | Reload from file · Keep my edits · Save a copy |
| Deleted outside (or renamed: the app sees the old name gone), or here while it was typed in, unsaved text here | `%s was deleted and has unsaved text here` | Keep my edits · Save a copy |
| Deleted outside, no unsaved text here | `%s was deleted` (FILES D6: the text stays shown, it is not built) | Save |
| Cannot be read anymore (no permission, provider gone, now not text or over 16 MiB), no unsaved text | `ShaderEditor cannot read %s anymore` | – |
| Cannot be read anymore (the same reasons), unsaved text here | `ShaderEditor cannot read %s anymore; its unsaved text is kept here` | Save a copy. No Reload, since there is no text to take, and no Keep: nothing consents to writing over a picture or a file the app cannot read |
| Its unsaved text could not be read when the file was opened, and the journal is damaged (the file shows its stored text, and Save is refused for it) | `ShaderEditor could not read the unsaved text of %s; the text shown is the file's` | Discard, which asks first (`Discard the unsaved text of %s?`, Cancel · Discard): only a yes gives up the damaged journal (FILES R12). Typing does not: the journal is put aside before the text typed is kept under its name, and nothing writes over it (FILES 1.5) |
| The same, but the device only had no memory to read a journal that may be whole | the same sentence | Try again: the file is opened once more, with the unsaved text when it could be read now. Never Discard. When the user types instead, the journal is put aside as it is, and Undo leads to its text once the file is opened again and it can be read |

Of two that hold at once, the first row in this order is shown: the journal that could not be read, what cannot be read anymore, then the rest. No other state of a file's storage is left without a row. Text that Reload from file replaced has no row: after a process death the file is as stored, or as typed since, and Undo leads back to the text (FILES R12b).

A number being tuned (the tuning bar) is text that is being changed: before any button of this bar acts, and before a save, the session ends as Done ends it and the number is written, as one Undo step, through the document like typing. Only the save after a pause in typing does not end it: it is left out while tuning. So it is part of what Reload replaces and Undo brings back, and of what Save writes; no session outlives a text it was begun on.

What each button does, and what it does to the journal and to Undo:

- **Reload from file** takes the stored text, as the bar showed it (if the file changed again since, nothing happens and the bar stays, now for the newer text). The text it replaces is written to the journal first, also what was typed a moment ago, and the reload takes the stored text only if the journal holds exactly that and could be put aside; otherwise nothing changes and a message says why. The replacement is one step: Undo brings the unsaved text back, as unsaved text on the new file. The replaced text is kept beside the journal for as long as Undo or Redo lead to it (FILES R12a), and what is typed after the reload is journaled like any text, whatever its size and whether or not a history can be written; so a process death at any moment gives back the newest text typed and, by Undo, the text the reload replaced. For two texts of more than four million characters together, the document's own history keeps the step only until the next edit, and the replaced text goes with it. Saved afterwards like any file.
- **Keep my edits** overwrites the file as the bar showed it, at once (FILES D4). Where that write fails, the journal's header keeps the consent, also over a restart, for the next save. If the file changed again meanwhile, nothing is written and the bar comes back. A deleted file is created again. Undo is untouched; no earlier state of the text counts as saved any more.
- **Save a copy** saves a copy into the library: the shader that runs, what it reads, and the file in the editor, each with its unsaved text, and shows the copy (UX 5). The copy is of the moment Save a copy was tapped; what is typed after it stays where it is. Once the copy is shown, and not before, a file whose unsaved text went into it takes the stored text where there is one, so after it the folder holds the other app's text and the library holds the user's; a deleted file keeps its unsaved text and its bar. Both are kept; nothing is merged. A shader somebody else made is copied whole into a folder of its own named as the shader ("Low tide 2" when the name is taken), as Save a copy does while choosing: every file of its ZIP at its own path, its licence and notices with it, each with its unsaved text, and the copy opens where the file in the editor was. An example, edited or not, is copied the same way: what runs, what it reads by its text as it is now, run or not (`OpenProject.Moment`), and the file in the editor, at their paths and with their unsaved text, in a folder of its own named as the example, so its lib/ is its own and no file of the library is used. The sheet's Save a copy of the one open is this copy; of one that is not open it is its ZIP as it came, and of an example what it reads, at its paths. A copy is shown, and what went wrong told, on the screen that asked only; where that is gone, the editor keeps its unsaved text. No line is changed, so it shares nothing with the library and runs as it did. Beside it `ABOUT.txt` (`ABOUT 2.txt` where the shader has a file or folder of that name) says its name, who made it, the licence as its entry names it (nothing where it names none, or where the list's entry is of another version) and where it came from. While a copy is made, another is not, and that is said. It is put together in the app's own storage and comes into the library with one rename once whole, so a copy cut off midway leaves nothing in the library, and the next copy clears what it left; nothing of the library is written over or deleted.
- **Save** (deleted, no unsaved text) writes the text shown, creating the file again (FILES D6), and says so: `%s was not in its folder anymore and was saved again`. The same as Ctrl+S. It writes no other file that was deleted or renamed outside (FILES 1.4, "What a Save writes").

Ctrl+S while the bar shows: refused for that file, with the message `%1$s was not saved: %2$s`, as before; the bar says what can be done. The menu also offers Save a copy while unsaved text cannot be saved where it is. An explicit Save also looks at the file in the editor first when it has no unsaved text (FILES 1.4), so that one is found deleted or changed also while the app was in front: deleted, it is written again and the message names it; changed, it takes the stored text and the message says it was read again. Other files without unsaved text are not looked at and never written. Save says "Shader saved" (or, when it wrote several files, "3 files saved") only when every write was made and nothing else happened.

**Files not in the editor.** Their conflicts are kept and resolved when the file is shown. On return to the app, one message names them all at once, `The stored file was changed, and there is unsaved text here: a.glsl, lib/noise.glsl`, instead of one message per file of which only the last could be read. A Save that is refused for them says so in its message, as before. In the drawer their rows, and the rows of the folders they are in, carry the "changed outside" mark of 6.1 (`ic_sync_problem` in `se_warning`, 16 dp, after the unsaved dot, spoken "changed"). Unsaved text whose file another app deleted or renamed, also with the folder it was in, is listed at the root of its folder, first, in a section `Not in this folder`, each file by its path from the root with its marks; a tap opens it with its bar. So is text that Reload from file replaced, when the process ended and the file was deleted before it was opened again: with no stored text to undo from, it is the file's unsaved text again. So is unsaved text whose storage cannot be asked at all: a provider that is gone, a permission that was taken back, a folder opened through the picker that was renamed outside. The list comes from what the project last found of each file, not from a listing, so it needs none: it holds where a folder on the way is gone and where the root cannot be listed, and the text opens from its journal. Before this, such text was reachable from nowhere once another file was shown. Auto-save (on switching files, on leaving the app) and Save on run (on Run) skip files in conflict without a message: the bar and the mark say it; before, every switch repeated one message per file.

## 13. Git

Decided 2026-12-23. The app is an editor in which one uses Git as it is; nothing is made in the user's name that shows as something else.

- **Android 8 on, debug builds only.** The app stays on 6, without any entry there. The store build has no network and no Git until that is decided for it and Community alike.
- **A folder is a repository when it holds `.git`.** No list, no database, no second state. Only in the app's own storage: folders opened from elsewhere keep their own client. Files are what they are elsewhere; a dot name is not listed, exported or searched.
- **JGit as designed.** Network on threads of its own; what reads or writes the folders runs on the projects' one queue (FILES R2), then the project looks again, so open files follow section 12.
- **Clone** (Open menu) takes a repository over HTTPS or SSH and makes a folder at the top of the library. It is made in a hidden folder and renamed when whole: cancelled, failed or ended, nothing is left that shows. The files a clone wrote have no time, as they are nobody's work: Recent does not show them before what was worked on, All shaders lists them under No date, until one is changed.
- **The address decides how one signs in** (2026-12-26): `https://` with a token, asked once per host and only when the host wants it (private clone, first Pull, first Push), `git@` with this phone's key.
- **Signing in over HTTPS.** GitHub takes a token alone, any other host a name and a password or token; where the app knows the host's page for making one, a button opens it filled in (GitHub 366 days, `contents=write`; GitLab; Codeberg without), and "Use an SSH key instead" is one line below. It is kept only once the host has taken it, for the host (scheme, name and port), encrypted with a key of Android's key store in `noBackupFilesDir`; where the key store has lost the key it is asked again. It goes to that host only: a request that is sent on to another one carries no sign-in, and no config turns off the check of certificates. What was typed for one host stays with it when the address changes. A name or token inside a typed or pasted address, or left in a remote's address, is taken out before anything is written or shown, and signs in as if typed; one found in a config moves to the store, where none is kept for that host. Wrong, expired, may not write, not for this repository: each says so and what to change. A refused push says both, may not write and was not given the repository: a token for chosen repositories does not know one made later.
- **Settings, Git sign-ins** (debug builds, Android 8 and later) lists what the device keeps and removes each: tokens and passwords (Sign out, asked first; it stays valid at the host), the SSH keys (Delete, asked first) and the SSH hosts that were trusted (Forget, as when a server has a new key; the next connection asks again).
- **Over SSH** a private repository is cloned and pulled with this phone's key for it (`git@…` as the address, or the line in the sign-in): one key per repository, whatever way its address is written (at GitHub without case and user, elsewhere the user belongs to it), made in Android's key store, which never gives the private half out; it goes with the app. Its page shows the key, copies it and opens where it is added, before the clone and again whenever the host does not know it or has no repository for it. What was typed outlives the process, as Android may end it behind the browser.
- **The host's key**: GitHub's comes with the app; any other host's fingerprint is compared once. A name in another script is shown as `xn--…`, so that none looks like another. A host that shows another key is stopped; where its server does have a new one, Settings, Git sign-ins forgets the host, and it is compared again.
- **Line under the path**, on every level of a repository: where it came from (`github.com/anna/sky`), or "Git repository" without a remote. Tiles above carry no mark.
- **What is to be done there** (2026-12-23, the line under the path): `Commit 2 files` at the end of that line, under it where both do not fit side by side; where nothing is changed and commits wait that no branch of the remote has, `Push` in the same place, spoken with their number. That place is kept from the start, as wide for every count, so the list does not move when one comes. Only of the repository one is in: tiles above are not read for it.
- **Commit** (that button, ⋮ inside, **GitHub** while the folder is chosen) lists what differs from the last commit: changed, new, deleted, and renamed where the content is the same. All of it is ticked, and what is unticked stays as it is. Judged by the files alone, as Pull does: what a PC's `git add` left counts for nothing. Ignored files, another repository inside and what a save cut short left are not listed. A file with unsaved text says `not saved` and offers Save, for that file alone; without it the file goes in as last saved, or not at all where nothing else of it changed. A deleted one with unsaved text says `deleted, not saved` and is not ticked by itself.
- **A commit is what was looked at.** A file that is not as listed any more is not committed, and neither is the rest: the list comes again and says so. The branch moves in one step, the last, so a commit that fails or is cut off is none. While a merge is open nothing is committed; a Pull cut short is finished first, as its files would look changed here.
- **Message and author.** The message is kept in the repository's `.git` until it is committed, so it outlives the sheet and the app and moves with the folder. Name and e-mail are asked once for all repositories, kept in Git's own config of the app, and never taken from the phone's accounts.
- **What changed** (2026-12-26). A row of Commit, beside its box, opens the file's lines, all of them, those removed and added marked by `-` and `+` as well as by colour, and said so to a screen reader, from just above the first change. A file with unsaved text is saved first, so what shows is what is there; one deleted elsewhere does not open, as saving would bring it back. No text, over 8 MB or a link: a sentence instead of lines. Only the line ends or the last line break differ: a sentence says so.
- **Discard changes** (there) takes the one file back to the last commit: a new one goes, a deleted or renamed one comes back. The message with Undo keeps what went on the phone until it is gone, also over a turn and an ended process. Nothing is done where the file is not as shown any more, and Undo leaves a file alone that was changed since. Git's index stays as it was. Offered not without a commit, with a merge open or a file unmerged, for a link, or where a folder stands in the way.
- **Commits** (⋮ inside, **GitHub** while the folder is chosen). The branch's commits, newest first, read as the list comes to them, each with author, day and `not pushed` where no remote branch has it. A commit opens the files it changed, against its first parent, and a file the same view as in Commit, without Discard. A shallow clone says where its history ends. The head of these pages cuts no word: a long path or commit title scrolls in it, within two lines for title and second line each, or with larger letters within two fifths of the screen.
- **Pull** (⋮ inside, **GitHub** while the folder is chosen) fast-forwards where the phone has no commits of its own, and else merges, as `git pull --no-rebase`: where a file it would change is changed here, or is one Git does not track, ignored or not, nothing is touched and the files are named; a file deleted here and changed there comes back, and a Pull cut short is finished by the next; Git's index is only its cache, made HEAD's again at each Pull, and while a merge is open nothing is pulled, and the message leads to it. Unsaved text is not on disk, so a pulled file that has some gets the bar of section 12.
- **Push** (that button, ⋮ inside, **GitHub** while the folder is chosen) sends the branch to the one it follows, signing in as the address says, and never by force. A repository that already has Git's own `pushurl` keeps it; choosing the key for a Push of one cloned over HTTPS sets it once the host has taken the key, so it is still fetched without a key. A host that does not know the key, or says that it may only read, leads to the key page, which says that it needs write access; any other refusal is told in the host's words. Where the remote has commits that are not here nothing is sent: the message offers Pull where the phone has none of its own, and else says that both have new ones and offers `Pull and push`, which merges first and pushes where nothing is left to decide. A commit asks nothing about it. Broken off in the middle, the next Push finds out what arrived.
- **Merge** (from Pull, or `Continue merge` in the place of `Commit 2 files`). What Git can join it joins without a question: a commit with both sides as parents, then the fast-forward of Pull. Else the merge is open and its sheet lists the files both sides changed. Text is decided in the code (next point); any other file is taken whole, as it is on this phone or there, and one deleted on a side is kept or deleted. A choice can be changed until the commit. Text has Git's marks in it until then, and counts as decided once they are gone, by a choice or by hand. Where a file is neither as a side has it nor as the merge wrote it, a choice asks before it overwrites that, and offers `Leave it as it is` where no marks are left: so one's own picture or text is taken. `Commit` needs every file decided, asks for name and e-mail where none are known (so what Git can join waits in the sheet then, too), and `Commit and push` pushes too; `Abort merge` puts the merge's own files back.
- **Community entry** (2026-12-24, ⋮ inside, **GitHub** while the folder is chosen, where the remote is at github.com): `New Community entry on GitHub` opens the list's new issue, filled in as its template has it; `My Community entry on GitHub`, where the stored list has a shader of the repository, opens the list's issue search for it, as the list does not say which issue. The person sends and edits there; the app sends nothing. Where something is not pushed or not saved, one sentence says so first and OK goes on.
- **Conflicts are decided in the code** (2026-12-23). The sheet says how many a file has and opens it; no `Commit` is there while one has any. In the code Git's marks show as bands that say whose lines follow, `This phone` or the host, on a colour for each side; the caret's line shows the mark itself, which can be edited like any text. The bar under the code names the conflict the caret is in and has `This phone`, the host and a third button: `Combine`, one text with both, where the changes of the sides do not touch word by word, else `Both`, one under the other; it says `Both` until that is known and does not change under a finger. The words each side changed against the file before both are underlined, none where a side is all new. Behind the last one it saves and goes to the next file, then to the sheet. ⋮ decides the rest of the file at once or brings the file's conflicts back. Where marks are meant to be there, as in a text about Git, its `These marks belong to the text` settles the file as it stands: in Git's index, as `git add` does, so it holds without the app. From then on its marks are plain text, for the picture and for `Commit` too, until the conflicts are brought back. A conflict that ends with the commit being merged is never text: the entry comes once none is left, and one that Undo brings back into a settled file is open again. A merge begun by Git on a PC names a branch there, which tells nothing. **The text with its marks is the only state**: a decision is an ordinary edit and one step of Undo, a merge ended at any point goes on from the file, here or on a PC. Undo ends at what a pull with conflicts wrote, and again where the merge is committed or aborted: a step over that would drop the other side, or bring marks back, without a word (`OpenProject.forgetHistory`). Only a whole conflict has a band; a mark without its others, or around another conflict, is plain text, holds the commit until it is gone or settled, and the bar leads to its line.
- **What runs while conflicts are open** is this phone's side, and its band says `in the picture`: the other side's lines are blank to the build, so every line keeps its number and typing elsewhere goes on compiling. So is a wallpaper that is made of the file as it is saved.
- **Line ends of a save** are what most lines of the file have. Git's marks do not count, and in a conflict only this phone's lines do, so the file keeps this phone's ends also where the other side's lines are taken. A byte order mark goes with a save, as it always did.
- **A merge, too, is what was looked at.** The sheet knows what each file held when it looked. One that changed since is neither overwritten nor committed: the sheet looks again and says so. A file that Git merged and somebody changed is listed as `changed`; any file of the merge that is gone, or has another name now, as `deleted`, and so it goes into the commit; its new name waits for the next one.
- **The state of a merge is Git's alone** (`MERGE_HEAD`, `MERGE_MSG`, the index), so Git on a PC can go on with it or abort it, and the app with one begun there. One small file of the app's beside it (`MERGE_TYPED`) names what somebody typed in before a merge cut off had written it: that stays to be decided. A file that is changed and not committed, or has unsaved text, is never lost: a merge that would change it does not begin, and names it; neither it nor an abort touches any other file. A process that ends at any step leaves either nothing begun or `Continue merge`. While it is open Commit leads to the sheet, and Pull and Push are refused. A Pull goes on without the screen that began it, and the next screen shows how it ended, an open merge by its sheet. What cannot be merged here (a file on one side and a folder on the other, a submodule both moved) and a file that stands where the merge needs a folder are named, with what helps.

## Decisions of 2026-11-12

The owner took every open decision as recommended (option a in each):

| # | Decision | Taken |
| --- | --- | --- |
| D1 | What a tap on a file does to what runs | Runs it, unless the running shader already uses it or it has no `main` |
| D2 | What entering a folder does | Shows it, with the shader that ran there last as the first row; nothing starts running by entering |
| D3 | Where the frame rate goes | Into the quality control; the toolbar's second line names what runs and the folder |
| D4 | A faster way back to the previous file | The files of the shader in a row while reading, and one key for the file before while typing (EDITOR, "The files of the shader"; decided 2026-12-23). It replaces the key "‹ main.frag" that only Open left. Android's Back never changes the file here (principle 9; after a link in a Markdown page it shows the page again) |
| D5 | What Back does | Closes what is on top, then shows the Markdown page a followed link came from, where it was read, page by page; then leaves the app |
| D6 | Where Examples is reached | A folder at the top of the drawer, plus the menu entry as a shortcut |
| D7 | Wide screens | The drawer stays open from 840 dp |
| D8 | Library rows | A list with a 40 dp picture, name and date |
| D9 | File names in the library after migration | As the files are named, for example `Plasma.frag` |

D1, D2 and D3 change sentences of UX.md; UX.md is to be edited accordingly before the first screen is built. The mock-ups this document refers to are not part of the repository.

## Decisions of 2026-12-20

- The drawer shows one folder with its whole path on top (design A, the owner's choice). Search and ⋮ sit in the bar beside New and Open; where the four do not fit side by side, New and Open stand one under the other and the two buttons stay at the end.
- One file browser on every level, for one's own shaders, examples, other people's and folders from elsewhere: one mental model, never a special browser for one of them. "When you don't know where you are (as in file path) in the browser, the browser has failed", so the path is always on top.
- Examples and other people's shaders lie in **Explore**, in two places built alike, Examples and Community (2026-12-23, "A, zwei Orte"; it replaces "one folder" of this day). Still no list of authors to search through. It replaces D6's Examples folder.
- A level shows pictures (6.1; the list beside it went on 2026-12-24); it replaces D8. Folders people make to organize stay folders, and show what they hold.
- One's own shaders and explored ones are equal: the same way to show, to swap with the code, to step to the next and to leave. A difference only where the thing has one (read-only).
- The running picture belongs to the shader. It is never made smaller for something of ours, and no touch on it makes anything of ours appear, move or act: a shader may react to any tap. The picture alone is one tap away, and Back leads to the code again (2026-12-24; before, one tap each way at the same place). Frame rate, errors and actions stay reachable.
- No pair of arrows in the bar for the next shader: they look like undo and redo. The row behind the name, its place until then, went on 2026-12-24 for Last opened in the sheet (6.1).
- A shader opens with its code, on the very first start as the picture (since 2026-12-24 in Full screen with its bar; before, as the eye stood).
- No Run button on rows: it puts too many buttons on every row (2026-12-06). How a folder is run from outside is undecided.

## Decisions of 2026-12-23: libraries

- A folder `glow` that holds `glow.glsl` directly is a library. The line under its name says "Library" instead of what it holds; no file is opened for it. A folder of another name can still be added as a library, it only lacks the word (the owner's choice, "das Wort Library").
- Every library has the package sign: in Add to shader, in New, and in the drawer as a folder's icon or, in a list row, as the mark on its pictures (other folders drawn from their files' pictures have no mark). No sign is added to a grid tile's picture. The words say who made a library.
- In a copy of a library of one's own (`Sunset/lib/glow`), where a folder's README would say its first words, the list begins with "Copied from my library glow" and **Compare with my library**, in landscape too. The sheet that opens offers both ways, the one changed later chosen, then what one's files use, the broken calls first, then the files that change, and **Keep the old files too**, ticked. In a copy of a library of the community the list begins with "by mira · version 3" and **Look for an update** instead, where the folder can be changed.
- Search says where things are: a found library folder has the package, and its line stays the path. A library with a main.frag is found as that shader, as every such folder is.
- Explore has the compass in the menu. The book stands only for what is official (the Examples place); releases, which have no Explore, keep it on Examples.

## Decisions of 2026-12-24: a project is one picture

- A project is a shader, a file or a folder (owner, the frame's draft). Before, a tap on a folder with a main shader went in, and running it took a second tap on the right one of its files; now the tap runs it. The other pictures of its files went from its tile, as they made it look like a folder.
- Its files, all of them, are in the row over the code, with "+" for a new one at the end: so no file is further away than before, README, pictures and what lies in its folders included. The drawer opens where the project's picture stands, whichever of its files is in the editor.
- The manifests of the library's folders are read with the walk, not when a tile is seen: how many shaders there are and All shaders depend on them.
- Every folder is a picture, so none changes its place or form when a shader in it runs.
- Folders and shaders are one list from A to Z, without headings (owner, the frame's draft): a project and a shader look the same, so where one stands must not depend on which it is. What was changed last is not lost: Last opened stands above.
- "Mine" has one form, pictures from A to Z: the list, the choice of order and a README's order went (owner). What was stored for them is no longer read; a README that names an order is shown as before. Explore keeps its choice of order, and Examples the order of their README. The folder chooser stays a list.

## Decisions of 2026-12-24: fewer things

Anton: "Vielleicht gibt es noch andere Stellen, die sich kombinieren und somit reduzieren und vereinfachen lassen". These change project mode only; the release's database mode keeps what it has.

- One setting **Run**: after 0.4 (the default), 0.5, 1, 1.5, 2, 3 or 5 s, or "Only with Run". It replaces Run mode and Update delay, which older builds stored: "on change" keeps its delay, the three other modes become "Only with Run". Running in an extra activity or a new task ran no file of a folder.
- **Save a copy** is the one name for a copy, also while choosing (it was Duplicate there), also for a folder that is one shader.
- There is no **New file here** for a folder: New inside the folder is the same.
- **Add to shader** is the one name (it was also Add input and Insert as texture). The long press on a picture or a shader no longer inserts it.
- No **Save** in the menu and no settings **Auto save** and **Save on run**: it always saves by itself (UX 5).
- No settings **Export tabs** and **Use tab key**: a text is shared as it is, and Tab types a tab (Escape, then Tab moves the focus).

## Decisions of 2026-12-25: the menu of a file

Anton's "Ja" to holding a file where one works, so that renaming another file takes 3 taps, not 5.

- In the row over the code, **holding any file** shows its menu; so does a tap on the open file, which has a small arrow for it. A finger that moves first scrolls the row. The Menu key of a keyboard shows that of the open file, and a screen reader has the entries as actions of each file.
- The entries, words and signs are choose's: **Run this file** (only for one that offers it, SPEC 2.1, and does not run), **Rename**, **Save a copy** (beside the file), **Move…**, and apart from them **Delete**. Where nothing can be changed, as with an example or a shader of somebody else, there is only **Save a copy**, of the whole shader.
- **A shader of one file has no row:** holding its name in the bar shows the same menu, with **New file here**: a shader made at once beside it under a free name, open, with **Rename** offered in the message. A project keeps its "+". A lone file while nothing runs, such as a `.glsl` opened by itself, has neither.
- A hold opens a menu for one file here, while in the lists it marks many: the row has no choosing.
- **Delete of one file asks nothing** only where it is known that Undo brings it back, that nobody reads it and that it is not the wallpaper: it goes, and the message offers Undo. Who reads a file is what a line names, the pass a `.vert` stands beside, and a manifest whose entry it is. Where a file, folder or manifest cannot be read, or a `#pragma se` line has a command or key this version does not know, nobody can tell, and the question comes and names it. A file that is read and is no text reads nothing. A folder, several and the manifest are asked about as before. Where that is not known within half a second, the question comes and is told the answer there; a second Delete, a rename or a move in that time settles the first one so, and a closed project or screen ends it.
- The ten seconds of an Undo run while the screen can be seen: left and come back to, the message is there again.
