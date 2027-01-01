# File lifecycle: who keeps a project file's truth

status: proposal, for the owner to decide (section 8)
written: 2026-11-13, design sub-agent, on `integration/project-mode` at `f2da2e33`
answers: an independent review of the project core (verdict "rework") and the owner's questions on memory, undo, drafts and flash wear

How to read the evidence marks: **[code]** I read it in this checkout, **[doc]** quoted from documentation or source I fetched today, **[probe]** I ran it (throwaway, outside the repo), **[review]** the reviewer ran or traced it, **[memory]** from my memory and not checked, **[judgement]** my assessment.

## 0. The answer in short

1. **One owner.** A main-thread `FileRecord` per path owns the file's truth: the `Document` (if loaded), the storage revision the text was last equal to (`base`), what storage was last seen to hold (`seen`), and how far the journal has acknowledged. Nothing else stores a base, a conflict or a "drafted" flag. The worker does I/O and holds no truth; it gets immutable requests and returns immutable outcomes.
2. **One adoption rule.** A file has at most one storage operation in flight. Its result is adopted only by the record, only if it is the operation the record is waiting for, and it may replace text only if the document is still at the revision the request captured. Text and base are always assigned together, on main. This closes the review's findings 1 to 4 by construction, not by guards in each method.
3. **A self-contained journal per unsaved file**: a snapshot of the text plus appended change records, in app-private storage. Appended a few seconds after typing without a forced sync; synced when the app goes to the background. A journal exists exactly while the file has unsaved text. Recovery never needs the stored file, so it works when the file changed elsewhere, was deleted, or the folder is gone.
4. **Undo stays as it is in memory.** It already survives a save. I recommend persisting it in a separate small history file, written when a document leaves memory and when the app goes to the background, tied to the text by content hash and ignored on any mismatch (Neovim's undo-file idea, different trigger). It is a cache: deleting it loses nothing but undo.
5. **Memory is a byte budget**, not "modified plus five clean". The shown document always stays; everything else (text, history, per-line state) shares a budget of heap/8, between 8 and 32 MB, least recently used first out. Because journal and history file hold everything, a dropped document costs the user a reopen of some milliseconds and nothing else. Modified files may be dropped too.

What this does not change: `Text`, `Document`'s undo design, the store interface and its content-hash revisions, selected-file-only preparation. The review said to keep those; I agree after reading them.

## 1. The model

### 1.1 The parts and what they are relative to the owner

| Part | Is | Is not |
| --- | --- | --- |
| `FileRecord` (new, main thread) | THE owner of one path's truth: which text is current, what it is based on, what storage was seen to hold, whether it is protected | a doer of I/O |
| `Document` | the live text, selection and undo of a loaded file; the record holds it and is its only writer besides the editor view | the owner of "saved": it only knows a saved *state number* the record gives it |
| Store (`ProjectFiles`) | the user's files; a revision is the content hash of the bytes **[code]** | a place that remembers anything about the editor |
| Journal (new format, worker only) | the durable copy of unsaved text, one file per unsaved path, self-contained | a source of truth while the app runs: it follows the record, and is read only at open/recovery |
| History file (optional) | a cache of a document's undo steps, valid for exactly one text (hash) | needed for anything |
| Worker | one serial queue per process; runs every store and journal call | holder of bases, conflicts or drafts (today's `FileTexts.bases` and `EditingSession` are exactly that and are the cause of findings 1, 17, 18) |

### 1.2 What a record holds

```
path
document   Document or null            loaded or not
generation int                         counts the documents this record has had; a result for an earlier one is void
base       revision | ABSENT           storage content the text was last equal to (adopted, never merely read)
seen       SAME | CHANGED(r) | MISSING | UNAVAILABLE(reason)
                                       the latest observation of storage; a fact, not adopted
kept       boolean                     the user chose "Keep my edits" over base
unsaved    boolean                     document.isModified(), or for an unloaded file: a journal exists
journal    NONE | TEXT | UNREADABLE(reason, damaged) | SAVED
                                       what the journal file is, as the last write sent leaves it (1.5);
                                       beside it the counters of the writes sent and acknowledged
replaced   list of (number, state)     the texts reloads replaced that are kept beside the journal,
                                       each with the state of the document undo or redo find it at
op         the one operation in flight (LOAD, SAVE, CHECK) with its ticket, or null; others wait their turn
```

Everything the drawer and toolbar show is derived from these fields (section 6).

### 1.3 The states

| # | State | In fields |
| --- | --- | --- |
| S0 | Not loaded | no document, `unsaved` false. Costs nothing. |
| S1 | Clean at R | document, not modified, `base` = R, `seen` SAME |
| S2 | Modified on R | modified, `seen` SAME. Protected once `journal` = AT(current revision) |
| S3 | Modified, storage moved (conflict) | modified, `seen` CHANGED(R') or MISSING |
| S4 | Storage missing or unreadable | not modified, `seen` MISSING or UNAVAILABLE. The text is shown with a notice; a build treats the file as storage has it (absent), so there are no ghosts |
| S5 | Unloaded with unsaved text | no document, `unsaved` true (journal exists). Appears after a restart ("recovered") and after a modified document was dropped from memory. Becomes S2 or S3 on open |
| — | Read-only | not a state: a capability of the store (`offers`; the view over the database is such a store today **[code]**). The file is S1/S2 like any other; Save reports "read-only" and the journal keeps the text |
| — | Over the size limit | never gets a document: `open` answers TOO_LARGE before reading the bytes |
| — | Recovered, base present / changed / gone | S5 with `seen` SAME / CHANGED or MISSING / UNAVAILABLE, set by the check at open. Same states, no special case, because the journal does not need the base |

```
S0 not loaded ──open──► S1 clean at R ──edit──► S2 modified on R ──storage seen changed──► S3 conflict
      ▲                   │  ▲  ▲                 │  ▲                                       │  │
      └────── drop ───────┘  │  └─ save, undo ────┘  └──── Keep my edits (base := seen) ─────┘  │
                             └─────────────────── Reload from file (adopted) ───────────────────┘

S1 ──storage seen missing or unreadable──► S4
S2, S3 ──drop from memory, or the process ends──► S5 ──open──► S2 or S3
```

### 1.4 The transitions

Every decision is taken on the main thread. "Worker" means the request is executed there and the outcome comes back to main for adoption.

| Event | From | Triggered by | Result | Durable afterwards |
| --- | --- | --- | --- | --- |
| open | S0 | user (tap), main; worker reads the store with a byte bound | S1 with text and base assigned together; or a problem (missing, unavailable, too large, not text) | nothing new |
| open | S5 | user; worker reads journal (snapshot + replay) and checks the store revision | S2; S3 if the store is not at the journal's base; S1 if the store holds exactly the journal's text | nothing new |
| edit | S1, S2, S3 | user, main, synchronous in `Document` | S2 (or stays S3) | nothing yet; the record schedules a flush |
| flush | S2, S3 | record's timer: 2 s after the last change, at most 5 s after the first unflushed one; at once on file switch, save, run (choosing what runs, and every build) and background | same state, `journal` = AT(revision) on the worker's acknowledgement; FAILED(reason) otherwise, visible and retried | the text, in the journal: survives a process kill at once, a power loss after the next sync |
| undo back to the saved text | S2 | user | S1 | journal deleted after the next flush |
| save | S2; never S3, which must be resolved first; S4 with the file missing, explicit saves only, expecting no file, **and only for the file shown** (D6, and "What a Save writes" below) | user or auto-save, main captures (text, state, base); worker writes with `expected = base` | written at R2: S1 at R2, or S2 on R2 if typed meanwhile. Refused as changed: S3 with `seen` = what was found. Failed: unchanged, problem shown, Retry | the store holds the text; journal deleted (or re-based if typed meanwhile) |
| check (resume, Refresh) | every loaded or journaled file | lifecycle or user; worker reads revision, and bytes if changed | clean and changed and untouched since the request: S1 at R' (text replaced as one undoable step). Clean and missing/unreadable: S4. Modified and changed/missing: S3. Modified and storage holds exactly my text (our own save finished just before a crash, or someone wrote the same): S1 at that revision. Otherwise nothing | nothing changes on disk, except that a journal equal to storage is deleted |
| Reload from file | S3 | user, naming the revision the dialog showed | a check; adopted as for a clean file only if the document is untouched since the tap and storage is still what the dialog showed. Then S1 at R'; the user's text is the undo step before it | before adoption: the journal holds the text as it was at the tap and is put aside, synced, beside the journal (1.5, R12a). The file has no journal afterwards; what is typed next is a journal like any other |
| Keep my edits | S3 | user, naming the revision the dialog showed; main, immediate | S2 on R' with `kept`: base := seen. Ignored if `seen` has moved since the dialog was drawn (the dialog redraws) | base and `kept` written into the journal header |
| drop from memory | S1, or S2 with journal acknowledged; not shown, no op in flight | byte budget, main | S0 or S5 | history file (if adopted, section 3) |
| rename, delete through the app | any | user; an operation like the others (one at a time per file); delete of a file with unsaved text asks first | the record, its journal (rewritten under the new path) and its history file move together, or go together | the store change and the journal change, in one worker task |
| background (`onStop`) | all | lifecycle | flush everything, then sync journals and history files; `onStop` waits for this, bounded at a few hundred ms, because the process may be killed afterwards without notice | everything typed |
| close project | all | user/lifecycle | flush with sync; pending results are dropped on arrival | as background |

**What a Save writes.** One rule, for the saves the app makes by itself, Ctrl+S and the bar's Save alike (UX 5 says when):

1. **A save writes what has unsaved text**, each file expecting the revision its text is based on. A file in conflict is skipped and named; one the user chose to keep is written at once.
2. **A file without unsaved text is never written, with one exception: the file shown, on an explicit save.** That file is looked at in storage first. When it is gone, it is written again, expecting no file, and the save says so by name (`main.frag was not in its folder anymore and was saved again`): this is D6, and it is the only way a save creates a file the user did not just edit. When it changed, its document takes the stored text as one undo step and the save says that it was read again. When it cannot be read, the save fails for it with that reason.
3. **Every other file without unsaved text is left as storage has it.** A save does not look at it and never writes it: a file another app deleted stays deleted, a file or folder another app renamed is not made again under its old name beside the new one, and no folder is created by a save except on the way to a file from 1 or 2.
4. **A document without unsaved text whose file was seen to be gone is no file of the folder anymore.** It is shown no row (a listing is what storage has), it is not built (what runs is made of storage, so a pass that reads it gets the ordinary missing-file error, and the running shader is found again by the rule of what runs), and once it is not the file shown it leaves memory, whatever the budget. While it is shown it stays, with its text, its undo and the bar that offers Save (D6). Unsaved text of a file that is gone is another matter: it stays in its journal, in conflict, and is listed (NAVIGATION 12).
5. **What a save does with a file is decided when that save can start, not when it was asked for.** A save waits for whatever else works on the file (a look at storage, a reload, a rename), and takes rules 1 to 4 from what the file is at that moment. A save that was asked for while the file had unsaved text writes nothing when the text was undone meanwhile, and a file found gone meanwhile is not made again by it. The revision a write expects is the one the text is based on; "no file there" is expected only by the write that rule 2 allows, said by the caller, never concluded from how the file looks.
6. **"Shader saved" (or "3 files saved") is said only when every write was made and nothing else happened.** Otherwise the message names each file with what became of it: not saved and why, saved again, or read again. When the save wrote more than one file (rule 1) the notice says how many: `3 files saved`; one file, `Shader saved`. Auto-save says nothing either way.

Before this rule an explicit save wrote back every document in memory that was found missing, with the folders on the way, and reported it as saved.

Three properties to keep in the head:

- **Text and base move together, on main, in one method.** A read that is not adopted changes nothing.
- **The journal follows the record.** It is created by the first flush after an edit and deleted only on main's command, after the record became clean: by an adopted save of exactly its text, an adopted reload, or undo. No transition deletes it first and reads afterwards. The worker never decides anything about a journal.
- **`seen` is only ever an observation.** It becomes `base` in exactly two ways: the text is adopted with it (reload, clean refresh, save), or the user says "keep my edits over this revision".
- **One meaning of "the file holds this text".** A file holds a text when opening the file gives exactly that text, character for character. Every place that says saved uses this: a save, a check that compares unsaved text with storage, and the comparison of a journal with storage when a project opens or is refreshed, for files in memory and not. It is not "writing the text gives these bytes": writing is many to one (a surrogate without its pair is written as `?`). So unsaved text is found saved exactly when a fresh open would show it, whatever the line ends or byte order mark of the file. And a text no file can hold (half of a surrogate pair, a NUL, a byte order mark as first character) is not saved at all: Save fails for that file with the line and position of the character, nothing is written, and the journal keeps the text exactly. Nothing is ever reported as saved while the stored text differs.
- **Every read of storage is an observation, and conflict is not stored.** What a check, a reload or a refused save found, and the revision it read, are kept even when the text read is not taken (the user typed meanwhile, the dialog's revision is stale). A file is in conflict exactly while it has unsaved text and what was last seen is not its base; so the conflict and its revision follow every later observation, for files in memory and for journaled ones alike, and a refresh checks all of them. Unsaved text that storage is seen to hold exactly is saved at that revision, by the same adoption as a save of that text.

### 1.5 The journal of a file, as one value

What `FileRecord` knows of the journal file of its path is one value, and only `FileRecord` changes it: every change is a method there, called on main. The worker decides nothing. The value says what the file **is to be as of the last write sent**; the counters beside it (`writes`, `acked`, the write the journal continues from, the document revision last sent) tell whether the worker said so too, which is `settled`.

| Value | The journal file | The file counts as | Seen as |
| --- | --- | --- | --- |
| `NONE` | there is none | saved, or not opened | nothing |
| `TEXT` | holds the unsaved text, with the base and the consent in its header | unsaved | the unsaved dot; a conflict when storage is not at the base |
| `UNREADABLE(reason, damaged)` | is there and could not be read; nothing writes over it, and only the user removes it. Text typed into the stored text puts it aside first | unsaved; the document shows the stored text | the bar "could not read the unsaved text". `damaged` says that reading it again finds the same; without it the device had no memory for a journal that may be whole, and it is only ever read again |
| `SAVED` | holds text that storage holds too, of a file not in memory; it goes by the next write | saved | nothing |

Text a reload replaced is **not** a value of the journal. It is kept beside it, one file per reload (`<name>.<number>.replaced`, the journal file as it was, renamed), and the record holds the list of those its document's history leads to. So the two never share a file or a header: a file can have unsaved text in its journal and texts reloads replaced beside it, and no write of one waits for, or is refused because of, the other. **Merge** (NAVIGATION 12) puts nothing aside: the marked text, its new base and the merge's name go into the journal in one write, and what earlier reloads put aside goes, as Undo ends there. The name (the stored version merged with) is kept with the text and with its history, in the headers of the journal and of texts put aside and in the history file; a history or a text put aside that has another name than the text, or none, is not taken.

**The text last read or written** (2026-12-29) is what Merge tells the two sides apart by. The record names it by its revision, `read`: unlike the base it stays when Keep my edits consents to a version nobody merged. In memory it is the shared `Text` of the document. On the device it is one file per revision beside the history file (`<name>.<revision>.read`), written once, on the first journal of unsaved text, and gone once the text is saved and no Undo leads to it. It carries path and revision and is ignored on any mismatch; without it Merge asks about every difference. The journal's header names `read` and whether the text stands before the last merge. What holds on the other side of the merge is kept with the history: written again whenever it changes, without a base while a save of that side is on its way (whoever is led there after a kill is asked, unless the file has that text), and let go once no Undo or Redo leads there.

A merge parts the history into two sides, each with its own base, merge and `read`. Undo and Redo over it swap them, change by change, so also within a batch and while a save is under way.

**Cost:** one more copy of each file with unsaved text, two where a merge can be undone; for a file of 3 MB that is 3 or 6 MB on the device, for one of 5 MB nothing there and one shared text in memory. They share the 32 MB of the history files, the oldest going first. A text above four million characters is not kept on the device: the undo history ends there too, and it would be written anew for each save. While it stays in memory, Merge still has it.

Every transition, with what must be durable **before** it happens and what the user sees until then:

| Transition | From → to | Durable before it | Until then |
| --- | --- | --- | --- |
| first flush after typing (timer, file switch, save, run, background) | `NONE` or `UNREADABLE` → `TEXT` | nothing: the value moves when the write is sent, `settled` when the worker acknowledged it | "not protected" is told when the write failed; the document stays in memory and the next flush writes the whole text again |
| later flushes | `TEXT` → `TEXT` | the same; an append continues the write named, anything else is a whole snapshot | the same |
| undo back to the saved text, or a save or check that found storage holding the text (document in memory) | `TEXT` → `NONE` | storage holds the text (the save answered, or the check compared) | the removal is a write like any other; when it fails the value is `TEXT` again and the next flush removes it |
| the same for a file not in memory | `TEXT` → `SAVED` → `NONE` | storage holds the journal's text, compared on the worker | the file is not unsaved anymore from `SAVED` on; a removal that fails makes it `TEXT` again, and the next opening compares again |
| the journal cannot be read at open or at a save | any → `UNREADABLE` | nothing is written | the bar, with **Discard** when damaged and **Try again** when not |
| Discard, confirmed | `UNREADABLE(damaged)` → `NONE` | the worker read it once more and it is still damaged | the bar stays |
| typing where the journal could not be read | `UNREADABLE` → `TEXT` | the journal that could not be read is renamed aside, as it is, before the text typed is written under its name | it is kept like a text a reload replaced: when the file is opened again and it can be read, undo leads to it. When it cannot be put aside the write fails and "not protected" is told; nothing is written over it |
| **Reload from file** | `TEXT` → `NONE`, and one more entry in `replaced` | the journal holds the text of the document **as it is at the tap** (it is flushed first, ahead of the reload on the queue), is synced, and is renamed aside; the worker does that only if the journal is at exactly that write, in the same task that read the stored text, before main is told | the document keeps its text. If the journal could not hold the text first, or could not be put aside, nothing is replaced and the message says "its unsaved text cannot be kept first" |
| a reload that main does not take (typed since the tap, the file changed again, closed) | `TEXT` stays | — | the worker puts the journal back: renamed back, or dropped when a newer journal was written meanwhile. A death in between leaves the file as stored with undo to the text, which is what the tap asked for |
| undo or redo cannot lead to a replaced text anymore (typed after undoing past it, or the history dropped the step) | entry leaves `replaced` | — | checked at each flush, not per key; the file beside the journal is removed |
| delete through the app, with consent | any → `NONE`, `replaced` empty | storage deleted the file; journals, histories and replaced texts go in the same worker task | — |
| typing after a deletion through the app was asked for | → `NONE`, base none | — | the text is unsaved text of no file, in conflict as that of a file deleted outside: no save creates the file by itself, **Keep my edits** does, and Undo of the deletion finds the name free |

What follows from it, and is tested as such (section 7): **no state exists in which typing is not journaled.** A flush of a modified document always sends its text, whatever a reload replaced before; it is refused only while a deletion the user consented to is under way, for exactly the text that goes with it.

**The files, and the one rule for them.** A journal and a text a reload replaced are each one file in the session's private folder, and for many of them it is the only copy of something the user typed. So one rule holds for every operation on such a file, and three methods of `Journal` are the only places where one is removed, renamed or written over (`delete`, `move`, `replace`):

> Nothing is deleted because an operation failed. A file goes only when (1) its successor is written, made durable and read back whole; or (2) the user asked: a confirmed Discard, or deleting the file itself; or (3) its file has no unsaved text, so storage holds what the file has; or (4) neither undo nor redo of its document lead to it. A file that cannot be read **now** is kept as it is, told as "cannot be read now" and read again later; only bytes that were read and are wrong are told as damaged, and those stay too until the user gives them up. A read that gave fewer bytes than the file has is no read: nothing is concluded from the bytes that did not come. No file is ever cut. No rename lands on a file that is there. A journal is written over only by a later state of the same text; and a note of a rename or a deletion touches only the files it names, each only while it is the one that was named.

The methods reach the files through one interface, `Disk` (read, list, write, sync, rename, delete: there is no operation that cuts a file), and so does everything else that writes or deletes in a session's folder: the undo histories and `ProjectSessions`, which keeps what a session remembers and forgets a session that left Recent. A test reads the compiled classes of the package and fails when a class that is not `Disk` calls `File.delete`, `File.renameTo`, `Files.delete`, `Files.move`, `RandomAccessFile.setLength` or opens a `FileOutputStream` (`FileSeamTest`). The stores of other things are named in that test one by one, with what they write: the user's own files (`DirectoryProjectFiles`, `Library`, `LibraryImport`, `WallpaperSnapshots`) and what the app keeps beside them that is no text of the user (`StateFile`, `Following`, `Previews`, `MoveNote`). They are outside `Disk` and outside this rule on purpose: the rule is about the only copy of something typed, and none of them holds one.

Among what a session remembers is what was said a file is (SPEC 2.1, ⋮ **Language**), in the file `languages`: of the file in the editor and of what runs, so it outlasts a turn and a killed process. It is never written into the user's folder.

Every operation that removes, renames or overwrites, with why it may (none cuts a file: `Disk` has no such operation):

| Operation | Where | What it does to a file | Why it may |
| --- | --- | --- | --- |
| snapshot, header | `Journal.snapshot` → `replace` | writes a new file, syncs it, reads it back, then renames it over the journal | (1): the journal's older text is the same document's, and the new file is whole before the old one goes. That it is the same document's is not assumed: the journal there must have the identity of the text written (below), as this journal object wrote or read it, or as its header says now |
| a journal there that is not this text's | `Journal.snapshot` → `setAside` → `move` | renames it to `<name>.<number>.replaced`, as it is, before the new file takes the name | nothing is deleted or written over: a journal of another identity, one without a header, and one that was not read and cannot be read now is another text for all that is known. This is what typing does where the journal could not be read |
| append | `Journal.append` | appends a record to a journal that ends exactly where this journal object read or wrote it whole | nothing is removed. When the file is longer or shorter than that, nothing is appended and nothing is cut: the whole text is written as a snapshot (above) |
| put aside (Reload) | `Journal.putAside` → `move` | syncs the journal and renames it to `<name>.<number>.replaced` | a rename onto a name nothing has: the number is one more than any in the folder |
| put back (reload not taken) | `Journal.putBack` → `move` / `delete` | renames it back when the file has no journal; removes it when a newer journal is there | rename onto a free name; or (1), the newer journal read back whole. When neither can be done it stays where it is |
| forget | `Journal.forget` → `delete` | removes a replaced text | (4), decided on main from the document's history at that flush; a text that left the history never comes back into it |
| journal removal | `Journal.remove` → `delete` | removes the journal | (3): sent only for a document that has no unsaved text at that moment (after a save was adopted, a check found storage holding the text, or undo reached the saved state), and when a project opens and finds storage holding exactly the journal's text |
| Discard | `Journal.dismiss` → `delete` | removes a journal that cannot be read | (2), and only when reading it once more found its bytes wrong; never one that only cannot be read now |
| rename of the file | `Journal.follow` | writes each journal and replaced text the note names under the new name, then removes the old one | (1), the new one read back whole. Where the new name has one already, the old one goes only when that one holds exactly its text, read now; that one is there proves nothing, and two different texts both stay. One that cannot be read or written now stays under the old name, the move stays noted, and it follows before the next operation on a journal or at the next opening. One that is written under the new name and only could not be deleted is noted as that, so it is never written there a second time. A damaged journal is renamed as it is |
| deletion of the file | `Journal.follow` → `delete` | removes the journals and replaced texts the note names | (2): the user deleted the file, and was asked first where it had unsaved text (M5). Text typed after that was asked has another identity, so the note, replayed after a death, does not find it |
| a replaced text of a file that is gone | `Journal.promote` → `move` | renames the newest one to be the file's journal | a rename onto a free name: only when the file has no journal |
| leftovers | `Journal.removeLeftovers`, `replace` | removes temporary files of writes that did not finish, and drafts of the form before journals | never files of the folder: no reader ever took them for a text |
| a save's leftover in the user's folder | `DirectoryProjectFiles.removeStale`, after each write into that folder | removes this class's own temporary files, `.shadereditor-<digits>.tmp`, untouched for an hour, that a save cut short by a kill left beside its target | never a file of the folder: nothing else has such a name, and no reader takes it for a text (the editor never reads hidden names). A save takes seconds and moves the file's time with every write; one still going on in another process loses nothing: its rename fails and the save is refused, its text still unsaved |
| a song's leftover in the user's folder | `AppTextures.place` with a cancel, before each copy of a song into that folder | writes `.shadereditor-deleted-unfinished`, which no list shows, and renames it once it is whole; deletes the one a copy cut short left | never another name. Where a provider cannot rename, the song is written in place, and an app that is ended then leaves a part |
| the note of a move | `Journal.setNote` | written by `replace`, removed when the move was followed | it holds no text. It is written with the files it is for; when those cannot be read, the rename or deletion is refused |
| a session removed from the list of the top | `ProjectSessions.discard` | removes the folder of the journals, **only if it is empty**, then what the session remembers | (3): it holds no unsaved text. The folder is removed by the operation that fails on a folder with a file in it, before anything else of the session: a listing that fails, or that nobody made, cannot make it look empty |
| a shader of Community removed from the phone | `ProjectSessions.forget`, from `CommunityShaders.remove` | every version's journals, then its session | asked for: Remove, confirmed where there is unsaved text or a chosen value, and not before the message with Undo is gone; a version that is open or was opened meanwhile stays |

Nothing else deletes: a replaced text or a journal that is damaged, or cannot be read, is never removed to make room or because its turn came. There is no bound by age or size on replaced texts; what bounds them is rule (4) for a file that is open, and the two cases below for one that is not. The undo histories are a cache and stay outside this rule (section 3): nothing depends on them.

**Which journal is which.** The header of a journal carries an identity, a random number given when a file's unsaved text first gets a journal (`FileRecord`, on main). Every later write of that text keeps it: appends, snapshots, the copy under a new name after a rename, and a journal put aside by a reload. Unsaved text that starts anew gets another: the first text typed into a saved file, text typed where the journal could not be read, and text typed after a deletion of the file was asked for. So "the journal of `a.glsl`" is not one thing over time, and nothing takes it for one: a snapshot writes over the journal under its name only when that has its identity, and a note names identities, not just names.

The invariant, as `FileRecord` states it: **an identity belongs to one continuous text.** A record continues the identity of the journal it finds only when no note of a rename or a deletion names that journal. One that a note names is the text of the file that was renamed away or deleted, whatever is under its name now: a new file there, or the same text listed again because the note could not be finished. While the user only looks at it, nothing is written and it stays what the note names. What they do with it, typing into it or keeping it, is another text with another identity, written whole; the journal puts the noted one aside for its note instead of writing over it. So replaying a note can only ever take what the note was made for.

**What a note is for.** The note of a rename or a deletion (the file `moving`) is written before storage is touched and lists the files of the session's folder it is for: every journal and every replaced text of a file at or under the path, each with its name and identity at that moment. After a rename, once main knows of it, the list is written again: what main wrote under the old names in between, a first journal of one of the files, is theirs. Replaying the note, in the same process or after a death, goes through that list and nothing else. A file that is gone is done. A file under a listed name with another identity is another text (typed after a deletion, or of a new file of the old name) and is left; the one that was listed is then looked for by its identity among the texts put aside under that name, because that is where the other text put it. The note of a deletion is dropped the moment storage has a file at its path again, when it is retried as when a project opens: the deletion is over, and what is under the name is that file's. When a project opens and the note cannot be finished (the disk is full, a file cannot be read), the journals stay where they are, listed as unsaved text under the old name, and the note stays for the next opening; a note whose file storage has under neither name anymore is dropped.

**Which replaced text is which.** A replaced text is known by the number in its file's name. The number is given once, is one more than any other in the session's folder (of any file), and stays with the text when its file is renamed: only the part of the name that stands for the path changes, and the text is written under the new name with the same number. So the pairing of a replaced text with the state of the document that undo finds it at is never kept anywhere a rename or a restart could make stale: while the file is open the record holds (number, state) for numbers that do not change, and when it is opened the pairing is made again from the files alone, by comparing each text with what the history leads to.

**A replaced text whose file is gone.** When a project opens and finds replaced texts of a file that storage does not hold and that has no journal, there is no stored text for undo to lead back from. The newest of them becomes the file's journal: it is unsaved text of a file that is not there, listed and shown like any (NAVIGATION 12), and the older ones stay beside it, within reach of undo. Nothing of what a reload replaced is ever out of reach because another app deleted the file.

### 1.6 What this is proven against, and what it does not claim

Proven means: a test does it to real files and compares what opens afterwards. Nothing in the first two lists is argued from reading the code. Each line says what the test does, no more.

**Survived without any fault** (`SeveralFilesTest`): two files with unsaved text at once, and documents leaving memory and coming back. Four scenarios, in each of which the user does several things at once and the process dies after every single step the worker, the main thread and the timers take from there (35, 13, 35 and 20 moments, one run each): a rename of one file while the other is in conflict, with an explicit Save, typing and a Reload; a rename of a folder with two unsaved files, one of them kept over an outside change, with typing and the save nobody asked for; a Reload of one file while the other is typed in and flushed, then a rename and flush(done); and, with no room in memory for a document that is not shown, a look at storage, a rename and a load while the other file is typed in. A fifth, without deaths in between: a file reloaded twice that leaves memory twice, then a death; its text and Undo to both replaced texts are there. In every run, of every document, the newest text the project told as held, or one typed after it, is in a journal, in a replaced text or in storage afterwards.

**Survived with a fault** (`LifecycleSequencesTest`, one file):

- *Every fault at every operation*, in three starts, three steps deep, 485 sequences, 17,275 runs. The starts: unsaved text the journal holds, and the same after a reload, with the steps type, undo, reload, rename, flush(done), "both threads run until idle" and death with a new opening; and unsaved text the journal holds with the steps type, rename, delete, "the worker runs", "run until idle", death with a new opening, and "a new file is made under the name of the file deleted and opened". Every operation on a file of the session in every one of these sequences is, in a run of its own: failed once; the last one before the process dies; failed, with the process dying after the next one; failed with every later operation of its kind (nothing can be written, read, listed, renamed, deleted or synced) until the step is over; the same through all steps that follow, after which the app keeps what was typed, the failure clears and the app looks at storage; the same through the steps and the opening after the death of the process, after which it clears and **the user goes on in that opening** (they type; at every second operation they keep their edits instead, where the file is in conflict), and the project is opened again; and, for a read, answered with only the first whole parts of the file.
- *One fault in every fourth sequence*, in the fourteen other starts, 26,346 sequences three to five steps deep, 4,187 runs. Only these starts have the steps save, the save nobody asked for, keep my edits, close, a look at storage, and another app changing or deleting the file. In every fourth sequence one operation gets one of the seven faults above, both chosen by a fixed seed (20261116). So for these steps each kind of fault is tried at some operations, not at every one.
- *A failing opening at the end of every sequence that had no fault* (26,831): the project is opened once while no file can be read, or the folder cannot be listed, or nothing can be written, or every read comes short, or nothing can be renamed or deleted, one of the five in turn. Nothing is done in that opening; then it is opened with files that work and compared.
- *Every operation of one opening* (18 runs): failed once, going on until it is open, or short; then a look at storage with files that work must find every journal and say nothing is unprotected.

What is compared in these: what opens is a text the file had since the project last told that all was held, or the stored text where a reload was asked for, with the text it was asked over within reach of Undo; a text held that an opening with failing files could not show is found once the files work, as the file's text, by Undo, in a journal or beside one; text that was not held was told as not protected; where the project says the journal is as it should be, the file is; and when nothing opens after a deletion, nothing the project told as held since that deletion was asked for is gone with it.

**What may happen instead of a loss.** Each of these is in the test as allowed, and each errs to the side of keeping:

- A rename whose journal could not follow before the process died, and not at the next opening either: the text is listed under the old name, as unsaved text of a file that is not in the folder, while the file under its new name shows the stored text. The next opening with files that work moves it. When the user typed under both names in between, both texts stay, under the two names.
- A journal that could not be read when its file was opened, and that the user typed over: it is kept beside the new journal. Undo leads to it after the file was opened again with files that can be read, not in the session that could not read it. A damaged one stays until the file is deleted.
- A session whose journal folder holds any file, a damaged one too, is never forgotten when its project is removed from the list of the top. It stays, a few kilobytes, until its text is saved or discarded. While that folder cannot be read, the project is listed with the mark of unsaved text, and the question before it leaves the list says that it may have unsaved changes.
- A deletion whose journal could not be removed, through the death of the process and the opening after it: the deleted text is listed again, as unsaved text of a file that is not in the folder. While the user only looks at it, the next opening that can removes it. When they type into it or keep it, it is their text again, with an identity of its own, and the deletion takes only what it was asked for.
- A new file made under the name of a deleted one while the journal of that one still could not be removed: it opens with the deleted text as its unsaved text, in conflict with the new file, as on the builds before. The deletion is over at that moment; nothing typed there is taken by it later.

**Not claimed.** Nothing tests these, and the code does not pretend otherwise:

- **A fault while several files are involved, or while a document leaves memory.** The runs with faults follow one file; the runs with several files and with documents leaving memory have no fault.
- **A new file under the old name of a renamed file, while the journal could not follow yet,** is covered by one test written for it, not by the runs: they follow one document, and this needs two.
- **Two independent faults in one run.** The test injects one fault per run: one failing operation, or one kind of operation that goes on failing. A full disk while another file cannot be read is not in it.
- **Wrong bytes without an error.** Every part of a journal has a checksum, so wrong bytes inside a part are told as damaged and the file is left alone. A read of the right length that returns an older state of the same file, whole and valid, cannot be told from the truth. A short read is told, by its length; a stale one is not.
- **A file system that reports success and did nothing**: a write or sync that is lost, a rename that is undone by a power loss. Directories are not synced (section 9).
- **Power loss.** The test ends the process, not the kernel. Appended records are not synced until `flush(done)`; what the figures of section 2 say about that is from memory, not from a test.
- **Two processes on one session.** One journal object owns a folder within the process; nothing guards between processes. The app has one.
- **Someone else changing the session's folder**: a restore of a backup onto another device, root, adb. A file there is read as what its header says.
- **A storage provider that fails.** The user's files are behind `ProjectFiles`, whose stores have their own rules and tests; the faults here are those of the session's own files.
- **No memory while a journal is read** is handled, told and never a reason to delete, but no test injects it.
- **The other stores of the package.** Settings, pictures, the list of follows and the note of the library move hold no text of the user and are outside `Disk` and this rule (`FileSeamTest` names them). `MoveNote` cuts an unfinished last line by its own rule, which a short read of that file could mislead; it was not changed here.

## 2. The journal, compared

### 2.1 What Neovim does

- Swap file: "The swap file is updated after typing 200 characters or when you have not typed anything for four seconds. ... After writing to the swap file Vim syncs the file to disk." **[doc]** `runtime/doc/recover.txt`, defaults `'updatecount'` 200 and `'updatetime'` 4000 **[doc]** `options.txt`. Note the sync: Neovim's `'fsync'` is on by default and covers the swap file **[doc]**; so "no forced sync per flush" is our choice, not Neovim's.
- The swap file is not a change log and not a copy of the file. It is a block file of text pages. "A data block that was filled when starting to edit a file and was not changed since then, can have a negative block number. This means that it has not yet been assigned a place in the file. When recovering, the lines in this data block can be read from the original file." **[doc]** `src/nvim/memline.c` header comment; recovery reads those lines from the original by line number and inserts `???LINES MISSING` when it cannot (`memline.c` near line 1055). It compares the original's modification time with the one stored in the swap header and warns "E308: Warning: Original file may have been changed" (near line 950). So recovery after an outside change is best effort, by line number, with a warning. We should do better than that, not copy it.
- Undo file: written "when writing a buffer to a file", restored on read, off by default **[doc]** `'undofile'`. "Vim will detect if an undo file is no longer synchronized with the file it was written for (with a hash of the file contents) and ignore it when the file was changed after the undo file was written" **[doc]** `undo.txt`; the hash is SHA-256 over the buffer text (`undo.c`, `u_compute_hash`). The whole undo tree is rewritten on every write **[memory]**.
- Reload: `'undoreload'` (default 10000 lines) saves the whole buffer as one undo step when a file is reloaded after an outside change **[doc]**. That is what `OpenProject.takeStored` does today **[code]** and what this design keeps.

### 2.2 Assumptions for the numbers

Two hours of editing a day; 20,000 characters changed a day (fast for a phone) **[judgement]**; a flush about every 10 s of activity, 720 a day; 20 saves a day with manual save, up to 300 with save-on-run; the app goes to the background 30 times a day with something unsaved. Auto-save and save-on-run are both on by default **[code]** `Preferences`, so for most users unsaved text is short-lived and the journal is mostly a net for the seconds between saves; the manual-save user is the one who depends on it for hours. "Logical" bytes are what the app writes. Physical flash writes are larger for small appends, because the file system rewrites the last 4 KB block and its metadata at each writeback: I assume about 12 KB per writeback interval with activity **[memory, judgement]**, at most 1,440 intervals in two hours, about 17 MB a day at worst, independent of design.

**Flash wear, stated honestly:** a 128 GB phone flash endures on the order of 100 TB or more of writes **[memory]**. The worst row below (whole 2 MB text at every pause) is about 0.5 TB a year, well under 1% of that per year. For shader-sized files every design is far below any wear concern. Wear does not decide this. What decides it: work per flush proportional to what was typed and not to the file (worker time, battery, the queue the Save button waits behind), the number of syncs (a sync forces a file-system commit and a flash cache flush, typically tens of ms **[memory]**), and whether recovery depends on the stored file.

### 2.3 The three designs

**(a) Whole-text snapshot per flush, as today, with pacing.** Today: one file per draft, whole text encoded twice, written to a temporary file, `fsync`, rename, on every `persist()` **[code]** `DraftJournal.put/replace`; nothing calls `persist()` on a timer (finding 21). "With pacing" adds the 2 s/5 s rule. It cannot safely drop the sync: a new file renamed over the old draft without a sync can leave neither after a power loss on some file systems **[memory]**.

**(b) Append-only change log against a base named by content hash.** The journal holds only records `(start, removed length, inserted text)`; recovery reads the stored file, verifies its hash and replays. A full-text draft is written as the fallback when an outside change is observed or the app goes to the background.

**(c) Recommended: self-contained journal = snapshot + change records.** One file per unsaved path:

```
header   fixed size: magic, version, base revision or ABSENT, kept flag, checksum
path
snapshot text as UTF-8 with length and CRC-32, taken at the first flush after the file became modified
record*  length, start, removed length, inserted UTF-8, CRC-32      (appended, no sync)
```

- First flush after a file becomes modified writes header + snapshot (temporary file, sync, rename: one sync). Later flushes append the changes since the last acknowledged revision.
- When the records exceed the snapshot's size, but not before 16 KB and at the latest at 128 KB, the next flush writes a fresh snapshot instead (compaction). This bounds replay at about 12,000 records.
- Base and `kept` sit in the fixed header and are overwritten in place (one block) when a save succeeds while the user typed on, and on Keep my edits. A revision is always `sha256:` plus 64 hex digits **[code]** `StoredFiles.revision`, so the field has a fixed width. Startup reads the headers, and for each the text once, to compare it with what storage holds.
- Deleted once the record is clean: after an adopted save of exactly its text, an adopted Reload, or undo back to the saved text. A journal file exists ⇔ the file has unsaved text. If the process dies between a successful save and the deletion, the next open finds storage equal to the journal's text and deletes it then, so there is no false conflict.
- It is (b) with the fallback always inside, so there is one mode instead of two, at the price of one text-sized write per save cycle.

| | (a) snapshots, paced | (b) log on hash base + fallback | (c) snapshot + log |
| --- | --- | --- | --- |
| Logical bytes/day, 20 KB file | 720 × 20 KB = 14 MB | 0.2 MB log + 30 × 20 KB fallback = 0.8 MB | 0.2 MB log + 20 × 20 KB snapshots (+ compaction) ≈ 0.8 MB |
| Logical bytes/day, 2 MB file | 720 × 2 MB = 1.4 GB (or pace by size and lose more on a kill) | 0.2 MB + 30 × 2 MB = 60 MB | 0.2 MB + 20 × 2 MB = 40 MB; with save-on-run 300 × 2 MB = 600 MB, the same again as the saves themselves write |
| Syncs/day | 720, one per snapshot | 30 fallback + 30 background | 20 snapshots + 30 background |
| Work per flush | encode whole text (2 MB: tens of ms on a phone **[judgement]**) | bytes typed | bytes typed |
| App killed (process only) | loses ≤ 5 s | loses ≤ 5 s | loses ≤ 5 s |
| Power lost | loses ≤ 5 s (every snapshot is synced) | loses ≤ 5 s + what the system had not written back yet (≈ 5 to 30 s **[memory]**); a torn last record is not read by its checksum | as (b) |
| File changed elsewhere while dead | text recovered, conflict shown | recovered only from the last fallback; edits since then are lost if the base no longer matches | text recovered, conflict shown |
| Storage unavailable at restart | recovered, editable | **not recoverable until storage returns**, unless a fallback exists; violates NAVIGATION 6.7 | recovered, editable |
| Recovery time | read + decode text | read store + hash + replay; unbounded without compaction (which needs a snapshot, i.e. becomes (c)) | read text + at most 128 KB of records, replay at most about 12,000 records; measured in section 2.4 |
| Memory | today every draft's `Text` stays in `DraftFiles` and all are built at open (finding 20); paced: none extra | the unflushed changes (bytes) | the unflushed changes (bytes) |
| Dropping a modified document | possible (snapshot is complete) | possible only if base present | possible |
| Undo | independent | independent | independent |
| Corruption | atomic rename: old or new **[code]** | torn tail not read; **unreadable base = total loss of unsaved text** | torn tail cut; snapshot protected by checksum and atomic rename; base not needed |
| Two files | two files, independent | same | same |
| Lone document | recovered even if the grant is gone | lost if the grant is gone | recovered even if the grant is gone |
| Code | least: keep `DraftJournal`, add owner/pacing/acknowledgement (needed in every design) | record codec, replay, torn tail, **two modes and the rule that switches them** | record codec, replay, torn tail, compaction: about 250 lines more than (a) **[judgement]** |
| Risk | lowest | highest: the fallback rule is exactly the kind of clock-dependent state the review found broken | moderate: one append path, one rewrite path; any doubt degrades to a rewrite |

### 2.4 Measured

**[probe]** A throwaway program with this checkout's `Text` class, a varint record `(start, removed length, inserted)` with a CRC-32 each, 20,000 random single-character changes (95% typed, 5% deleted, a caret jump every 40), on the desktop JVM of this Mac, single runs. A phone is slower by a factor I did not measure; EDITOR.md's phone numbers suggest 3 to 10 times **[judgement]**.

| | 20 KB, 572 lines | 2 MB, 57,145 lines | 16 MB, 457,145 lines |
| --- | --- | --- | --- |
| Log of 20,000 changes | 207 KB (10.4 bytes a change) | 219 KB (10.9) | 236 KB (11.8) |
| Encode all 20,000 records | 9 ms | 12 ms | 5 ms |
| Encode a snapshot (what (a) does per flush, twice today) | 0.3 ms | 19 ms | 104 ms |
| Recover: decode snapshot | 0.1 ms | 11 ms | 38 ms |
| Recover: replay 20,000 records, checksums verified | 66 ms | 111 ms | 60 ms |
| SHA-256 of the text | under 1 ms | about 20 ms | 150 ms |

Replaying yielded the same text as editing in memory in all three. Replay costs 3 to 5 µs a record whatever the file size, so the 128 KB bound (about 12,000 records) is about 40 to 70 ms here and well under a second on a phone, once, on the worker, when that file is opened. The same probe measured 2.2 bytes of heap per character for a 2 MB `Text` on the JVM, which agrees with EDITOR.md 4.1 ("about 2 bytes per character including the tree").

The probe source is not part of the repository (it does not write files and does not measure sync or flash behaviour).

**What a refresh costs, and where.** For every file with unsaved text a refresh reads the stored file, decodes it as opening does and compares it with the unsaved text; for a file that is not in memory it also reads the journal. A reviewer measured, on a desktop JVM with real folders: one shown modified 16 MiB document about 140 to 180 ms, twenty unsaved 1 MiB files not in memory about 260 to 300 ms; no phone number. All of it, the read, the decoding, the journal replay and the comparison, runs on the worker. Main captures the document's immutable text when it asks (constant time) and takes the answer (a few field assignments; a replacement of the text only when a file without unsaved text changed).

### 2.5 Recommendation and its honest margin

**(c).** It writes in proportion to typing, syncs about 50 times a day instead of 720, never depends on the stored file, and has one mode. (b) is rejected: it saves one text-sized write per save cycle and pays for it with a second mode and with losing text in the two scenarios the owner and NAVIGATION 6.7 care about (changed while dead, storage unavailable).

The honest margin: for files up to about 100 KB, **(a) with pacing is within a small factor of (c) in physical bytes** and needs the least code; what it keeps is a sync at every flush, 720 a day against 50. If the owner prefers the least code now, (a) paced is a defensible first step, and (c) can replace it later behind the same record interface, because nothing but the worker's journal class knows the format and there is no user data in it yet. I recommend going to (c) directly because the format is cheapest to choose now, the 2 MB case in (a) is either wasteful or loses more on a kill, and (c) is what lets modified documents leave memory cheaply (section 4).

How the journal stays correct without owning truth: the worker executes these commands from main and decides nothing about the text itself. Each carries the path and the document generation.

| Command | Does | Refused when |
| --- | --- | --- |
| keep(from, to, changes, text, base, kept) | appends the changes when the journal is at `from` and its records need no rewrite; otherwise writes the whole text as a new journal file and renames it into place. One task of the worker either way | — |
| putAside(revision) | syncs the journal and renames it beside itself as text a reload replaces; answers the number it is kept under | the journal does not hold exactly that write |
| putBack(number) | renames it back, or removes it when a journal was written since and reads back whole; else it stays | — |
| promote | makes the newest replaced text the journal of a file that is gone and has none | the file has a journal |
| forget(number) | removes a replaced text nothing leads to anymore | — |
| header(base, kept) | overwrites the header in place: after a save that the user typed through, and on Keep my edits | there is no journal of this generation |
| retire | deletes the journal | — |
| dismiss | deletes a journal that is damaged, for the user who gave it up | the journal can be read: a snapshot written since took its place; or the device only had no memory to read it |

Every command is acknowledged or fails with a reason. Any confusion degrades to a full rewrite, never to a wrong append. The queue is first in, first out, so a command cannot overtake an earlier one; the revisions are a cheap second guard, not what correctness rests on.

**Who may change a journal file.** Only the journal object of the project that is open on the session, checked on the worker when the command runs. A project takes the folder when it opens and gives it up as the last thing it asks of the worker when it closes; a project opened on the same session later takes it from one that never closed. The folder is owned as the folder it is, by its canonical path, not by the spelling of the path a journal was made with. Every command of a journal that does not own the folder is refused, so nothing a closed or replaced project still asks for can write or delete. A closed project also stops following its documents and asks the worker for nothing more. The same ownership decides whether a session may be forgotten: removing a recent deletes the session's folder only when no project owns its journal and the journal folder is empty, checked together.

Failure handling: the record's `journal` advances only on the worker's acknowledgement. A failed write sets FAILED(reason), which the snapshot type exposes ("unsaved changes are not protected"), keeps the document pinned in memory, and is retried with a snapshot on the next flush. A journal whose snapshot fails its checksum is kept on disk untouched, reported once, and the file opens from storage.

**Damage is never answered with older text in silence.** A journal that cannot be read stays on disk until the user dismisses it, and everything that would use its text says so instead of taking the stored file in its place: opening the file shows the stored text with the notice, also when the stored file cannot be opened either; saving answers "unreadable" for that path and writes nothing; a copy or a build that needs the file fails for that path with the reason. Only the opened editor document falls back to the stored text, because there the notice is on screen. A journal whose header is damaged cannot name its file: the project counts such journals, the recent entry still shows unsaved text, and since a journal's file name is derived from its path, opening the file it belongs to finds it and offers to dismiss it.

## 3. Undo

**In memory: no change to the design.** `Document` keeps steps of `Change(start, removed, inserted)`, typing grouped, bounded at 1,000 steps and 4,000,000 characters **[code]**. Texts in steps share structure with nothing (they are the removed and inserted pieces), so the cost is the edited characters plus a small per-step overhead. The editor-core review found it sound; I found no reason to touch it. Two small additions only:

1. `Document` exposes its history size (`historyChars` exists privately **[code]**) so the byte budget can count it.
2. `Document` can export and restore its history as an immutable value (steps, redo steps, state numbers, saved state). About 60 lines, package-private to `editor`.

**What history survives today and in this design:**

| Event | Today | Proposed |
| --- | --- | --- |
| Save | survives (`markSaved` keeps the steps) **[code]** | same |
| Outside change adopted (clean refresh, Reload) | survives, the replacement is one undoable step **[code]** | same |
| File dropped from memory | lost | restored from the history file; unsaved text that is opened again stays marked unsaved when undo reaches the stored text, until the next check of storage |
| App killed in the background | lost | restored (written at `onStop`) |
| Crash or power loss in the foreground | lost | lost back to the last background or drop; the text itself is recovered from the journal |
| Outside change while dead, or journal replayed to a different text | — | history ignored (hash mismatch), as Neovim does |

**The history file.** One per path, in the session's private folder: SHA-256 of the text it applies to, the steps and the selection. Written on the worker when a document is dropped from memory, at `onStop` for documents whose history or selection changed since the last write, and at once after a Reload. Read at open; adopted only if the hash equals the hash of the text just opened; deleted otherwise. Nothing depends on it, also not what a reload replaced: that is kept beside the journal (1.5). When a file is opened that has such texts, the history is adopted only if its undo or redo find every one of them, compared as text; otherwise the document gets one undo step per replaced text, the newest first, in place of the history.

**What the history may decide: undo and the selection, nothing else.** The hash is taken over the text's characters, each encoded by itself as the journal encodes them, not over the bytes a file gets: those turn every lone surrogate into the same `?`, so two different texts would share a name. The history does not carry which state was saved, and the store revision is not used as its name. Whether a text is saved is decided only by where it came from: a document opened from storage is saved at the state it opens in, a document opened from a journal is unsaved whatever undo leads to, until a save or a check that finds storage holding exactly its text. So losing or misreading a history can lose undo and never text or the saved state. All histories of a session together are bounded (twice the size limit of a document); the oldest are deleted when a project opens, which is what removes the histories of files deleted or renamed elsewhere.

Cost: the file is rewritten whole each time, as Neovim's is. A day's typing is under 100 KB of history; the worst case is the document cap, about 4 MB, for instance after reloading a 2 MB file. Written only when the history changed since the last write.

Why not on every save, as Neovim does: with save-on-run that rewrites the history hundreds of times a day for nothing; the cases where the history is needed again are leaving memory and leaving the process.

Why on Android at all, when desktop editors mostly do not: on a phone the process dies in the background without the user doing anything. Without this, undo silently empties after a few minutes in another app. **[judgement]**

**Global budget instead of per-document caps.** The per-document cap stays as the bound for one document. The total is bounded by the memory budget of section 4, which counts history bytes; there is no second mechanism.

**Alternative considered: one log that is both journal and undo history.** Journal records would carry the removed text and step boundaries, and a clean file would keep its log. It makes undo survive a crash too. I do not recommend it: it couples the part that must never be wrong (recovering text) to undo's grouping rules, it breaks "a journal exists ⇔ unsaved text", and compaction would have to preserve history. The split keeps the journal minimal and the history disposable.

**First version:** history file as above. **Deliberately later:** undo that survives a foreground crash; undo across an outside change; a time-ordered local history (as JetBrains has); trimming old steps of background documents before dropping whole documents.

## 4. Memory

**What a loaded document costs.**

| Part | Size | Source |
| --- | --- | --- |
| Text | about 2 bytes per character, tree included (ASCII, Android 8 and later; about twice that on Android 6 and 7, where strings are two bytes a character **[memory]**) | **[doc]** EDITOR.md 4.1, measured there; **[probe]** 2.2 on the JVM |
| Line states | 1 byte per line | **[doc]** EDITOR.md 13 |
| Undo history | the removed and inserted texts, about 2 bytes per character, plus a few hundred bytes per step **[judgement]**; at most 1,000 steps and 4,000,000 characters per document, so at most about 8 MB | **[code]** `Document` |
| Whole-file analysis (outline, names) | at most about 1 MB per document | **[doc]** EDITOR.md 13 |
| Error marks | the diagnostics of one build | small |

A 20 KB shader is about 40 KB of text, and with a day's history under 200 KB. A 2 MB file is about 4.5 MB of text and line states.

**The rule.**

1. The shown document always stays, whatever its size (bounded by the 16 MiB open limit). It is the only one that is exempt: a document that was opened and not shown counts like any other.
2. A document is pinned while it has an operation in flight or changes the journal has not acknowledged (seconds), and from the moment it is opened until every caller that asked for it was told and its callback returned, whatever a callback calls meanwhile, so each of them can show it.
3. All other loaded documents, clean or modified, share a budget of `memoryClass / 8`, at least 8 MB and at most 32 MB, counted as `2 × characters + lines + 2 × history characters` (the table above; three integers the document already has). When over, the least recently used is dropped first, in one order for documents with and without unsaved text. Checked at the end of every transition (so finding 36 cannot recur).
4. Whole-file analysis (up to 1 MB each, and recomputable) is kept for the shown document only and dropped when another file is shown.
5. A file with unsaved text that is not loaded costs nothing: today every draft's whole `Text` is built at open and kept **[code]** `EditingSession.restore`.

**Why these numbers.** A typical project (ten files of 20 KB) costs about 2 MB with a day's history, so in ordinary use nothing is ever dropped and the rule is invisible. 8 MB is one eighth of the smallest heap the app meets (64 MB class on API 23 **[memory]**) and still holds about a hundred ordinary shaders. 32 MB caps it on large-heap phones, so the editor stays within a small multiple of what a plain native editor would use rather than growing with the device. "Why five?" has no good answer; a count ignores that one file can be 400 times another.

**What the user loses when a document is dropped.** With the history file: a reopen (read and decode: under 1 ms for a shader and about 30 ms for 2 MB on the desktop **[probe]**, a frame or a few on a phone) and nothing else; text, unsaved edits, undo, selection and scroll come back. Without the history file (if decision D1 goes the other way): undo and scroll position of that file.

**One more limit worth stating.** The review's probe needed more than 64 MiB of heap to lex a 4.5 MB file **[review, finding 19]**. The 16 MiB open limit is therefore not safe on small heaps regardless of this design. Decided as D7: the same limit everywhere, and what a device has not the memory for is given up whole.

## 5. Concurrency

### 5.1 The rules

- **R1. Main decides, worker does.** All records, documents and the project's selection state belong to the main thread. The worker executes store and journal calls and returns immutable outcomes. No object is shared under a lock; main never waits for the worker (finding 18). That includes opening and closing a project: the registry of live projects belongs to main, a project is opened by a task of the queue, which puts it after the writes pending there, and is handed to the caller on main by callback. `Projects` has no method that returns a project. Nobody is handed a closed project as the one they opened: when one caller closes it in its callback, the callers told after it get a project opened anew. The document of an opened file is built on the worker too, with its history, and handed to main whole, so a device that has no memory for a file within the limit answers "too large for this device" from the one place that answers it for the read.
- **R2. One serial queue per process**, created by `Projects`, not injected as an arbitrary `Executor`. Tests pass a queue they step by hand through a package-private constructor (finding 22).
- **R3. One operation per file at a time.** A record has at most one of LOAD, SAVE, CHECK (and rename, delete) in flight, with a ticket. A second request of the same kind joins it (two opens: one read, two callbacks). A different one waits its turn in the record and captures text, state and base only when it starts, so a save that waited writes the newest text. Journal flushes are not operations in this sense; they are ordered by the queue and validated by revision (2.5).
- **R4. Adoption.** An outcome is handed to `record.adopt(ticket, outcome)`. If the ticket is not the record's current one (the record was closed, the file dropped or renamed), the outcome is discarded whole, including the revision it saw. Nothing else reads worker results.
- **R5. Text is replaced only if untouched.** An outcome that would replace document text (clean refresh, Reload) is applied only if `document.revision()` equals the revision the request captured. Otherwise its revision becomes `seen`, and the file is in conflict (S3) with the user's later typing intact.
- **R6. Base moves only with the text or by consent.** `base` is assigned in `adopt` in the same call that gives the document the text, or marks it saved, or by Keep my edits naming the revision it accepts. The expected revision of a write is passed by value from the record; the worker keeps no bases.
- **R7. The record is consistent before anyone hears.** `adopt` updates the record's fields inside the document batch, before `endBatch` notifies listeners (finding 17).
- **R8. Durable means acknowledged.** `journal` advances on the worker's acknowledgement only; failure is state, shown and retried (finding 5). A write is one task of the worker with a final answer, never a question back to main, because main may be gone (close) or the fence may already have passed (`flush(done)`). Text counts as protected only when the acknowledged write is the last one sent and names the revision the document has now. `flush(done)` and `close` are that write for every document, then one sync of the journals behind them; `flush(done)` answers after both. A write that failed counts as a failure until the last write sent is answered, also when a later one is already on its way: nobody is told meanwhile that the text is held. **The fence does not depend on any answer still on its way.** A write that was sent and not acknowledged may have failed, and after `close` its failure is never heard; so at the fence every file whose last write is unacknowledged sends what its journal is to be again, the text whole or the removal, behind the one on its way. The same holds for the session's small facts (file shown, file chosen to run, project open last): the fence sends them as they are now even while an earlier write of them is unanswered, and failures of any of them are told by one value and sent again by the next flush. One that changed while a write of them was on its way is sent when that write is answered, not by whichever call comes next: a file chosen to run right after the file shown (a tap on a file with unsaved text) is kept even if the app dies before any flush.
- **R9. Consent names a revision.** `resolve(path, choice, seen)` carries the revision the dialog displayed; it does nothing if the record's `seen` differs. It is taken only where there is something to decide: storage holds a text at that revision, or no file. A file that is no text anymore, or over the size limit, with unsaved text here is in conflict as well, so no save writes over it; but nothing of it can be reloaded, and Keep is never taken for a revision nobody was shown: it has the row of a file that cannot be read, with Save a copy. Keep my edits sets `base := seen`, so the next save writes with `expected = seen` and a later outside change is a new conflict; no earlier state of the document counts as saved after it, because none of them is what storage holds at that revision. Consent to lose text (Reload) is taken when it is given: it names the document and its revision at the call, and a read that waits behind a save or a check does not renew it (R3's capture at start is for writing the newest text, not for discarding it). Unsaved text that is not in memory is loaded first, so the reload is the same undoable replacement; the consent then names that text as the journal had it, the revision the document is opened at, so what any caller types once the document is in memory stays, also a caller that asked for the file before the Reload. A reload that cannot read the file changes no text and keeps what it found in the file's place (gone, unavailable, too large, not text) as the observation, like any other read.
- **R10. One live owner per session.** `Projects.open(id, done)` answers with the live instance if there is one, and calls made while it is being opened get the same one; `OpenProject` has no public constructor. With R2, two owners of one journal cannot exist in a process. The app has a single process **[code]** (no `android:process` in the manifest).
- **R11. Project-level results carry a generation.** The running selection and build results are tagged with a counter that every explicit choice and every refresh increments, when it starts and when it has taken what it found, whatever that was; a result with an old tag is dropped.
- **R12a. Text given up by Reload is kept beside the journal for as long as undo leads to it.** A Reload first writes the text the document has at the tap to the journal. The worker task that reads the stored file then puts that journal aside, synced and by one rename, before main is told and so before main takes the stored text; it does so only when the journal holds exactly that write, and otherwise the reload replaces nothing and says why. From then on the file has no journal: text typed afterwards is journaled like any other, and no write of it waits for a history or is refused. The replaced text is removed in one place, on main's word, when neither undo nor redo of the document lead to it anymore (the user undid past it and typed, or the history dropped the step, which for two texts of more than four million characters together is the first edit after the reload). A second Reload keeps its text behind the first, under a number of its own. While the file is not in memory the texts stay where they are, each under the number it has, also through a rename; nothing removes one by age or size (1.5).
- **R12b. After a process death the file is what the user chose, with the way back.** A file that was reloaded opens as stored, or with what was typed since from its journal, and undo leads to every replaced text that is kept: through the history kept for the text when that finds them all, else through one step for each. Nothing comes back as unsaved text by itself, and no bar is needed for it. What a history can add is the other steps, never the replaced text. When the stored file is gone and nothing else opens, the newest replaced text opens as the unsaved text of that file (1.5).
- **R12. A journal is deleted only when its text is safe elsewhere or the user gave it up**: after an adopted save of exactly that text, when a check or an open finds storage equal to it, after an adopted Reload, after undo back to the saved text, or by an explicit, confirmed discard. Only main commands it, and only the main of the project that owns the session's journal (2.5). Removing a recent hides the shortcut and deletes nothing that holds or may still receive unsaved text.

Late results, summarised: they can only be late relative to a closed or dropped record (R3 leaves no other way) and are discarded (R4). What a completed save did to the store stands. Its journal stays, because nobody adopted the save; the next open finds storage equal to the journal's text and deletes it, or, if the user had typed on, shows the newer text as unsaved against a file that "changed": a question too many, never a loss.

### 5.1a Renaming and deleting

`rename(from, to)` and `delete(path, discard)` are operations of the project, for a file or a folder, whether the project holds files there or not. A file the project holds cannot be renamed or deleted by changing only the stored file: the project's copy would stay behind, and a later save would write the old path again from memory. The journals, the undo histories and what the session shows and runs have to follow storage, also when the process dies in between.

- **M1. One operation for all of it.** The operation takes the one operation slot of every file the project holds at or under the path (in memory, with unsaved text, or with a journal that cannot be read), each as soon as a save, reload or check of it that is under way has finished, and also of files it comes to hold while it waits. Then storage is changed by one task of the worker. So it is ordered like any other operation on each of those files.

- **M2. A rename or deletion is noted before storage is touched, and the journals follow storage.** The worker first writes the change into the journal's folder, then asks storage. Storage is the commit point: when it refuses, the note is removed and nothing else happened. A deletion that storage made takes the journals and histories at and under the path with it in the same task. After a rename each journal is written whole under the new path, with its header naming it, and then the old one is removed; the histories are kept for the new paths. A journal found under the new path is never written over by one left behind, and the one left behind is removed only when that one holds exactly its text; two different texts both stay (1.5).
- **M2a. The document stays, and main's writes land on the right side of the move.** When storage made a rename, main gives the held files their new paths: the same record and the same `Document` under a new key, so unsaved text, undo and selection stay. Only then does it have the worker move the journals and histories. What main writes to a journal before it knows of the rename lands under the old path, in front of the move in the queue; what it writes afterwards lands under the new one, behind it. That holds for a close at that moment too: its last write lands under the old path, and the next opening finishes the move.
- **M3. Wherever it stops, the unsaved text is under one path, and the note is for the files it names.** A project that opens while such a change is noted looks at storage before it looks at any journal: the target exists and the source does not, so the journals the note names, the histories and the session's shown and running file follow now; the source still exists, or storage has neither name anymore, so the note is dropped and nothing moved; storage cannot tell (unavailable), so everything stays as it is with the note, for the next time. When the journals cannot follow at that opening (the disk is full, a file cannot be read), they stay under the old name, listed as unsaved text of a file that is not in the folder, and the note stays; what is typed there or under the new name is kept, each as its own text. No journal is read as two files, and none is read as a file that was "deleted elsewhere" because of a change the app itself made.

- **M4. Rename does not look at content.** A file that changed elsewhere is renamed as it is; afterwards each held file is checked as a refresh checks it, so the usual rules apply under the new path (a file without unsaved text takes the stored text, unsaved text is in conflict). A source that vanished elsewhere is refused as absent, and that is what is seen of every held file there (unsaved text stays, in conflict "the file was deleted"). A target that exists in storage, or at or under which the project holds a file, is refused. A project of one lone document refuses: its session and its recent entry name that document.
- **M5. Unsaved text is deleted only when its deletion was asked for, as it is.** `delete(path, discard)` takes the operation of every held file at or under the path like a rename. When one of them has unsaved text (or a journal that cannot be read) that `discard` does not name as it is at that moment, by the revision of its document, nothing is deleted and the answer lists those files with what names their text now. Passing that answer back is the consent, the same idea as for Reload: it is for the text the user was shown, and text typed since makes the operation ask again. Files without unsaved text need no consent; their documents are closed. Text a reload replaced, kept beside the journal, goes without asking: it was given up already.
- **M6. What was deleted with consent does not come back.** From the moment the consent is checked, a held file's text as it is then is not written to the journal again by anyone, a timer, a flush, a fence at close, until the deletion is over. Storage deletes; the same task of the worker removes the journals and histories at and under the path; if the process dies in that task, the next opening finds the deletion noted and the file gone and removes them then: the journals the note names, by their identity, so never a journal of text typed after the deletion was asked for (1.5). When main is told, the records are forgotten and the documents closed, so no later write or acknowledgement has anything to act on. Only text typed after the call is not part of the consent: such a document stays, as unsaved text of a file that is not there, in a new journal. A file that is gone from storage already is deleted for the project all the same; a storage that refuses leaves everything as it was, and where it refuses a folder half way, the answer says that part of it is gone. What does come back is what the user takes back with Undo in the message that tells of the deletion: until that message goes, storage has only renamed the file or folder to a hidden name beside it, `.shadereditor-deleted-` and a random part (`Asides`), whatever its size and whatever is in it. Nothing of it is read for that, and no list of a store shows it: not the drawer, a search, an export, a share or the app's document provider. The journals, the histories and what M7 names follow it there and back as in a rename, so unsaved text comes back too. Undo renames it back where nothing has its name, else it is refused, says why and can be asked again; text typed under the name since stays, and what came back of an earlier state of that text goes. The name is noted in the journal's folder (`asides`) before storage is asked, and follows when the folder around it is renamed. Once the message goes, or another deletion takes its place, storage deletes it; the message outlives a turn of the screen, also one while the deletion is under way, and leaving the screen for good ends it, as does taking a linked folder off the list, before the app may no longer write there. When the process ends before, the next opening of the project deletes it; but once Undo is tapped and noted, that opening finishes it, and where storage refuses then, no other rename or deletion is made in the project until it is finished. What storage renamed halfway goes back likewise, before the next change or at the next opening. Where storage cannot rename it, the question says that it cannot be undone, and it is deleted for good. A storage that says it can rename and then refuses is believed once: that deletion is refused, and the next one, until the project is opened again, asks as one that cannot be undone. Accepted: `asides` is not in a backup, but the files of the library are, so a backup made between the end of a process and the next opening brings back a hidden folder that nobody cleans; it costs only space.
- **M7. What the app keeps by path about a file goes where the file goes.** For the library that is the quality, the template, the picture, what was chosen for its controls (5.1e) and what the ZIP of a folder held (5.1c); for any other folder the last three. They follow in the same worker task that lets the journals and histories follow: at once for a deletion, after main knows for a rename, and when a project opens after the process died in between (M3). A folder takes what is kept of every file under it. So a path that is used again never shows the picture or the quality of the file that was there before. The template role follows a rename within the library's root only: a file that is renamed or moved into a folder is not the template anymore, and New uses the built-in one. What followed a file is what is kept for its new path, whatever was left there of a file that went without the app knowing.
- **M8. A follow that is due is noted, and never dropped.** As soon as storage made the rename or deletion, it is written to `files/library/following`, a short list in order, and taken off when the settings and pictures followed. So it is not lost when they cannot follow at once (their file cannot be read, the disk is full), whatever is renamed next and whatever is made under the old name meanwhile: the list is followed in order, at the next rename or deletion, when the library is opened, and before anything is changed in the library. Until then readers are answered through the list: what is asked for a file's new path is read from where it is still kept, and a path a file left has nothing, so a new file of the old name never gets the quality, the picture or the template role of the one that left. Only when not even the list can be written the journal's note of the move stays, as for the journals themselves; until the app ends such a move is held in memory and readers are answered through it as through the list, so a new file of the old name shows no picture of the one that left (`PictureStoreUnnotedTest`).
- **What is followed, and what is not.** M7 and M8 hold for renames and deletions made through the library's own project. They do not hold for a rename or deletion of a library file made another way: through a project opened on a folder above or inside the library (one an earlier build opened), or by another app through the document provider. Then the quality and the picture stay behind under the old path, and the template role with them. Nothing is shown for a wrong shader as long as the old name stays unused; a file that later takes that name gets the old quality, and the old picture marked as made from other content (its revision does not match) until a new one is rendered. Nothing sweeps such entries away yet: a sweep at opening would have to tell a file that is gone from a folder that cannot be read for a moment, and losing every quality to the second is worse than keeping a few stale ones.
- What follows a rename is not rebuilt: the diagnostics of the last build keep the old paths until the next build, which the rename makes stale. A load of the old path that was waiting is answered once the file is in memory, under its new path.
- Everyone but the caller learns of it from the listener: `events(after)` gives the renames, the deletions and the files put back in order.

### 5.1b Moving the database shaders into the library

SPEC 12.2 says what the library is and what the move does. This is how it stays true when the process dies, and when it runs a second time.

**One owner.** Everything that changes the library's names or what the app keeps about it (the move, a new shader, a quality, a template, a picture) is a task on the one queue the projects work on, and nothing else changes them. What is offered off that queue only reads. The app is one process; there is no lock against a second process, because there is none. The move reads the database through an interface that cannot write, and reads its note again when it starts, not when it was made. Only this layer has the library's folder: `Library.folder()` is not public, and a screen that lists the library outside the drawer (the pickers in the settings) or builds a file as it is saved asks `Library` (`rootFiles`, `prepareSaved`, `startFile`). `LibraryOwnerTest` keeps it so: nothing outside `project/` makes its own access to a folder of files or names the library's folder.

**Three outcomes of reading app data.** A file of `files/library/` is not there, or holds what is read, or is there and cannot be read. The third is never taken for the first: who only shows something falls back to the default, and who changes something refuses and reports. So a note that cannot be read moves nothing, and settings that cannot be read are not written over.

**The note** is the file `files/library/moved`: lines of text, appended and synced. Only a line with its line end was written whole. What follows the last line end is a write that did not finish: it is not read, and it is cut off, synced, before the next line is appended, so it can never become a line by what is written behind it. A death in the cut leaves whole lines only.

| Line | Says | Written |
| --- | --- | --- |
| `name <id> <file>` | Shader `id` of the database gets this file name; a later line for the same shader replaces it | Before anything of the shader is written |
| `moved <id> <file>` | Shader `id` is moved, to this file; a later line for the same shader replaces it | After its file, picture and settings are written; again when that file is renamed or moved in the app (the note follows as settings do, so a wallpaper that is still that shader keeps its mark) |
| `file <revision> <path>` | The move wrote this texture or preset shader, with these bytes | After that file is written |
| `selected <id> -` | What the library shows first is settled, for this shader or for none (0) | After the session took it |

So every path the move wrote belongs to one database shader (`name`, `moved`) or holds one library image, told by its bytes (`file`).

- **L1. A name is noted before it is used.** The name is chosen against the names in the library's root then and the names noted before, without regard to case. A second run uses the noted name, so one shader never becomes two files, and a shader that fails keeps its name for the run that moves it.
- **L2. A file is created, never written over, and a noted name proves nothing.** Every write asks the store for a file that is not there. A file found under a shader's noted name is that shader only when it holds exactly the text the move would write: then the run that wrote it died before it noted `moved`, and this run goes on from there. Any other file stays as it is; the shader is not moved, gets the next unused name noted, and is moved under that name by the next run. A user who edits a shader's file in the moment between its write and its `moved` line therefore gets a second file with the database's text beside the edited one, and loses nothing.
- **L3. `moved` is written last, and that a shader is moved is final;** only the file it names follows renames. It is written only after this shader's own text was written, or found unchanged, under its name. A shader with that line is skipped by every later run, whatever became of its file. A file deleted for good leaves the line with no path, so that a new file of its name is not taken for the shader.
- **L4. A dependency is written once and reused by its bytes.** A texture or preset file that is there is reused when the note has it with the bytes the move would write now, or when it has no note and holds exactly those bytes (then it is noted). Otherwise the shader fails with the reason and is not noted as moved.
- **L5. Pictures and settings are the move's until `moved`.** Before that line they may be written again by a second run; after it, never.
- **L6. One shader's failure stops only that shader.** That includes whatever reading the database or converting throws, and running out of memory in it: the row is reported with the reason and the next row is read. The list of rows holds ids, titles, dates, qualities and sizes, never text or pictures, so one large or broken row cannot fail the listing. A database that cannot be listed at all is one reported failure of the run. Nothing is thrown out of the task.
- **L7. A row that cannot become the same shader as a file is not moved.** Its text larger than a document may be (16 MiB), before or after conversion, or text that cannot be kept as written (SPEC 12.2), fails with that reason.
- **L8. What the library shows first is settled once.** After a run that got through every row, the file of the shader that was open last becomes what the library's session shows and runs, and `selected` is noted when the session took it. Until that line a start tries again, unless the session shows a file by then: someone chose it, so it stays and the line is noted. After the line no start touches the session. A shader that was not moved by then is not shown by a later run.

What a death leaves, for one shader, and what the next run does:

| The process dies | Left behind | The next run |
| --- | --- | --- |
| before `name` | nothing of this shader | starts the shader |
| after `name`, before the shader's file | a noted name without a file; maybe textures of it, noted or not | reuses the textures (L4), writes the file under that name |
| after the file, before the picture or the settings | the file, with the shader's text | finds its own text (L2), writes picture and settings |
| after the settings, before `moved` | everything but the last line | finds its own text, writes picture and settings again (L5), notes `moved` |
| after `moved` | the shader, moved | skips it (L3) |
| after the last `moved`, before `selected` | every shader, and a session that shows something else or nothing | settles what is shown (L8) |
| in a write to the store | the old state: a file appears by one rename | as above |
| in a line of the note | bytes without a line end | reads the whole lines, cuts the rest before it appends |

**What a shader keeps** (`keep=yes`, SPEC 5) is app data too, never among the folder's files, which may be somebody's Git, and so an example keeps as any other. It lies in `kept/` of the folder's store (below), one directory per shader (`KeptStore`). `list` names every picture with its kind, its name and its content by hash; the pictures lie beside it, packed, each in a file called by that hash. A picture is written before the list names it and the list is replaced in one rename, so whenever the process ends there is one whole frame, the newest or the one before; what no list names is deleted then. Of a world (SPEC 5) `list` names one such file, of the kind `world`, which says where the window was and names a file for each page (`KeptWorld`): the pages are written first, then that file, then the list, and pages go once no list leads to them. A list of a newer kind or version is neither read nor written over, and nothing beside it is deleted. `step1.17` and so on are the last seconds of state 1 (SPEC 5), a file a step, written as the app is left, the first to go on a full storage; `thumb1.<hash>` is the small picture of the bytes that hash is of, which `list` or an earlier picture holds. `earlier` names the earlier pictures of the state (SPEC 5): for each when it was written, the seconds of change then, how long it stood, whether it was left, and the names and hashes, over the same files; it is written before `list`, so a process that ends between the two leaves one of them twice and loses none, and where it cannot be written the list still is. On a full storage earlier pictures lose their bytes, the one missed least first and the one left last, until what runs has room, then those of the folder's other shaders; `earlier` may name them still, and one whose bytes are gone is none. Names the text has no more stay, up to 16 MB a state, as somebody who types a size writes many that are none. It follows a rename and a deletion, with Undo, as the pictures do (M7, M8), the names of the passes in the lists too, and is left out of the backup for its size.

**Several states** of a shader are several lists, `list` the first and `list-2` on, over the same pictures; `name` and `shot` beside a list are its name and picture, `shared` is what belongs to none of them (`keep=shared`), and `now` says which one runs. Going over writes what runs, makes sure its list is there, and replaces `now` in one rename: the old one or the new one. What cannot be written then stays in memory until it is, or the process ends. Nothing is asked of a state that does not run, so the others are whole whatever happens to the one that does. A deleted list is `deleted` until the next one is deleted, so its Undo works after the app was left; its pictures stay as long. Save a copy takes the state that runs along, as its first, and leaves the others with the original.

**Previews** are app data, not project files. Every folder opened before has its own store: the library's is `files/library/previews/`, any other folder's is `previews/` in its session's directory, and it goes with the session when the folder is removed from Recent. Each holds one file per path, named by a hash of the path and holding the path, the revision of the content the picture was made from, and the PNG. A reader gets a picture only from a file that names the path it asked for, with the revision, and decides whether the picture is current. A rename or deletion of a file finds its picture by that name alone and touches no other; only a folder's are looked for, by the path each names, and putting a picture under a folder removes one kept at the folder's name. Following forces nothing to disk: a file names the length of its picture, so what a crash of the device loses or cuts short counts as none and is made again when the shader runs. A picture is taken when a shader of any folder runs; nothing is written among a folder's files. Every store is of one kind (`PictureStore`): a rename or deletion the app makes in a folder is noted beside its pictures before they follow it, and taken off once they did, exactly as the library's settings and pictures follow its files (5.1a, M7/M8). A follow that fails stays noted and is done the next time; until then a picture is answered from where it is kept, and a file made under the old name shows none. The examples' store starts with the pictures that come with the app, marked as bundled; a capture of an example as it runs on the phone replaces its bundled picture.

**Settings** are the file `files/library/settings`: the quality of a path where it is not 1, and the file in the library's root new shaders are copied from. It is small and replaced whole in one rename.

**Settings and pictures follow the files** inside the operation that renames or deletes them (5.1a, M7).

**The wallpaper's snapshot** is a folder `files/wallpaper/<number>/` with the files the shader was made of in the build it was set from, and the file `files/wallpaper/current`, which names that folder, the file that runs, its quality, the library file it was taken of and, for a copy turned in the panel over the wallpaper, the folder of the copy that was set: with the same one only values differ, so the service goes on from what runs (`continuePlan`). `current` is replaced in one rename after the folder is whole. That makes the pointer atomic, not the reading of the folder behind it: the service reads `current` and then the files on a thread of its own, while the queue may install the next snapshot. So the snapshot that was current stays until the install after the next, and a reader whose files are gone all the same reads `current` once more. A build that fails is never set as the wallpaper: the editor refuses a text whose last build the engine reported with an error, and what only the GPU's compiler can refuse is caught by the service, which tells the snapshot that was not drawn: `current` is then replaced by `previous`, the manifest the install before had (kept beside it, with its folder), so that a process that ends and starts again never finds the home screen without a picture that worked. The folders are copies the app made, not files of the user. Without `current` the service reads the database shader whose id the preference holds, as it always did.

**The lock screen** may have a copy of its own (`lockscreen/`, a snapshot as `wallpaper/` is; `Projects.lockScreen()`; chosen at the shader and in Settings, `WallpaperScreens` and `LibraryChoice`). Without it the wallpaper is one picture for both. With it the service has a second `ShaderView` on the wallpaper's one surface, with a GL context, clock, limit and kept state of its own. One of the two runs; the other is paused, which lets go of the surface, sensors, camera and microphone and keeps the context, so nothing is compiled at an unlock. Once the one in front has drawn, the other's programs, images and targets are made beside it (`ShaderView.warmUp`), on a surface of one pixel that nobody sees, and it is paused again. It draws nothing then and does not replace what it showed: no sensor, camera, microphone or sound starts, and its clock and kept state stay. A change in the midst of it goes on from there, after the step its GL thread is at: the main thread waits for that, which is a whole program where the device makes none beside drawing. Out of sight, to save power, in an engine for one screen alone and in Android's preview nothing is made ahead, and it is built as it comes into sight; once in sight again, it is made ahead then. From Android 14 on an engine for one screen shows that screen's; one for both, and any before, goes by the keyguard (`LockWatch`): home comes with the command `keyguardgoingaway` where Android sends it, else with `ACTION_USER_PRESENT`; the lock screen's as the screen goes dark, also where the phone locks only seconds later. Android shows what is on the surface as the screen comes on, before it tells the wallpaper that it is in sight, so a change out of sight draws one frame at once (`ShaderView.drawStill`), without camera, microphone or sensors; one shader for both does so too if it reads `screenLocked` (SPEC 3.2). The phone's colours are of the home screen's, and so are Android's preview and the panel, unless the app opened the preview for a choice for the lock screen (`LiveWallpaper.pick`). A copy that the GPU refuses is removed, and the lock screen shows the home screen's again. Held by `LockScreenWallpaperTest`, and on Android's own GL thread by `WarmUpThreadsTest`.

**The screensaver** (`ShaderDreamService`) shows what Settings chose for it, else what is set as the wallpaper, and reads it with the same `WallpaperSnapshotLoader`: the snapshot, or the database shader. Its own choice is a snapshot in a folder of its own (`screensaver/`, installed, followed through renames and backed up as `wallpaper/` is), in the release the shader's id (`screensaver_shader`); choosing changes nothing of the wallpaper. The copy stays as it was chosen whatever becomes of the file. It only reads: a kept state and a runtime are where it starts from, and it writes neither back. Where no wallpaper was ever set, neither here nor in Android's own list, the shader of the database is gone, or nothing of what was chosen can be drawn, it shows First steps and changes no setting. What the GPU refuses is for the wallpaper to roll back, not for it: beside the wallpaper's engine it may lack memory for a shader that works. It is told of a new wallpaper while it runs. It draws at most 30 frames a second, or as few as the shader's own limit says, dims the screen, and stands as the wallpaper does under **Save battery**. The first touch ends it, so a shader gets none; the camera is black, the microphone silent and never opened, and no sound plays. Against burn-in the view is a few pixels larger than the window and moves round by them, a step a minute, which asks for no new frame: `covered` is held as it was, until the window's size changes. Held by `ShaderDreamServiceTest` and `ScreensaverSettingsTest`.

**A state that is shared** is today's ZIP of the shader with the state in `.shadereditor/state/` (`SharedState`): `entry`, the file that runs; `list`, as in the store, its names with the paths of the ZIP; each picture under the hash of its content; `name`; `shot`. An app that does not know the folder skips it as it skips every hidden name. Only the names the running build marks `keep=yes` go. The ZIP is read by the import's checks (5.1c); each part of a state has a most it may take, counted as the bytes come (a pass 16 MB), each picture must be what the list says, and every name must be of a file in the ZIP, else the whole ZIP is refused; only a tile that is no picture, or one with a side over 1024 pixels, is left out, as a few KB can unpack to more than any memory holds. It is opened as a ZIP is (shared to the app, or picked), but asks for no folder (`StateArrival`): it goes to the library shader or example that has all its files byte for byte at the same places, also under a numbered name (`Pond 2`), else the files are added as Import library adds them, or, where a file beside the shader is there with other bytes, all of them into a new folder, so that the shader reads what came with it. A whole state is at most 1,000,000,000 bytes and 16,384 pages, so that shader and state fit the 1 GiB a ZIP may hold; the room is checked first, a dialog with Cancel stands while it takes a moment. To send one nothing is copied: its files are pinned where they lie (`KeptStore.pin`, in memory only), and the ZIP is written from them on a thread of its own (`StateSending`, which outlives its screen). While they are pinned no write, Restart, thinning or full phone deletes them; what nothing names any more goes when the last pin does. A shader deleted or renamed meanwhile takes them along, and the share says that it was not sent. To take one in, the store is locked for one piece at a time and the pieces are pinned until the list names them. Once a process `Leftovers` removes what an ended one left: a half written ZIP at once (until it is whole it is named by the number of its process, `.part`), whole ZIPs after a day, what was unpacked, and pieces no list names. The list of the state is written last, in one rename, so a full phone or an ended process leaves what was there; a shader added before its state stays, which the message says, and is found by the next try.

### 5.1c Exporting and importing the library

SPEC 12.2 says what the archive holds. In short: export reads the library on the one queue and writes a zip; import first reads the whole archive into a staging folder, checking every entry, and only when all of it is good adds its files to the library through the library's own store, each shader appearing whole, with everything taken back when one write fails.

**One owner, as for everything else (5.1b).** Both are tasks of `Projects` on the one queue, so no save, rename or move runs between two files of an export, and an import is never interleaved with another change of the library. Both go in through the library's one way in: while what is kept has not followed a rename, nothing is read or written and the reason is told. The zip code itself is plain Java in `project/` without Android (`java.util.zip`), tested on the JVM; the screen hands over a stream and gets a result.

**Export** walks the folder through the library's store, in the order of the paths, and streams each file into the zip, so memory does not grow with the library. A file that cannot be read fails the export: an archive that silently lacks a file is worse than none. The names are checked by the rule the import checks them by, so a name an import would refuse fails the export as well. The screen removes the document it began.

**Import, step 1: read and check, without touching the library.** The archive is read once as a stream. Each file is written to a numbered file in a staging folder of the app's cache, never under a name from the archive, so no name of the archive is a path anywhere before it was checked. Sizes are counted as bytes arrive, never taken from what the archive says about itself. Any refusal below refuses the whole archive, names the entry, removes the staging folder and leaves the library as it was.

| In the archive | What happens |
| --- | --- |
| A `..` or `.` part of a name, an absolute name, an empty part (`a//b`) | Refused: it is not a name inside the library. From Android 14 the system's own reader refuses `..` and a leading slash before this check sees the name; the archive is refused all the same, with the system's words |
| A backslash, a drive letter, a NUL or other control character, `" : * ? < > \|` | Refused by the rule that says what a new name may be (`Naming`): a backslash is a path separator to some tools, and the others no folder holds |
| A part longer than 255 bytes, or a whole name longer than 4096 | Refused: the storage of a phone holds no such name |
| Folders whose paths together have more than 8 Mi characters | Refused: a small archive of deep names would fill the memory |
| A name that begins with a dot, at any depth | Skipped and counted, not refused: it is not a file of the library. `.shadereditor/library.txt` is read as the settings |
| The same name twice, or two names that differ only by case or by Unicode form | Refused: one of them would have to give way, and a phone's shared storage cannot hold both |
| A name that is a file and a folder (`a` and `a/b`, or `a` and `a/`) | Refused |
| An entry that is a link elsewhere | A link is never made. The import writes ordinary files only, so such an entry is a small file holding the link's text and leads nowhere |
| More than 20 000 entries, or more than 1 GiB of content, or more than half of the free space | Refused as soon as the count is passed; nothing the archive declares is believed. Half, because the files are on the phone twice until the import is done |
| An archive that is cut off or damaged | Refused: a wrong checksum or an entry that ends early is an error of the read, and after the last entry the end record of the zip must follow and name as many entries as were read, so an archive cut between two entries is not taken for a whole one |
| An encrypted entry, a zip of a newer layout (`format` above 1), a file that is no zip | Refused with that reason |
| No file at all | Refused: there is nothing to import |
| A folder entry with nothing under it | An empty folder to make. One that holds only skipped names is not made |

**A ZIP opened like a folder** (UX 7) is read by step 1 as it stands and then goes into a new folder of any store instead of step 2 (`Unzip`, `ProjectStore.newFolder`). Each file is a task of its own on the one queue, so a save waits for one file and not for thousands. Nothing is looked up for each file: the folder is new and the names were checked. In the app's own storage it is filled under a hidden name of its own in the root and appears whole, in one rename. A provider may not be able to rename, so there it is under its name from the start, with a hidden file `.shadereditor-unpacking-<random>` in it until the last step. **The app deletes only what it can prove it made, and says so when something stays.** When a file fails or the user cancels, what was made is removed, beside the queue. A note in `no_backup/unfinished`, one for each folder being made (Save a copy of a folder too), is written before the folder is, and names it, that hidden file, and each file with its digest. The next process removes what the notes name, before it unpacks anything, in a provider's folder only while the hidden file of that note is in it. A file that is no longer as it was written, also one the process ended within, and what others put there stay, and the user is told one of their names. A note goes once nothing of the app's is left; while a provider refuses, it is tried again at every start and told once. Where a provider took no hidden file, the half folder stays, and the screen that comes back asks again, unless the unpack had finished.

**What the ZIP held is kept for its folder** (`ZipRecord`), so that a later ZIP of the same shader is known. One file for each folder lies in `unzipped/` of the folder's store, beside `controls`, and is written once the new folder is whole: the ZIP's own name, the newest time in it, a hash of every file, and the texts, up to 2 MiB of them; of a picture or a sound the hash alone. It follows a rename, a move, a deletion and its Undo as a picture does (M7, M8) and is in every backup. A copy of the folder has none, and neither has a folder from before.

- **A ZIP is of a folder here** when the names of the two ZIPs are the same, whatever their case and the " (1)" a browser adds, and half of the paths and half of the lines of the file that runs are in the other, each counted of the shorter one. Lines that any shader has do not count: `precision`, `#ifdef`, `uniform vec2 resolution`, `void main` and what else the app's own new shader begins with. A ZIP with the same files always is. Counted on 1 January 2027: of 53 shaders, the examples and pocket-shaders, no two pass for one (1,378 pairs); of the release's own 23, which are small, three pairs of 253 do; of 184 steps from one version to the next one fails.
- **It is the same, newer or older**: the same by its hashes, else by the newest time in it, which is only a hint; without one it is newer.
- **Of several folders** it is the one with the same files, then the one of the newest ZIP, then the one unpacked last. A folder none of whose files is there any more is none. One that another app deleted and made anew, with a file of the same name in it, is still taken for the shader: every file that differs then shows as changed by both, so nothing of it is lost. To ask its text how alike it still is would also lose a shader the user rewrote, which is the likelier case.
- **A record that is not whole counts as none, and one that cannot be made or written stops nothing**, nor is one written while a move still waits to be followed (M8): the ZIP is unpacked, nobody is told, and the next one goes into a folder of its own.

**What a later ZIP would do to its folder** is told before anything is written (`ZipUpdate`), by the rules of a library's update (SPEC 8.1) with what the earlier ZIP held as the base. What only one side changed is taken from it, a text both changed is merged by line, and the same place is the user's to decide. What only the phone has stays. A file the user deleted stays deleted, unless the ZIP brings another text of it. A picture, a sound and a text past the 2 MiB are compared by their hash, read as streams, and taken whole from one side, so 64 MB pass with 32 MB free. A file the user emptied is their change, unlike in a library. A folder that cannot be read is refused, as its files would look deleted, and so is one where the user gave a file another case: what they changed in it would go. The ZIP then goes into a folder of its own.

What was chosen for the controls (5.1e) stays, held against the number that comes: in a folder one can write, another number in the text is otherwise one the user typed, which ends the value. One they did type since still ends it.

**It is written whole or not at all** (`ZipWriting`, no screen calls it yet). Each file as it was and as it is to be, the values chosen before and after, and both records lie in a folder of the app's first, copied as streams; where there is no room for that and for the new files it is refused before anything changes. Then a plan is written, the files that go are deleted, the others replaced, and the plan goes last. A process that ends before the plan is there has changed nothing, and one that ends after it is finished by the next. Where the storage refuses a file, all is put back the same way. A provider writes in place, so a file with no more than the first part of ours is one we were cut off in; any other text that is neither the old nor the new is somebody's, and stays. A file both changed is not written before it is decided.

**Undo never takes what was typed after the update.** It looks at every file the update wrote first: where one was changed since, it says which and changes nothing. Files the user added stay, and so does a value chosen since.

**Import, step 2: add to the library.** What is added, and under which name, is decided against the library as it is at that moment. Three kinds, told without reading any text:

- **A shader of several files** is a folder that holds `main.frag` or, once libraries are built, `shader-project.json`, the outermost such folder. It is taken as a whole so that the paths between its files stay true. Not there: made. There with every one of these files, byte for byte: already there. There otherwise: made beside it under the next free name (`Ink 2`).
- **A shader of one file** is any other file named as a shader that runs (`.frag`, `.fs`, `.fsh`). Not there: made. There with the same bytes: already there. There with other bytes: made beside it under the next free name (`Plasma 2.frag`); it reads shared files by the same paths as before.
- **Any other file is shared**: textures, included code, presets, READMEs. Not there: made. There with the same bytes: already there. There with other bytes: **kept as it is and named in the result**, the rule of Save a copy and of every other way a file comes into the library (`Library.copy`, `Library.add`): what other shaders read is never written over, and a second copy under another name would be read by nobody.

Names are compared without regard to case where a new one is chosen, as everywhere (`Naming`). Nothing is written over and nothing is deleted. The settings of the archive apply only to files this import made: each gets its quality from the archive, or 1; the shader new ones are copied from is taken only when the library has none and this import made that file in the root. Each file gets the time the archive has for it, so a list ordered by date keeps its order.

**Every shader appears whole.** A single file is written by the store in one rename. A shader of several files is written into a folder with a dot name inside the library (`.shadereditor-import`, hidden everywhere and never exported), and then put in place by one rename of its folder.

| It stops | Left behind | What follows |
| --- | --- | --- |
| A check of step 1 refuses | The staging folder, removed at once | Nothing was imported |
| A write of step 2 is refused (storage full, a name another app took meanwhile) | Nothing: every file and folder this import made is removed again | Nothing was imported, with the reason; a file that could not be removed is named |
| The process dies in step 1 | A staging folder in the cache | The next import removes it first |
| The process dies in step 2 | Some shaders and files of the archive, each whole, and maybe the hidden folder | Importing the same archive again finds those already there and adds the rest; the hidden folder is removed first |
| The settings cannot be written after the files are in | The files, with quality 1 | Told with the result |

The tests are named after these rows: `LibraryExportTest` (round trip, order, the same bytes twice, some thousand entries), `LibraryImportTest` (every row of the first table with an archive built in the test), `LibraryMergeTest` (the three kinds, a second import, a refused write that leaves nothing).

### 5.1d Shaders of Community

A shader of the Community site opens as a project of the kind `COMMUNITY`, read-only as the examples are: what is typed is kept as unsaved text, it is not listed at the top, and a start of the app comes back to it, also without a network. Explore leads to them (NAVIGATION 6.2.2).

`CommunityOpening` takes an entry of the site's index on the main thread; the one asked for last wins, and `cancel` ends it. `Site.shader` gives the kept ZIP or fetches it, and checks it whole before it is kept: size and checksum, then every name and the limits (512 files, a build's 256 and as many it does not read; 16 MiB unpacked) by the reader that imports a library (5.1c). Where the site has no such ZIP anymore, the entry may be an old one: `moved-ids.json` and the author's list are asked once what the shader is now. `Projects.community` then starts or finds the session. Each way it can fail has its own `Failure.Why`. The file that runs is the one the entry names (`entry`, its path in the ZIP); the id has none of the folders of the author's README (`Wallpapers/Ink/main.frag` is `shadereditor/Ink`), so nothing is guessed from it, and an entry that names no file of its ZIP is unusable (`CommunityShaders.entry`). A session is found by the ZIP's checksum and the id, also an id it had (`was`).

| What | Where | Until when |
| --- | --- | --- |
| The ZIP, as it came | `no_backup/community/<sha256>` | the last 30 opened; one with unsaved text or chosen values, one that is open and the one shown last never go |
| The session: unsaved text, what runs, pictures | a session's folder, as of any project | it goes with its ZIP, through `ProjectSessions.remove`, which never removes unsaved text |

- **Nothing is unpacked to the disk.** `ZipProjectFiles` holds the files in memory, so no name of a ZIP ever becomes a name on the phone, and an open project does not need its ZIP.
- **A session is found by the ZIP's checksum and the file that runs**, not by the shader's id. A newer version is another session, and text typed into the old one stays there. What was chosen for its controls (5.1e) is copied once, from the version with the same id opened last, when the new session is made (what its own file had goes to the file that runs now, whatever its path); a shader whose id changed starts with the author's values. A shader whose author was renamed has the same ZIP and keeps its session.
- **On the phone is by the id** (`CommunityShaders.names`): a shader of which any version has a session and its ZIP stays marked and listed after an update, offline too. One the site dropped from its list stays under "On this phone", by the name it was opened under, and only the phone is asked about it.
- **A tap opens the newest** (`CommunityShaders.versions`), unless the version opened last is an older one that holds unsaved text or chosen values: that one then. Where the site does not answer for the newest, the version opened last.
- **Removing** (NAVIGATION 6.2.2) is `CommunityShaders.remove`: the sessions of every version, their unsaved text too (`ProjectSessions.forget`), and the ZIPs no other shader's session is over.
- **What goes is decided on the projects' queue**, when a shader is opened, after everything written before.

**The list.** `Catalog` holds every shader of the site in one list, read from one file, `all.json` (about 450 bytes a shader; at most 8 MiB are taken). Its orders, its subjects and what is new are worked out on the phone, so no list is ever asked for by a name.

| What happens | What is asked |
| --- | --- |
| The app starts; the drawer shows its first level, or a level of Examples; or the site answered since the drawer was opened | nothing |
| Somebody goes into Explore or Community, or opens the search with a connection, or the drawer stands there (also at a first start and after a restart), or a link from the web is opened: once per opening of the drawer, and again as long as no answer came | `index.json`, which says whether the site moved, then `all.json`; a stored file that was current in the last 10 minutes (the site says `max-age=600`) is taken without asking, any other is asked for with its ETag, so a list that is still current costs two short answers |
| Somebody taps **Look in Community** on the page of libraries | `index.json` and `all.json`, as they are now; the page itself reads only what is stored |
| Somebody taps a published library, **Look for an update** in its folder, or **Add** in the error row | `library/<author>/<name>.json` and its ZIP, and the same of each library it needs; no list. For an update the ZIP only where the version is newer, and the ZIP of the version the copy is of as the merge's base (SPEC 8.1); `moved-ids.json` only where the site has no such library |

`Site.library` puts these together (`PublishedLibrary`), and `LibraryAdding` and `LibraryUpdate` add and compare it as a library of one's own. A library's ZIP stays in the cache with the pictures, by its address and checked again when read: once added, its files are the shader's.

Whether there is a connection is asked of Android (`Catalog.Connection`, the debug build's `ACCESS_NETWORK_STATE`), never of the site.

The list, `index.json` and what was seen of them, lie beside the kept ZIPs, in `no_backup/community`: the pictures share 20 MB of the cache, where the oldest go first, and never push those out.

What is stored stands at once, and what comes in is kept apart from it (`standing`, `later`) until somebody looks anew, the first list too; a tap takes the newest entry known (`latest`). An answer that is no list, is too large or does not come leaves what stands and what is stored.

### 5.1e What somebody chose for a shader's controls

A value chosen for a control (SPEC 3.3) is kept beside the shader, never in its text. Every place keeps it the same way: one file `controls` in the folder of its `PictureStore`, `files/library/` for the library and the session's directory for any other folder, the examples and a shader of Community. `ChosenValues` reads and writes it, on the projects' queue.

- **It belongs to the shader that runs.** A line holds the shader, the file that declares the constant, the constant, the kind, the value and the author's value it was chosen against. A choice is kept by its word. Two shaders that read one include have each their own.
- **What was typed last is what shows.** When the text has another author's value, mine stays only where the folder is read-only *and* the declaring file has no unsaved text: then it can only be an update, and mine is held to the new range and stands against the new value from then on. Anywhere else somebody typed the number, and mine goes.
- **A constant that is gone, of another kind, or whose word is no choice anymore** shows the author's value. The line stays, so a line half typed loses nothing, whatever is chosen for another control meanwhile: only the controls that were changed are written. One that could not be written goes with the next that is. One that never comes back costs its line, some hundred bytes, until its shader or its file goes.
- **It follows its files** as a picture does (M7, M8), both the shader and the file that declares, for every shader that has a value; Undo of a deletion brings back both. Rename in Uses takes it along to the constant's new name, and its Undo back; what a constant deleted earlier left under the new name goes first.
- **Reading has three outcomes** (5.1b). A file that cannot be read shows the author's values and is not written over. What somebody wrote into it is taken only as far as its control can take it.
- **A build starts with it.** The author's build tells the controls; only when there are some is the file looked for, and the build is made once more from the bytes it read, with the values in the text (`ControlValues.prepare`), before the engine gets any. Nothing chosen is no file.
- **A copy, what is shared and the wallpaper have it in their text** (SPEC 3.3 rule 7). `OwnNumbers` reads it for the running file, or what is shared, and changes the characters of the value in the bytes that leave. The project's `Moment`, `Sharing` and `WallpaperSnapshots.install` are the ways out; the snapshot keeps the speed in its manifest, and the service hands it to the engine. A file the library already has is used as it is, unless a value goes into it: then the whole copy goes into a folder of its own, as `Library.places` does for a project with libraries. The numbers go into the bytes the controls were read from, so a file changed in between cannot get one at a wrong place. Save a copy of a folder, or of one file beside itself, writes into the text those of the shader that runs alone, and keeps beside the copy what every other shader in it has, so that each shows what its original shows: a number written into a file that several shaders read would change them all (the speed of the clock is not kept). Save a copy of a shader of Community does the same as that of a folder. A ZIP is texts alone, so into it goes what every shader that goes along has: first those of the shared or marked shaders, where several differ in a file the author's. To these, for the files that none of them reads, a value of another shader where every shader in the ZIP that reads the file shows it. A file that another one draws as a pass counts as a reader only where something besides the speed is chosen for it. Who reads a file is what each one's build reads; a shader outside the ZIP does not count. Where no other shader has a value, nothing is walked. Where the others cannot be looked through, for want of memory, a file that cannot be read or a share that was given up, only the shared or marked ones' are written.

### 5.2 Checked with a model

**[probe]** `file-lifecycle-probes/LifecycleProbe.java` beside this document is a 300-line model of the record with these rules: the real `Document` and `Text`, storage and journal as maps, worker and main as queues stepped by hand. It is not the implementation and its journal always sends whole texts. It ran these sequences, all with the expected result:

- finding 1: open, outside write, open again before delivery: one read, the later save is refused, the outside text is intact;
- finding 2: Reload with the file gone: journal and text kept;
- finding 3: Reload, then typing before delivery: typing kept, still a conflict, journaled; and the undisturbed Reload: adopted, journal gone, undo brings the user's text back as unsaved on the new base;
- finding 5: journal unwritable, then repaired: the failure is visible and the next flush writes without another edit;
- finding 7: Keep over one revision: a second outside change is a new conflict, a stale dialog's Keep does nothing, Keep again and any save write;
- finding 17: a listener that edits and flushes during adoption sees the new base and its save is not a false conflict;
- save while typing: the file holds the saved text, the document is unsaved on the new base, the journal's header follows;
- process death between the store write and the journal's deletion: reopens clean, no false conflict;
- restart with the file changed elsewhere: conflict with my text; with storage unavailable: my text opens and is editable.

Six mutations of the rules were run against it. Five made a sequence fail (text replaced although touched; opens not joined; a stale dialog accepted; journal acknowledged before written; no header update after a save typed through). The sixth, a retire that ignores its revision, failed nothing, which is why 2.5 calls that revision a second guard only.

### 5.3 The review's findings through the model

| # | Finding | Verdict |
| --- | --- | --- |
| 1 | duplicate pending opens advance the base | impossible by construction: R3 joins the opens, R6 leaves no base outside the record |
| 2 | failed Reload deleted the draft first | impossible: R12, the journal goes only after a successful adoption |
| 3 | Reload overwrote typing after the request | impossible: R5 |
| 4 | Save a copy discarded later edits | impossible: copying is not a lifecycle transition; it reads snapshots and never reloads or clears the source (section 6) |
| 5 | failed draft write treated as done | impossible: R8 |
| 6 | removing a recent destroyed unsaved work | handled by R12; needs the per-case change in `Projects.remove` / `ProjectSessions` (hide, keep the session while it has journals) |
| 7 | Keep my edits covered later outside edits | impossible: R9 |
| 10 | drafts unreachable when the folder is unavailable | handled by the model: journals are self-contained and `seen` = UNAVAILABLE is an ordinary state; needs the per-case change that `Projects.open` returns a session for an unavailable store |
| 11 | lone document does not compose | still needs a per-case fix: the session carries "entry is this file" and `Projects` accepts document locators. The file's lifecycle is the same single record |
| 12 | refreshed manifest, entry chosen from old text | handled by R11 plus ordering: the selection is computed after all checks of the refresh were adopted |
| 13 | refresh overrode a newer Run this file | impossible: R11 |
| 14 | build results without identity | handled by R11: a build request captures entry, generation and document revisions; one `adoptBuild` checks them. `close()` bumps the generation |
| 16 | ghosts after outside deletion | handled by the model: check outcomes are distinct (same, changed, missing, unavailable, too large, not text) and S4 exists; a build reads storage truth for clean files |
| 17 | re-entrant listener saw the old base | impossible: R7 |
| 18 | main blocked on the session monitor | impossible: R1, there is no shared monitor |
| 19 | `canRun` lexes on main | still needs a per-case fix that fits the model: "runnable" is a fact computed on the worker per (path, revision) and cached in the record; the snapshot exposes yes / no / unknown |
| 20 | 16 MiB limit not a bound, bypassed by drafts | still needs a per-case fix in the stores (bounded read at the stream). Journals are read by streaming and never built eagerly; a text may not grow past the limit by editing (open point: where the editor refuses) |

**Every read from private storage is bounded before it allocates.** A journal header is read up to 256 KiB, a snapshot up to twice the size limit of a document (each character is encoded by itself, which takes at most twice its bytes in a file), a record and all records together up to the 128 KB the compaction rule allows; a snapshot whose text would exceed the limit of a document is reported as unreadable without being built. Session metadata files are read up to 256 KiB, a history file up to the limit of a document. A device that runs out of memory on a file within the limits answers "too large for this device" for that file, on the worker, and carries on.
| 21 | drafting has no owner | impossible: the record's flush timer is the owner; `flush(done)` is the lifecycle fence |
| 22 | serialization was a caller promise | impossible: R2 |
| 34 | content check obsolete during a long save | per-case fix plus accepted limitation: `DirectoryProjectFiles` re-checks the revision immediately before the rename (window shrinks from encode time to microseconds); a provider cannot compare-and-swap, so SAF keeps a window. To be stated in SPEC 10 |
| 35 | no unique live owner | impossible within the process: R10 with R2 |
| 36 | clean cap not enforced on becoming clean | impossible: the budget is checked at the end of every transition (section 4, rule 3) |

Not in the list asked for, but touched: finding 8 (atomic replace detaches a writer that came through our provider) is outside this model and needs its own decision; finding 33 (crash leftovers counted as unsaved) disappears with header-validated journals.

## 6. The interface

All on the main thread. Callbacks arrive on main. The object is given three seams at construction, by `Projects` only: the serial queue, "run this on main", and "run this on main in n ms" (the flush timer). Tests supply all three and step them by hand.

```java
public final class OpenProject {          // obtained only from Projects.open(id); one live instance per id
    Snapshot snapshot();                  // immutable; a new instance whenever anything in it changed
    void setListener(Runnable changed);   // coalesced; called after a transition is complete

    void open(ProjectPath path, Callback<Opened> done);   // Opened: the Document, or a Problem
    Document document(ProjectPath path);                  // null when not loaded
    void show(ProjectPath path);

    void save(Collection<ProjectPath> paths, boolean explicit, Callback<Map<ProjectPath, SaveResult>> done);
    void refresh(Runnable done);                          // check storage for loaded and unsaved files, then what runs
    void resolve(ProjectPath path, Choice choice, Seen seen);   // RELOAD or KEEP, for the revision the dialog showed
    void copyTo(ProjectFiles destination, Collection<ProjectPath> paths, Callback<CopyResult> done);

    void run(ProjectPath path);
    void build(Map<String, String> reserved, Callback<Build> done);   // Build is tagged; stale ones are not delivered
    void setDiagnostics(Build build, List<ProjectDiagnostic> diagnostics);

    void list(ProjectPath folder, Callback<Folder> done); // listing and offers move onto the queue too
    void flush(Runnable done);                            // everything typed is in the journal and synced; call from onStop
    void close();
}

public record Snapshot(
        Storage storage,                  // AVAILABLE, READ_ONLY, UNAVAILABLE(reason)
        ProjectPath shown,
        ProjectPath running,
        Map<ProjectPath, FileState> files,// only files that are loaded, unsaved or marked; all others are plain
        List<Used> used,
        List<ProjectDiagnostic> diagnostics,
        String unprotected) {}            // why unsaved text is not in the journal, or null

public record FileState(
        boolean loaded,
        boolean unsaved,
        Outside outside,                  // SAME, CHANGED, MISSING, UNAVAILABLE
        Seen seen,                        // what to hand back to resolve()
        boolean kept,
        Runs runs,                        // YES, NO, UNKNOWN: whether its own text defines main
        Busy busy,                        // NONE, OPENING, SAVING, CHECKING
        String problem) {}
```

Folder marks (unsaved, conflict, error counts under a path) are a pure function of the `Snapshot`, computed once per snapshot into a per-folder index, not per visible row (the review's cost note).

`copyTo` is "Save a copy" in the core: it writes the current text of the given paths (document, else journal, else stored bytes) into another store, expecting each destination to be absent. It never changes the source's records. Choosing the paths (the running shader's closure) and the destination, and switching to the copy afterwards, belong to the caller.

**What the existing classes become**

| Class | Becomes |
| --- | --- |
| `OpenProject` | kept as the one public face; loses file state to `FileRecord`, loses `persist()` (internal timer), `keepEdits`, `reload`, `saveCopy`, `canRun` |
| `FileRecord` | new, package-private: the state machine of sections 1 and 5. No I/O, no threads: requests go out as values, outcomes come in through `adopt`. Testable without any queue |
| `FileTexts` | private worker helper (bounded read, decode, encode, write with expected revision); its `bases` map is deleted |
| `EditingSession` | deleted. Conflicts are `record.seen`; save is one worker call; restore is the journal's header scan |
| `DraftFiles` | deleted. The "project as edited" view for a build is made from the snapshot's document texts plus journals of unloaded unsaved files, read on the worker like any other file |
| `DraftJournal` | replaced by `Journal` (format of 2.3 (c)); its atomic `replace` helper is kept for snapshots and session metadata |
| `ProjectSessions` | kept; gains "hidden", stops deleting sessions that hold journals; lists a closed folder's unsaved paths from journal headers (NAVIGATION 8.3), which is what makes its `unsaved` flag true only for real journals |
| `Projects` | kept; becomes the registry of live sessions and the owner of the queue; opens unavailable stores and document locators |

## 7. A path of small pull requests

Each compiles and is tested by itself. Text-losing findings first; the journal format changes only after the owner exists, so it is a contained swap.

| PR | Content | Closes | Tests that matter |
| --- | --- | --- | --- |
| 1 | Test tools only: `MemoryProjectFiles` gets content-hash revisions (finding 32); a `Steps` helper with separately stepped worker and main queues | 32 | — |
| 2 | `FileRecord` inside `OpenProject`: base moves from `FileTexts.bases` into the record; tickets; one operation per file; opens joined; text replaced only if untouched (R3 to R7). Journal format untouched | 1, 3, 17 | the reviewer's probes as traces: open / outside write / open again / deliver first / edit / save must conflict; reload / type / deliver must keep the typing; listener that edits during adoption |
| 3 | Reload and copy stop deleting: journal removed only after adoption; copy completion no longer reloads the source (the sibling copy stays as it is until PR 11) | 2, 4 | reload with storage gone keeps the draft on disk; copy / type / deliver keeps the later text |
| 4 | Flush owner: internal timer, acknowledgement, FAILED state and retry, `flush(done)`; `SerialQueue` made by `Projects`; main no longer touches `EditingSession` (worker-owned, results as values) | 5, 18, 21, 22 | journal directory unwritable, then repaired: second flush writes; no flush is acknowledged before its write |
| 5 | Consent and outcomes: `resolve(path, choice, seen)`; Keep = base := seen, `kept`; distinct check outcomes and S4 | 7, 16 | keep over R1, outside writes R2, explicit save conflicts; deleted clean file is not built |
| 6 | `Projects` as registry: one live instance per id; remove hides and keeps journals; open with unavailable store; document locators and "entry is this file" | 6, 10, 11, 35 | open twice returns the same object; remove recent keeps the journal; journal intact + store gone opens and lists the unsaved file |
| 7 | Generation for selection and builds; selection after refresh adoption; `close()` | 12, 13, 14 | the reviewer's three traces |
| 8 | `Journal` in the new format replaces `DraftJournal`, `EditingSession` and `DraftFiles` are deleted; no sync per flush, sync in `flush(done)`; unloaded unsaved files cost no memory | 20 (journal half), 33 | append / kill at every record boundary / reopen (a loop over truncation points, one test); bad checksum in tail and in snapshot; append with wrong `from` is answered with "snapshot" |
| 9 | Byte budget replaces `KEPT_CLEAN`; modified documents may be dropped; runnable fact off the main thread; bounded reads in the stores; revision re-check before rename | 19, 20, 34, 36 | budget holds after undo-to-clean; drop and reopen of a modified file gives the same text |
| 10 | History file and `Document` export/restore (if D1 is yes) | — | round trip; hash mismatch is ignored; undo after reopen equals undo before drop |
| 11 | `copyTo(destination, paths)` replaces the sibling copy | 9 | copy leaves source records untouched; partial failure reported per path |

**The interleavings are enumerated, not picked.** One test (`LifecycleSequencesTest`) runs every order of a few steps out of: the user types, the user undoes, the flush timers fire, the worker runs, the worker runs while nothing can be written, main runs, reload, keep my edits, save, flush(done), close, rename, delete, and the process dies and the project opens again. Steps that change nothing where they stand are left out, as is the same user step twice in a row. After every sequence the process dies and the project is opened anew. What it states:

- what opens is a text the file had since the project last told that all was held or saved; exactly the current text where it told so; or the stored text where a reload was asked for and made, with the text it was asked over within reach of undo;
- **every text a reload replaced that undo or redo of the document led to when the process died is led to by undo or redo of the document that opens**, whatever was typed and written in between;
- **nothing typed stays out of the journal**: once the timers fired and both threads are idle, the journal holds the text, unless a write failed since the project opened; and where the project says the journal is as it should be, the file is: the text when unsaved, none when not;
- the text flush(done) answered for without a reason is in the journal at that moment, or beside it when a reload asked for since put it there; a document that counts as saved is what opening the stored file gives;
- what another app wrote is not written over unless the user saw it or chose to keep their edits, and unsaved text over it is in conflict again after the death;
- after renames and deletions the stored file and the unsaved text are under one name, or both gone.

**Every file operation fails.** The journals, histories and session files of the test are real files behind a seam (`Disk`), and the test's implementation of it (`FaultyDisk`) can do seven things to any operation (a read, a listing, a write, a sync, a rename, a deletion): make it fail once; end the process after it; fail it and end the process after the next one; make it fail and every later operation of its kind with it, until the step is over; the same through the steps that follow, after which the app keeps what was typed, the failure clears and the app looks at storage, so the worker has something to do; the same until the process died and the project was opened once more, so that what an opening does to recover fails too, after which the failure clears and the user goes on in that opening, typing or keeping their edits, before it is opened again; and, for a read, give only the first whole parts of the file and say nothing. In three starts (unsaved text the journal holds; the same after a reload; and the first again with rename and deletion taken apart, the worker a step of its own, so the process dies between what storage did and what the journal did, and with a new file made under the name of the file deleted), three steps deep, this is done for **every** operation of every sequence: 485 sequences, 17,275 runs. In the fourteen other starts one operation of every fourth sequence is chosen by a fixed seed (20261116), with one of the seven: 4,187 runs more. And at the end of every sequence without a fault the project is opened once while its files fail in one of five ways, each in its turn (no file can be read; the folder cannot be listed; nothing can be written; every read comes short; nothing can be renamed or deleted), before it is opened for good. Whatever failed, the same statements must hold, with three additions: a text a reload replaced that undo led to stays owed until an opening that could read its files gives it back; text the project held that an opening with failing files did not show is found once the files work, as the text of the file, by undo, in a journal or beside one; and a file another app deleted is there again only when the user asked for a write of it. No case of this is written by hand: an operation added to the journal is failed by the test the day it is added. A second, small test fails every operation of one opening (once, going on, short: 18 runs) and then looks at storage with files that work: the project knows of every journal again and says nothing is unprotected.

On the code before the rule of 1.5 this found, by itself, the kept text deleted when its copy for a new name fails; the newer kept text deleted after a rename renumbered it; the save queued behind a look at storage that made a deleted file again; the kept text deleted because it could not be read; the journal deleted after a failed put-back followed by a death; and one nobody had reported: a rename during which a journal could not be read turned that intact journal into one "that belongs to another file". With failures that go on and reads that come short it found six more, none a loss and all of the kind "the wrong thing is there afterwards": a removal answered as done while the journal was still under the name before a rename, so the text came back after a restart; a journal written under the new name a second time after a reload had put its first copy aside; text a reload replaced turned into the unsaved text of the old name while a rename was still noted; the note of a rename whose file was deleted meanwhile, which stayed for ever; a journal's own earlier state put aside, and so turned into an undo step, because its header could not be read at that moment; and text deleted with its file that came back as unsaved text because text typed afterwards had put its journal aside. Each is closed by the identity and the notes of 1.5, not by a case. A failure that lasts through several steps and then clears, and a user who goes on in an opening whose files failed, found two that the shorter failures could not reach: the retried deletion that took what was typed into a new file of the name, and the deletion finished at the next opening that took what was typed into, or kept of, the text it had left listed. Both came from a record continuing the identity of a journal a note names, which the invariant of 1.5 now forbids.

Depth is spent where it matters instead of everywhere. Fourteen starts for the orders of steps, each a state reached by a fixed prefix, so the sequences behind it begin where the interesting part does: a saved file (five steps, without reload); the same typing a character no file can hold (four); unsaved text the journal holds (four); that text replaced by a reload whose history could not be written (four); the same with one write of typed text after the reload done (four), and with two (three, which reaches the third); the same undone past the replaced text (four); a file and unsaved text of more than two million characters each, reloaded, so no history may keep both (three, without the failing steps: each text is megabytes); renames and deletions, and a new file under the name of the one deleted (four); a saved file, shown, that another app deleted while the app was in front, where a save that tells of no failure must leave a file (four); unsaved text over a file another app changed, with keep my edits (four); and the same kept, the process dead, and the file changed a second time before anything was saved, with the save nobody asked for as a step (four): consent is counted for the text it was given for, so no save, asked for or not, may write over the second one. Two more have their own steps: two reloads of which undo leads to the second only, with rename, type, reload and "run until idle", five deep (what is kept follows a rename as the same text); and unsaved text with a look at storage, the save nobody asked for, undo and another app deleting the file, five deep (a save is decided when it runs). "Nothing can be written" is the history alone in the third and fourth, journal and history elsewhere. 26,346 sequences, counted exactly per start, so a change in what is possible shows; with the runs above a little over two minutes on a desktop (136 s of a unit suite of 157 s), of which the runs where every operation fails take fifty. The sampling is what keeps it there: every operation of every sequence in all starts would be some 400,000 runs. What it leaves out: more than one file and files leaving memory, which `SeveralFilesTest` has without faults (1.6), damaged journals, and a provider that fails.

Tests that are not worth writing **[judgement]**: multithreaded stress of the queue (R2 makes it serial by type), tests of each getter of the snapshot, format tests beyond round trip and damage, and anything that needs a device for this layer. Power loss and real providers stay manual, as the review lists under "not checked".

PRs 2 to 5 are where the risk is; each is small because `FileRecord` has no I/O and its tests are sequences of calls with no queue at all. The stepped-queue traces are needed only at the `OpenProject` level, one per reviewed finding.

## 8. Open decisions for the owner

**D1. Does undo survive app restarts?**
- (a) *Recommended:* yes, through the history file, written on drop and on background, ignored on hash mismatch. Cost: PR 10, about 250 lines with tests; makes dropping documents free for the user. A foreground crash still loses undo, not text.
- (b) No in the first version. Cost: none now; undo is lost whenever Android kills the app in the background or a file is dropped by the budget, so the budget should then keep modified documents in memory as today.
- (c) One log for journal and undo. Undo survives crashes too. Cost: the largest and the riskiest; couples recovery to undo grouping. Not recommended.

**D2. The journal design.**
- (a) *Recommended:* snapshot + change records, self-contained, no sync per flush, sync on background (2.3 (c)).
- (b) Keep whole-text snapshots, add pacing and acknowledgement only. Least code; fine up to about 100 KB files, with a sync at every flush; for large files either gigabytes a day or a longer loss window. Can be replaced by (a) later without touching anything outside the worker.
- (c) Change log against the stored file's hash with a fallback draft. Fewest bytes; loses unsaved text when the base is gone at restart. Not recommended.
- Sub-decision: sync on every flush as Neovim does by default (720 syncs a day, loses at most 5 s on power loss) or only on background (about 50 a day, loses up to about 30 s on power loss, nothing more on a kill). Recommended: only on background.

**D3. The memory budget.**
- (a) *Recommended:* heap class / 8 within 8 to 32 MB for everything but the shown document; modified documents may be dropped once journaled.
- (b) A fixed 16 MB. One constant; too much on a 64 MB heap.
- (c) Keep counts (modified + N clean). Simple, and unbounded in bytes.

**D4. What "Keep my edits" consents to.**
- (a) *Recommended:* overwriting the revision the dialog showed, at the next explicit save. If the file changes again before that save, the user is asked again. Survives a restart (it is in the journal header).
- (b) Overwriting whatever is there at the next explicit save (today's behaviour). One question fewer in a rare case; can silently destroy an outside edit nobody saw.
- (c) As (a), but not remembered across restarts. Slightly less code; asks again after every restart.

**D5. What Save a copy is in the first version.**
- (a) *Recommended:* one core operation `copyTo(destination, paths)` that never touches the source; the screen picks destination and paths (running shader's closure) and switches afterwards, as UX 5 says. Cost: PR 11 in the core; the picker flow is shared with New.
- (b) Keep the sibling copy ("x copy.frag" next to the file) under an honest name for conflicts only, and do the folder copy later. Cheapest; does nothing for read-only or unavailable folders, which is where UX 5 needs it.
- (c) No Save a copy in the first version; conflicts offer Reload and Keep only. Cheapest of all; the journal still keeps the text, but a read-only folder is then a dead end until the user chooses a folder again.

**D6. A clean file that was deleted elsewhere while shown.** (a) *Recommended:* keep showing its text with a notice, do not build it, Save re-creates it. (b) Close it. (a) costs state S4; (b) can surprise by closing what the user is looking at.

**D7. Large files.** Whether files above about 1 MB open without whole-file analysis, and where the editor refuses an edit that would grow a text past 16 MiB. Outside this design; needed before the budget can be trusted on small heaps.

## 9. Not verified

- Nothing ran on a device or emulator. Every time is from the desktop JVM; the phone factor is a guess.
- Flash and file-system behaviour: physical bytes per append, the cost of a sync, how long unsynced data stays in the page cache, device endurance. All from memory. The conclusion "wear does not decide this" would survive being wrong by a factor of ten.
- An external app that keeps a file descriptor it got through the app's document provider writes to the old file after a save replaced it by rename; those writes are lost. Accepted limit of saving atomically; the provider does not coordinate writers.
- A journal in the format before this one is deleted when a project opens; that format was never in a release.
- That written-but-unsynced data survives a process kill is standard kernel behaviour and I did not test it on Android; that an in-place overwrite of the journal's first block is atomic under power loss is an assumption (the header has its own checksum, and the text does not depend on it).
- Whether the directory must be synced after a journal is created or renamed for it to survive power loss, and how to do that on API 23. Today's `DraftJournal` does not do it either.
- That `onStop` always runs before Android may kill the process, and how long it may wait for the flush without an ANR. From memory.
- Heap class on the smallest devices (64 MB assumed) and string storage on Android 6 and 7 (two bytes a character assumed).
- Neovim: the documentation and the comments of `memline.c` and `undo.c` were fetched and read today; I did not run it. That it rewrites the whole undo file on each write is from memory.
- I read `OpenProject`, `FileTexts`, `EditingSession`, `DraftFiles`, `DraftJournal`, `Document`, parts of `Text`, `Projects`, `ProjectFiles` and `DirectoryProjectFiles.write`. I did not read `SafProjectFiles`, `DocumentProjectFiles`, `DatabaseProjectFiles`, `ProjectSessions` in full, `UserFilesProvider` or the `navigation` package beyond what the review and NAVIGATION 8.2/8.3 say about them; the claims about them come from the review.
- The line counts for new code are estimates.
- The reviewer's probes were read as described in the review, not re-run.

## Decisions of 2026-11-13

The owner decided every question of section 8; where he wrote text it is quoted. Section 8 is kept as the record of the options.

| # | Decision | Taken |
| --- | --- | --- |
| D1 | Does undo survive app restarts | Yes, through the history file: written when a document leaves memory and when the app goes to the background, ignored on any mismatch |
| D2 | The journal | A snapshot plus change records per unsaved file, self-contained; flushed 2 to 5 s after typing; synced only when the app goes to the background |
| D3 | The memory budget | One eighth of the heap class, within 8 to 32 MB, for everything but the shown document; modified documents may be dropped once journaled |
| D4 | What "Keep my edits" consents to | Overwriting the revision the dialog showed, at once (since 2026-12-24; before, at the next explicit save), remembered across restarts; a later outside change asks again |
| D5 | Save a copy | One core operation `copyTo(destination, paths)` that never touches the source |
| D6 | A clean file deleted elsewhere while shown | Keep showing its text with a notice; it is not built; Save re-creates it |
| D7 | Large files | Whole-file analysis runs at every size (it is bounded in memory and paced). **One fixed size limit of 16 MiB on every device, for opening, for editing and for running** (`Document.MAX_BYTES`): an edit that would grow a text past it is refused with a message and the text stays as it was |
| D7, on small devices | Work a device has not the memory for | A text that does not fit is "too large for this device" (`FileTexts.open`). The app asks for the large heap, and the last 16 MiB of it are the main thread's (`editor/Room`): whatever reads or makes a whole text on another thread fails before it takes them, so that drawing and the drawer never run out because of it. A piece below 1 MiB leaves 4 MiB, so that a small shader still runs while pictures fill the rest. A task that reads a text answers for that itself (`Room.orElse`): it says that there is no room, and never passes for an empty or whole result. What was kept of the files shown before (trees, texts included) is let go before the next is read. Analysis, a build and what other files declare are each given up whole where they do not fit; the text stays editable, and the build's error or one message says what is missing. Uses tells what it finds in the texts that fit and names the files that do not; a rename then ticks nothing, and Delete, Rename and Move say so where nobody is known to use the file. |

On D7 the owner asked about a limit derived from the device's memory: "would this make some files editable by some devices and block on others? E.g. someone shares a shader with someone that has a lower-end phone. Would that be expected?" It would not be expected, so the limit is the same number everywhere. A device that cannot hold a text below the limit reports that it is too large for this device instead of crashing.

Two statements of this document correct what was said before it: Neovim syncs after each swap write by default (not syncing per flush is this design's choice), and flash wear does not decide the journal design.
