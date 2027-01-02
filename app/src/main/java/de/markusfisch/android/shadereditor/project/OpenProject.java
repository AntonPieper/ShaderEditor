package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Read;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.ShaderStage;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.OneText;

/**
 * The project open in the editor: its folders, a {@link Document} for
 * every file opened, saving, changes made elsewhere, what runs and the
 * diagnostics of its last build. Unsaved text goes to a journal a moment
 * after it is typed, so it survives the process; {@link #flush} makes it
 * durable. The project belongs to the main thread, like its documents:
 * call every method there, except open, list and offers, which read
 * storage and are called on a worker. Storage work runs on the worker
 * given at opening, one task at a time in the order asked, and posts its
 * result to main.
 */
public final class OpenProject {
	/**
	 * Bytes the documents besides the one shown may take, see
	 * {@link #budget}. Beyond them the one used least recently is dropped
	 * with its undo history and opened again on demand, unsaved or not.
	 */
	static final long MIN_BUDGET = 8L * 1024 * 1024;
	static final long MAX_BUDGET = 32L * 1024 * 1024;

	// Milliseconds after the last change, and at most after the first
	// unflushed one, until a text goes to the journal.
	static final long FLUSH_DELAY = 2000;
	static final long FLUSH_LIMIT = 5000;

	public enum Access {
		AVAILABLE, READ_ONLY, UNAVAILABLE
	}

	// reason says why the storage is not available, else null.
	public record Storage(Access access, Said reason) {
	}

	public static final class Build {
		private final Preparation preparation;
		private final List<ProjectDiagnostic> nothingRuns;
		private final int generation;
		private final BuiltLines lines;
		private final Map<ProjectPath, Text> texts;

		// The update of a library that changed what it read, or null.
		private UpdatePicture tried;

		/** Whether it is what an update that waits would make of it. */
		public boolean isTried() {
			return tried != null;
		}

		/** diagnostics where the editor has the lines they are of. */
		public List<ProjectDiagnostic> placed(
				List<ProjectDiagnostic> diagnostics) {
			return tried != null ? tried.placed(diagnostics) : diagnostics;
		}

		private Build(Preparation preparation,
				List<ProjectDiagnostic> nothingRuns, int generation,
				BuiltLines lines, Map<ProjectPath, Text> texts) {
			this.preparation = preparation;
			this.nothingRuns = nothingRuns;
			this.generation = generation;
			this.lines = lines;
			this.texts = Collections.unmodifiableMap(texts);
		}

		// What the trees of what runs tell of the lines; null for tuning or
		// nothing.
		public BuiltLines lines() {
			return lines;
		}

		public Map<ProjectPath, Text> texts() {
			return texts;
		}

		/**
		 * Whether every file this build read but path is as it read it, as far
		 * as the project knows: the text of its document, an unmodified document
		 * of the revision read, or not in memory and not closed since but as
		 * that revision.
		 */
		public boolean holds(OpenProject project, ProjectPath path) {
			if (preparation == null) {
				return true;
			}
			for (SourceAssembly.Dependency read : preparation.uses()) {
				ProjectPath at = read.path();
				// Its text is no part of the build, only that it is there.
				if (read.marks()) {
					continue;
				}
				FileRecord record = project.records.get(at);
				Document document = record != null ? record.document() : null;
				Closed closed = project.left.get(at);
				if (at.equals(path) || document == null && (closed == null ||
						closed.at() <= generation) || document != null &&
						shown(record) && document.text() == texts.get(at)) {
					continue;
				}
				String now = document == null
						? closed.base()
						: shown(record) && !document.isModified()
								? record.base()
								: null;
				if (now == null || !now.equals(read.revision())) {
					return false;
				}
			}
			return true;
		}

		/**
		 * Whether this build is of the texts the project has now, path's
		 * too. A refresh or a new file changes no text; a keystroke does.
		 */
		public boolean isCurrent(OpenProject project, ProjectPath path) {
			Document document = project.document(path);
			return holds(project, path) && document != null &&
					document.text() == texts.get(path);
		}

		public Preparation preparation() {
			return preparation;
		}

		// What is wrong with the manifest when nothing runs, so that it shows
		// all the same.
		public List<ProjectDiagnostic> nothingRuns() {
			return nothingRuns;
		}
	}

	public enum Runs {
		YES, NO, UNKNOWN
	}

	public enum Choice {
		RELOAD, KEEP, MERGE
	}

	public interface Outcome {
	}

	public record Saved(String revision) implements Outcome {
	}

	// The stored file changed or vanished since the text was based on it.
	// Nothing was written.
	public record Conflict(Said said) implements Outcome {
		public String reason() {
			return said.english();
		}
	}

	// The text stays unsaved for a retry.
	public record Failed(Said said) implements Outcome {
		public Failed(String reason) {
			this(Said.reason(reason));
		}

		public String reason() {
			return said.english();
		}
	}

	// The file shown had no unsaved text and was gone: it was written again.
	public record Created(String revision) implements Outcome {
	}

	// The file shown had no unsaved text and changed elsewhere: its
	// document took the stored text, and nothing was written.
	public record Reread() implements Outcome {
	}

	// Nothing was written, and the journal stays until dismiss, which gives
	// it up only when it is damaged.
	public record Unreadable(Said said, boolean damaged)
			implements Outcome {
		public String reason() {
			return said.english();
		}
	}

	public interface Moved {
	}

	// The documents of the files it holds stay the same, under the new
	// paths, with their unsaved text and undo.
	public record Renamed(ProjectPath from, ProjectPath to)
			implements Moved {
	}

	// The documents of the files it held are closed, and their unsaved
	// text, as far as its deletion was asked for, is gone with its journal
	// and undo history, or set aside with them. undo is null in an event,
	// and where storage cannot rename it.
	public record Deleted(ProjectPath path, Undo undo) implements Moved {
	}

	/**
	 * What {@link #restore} puts back, until {@link #letGo}: storage has it
	 * as aside. shown: the file of it that was shown, else null; ran: what
	 * ran before, where the deletion may have changed that, else null.
	 */
	public record Undo(ProjectPath path, ProjectPath aside,
			ProjectPath shown, ProjectPath ran,
			Map<ProjectPath, OpenedFiles.Kept> opened) {
	}

	// It is back as it was before it was deleted.
	public record Restored(ProjectPath path) implements Moved {
	}

	/**
	 * Nothing was deleted: these files at or under the path have unsaved
	 * text, readable or not. texts names the text each has now; passed to
	 * {@link #delete} as it is, it deletes them, unless one changed
	 * meanwhile.
	 */
	public record Unsaved(Map<ProjectPath, Integer> texts)
			implements Moved {
	}

	// Nothing was deleted: storage cannot set it aside now, so no Undo would
	// bring it back. See deleteForGood.
	public record NoUndo(ProjectPath path) implements Moved {
	}

	// After PARTIAL, look again, see refresh. taken is the name that stopped
	// a rename of two files, else null.
	public record Refused(ProjectStore.Refusal refusal, Said said,
			ProjectPath taken) implements Moved {
		Refused(ProjectStore.Refusal refusal, Said said) {
			this(refusal, said, null);
		}

		public String reason() {
			return said.english();
		}
	}

	// Numbered in the order they happened, see events.
	public record Event(int number, Moved change) {
	}

	// Runs a task on the main thread after millis.
	interface Later {
		void post(Runnable task, long millis);
	}

	// size and modified as the listing told them, or ProjectStore.UNKNOWN.
	public record Item(ProjectPath path, boolean folder, long size,
			long modified) {
	}

	public record Folder(List<Item> items, Said said) {
		// In English; null when all of it was listed.
		public String problem() {
			return said != null ? said.english() : null;
		}
	}

	// role is null when not known.
	public record Used(ProjectPath path, boolean image, FileRole role) {
		public Used(ProjectPath path, boolean image) {
			this(path, image, null);
		}
	}

	// What the session keeps; opened is when the project was opened as the
	// one open last, 0 for not at all; files counts the changes to the
	// files opened.
	private record Selection(ProjectPath shown, ProjectPath chosen,
			long opened, int files) {
	}

	private record State(Set<ProjectPath> unsaved, Set<ProjectPath> stuck,
			Map<ProjectPath, String> conflicts,
			ProjectPath running, List<Used> used,
			List<ProjectDiagnostic> diagnostics, Said unprotected,
			String unkept,
			Map<ProjectPath, FileTexts.Found> found,
			Map<ProjectPath, Runs> runs, Map<ProjectPath, Said> unreadable,
			int moves, Map<ProjectPath, ShaderLanguage> languages,
			Map<ProjectPath, String> merging) {
	}

	// The files opened, being opened or worked on in storage.
	private final Map<ProjectPath, FileRecord> records = new HashMap<>();
	// The stored revision of each file closed or deleted, null when unknown
	// or unsaved, and the generation then.
	private record Closed(String base, int at) {
	}

	private final Map<ProjectPath, Closed> left = new HashMap<>();
	// The callbacks of the opens in flight, which later ones join.
	private final Map<ProjectPath, List<Callback<Said>>> opening =
			new HashMap<>();
	// Opened or shown most recently last.
	private final Set<ProjectPath> recent = new LinkedHashSet<>();
	// Where each file was left, also while its document is not in memory.
	private OpenedFiles openedFiles = new OpenedFiles();
	private ChosenLanguages languages = new ChosenLanguages();
	private final String id;
	private final String name;
	private final String location;
	private final String version;
	private final ProjectStore store;
	private final ProjectSessions sessions;
	// Used on the worker only.
	private final Journal journal;
	private final Histories histories;
	private final FileTexts texts;
	private final Executor worker;
	private final Executor main;
	// The same, also once closed: for what was asked on behalf of someone
	// the project does not outlive, such as a copy.
	private final Executor anyWorker;
	private final Executor anyMain;
	private final Later later;
	// The only file of a project of one document, else null.
	private final ProjectPath lone;
	private final Storage storage;
	// Whether its place comes from elsewhere, by the kind it was opened as.
	private final boolean fromElsewhere;
	private final long budget;
	private Runnable release;
	private Said unsynced;
	// Whether the journals could not all be read, so a file may have
	// unsaved text that no record tells of.
	private boolean unscanned;
	private List<ProjectDiagnostic> diagnostics = List.of();
	// The build of each file that ran and failed, as it stood then.
	private final Map<ProjectPath, Build> failed = new HashMap<>();
	private List<Used> used = List.of();
	// What marks a project folder of the last build, not of used for it.
	private List<ProjectPath> marks = List.of();
	// What that build found wrong, also in files it is not made of, as the
	// manifest.
	private List<ProjectDiagnostic> found = List.of();
	// What the file shown sees of the files around it, as last read; the
	// last reading asked, and how many were.
	private IncludedNames included = IncludedNames.NONE;
	private Runnable reading = () -> {
	};
	private volatile int readings;
	private volatile int offAsks;
	private ProjectPath usedFor;
	// The trees of what runs, the generation they were read at and the
	// texts then: a file opened shows what storage has, which no generation
	// counts. Only worker tasks touch them: trees are read again from the
	// ones before, by one thread at a time.
	BuiltTrees trees;
	private int treesAt = -1;
	private Map<ProjectPath, Text> treesOf;
	private ProjectPath treesFor;
	// The same of the file shown where what runs does not compile it.
	private BuiltTrees aside;
	private ProjectPath running;
	private ProjectPath shown;
	private ProjectPath chosen;
	private long opened;
	// What the session keeps, as the worker said; the write on its way;
	// why the last could not keep all.
	private Selection kept = new Selection(null, null, 0, 0);
	private Selection sending;
	private String unkept;
	private State announced;
	private Executor executor;
	private Runnable listener;
	// Those under way, and what waits for the last of them.
	private int refreshing;
	private final List<Runnable> refreshed = new ArrayList<>();
	private Runnable beforeReading;
	private Runnable paused;
	private boolean pausing;
	private int edits;
	private static final int MOST_EVENTS = 1 << 12;
	private final List<Event> events = new ArrayList<>();
	private int moves;
	private boolean pending;
	private boolean closed;
	// How many have it open, see hold().
	private int holders;
	// The copies whose update is over: what is typed in its texts still goes
	// into the library's files.
	private final Set<ProjectPath> over = new HashSet<>();
	// Counts the changes of text and of what runs, and the choices of what
	// runs alone; a result asked for before is stale.
	// Read on the worker too, by a reading that stops once it moved on.
	private volatile int generation;
	// Those of them that changed only what runs.
	private int reruns;
	// -1 before the first.
	private int diagnosed = -1;
	private int choice;

	private OpenProject(String id, ProjectStore store,
			ProjectSessions sessions, Journal journal, Histories histories,
			ProjectSessions.Recent recent, Executor worker, Executor main,
			Later later, ProjectPath lone, Storage storage, long budget) {
		this.id = id;
		this.budget = budget;
		this.lone = lone;
		this.storage = storage;
		ProjectSessions.Locator locator = sessions.locator(id);
		fromElsewhere = locator != null && locator.kind().fromElsewhere();
		name = recent != null ? recent.name() : null;
		location = recent != null ? recent.location() : null;
		version = locator != null &&
				locator.kind() == ProjectSessions.Kind.COMMUNITY
				? CommunityShaders.sum(locator)
				: null;
		this.store = store;
		this.sessions = sessions;
		this.journal = journal;
		this.histories = histories;
		anyWorker = worker;
		anyMain = main;
		// Once closed, nothing more is asked of the worker, and what arrives
		// late does nothing.
		this.worker = task -> {
			if (!closed) {
				worker.execute(task);
			}
		};
		this.main = task -> main.execute(() -> {
			if (!closed) {
				task.run();
			}
		});
		this.later = (task, millis) -> later.post(() -> {
			if (!closed) {
				task.run();
			}
		}, millis);
		texts = new FileTexts(store, journal, histories, this.worker,
				this.main);
	}

	/**
	 * Open session id with the unsaved text its journal kept, the file
	 * shown last and its place among the recent projects, and find what
	 * runs; null when there is no such session. A file whose stored text
	 * changed since its unsaved text was based on it is in conflict, unless
	 * storage holds exactly that text: then it is not unsaved anymore. Call
	 * it on worker, so it reads after what was written there before; later
	 * runs the journal timers. lone is the only file of a project of one
	 * document, else null. A null store cannot be reached for problem: the
	 * project opens with its unsaved text and tells that through
	 * {@link #storage}. budget is what the documents besides the one shown
	 * may take. kept follows its files when one is renamed or deleted, or is
	 * null.
	 */
	static OpenProject open(String id, ProjectStore store, ProjectPath lone,
			Said problem, ProjectSessions sessions, Executor worker,
			Executor main, Later later, long budget, FileTexts.Kept kept) {
		Journal journal = sessions.journal(id);
		if (journal == null) {
			return null;
		}
		// From here the session is not forgotten under the project, and the
		// project that had it before writes nothing more.
		journal.own();
		if (sessions.locator(id) == null) {
			journal.release();
			return null;
		}
		WaitingUpdates updates = sessions.updates(id);
		Storage storage;
		if (store == null) {
			storage = new Storage(Access.UNAVAILABLE, problem);
			store = new ProjectStore() {
				@Override
				public Read read(ProjectPath path) {
					return new Failed(problem);
				}

				@Override
				public Listing list(ProjectPath folder) {
					return new Unlisted(problem);
				}
			};
		} else {
			storage = new Storage(store.offers(lone).any()
					? Access.AVAILABLE
					: Access.READ_ONLY, null);
		}
		// Also where the folder cannot be reached: what waits is in app data.
		store = WaitingUpdates.in(store, updates);
		OpenProject project = new OpenProject(id, store, sessions, journal,
				sessions.histories(id), sessions.recent(id), worker, main,
				later, lone, storage, budget);
		project.texts.kept = move -> updates.follow(move) &&
				(kept == null || kept.follow(move));
		journal.removeLeftovers();
		// A rename or deletion the process died in is finished or dropped
		// before the journals are looked at.
		follow(sessions, id, project.texts.recover());
		project.texts.deleteLeft();
		project.histories.trim();
		project.take(project.texts.journals(Set.of()));
		project.shown = sessions.shown(id);
		project.openedFiles = OpenedFiles.read(sessions.opened(id));
		project.kept = new Selection(project.shown, null, 0,
				project.openedFiles.version());
		project.running = project.findRunning(Map.of(),
				project.journaled(), null, null);
		project.languages = ChosenLanguages.read(sessions.languages(id));
		project.languages.retain(project.shown, project.running);
		return project;
	}

	// A record for each file with unsaved text that has none.
	private void take(FileTexts.Journals journals) {
		unscanned = !journals.complete();
		for (FileTexts.Unsaved unsaved : journals.unsaved()) {
			ProjectPath path = unsaved.header().path();
			if (!records.containsKey(path)) {
				record(path).recover(unsaved.header(), unsaved.found(),
						unsaved.revision(), unsaved.noted(),
						unsaved.merging());
			}
		}
	}

	// On the worker.
	private static void follow(ProjectSessions sessions, String id,
			Journal.Move move) {
		if (move == null) {
			return;
		}
		ProjectPath shown = sessions.shown(id);
		if (shown != null && move.touches(shown)) {
			sessions.setShown(id, move.moved(shown));
		}
		ProjectPath running = sessions.running(id);
		if (running != null && move.touches(running)) {
			sessions.setRunning(id, move.moved(running));
		}
		OpenedFiles opened = OpenedFiles.read(sessions.opened(id));
		if (opened.follow(move)) {
			sessions.setOpened(id, opened.encode());
		}
		ChosenLanguages said = ChosenLanguages.read(sessions.languages(id));
		if (said.follow(move)) {
			sessions.setLanguages(id, said.encode());
		}
	}

	public String id() {
		return id;
	}

	// An eighth of the heap, within MIN_BUDGET and MAX_BUDGET.
	public static long budget(long heap) {
		return Math.max(MIN_BUDGET, Math.min(MAX_BUDGET, heap / 8));
	}

	public Storage storage() {
		return storage;
	}

	/** See {@link ProjectSessions.Kind#fromElsewhere}. */
	public boolean fromElsewhere() {
		return fromElsewhere;
	}

	/**
	 * What Community knows the shader by, "author/path", when it is one
	 * of somebody else, or null.
	 */
	public String madeAs() {
		return fromElsewhere && location != null && !location.isEmpty()
				? location
				: null;
	}

	/**
	 * The checksum of the ZIP of the shader of somebody else this is a
	 * version of, or null.
	 */
	public String version() {
		return version;
	}

	/**
	 * Whoever was handed it has it open until they close it: a screen that
	 * ended may do so only after the next one has the same project.
	 */
	public void hold() {
		++holders;
	}

	/**
	 * Once all that {@link #hold} it closed it: keep everything typed in the
	 * journal, durably, and let the project go: its timers stop, late
	 * results do nothing, and the next opening of its session makes a new
	 * one. Its documents stay, but nothing follows them anymore, and no
	 * method does anything from now on.
	 */
	public void close() {
		if (closed || --holders > 0) {
			return;
		}
		persist(true);
		texts.sync(synced -> {
		});
		texts.release();
		closed = true;
		listener = null;
		for (FileRecord record : records.values()) {
			if (record.document() != null) {
				record.document().removeListener(record.listener);
			}
		}
		records.clear();
		opening.clear();
		recent.clear();
		if (release != null) {
			release.run();
			release = null;
		}
	}

	/** Whether nothing asked of it is answered anymore. */
	public boolean closed() {
		return closed;
	}

	void onClose(Runnable release) {
		this.release = release;
	}

	// Opened as one document, without its folder.
	public boolean isSingleFile() {
		return lone != null;
	}

	// Null when it is not among the recent projects.
	public String name() {
		return name;
	}

	// Null when it is not among the recent projects.
	public String location() {
		return location;
	}

	/**
	 * Call listener through executor when the unsaved files, the
	 * diagnostics, what runs, the files the last build read or the
	 * conflicts change; changes before the call is made are heard once.
	 * null stops listening.
	 */
	public void setListener(Executor executor, Runnable listener) {
		this.executor = executor;
		this.listener = listener;
		announced = state();
	}

	/** Whether listener is the one set last. */
	public boolean tells(Runnable listener) {
		return this.listener == listener;
	}

	/**
	 * Run beforeReading on the main thread before the texts are read for
	 * use elsewhere: a save, a copy, a run, the wallpaper. Whatever still
	 * changes a text, as a number being tuned, ends there.
	 */
	public void setBeforeReading(Runnable beforeReading) {
		this.beforeReading = beforeReading;
	}

	/**
	 * Run paused on the main thread once no text changed for {@link
	 * #FLUSH_DELAY}, at most twice as long after the last change; null
	 * stops it.
	 */
	public void setPaused(Runnable paused) {
		this.paused = paused;
	}

	// Not with the journal's timer: every build sends the text there and
	// ends it. One waits at a time, as there.
	private void awaitPause() {
		if (paused == null || pausing) {
			return;
		}
		pausing = true;
		int at = edits;
		later.post(() -> {
			pausing = false;
			if (at != edits) {
				awaitPause();
			} else if (paused != null) {
				paused.run();
			}
		}, FLUSH_DELAY);
	}

	private void beforeReading() {
		if (beforeReading != null) {
			beforeReading.run();
		}
	}

	// The root when null; only that folder is listed.
	public Folder list(ProjectPath folder) {
		return list(store, folder);
	}

	private static Folder list(ProjectStore store, ProjectPath folder) {
		ProjectStore.Listing listing = store.list(folder);
		if (!(listing instanceof ProjectStore.Entries entries)) {
			return new Folder(List.of(), listing == null
					? Said.of(Said.Kind.FOLDER_GONE_SINCE)
					: ((ProjectStore.Unlisted) listing).said());
		}
		List<Item> items = new ArrayList<>();
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			ProjectParseResult<ProjectPath> path = ProjectPath.parse(
					folder != null ? folder + "/" + name : name);
			// A name no path can spell, like ".git", cannot be used.
			if (path.isSuccess() &&
					name.equals(path.value().getFileName())) {
				items.add(new Item(path.value(), entry.folder(),
						entry.size(), entry.modified()));
			}
		}
		Collections.sort(items, (a, b) -> a.folder() != b.folder()
				? a.folder() ? -1 : 1
				: compareNames(a.path().getFileName(),
						b.path().getFileName()));
		return new Folder(items, null);
	}

	/** Takes each folder of a walk; return whether to go on. */
	public interface Walker {
		boolean take(Folder folder);
	}

	/**
	 * Tell walker what is in the folder at path, the root when null, and in
	 * every folder below it, the nearest first and each read once, until it
	 * wants no more. Names that start with a dot are left out, and a folder
	 * that cannot be read is told with its problem. Off the main thread.
	 */
	public void walk(ProjectPath path, Walker walker) {
		walk(store.walk(), path, null, walker);
	}

	/**
	 * As {@link #walk}, for the folder at path and then each folder
	 * around it up to the root: the files beside and below path, then
	 * beside and below its parent, and so on, each folder read once.
	 */
	public void walkOutward(ProjectPath path, Walker walker) {
		ProjectStore walk = store.walk();
		ProjectPath done = null;
		for (ProjectPath at = path;; at = parent(at)) {
			if (!walk(walk, at, done, walker) || at == null) {
				return;
			}
			done = at;
		}
	}

	private static ProjectPath parent(ProjectPath path) {
		String text = path.toString();
		int slash = text.lastIndexOf('/');
		return slash < 0 ? null : ProjectPath.parse(
				text.substring(0, slash)).value();
	}

	// Whether the walker wants more; the folder skip is not entered.
	private static boolean walk(ProjectStore walk, ProjectPath path,
			ProjectPath skip, Walker walker) {
		List<ProjectPath> folders = new ArrayList<>();
		folders.add(path);
		for (int i = 0; i < folders.size(); ++i) {
			Folder listed = list(walk, folders.get(i));
			List<Item> items = new ArrayList<>();
			for (Item item : listed.items()) {
				if (!ProjectPath.isHidden(item.path().getFileName())) {
					items.add(item);
					if (item.folder() && !item.path().equals(skip)) {
						folders.add(item.path());
					}
				}
			}
			if (!walker.take(new Folder(items, listed.said()))) {
				return false;
			}
		}
		return true;
	}

	// Its files as stored, without what is unsaved, to read off the main
	// thread and off the project's queue: a slow read holds up no save.
	// Changes go through the project.
	public ProjectStore files() {
		return store;
	}

	// Its files with what is unsaved, as they are now, to read off the main
	// thread.
	public ProjectFiles edited() {
		return new Edited(snapshot(), journaled());
	}

	// The stored text of a small file, or null. Off the main thread.
	public String text(ProjectPath path) {
		return store.read(path, Document.MAX_BYTES) instanceof Content content
				? SourceText.decode(content.bytes()) : null;
	}

	public record Manifest(ProjectPath entry, Said problem) {
		private static final Manifest NO_MEMORY = new Manifest(null,
				Said.of(Said.Kind.TOO_LARGE_FOR_DEVICE));
	}

	/**
	 * The manifest in folder, "" for the root, with its entry as a path
	 * from the root; null where there is none. Off the main thread.
	 */
	public Manifest manifest(String folder) {
		return lone != null ? null : manifest(folder, store);
	}

	static Manifest manifest(String folder, ProjectFiles files) {
		ProjectPath path = folder.isEmpty() ? ProjectManifest.FILE
				: ProjectPath.of(folder + "/" + ProjectManifest.FILE);
		Read read = files.read(path, Document.MAX_BYTES);
		return ProjectFiles.isNoMemory(read) ? Manifest.NO_MEMORY
				: read instanceof Content content
				? Room.orElse(() -> manifest(folder, content),
						Manifest.NO_MEMORY)
				: null;
	}

	/** The main shader of folder, or null. Off the main thread. */
	public ProjectPath mainShader(String folder) {
		return mainShader(folder, store::isFile);
	}

	/** The same where there says which files are there. */
	public ProjectPath mainShader(String folder,
			ProjectManifest.There there) {
		Manifest manifest = manifest(folder);
		return ProjectManifest.mainShader(folder, manifest != null
				? manifest.entry() : null, there);
	}

	/**
	 * The folder below the root whose main shader file is, the outermost
	 * of several, or null.
	 */
	String mainFolder(ProjectPath file) {
		String path = file.toString();
		for (int end = path.indexOf('/'); end > 0;
				end = path.indexOf('/', end + 1)) {
			String folder = path.substring(0, end);
			if (file.equals(mainShader(folder))) {
				return folder;
			}
		}
		return null;
	}

	private static Manifest manifest(String folder, Content content) {
		String text = SourceText.decode(content.bytes());
		if (text == null) {
			return new Manifest(null, Said.of(Said.Kind.NOT_TEXT));
		}
		ProjectParseResult<ProjectManifest> manifest =
				ProjectManifest.parse(text);
		return manifest.isSuccess()
				? new Manifest(folder.isEmpty() ? manifest.value().entry()
						: ProjectPath.of(folder + "/" +
								manifest.value().entry()), null)
				: new Manifest(null, manifest.diagnostic().words());
	}

	// The manifest of a folder completes the names of the files in the root
	// that may be shaders, once they are listed.
	public Syntax syntax(ProjectPath path) {
		if (lone != null || !ProjectManifest.FILE.equals(path)) {
			return EditorLanguage.syntax(language(path));
		}
		if (language(path) != ShaderLanguage.JSON) {
			return EditorLanguage.syntax(language(path));
		}
		ManifestSyntax syntax = new ManifestSyntax();
		worker.execute(() -> {
			List<String> names = new ArrayList<>();
			for (Item item : list(null).items()) {
				String name = item.path().toString();
				if (!item.folder() &&
						FileKind.hint(name, null) == FileKind.TEXT &&
						ShaderLanguage.of(name).runs()) {
					names.add(name);
				}
			}
			main.execute(() -> syntax.setFiles(names));
		});
		return syntax;
	}

	/** Tell done whether there is a file or folder at path. */
	public void exists(ProjectPath path, Callback<Boolean> done) {
		worker.execute(() -> {
			boolean there = store.exists(path);
			main.execute(() -> done.done(there));
		});
	}

	/** The storage to ask about many files, see {@link ProjectStore#walk}. */
	public ProjectStore walk() {
		return store.walk();
	}

	// The root when null; none when there is no such file.
	public ProjectStore.Offers offers(ProjectPath path) {
		return store.offers(path);
	}

	/**
	 * Open path as a document of the text its journal kept, which starts
	 * unsaved, or of its stored text, unless it is in memory already. size
	 * is as the listing told it, or {@link ProjectStore#UNKNOWN}. done gets
	 * null once {@link #document} has it, or why it cannot be edited. The
	 * document stays at least until done, and that of everyone else who
	 * asked meanwhile, returned: {@link #show} it there, or it may leave
	 * memory again for the budget. A document in memory is looked at first,
	 * as when the app returns, so one changed elsewhere is read again, and
	 * one gone elsewhere without unsaved text is opened as any file that is
	 * gone.
	 */
	public void load(ProjectPath path, long size, Callback<Said> done) {
		FileRecord kept = loaded(path);
		if (kept != null) {
			kept.whenIdle(() -> check(kept, new HashSet<>(), () -> {
				// What was found gone leaves memory, unless shown.
				trim();
				opened(path, size, done);
			}));
			return;
		}
		opened(path, size, done);
	}

	private void opened(ProjectPath path, long size, Callback<Said> done) {
		FileRecord present = loaded(path);
		if (present != null) {
			recent.remove(path);
			recent.add(path);
			++present.awaited;
			main.execute(() -> {
				--present.awaited;
				done.done(null);
				trim();
			});
			return;
		}
		List<Callback<Said>> joined = opening.get(path);
		if (joined != null) {
			joined.add(done);
			return;
		}
		joined = new ArrayList<>();
		joined.add(done);
		opening.put(path, joined);
		FileRecord record = record(path);
		record.whenIdle(() -> open(record, size));
	}

	/** The texts of the files in memory, to tell later which were edited. */
	public Map<ProjectPath, Text> texts() {
		var texts = new HashMap<ProjectPath, Text>();
		for (var path : records.keySet()) {
			Document document = document(path);
			if (document != null) {
				texts.put(path, document.text());
			}
		}
		return texts;
	}

	// With its text, selection and undo history, while in memory, else null.
	public Document document(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null ? record.document() : null;
	}

	// The document of path, which is in memory, stays there until what is
	// returned runs, as while load's callback does.
	public Runnable keep(ProjectPath path) {
		FileRecord record = loaded(path);
		++record.awaited;
		return () -> {
			--record.awaited;
			trim();
		};
	}

	// Where path was left: what CodeView.scroll() returned, or null.
	public int[] scroll(ProjectPath path) {
		return openedFiles.scroll(path);
	}

	// The file in the editor is left or about to be: its scroll is where it
	// is shown again. Not for a file that is not in memory, or gone.
	public void keepPlace(ProjectPath path, int[] scroll) {
		if (document(path) != null && scroll != null) {
			openedFiles.keep(path, scroll);
			keepSelection(false);
		}
	}

	// path is in the editor, and is of the row of what runs; whether that
	// changed anything.
	public boolean look(ProjectPath path) {
		boolean changed = openedFiles.look(running, path);
		if (changed) {
			keepSelection(false);
		}
		return changed;
	}

	// The files opened in the shader that runs, it first, then the others
	// in the order opened; none while nothing runs.
	public List<ProjectPath> row() {
		return running != null ? openedFiles.row(running) : List.of();
	}

	// The file looked at last before path, of the row while something runs, or
	// null.
	public ProjectPath before(ProjectPath path) {
		return openedFiles.before(running, path);
	}

	// path cannot be opened: it leaves every row.
	public void forget(ProjectPath path) {
		openedFiles.forget(path);
		keepSelection(false);
	}

	/**
	 * Hand done those of texts whose update waits. Asked on the projects'
	 * queue, behind what follows a rename or move of their copy.
	 */
	public void waits(Collection<ProjectPath> texts,
			Callback<Set<ProjectPath>> done) {
		List<ProjectPath> asked = new ArrayList<>(texts);
		worker.execute(() -> {
			Set<ProjectPath> waiting = new HashSet<>();
			for (ProjectPath text : asked) {
				if (HalfUpdate.waits(store, HalfUpdate.copyOf(text))) {
					waiting.add(text);
				}
			}
			main.execute(() -> done.done(waiting));
		});
	}

	/** An update of copy waits, or is about to be written. */
	public void startUpdate(ProjectPath copy) {
		over.remove(copy);
	}

	/**
	 * The update of copy is over: its texts leave every row, and what is
	 * typed in them and not saved goes into the library's files.
	 */
	public void forgetUpdate(ProjectPath copy) {
		over.add(copy);
		for (ProjectPath path : unsaved()) {
			if (copy.equals(HalfUpdate.copyOf(path))) {
				carry(path);
			}
		}
		openedFiles.follow(new Journal.Move(HalfUpdate.folder(copy), null));
		keepSelection(false);
		// Said even where nothing looks different: the rows ask storage
		// which texts still wait.
		announced = null;
		changed();
	}

	/**
	 * The update of text is over: what is typed in it and not saved goes
	 * into the library's file, as one edit of it; now where both are in
	 * memory.
	 */
	public void carry(ProjectPath text) {
		over.add(HalfUpdate.copyOf(text));
		carry(text, false);
	}

	// follows: the editor goes from text to the library's file, whose caret
	// then is where that of text is.
	private void carry(ProjectPath text, boolean follows) {
		FileRecord from = records.get(text);
		if (from == null || !from.edited() &&
				(!follows || from.document() == null)) {
			return;
		}
		ProjectPath to = HalfUpdate.target(text);
		if (from.document() != null && from.side().text() != null &&
				loaded(to) != null) {
			carry(from, loaded(to), from.side().text(), follows);
			return;
		}
		// Now where it can be: later one may type there already.
		boolean waits = follows && loaded(to) == null;
		if (follows && !waits && from.document() != null) {
			follow(from, loaded(to));
		}
		load(text, ProjectStore.UNKNOWN, unopened -> {
			if (loaded(text) == null) {
				return;
			}
			Runnable kept = keep(text);
			load(to, ProjectStore.UNKNOWN, problem -> {
				FileRecord typed = loaded(text);
				String of = typed.side().read();
				Text known = typed.side().text();
				Runnable keptTo = loaded(to) != null ? keep(to) : null;
				worker.execute(() -> {
					Text base = known != null ? known : texts.base(text, of);
					main.execute(() -> {
						// Else the file is gone, and the text stays unsaved.
						if (keptTo != null) {
							// Carried by another call meanwhile, it was
							// typed on over what that carried.
							Text since = typed.side().text();
							// Nor from under who types there meanwhile.
							carry(typed, loaded(to), since != null ? since
									: base, waits && loaded(to).asCame());
							keptTo.run();
						}
						kept.run();
					});
				});
			});
		});
	}

	private void carry(FileRecord from, FileRecord to, Text base,
			boolean follows) {
		Document document = from.document();
		String typed = document.text().toString();
		if (document.isModified()) {
			boolean asCame = to.asCame();
			edit(to.document(), LineMerge.typed(base != null
							? base.toString() : null, typed,
					to.document().text().toString()));
			if (asCame) {
				to.cameNow();
			}
			// Its journal is there before the other goes.
			flush(to);
			from.given();
			flush(from);
			changed();
		}
		if (follows) {
			follow(from, to);
		}
	}

	private void follow(FileRecord from, FileRecord to) {
		Document.Selection at = from.document().selection();
		String text = from.document().text().toString();
		String there = to.document().text().toString();
		to.document().select(
				LineMerge.place(text, there, at.anchor()),
				LineMerge.place(text, there, at.head()));
		keepPlace(to.path, scroll(from.path));
	}

	// As one step, of what differs alone.
	private static void edit(Document document, String text) {
		String is = document.text().toString();
		int most = Math.min(is.length(), text.length());
		int start = 0;
		while (start < most && is.charAt(start) == text.charAt(start)) {
			++start;
		}
		int end = 0;
		while (end < most - start && is.charAt(is.length() - 1 - end) ==
				text.charAt(text.length() - 1 - end)) {
			++end;
		}
		if (start + end < Math.max(is.length(), text.length())) {
			document.replace(start, is.length() - end, Text.of(
					text.substring(start, text.length() - end)));
		}
	}

	/** The editor leaves path, or its screen ends. */
	public void left(ProjectPath path) {
		ProjectPath copy = HalfUpdate.copyOf(path);
		if (copy != null && over.contains(copy)) {
			carry(path, true);
		}
	}

	/**
	 * Whether the text of an update at path is over and became the file at
	 * to: what is typed in it until it is left is typed in that one.
	 */
	public boolean became(ProjectPath path, ProjectPath to) {
		ProjectPath copy = HalfUpdate.copyOf(path);
		return copy != null && over.contains(copy) &&
				to.equals(HalfUpdate.target(path));
	}

	/**
	 * Run runs, the copy of what ran, and load shown, the copy of the file
	 * in the editor, with the selection and the scroll that file had,
	 * as a file opened again comes back where it was; done after. Without
	 * runs what ran goes on.
	 */
	public void takeCopy(ProjectPath runs, ProjectPath shown,
			Document.Selection selection, int[] scroll, Runnable done) {
		if (runs != null) {
			runThisFile(runs);
		}
		load(shown, ProjectStore.UNKNOWN, problem -> {
			Document document = problem == null ? document(shown) : null;
			if (document != null && selection.end() <=
					document.text().length()) {
				document.select(selection.anchor(), selection.head());
				keepPlace(shown, scroll);
			}
			done.run();
		});
	}

	/**
	 * What the file at path is now: what was said of it, else GLSL where it
	 * runs or the last build compiled it, else by its ending.
	 */
	public ShaderLanguage language(ProjectPath path) {
		ShaderLanguage said = languages.get(path);
		if (said != null) {
			return said;
		}
		ShaderLanguage named = ShaderLanguage.shown(path.getFileName());
		// A file opened by itself runs whatever it is: that makes no shader
		// of a Markdown or JSON file.
		if (path.equals(running) && named != ShaderLanguage.UNSUPPORTED &&
				(lone == null || named != ShaderLanguage.MARKDOWN &&
						named != ShaderLanguage.JSON)) {
			return ShaderLanguage.GLSL;
		}
		// What runs is decided above, not by its own build.
		FileRole.Kind kind = path.equals(running) ? null : readAs(path);
		if (kind == FileRole.Kind.TEXT) {
			return ShaderLanguage.TEXT;
		}
		return kind != null && kind != FileRole.Kind.TEXTURE &&
				kind != FileRole.Kind.SONG
				? ShaderLanguage.GLSL : named;
	}

	/**
	 * Whether what is typed in the file at path can change the picture: by
	 * its language, or since the running shader reads it as text.
	 */
	public boolean changesPicture(ProjectPath path) {
		ShaderLanguage is = language(path);
		return is.changesPicture() || is == ShaderLanguage.TEXT &&
				readAs(path) == FileRole.Kind.TEXT;
	}

	// What the file at path is to the running shader, or null. A build of
	// what ran before says nothing of what runs now.
	private FileRole.Kind readAs(ProjectPath path) {
		if (running != null && running.equals(usedFor)) {
			for (Used one : used) {
				if (one.path().equals(path) && one.role() != null) {
					return one.role().kind();
				}
			}
		}
		return null;
	}

	/** What was said of the file at path, or null. */
	public ShaderLanguage chosenLanguage(ProjectPath path) {
		return languages.get(path);
	}

	/**
	 * Take the file at path as language while it is in the editor or runs.
	 * Nothing is run by it.
	 */
	public void chooseLanguage(ProjectPath path, ShaderLanguage language) {
		if (languages.put(path, language)) {
			keepLanguages();
			changed();
			reading.run();
		}
	}

	/**
	 * Whether Run this file is offered for the file at path: not while it
	 * runs, always for a shader's ending, else where it is GLSL.
	 */
	public boolean offersRun(ProjectPath path) {
		ShaderLanguage listed = ShaderLanguage.listed(path.getFileName());
		return !path.equals(running) && HalfUpdate.copyOf(path) == null &&
				listed != ShaderLanguage.UNSUPPORTED &&
				!ShaderLanguage.holdsNoShader(path.getFileName()) &&
				(listed == ShaderLanguage.GLSL ||
						language(path) == ShaderLanguage.GLSL);
	}

	/**
	 * The editor turns to another project or item: of the file shown,
	 * what was said holds only if it runs.
	 */
	public void leftEditor() {
		// A file opened by itself runs only while it is open.
		if (languages.retain(null, lone == null ? running : null)) {
			keepLanguages();
		}
	}

	// What is neither shown nor running anymore counts by its ending again.
	private void dropLanguages() {
		if (languages.retain(shown, running)) {
			keepLanguages();
		}
	}

	private void keepLanguages() {
		byte[] bytes = languages.encode();
		worker.execute(() -> sessions.setLanguages(id, bytes));
	}

	// After opening, the file shown last.
	public ProjectPath shown() {
		return shown;
	}

	// Null when it is not in memory. When another file was shown,
	// everything typed goes to the journal now.
	public Document show(ProjectPath path) {
		if (!Objects.equals(path, shown)) {
			if (shown != null && became(shown, path)) {
				// Before the text shown may leave memory.
				carry(shown, true);
			}
			shown = path;
			// The scope of the file shown now asks for itself.
			reading = () -> {
			};
			included = IncludedNames.NONE;
			dropLanguages();
			persist();
		}
		if (loaded(path) != null) {
			use(path);
		}
		return document(path);
	}

	// What storage holds of path while its document has no unsaved text.
	public String stored(ProjectPath path) {
		FileRecord record = loaded(path);
		return record != null && !record.edited() ? record.base() : null;
	}

	// The modified documents and the files not in memory with a journal.
	public Set<ProjectPath> unsaved() {
		Set<ProjectPath> unsaved = new HashSet<>();
		for (FileRecord record : records.values()) {
			if (record.unsaved()) {
				unsaved.add(record.path);
			}
		}
		return unsaved;
	}

	/**
	 * Keep what changed of the texts, the file shown and the file chosen to
	 * run now instead of after {@link #FLUSH_DELAY}: a modified document in
	 * the journal, one without unsaved text by removing its journal. What
	 * the session could not keep is sent again by the next call.
	 */
	public void persist() {
		persist(false);
	}

	// At a fence, close and flush(done), everything not acknowledged is
	// sent, also what is on its way: the fence does not depend on main
	// having heard how an earlier write went.
	private void persist(boolean fence) {
		keepSelection(fence);
		for (FileRecord record : new ArrayList<>(records.values())) {
			flush(record, fence);
		}
	}

	/**
	 * Count the project as the one open last, opened now. A failure is told
	 * by {@link #unkept} and sent again by the next {@link #persist}.
	 */
	public void remember() {
		opened = System.currentTimeMillis();
		keepSelection(false);
	}

	// Why the selection or that this is the project open last is not kept
	// for the next start, or null.
	public String unkept() {
		return unkept;
	}

	// Each part kept once the worker says it is. One write at a time,
	// except at a fence, which also writes what the write on its way would
	// make other than it is now.
	private void keepSelection(boolean fence) {
		if (sending != null && !fence) {
			return;
		}
		Selection sent = new Selection(shown, chosen, opened,
				openedFiles.version());
		Selection on = sending != null ? sending : kept;
		boolean showing = !Objects.equals(sent.shown(), kept.shown()) ||
				!Objects.equals(sent.shown(), on.shown());
		boolean choosing = !Objects.equals(sent.chosen(), kept.chosen()) ||
				!Objects.equals(sent.chosen(), on.chosen());
		boolean lasting = sent.opened() != kept.opened() ||
				sent.opened() != on.opened();
		boolean placing = sent.files() != kept.files() ||
				sent.files() != on.files();
		if (!showing && !choosing && !lasting && !placing) {
			return;
		}
		sending = sent;
		byte[] files = placing ? openedFiles.encode() : null;
		worker.execute(() -> {
			boolean shownKept = !showing ||
					sessions.setShown(id, sent.shown());
			boolean chosenKept = !choosing ||
					sessions.setRunning(id, sent.chosen());
			boolean filesKept = !placing || sessions.setOpened(id, files);
			// A project that is not listed has no time to keep.
			boolean lastKept = !lasting || sessions.setLast(id) &&
					(sessions.recent(id) == null ||
							sessions.touch(id, sent.opened()));
			main.execute(() -> {
				// The answer to the last one sent tells.
				if (sending != sent) {
					return;
				}
				sending = null;
				kept = new Selection(
						shownKept ? sent.shown() : kept.shown(),
						chosenKept ? sent.chosen() : kept.chosen(),
						lastKept ? sent.opened() : kept.opened(),
						filesKept ? sent.files() : kept.files());
				unkept = shownKept && chosenKept && lastKept && filesKept
						? null
						: "the session cannot be written";
				// What changed while this was on its way is sent now, not
				// by whichever call comes next, if one does.
				if (!new Selection(shown, chosen, opened,
						openedFiles.version()).equals(sent)) {
					keepSelection(false);
				}
				changed();
			});
		});
	}

	/**
	 * The files whose unsaved text no save takes by itself: they cannot be
	 * written, are in conflict, or their last save failed. Any other goes to
	 * its file without being asked for.
	 */
	public Set<ProjectPath> stuck() {
		boolean writable = storage().access() == Access.AVAILABLE;
		Set<ProjectPath> stuck = new HashSet<>();
		for (FileRecord record : records.values()) {
			if (writable ? record.stuck() : record.unsaved()) {
				stuck.add(record.path);
			}
		}
		return stuck;
	}

	/**
	 * {@link #persist}, and call done once the journal acknowledged every
	 * text as it is now and it is durable, or {@link #unprotected} tells
	 * why not. For when the app goes to the background.
	 */
	public void flush(Runnable done) {
		persist(true);
		texts.sync(synced -> {
			unsynced = synced ? null : Said.of(Said.Kind.NO_SYNC);
			changed();
			done.run();
		});
	}

	/**
	 * Why unsaved text is not kept in the journal, or null. Also when the
	 * journals could not all be read: a file may then have unsaved text that
	 * nothing shows, until {@link #refresh} could read them.
	 */
	public Said unprotected() {
		for (FileRecord record : records.values()) {
			if (record.failure() != null) {
				return Said.of(Said.Kind.UNPROTECTED, record.path.toString(),
						record.failure());
			}
		}
		return unsynced != null ? unsynced : unscanned
				? Said.of(Said.Kind.MAY_BE_MISSING)
				: null;
	}

	/**
	 * Whether the journal of path, as the worker acknowledged, holds exactly
	 * the unsaved text the file has, or is gone when it has none. False
	 * while typing waits for its flush, while a write is on its way, and
	 * after one failed.
	 */
	public boolean settled(ProjectPath path) {
		FileRecord record = records.get(path);
		return record == null || record.settled();
	}

	/**
	 * Save every file with unsaved text, and mark each document saved as it
	 * was when its text was taken. A file changed elsewhere is saved only
	 * when the user chose to keep their edits. A text no file
	 * can hold, as one with half of a surrogate pair, fails with the place
	 * of the character and stays unsaved. What is done with each file is
	 * decided when its save can start, after whatever else worked on it. A
	 * file without unsaved text is never written, with one exception: when
	 * explicit, the file shown is looked at first; gone, it is written again
	 * ({@link Created}); changed, its document takes the stored text
	 * ({@link Reread}); unreadable, that fails. Other files without unsaved
	 * text are left as storage has them: no save brings one back. When not
	 * explicit, why a file could not be saved is told once.
	 */
	public void save(boolean explicit, Callback<Map<ProjectPath, Outcome>> done) {
		beforeReading();
		persist();
		Map<ProjectPath, Outcome> outcomes = new LinkedHashMap<>();
		int[] left = {1};
		Runnable finished = () -> {
			if (--left[0] == 0) {
				trim();
				changed();
				done.done(outcomes);
			}
		};
		for (FileRecord record : new ArrayList<>(records.values())) {
			ProjectPath path = record.path;
			++left[0];
			// Decided when it can start, from what the file is then: not behind
			// another operation, which may have found the file changed, or behind
			// an undo.
			record.whenIdle(() -> save(record, explicit, false, outcome -> {
				boolean news = record.refuse(outcome instanceof Failed failed
						? failed.said()
						: outcome instanceof Conflict open &&
								open.said().kind() ==
										Said.Kind.CONFLICTS_OPEN
						? open.said()
						: outcome instanceof Unreadable unread
								? unread.said() : null);
				if (outcome != null && (explicit || news)) {
					outcomes.put(path, outcome);
				}
				finished.run();
			}));
		}
		afterWorker(finished);
	}

	/**
	 * Save the unsaved text of path alone, as an explicit {@link
	 * #save(boolean, Callback)} does; done gets null where it has none.
	 */
	public void save(ProjectPath path, Callback<Outcome> done) {
		beforeReading();
		persist();
		FileRecord record = records.get(path);
		if (record == null || !record.unsaved()) {
			done.done(null);
			return;
		}
		record.whenIdle(() -> save(record, true, false, outcome -> {
			trim();
			changed();
			done.done(outcome);
		}));
	}

	// Only the files the user has not decided about yet.
	public Map<ProjectPath, Said> conflicts() {
		Map<ProjectPath, Said> conflicts = new HashMap<>();
		for (FileRecord record : records.values()) {
			Said conflict = record.conflict();
			if (conflict != null) {
				conflicts.put(record.path, conflict);
			}
		}
		return conflicts;
	}

	// What was found in its place is found(path).
	public Said conflict(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null ? record.conflict() : null;
	}

	/**
	 * The files with unsaved text that no listing can be counted on to
	 * show: storage was last found not to hold them (deleted or renamed
	 * elsewhere, or under a folder that was), or could not be asked at all
	 * (the provider is gone, its permission was taken back, or the folder
	 * opened was renamed elsewhere).
	 */
	public Set<ProjectPath> missing() {
		Set<ProjectPath> missing = new HashSet<>();
		for (FileRecord record : records.values()) {
			if (record.edited() &&
					(record.found == FileTexts.Found.MISSING ||
							record.found == FileTexts.Found.UNAVAILABLE)) {
				missing.add(record.path);
			}
		}
		return missing;
	}

	/**
	 * Look for changes made elsewhere: forget what listings told and look at
	 * every file in memory or with unsaved text. Unsaved text whose base
	 * storage does not hold anymore is in conflict, at the revision seen
	 * now; unsaved text storage holds exactly is saved; a document without
	 * unsaved text gets the stored text when it changed, as one change that
	 * can be undone. Then find what runs. A build prepared before is not of
	 * this storage anymore. done gets the files read again.
	 */
	public void refresh(Callback<Set<ProjectPath>> done) {
		persist();
		renew();
		++refreshing;
		worker.execute(store::forgetListings);
		Set<ProjectPath> reread = new HashSet<>();
		// What runs is found once every check was taken.
		int[] left = {1};
		Runnable checked = () -> {
			if (--left[0] == 0) {
				renew();
				// What was found gone leaves memory.
				trim();
				updateRunning(() -> {
					done.done(reread);
					if (--refreshing == 0) {
						List<Runnable> waited = new ArrayList<>(refreshed);
						refreshed.clear();
						for (Runnable then : waited) {
							then.run();
						}
					}
				});
			}
		};
		for (FileRecord record : new ArrayList<>(records.values())) {
			++left[0];
			record.whenIdle(() -> check(record, reread, checked));
		}
		if (unscanned) {
			// The journals could not all be read before: looked at again, for the
			// files nothing is known of yet.
			++left[0];
			texts.journals(new HashSet<>(records.keySet()), journals -> {
				take(journals);
				changed();
				checked.run();
			});
		}
		afterWorker(checked);
	}

	/**
	 * Undo leads no further back than to what paths hold now, also where
	 * they are opened again. Unsaved text in conflict with storage keeps its
	 * history: what it was typed over is not in the file any more.
	 */
	public void forgetHistory(Collection<ProjectPath> paths) {
		for (ProjectPath path : paths) {
			FileRecord record = records.get(path);
			Document document = record != null ? record.document() : null;
			if (document == null) {
				// Opening would make steps of what reloads replaced, too.
				texts.forgetAll(path);
			} else if (conflict(path) == null) {
				document.forgetHistory();
				record.historyAt = -1;
				flush(record);
			}
		}
	}

	/**
	 * Read path again from storage into its document, as one change that
	 * can be undone; text typed after the call is kept instead, also when
	 * the read waits for a save or a check. Unsaved text not in memory is
	 * opened first, so undo brings it back. The journal is written first and
	 * put aside before the stored text is taken: it is kept while undo or
	 * redo lead to the text, also across the process, and what is typed
	 * afterwards is kept like any unsaved text. When the journal cannot hold
	 * the text first, nothing is replaced. done gets null, or why the text
	 * is as it was.
	 */
	public void reload(ProjectPath path, Callback<Said> done) {
		reload(path, false, null, false, done);
	}

	private void reload(ProjectPath path, boolean expect, String seen,
			boolean merge, Callback<Said> done) {
		// It is written for an update that waits.
		if (HalfUpdate.copyOf(path) != null) {
			startUpdate(HalfUpdate.copyOf(path));
		}
		FileRecord record = record(path);
		if (record.document() == null && record.edited()) {
			// The user consents to losing the unsaved text as the journal has it:
			// what is typed once it is in memory, also by whoever asked for it
			// before, stays.
			load(path, ProjectStore.UNKNOWN, problem -> {
				if (problem != null) {
					done.done(problem);
					return;
				}
				Document asked = record.document();
				int at = record.opened();
				record.whenIdle(() -> reload(record, asked, at, expect,
						seen, merge, done));
			});
			return;
		}
		// The user consents to losing the text the document has now: what is
		// typed from here on stays, however long the read waits.
		Document asked = record.document();
		int at = asked != null ? asked.revision() : -1;
		record.whenIdle(() -> reload(record, asked, at, expect, seen,
				merge, done));
	}

	/**
	 * Resolve the conflict of path as the user saw it at revision seen:
	 * reload the stored text, keep the unsaved text so the next save
	 * overwrites that revision, or merge both, see {@link StoredMerge}, which
	 * is the first step of a new history: Undo leads to the text as it was,
	 * with the conflict, and no further.
	 * What is typed meanwhile, or a batch that is open, leaves the text as
	 * it is and in conflict. Nothing happens when the file is not in
	 * conflict at seen anymore, or when what storage holds in its place is
	 * no text: a picture, or a file too large, is neither reloaded nor
	 * written over by consent.
	 */
	public void resolve(ProjectPath path, Choice choice, String seen) {
		resolve(path, choice, seen, problem -> {
		});
	}

	// done gets why nothing changed, also where the file changed again before
	// the bar showed that, else null.
	public void resolve(ProjectPath path, Choice choice, String seen,
			Callback<Said> done) {
		FileRecord record = records.get(path);
		// Only what the user can have seen and can decide: a text at the
		// revision named, or no file. Never a revision of what is no text,
		// which nothing showed them.
		if (record == null || !record.decides() ||
				!Objects.equals(seen, record.seen)) {
			done.done(record != null && record.decides()
					? Said.of(Said.Kind.CHANGED_AGAIN)
					: null);
			return;
		} else if (choice != Choice.KEEP) {
			reload(path, true, seen, choice == Choice.MERGE, done);
			return;
		}
		record.consent(seen);
		if (record.document() != null) {
			flush(record);
		} else {
			texts.header(new Journal.Header(path, seen, true, seen,
					record.lineage()), kept -> {
						record.headerKept(kept);
						changed();
					});
		}
		changed();
		done.done(null);
	}

	/**
	 * Why the unsaved text of path could not be read when it was opened, or
	 * null. The file then counts as unsaved, its document has the stored
	 * text, and the journal stays until {@link #dismiss}. Once the text is
	 * edited, that journal is put aside before the new text is kept under
	 * its name: undo leads to it once it can be read.
	 */
	public Said unreadable(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null ? record.unreadable() : null;
	}

	/**
	 * Whether the unreadable text of path is damaged, so that reading it
	 * again finds the same and {@link #dismiss} gives it up. Else the device
	 * had no memory to read it: it may be whole, and is only ever read
	 * again, by {@link #reread}.
	 */
	public boolean damaged(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.damaged();
	}

	/**
	 * Read the unreadable text of path once more: its document leaves memory
	 * and the file is opened again. done gets what {@link #load} tells;
	 * nothing happens to a document that was edited since.
	 */
	public void reread(ProjectPath path, Callback<Said> done) {
		FileRecord record = records.get(path);
		if (record == null || record.unreadable() == null ||
				record.edited() || record.pending() != null) {
			main.execute(() -> done.done(unreadable(path)));
			return;
		}
		if (record.document() != null) {
			drop(record);
		}
		load(path, ProjectStore.UNKNOWN, done);
	}

	// The journal is deleted only when it is damaged; one that was put
	// aside by text typed since stays too.
	public void dismiss(ProjectPath path) {
		FileRecord record = records.get(path);
		if (record == null || !record.damaged()) {
			return;
		}
		texts.dismiss(path, removed -> {
			if (removed) {
				record.dismissed();
				if (!record.needed() && records.get(path) == record) {
					records.remove(path);
				}
			}
			changed();
		});
	}

	/**
	 * What ends the marks of a merge with the stored text that is open in
	 * the document of path, see {@link StoredMerge}, or null.
	 */
	public String openMerge(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null ? record.marks() : null;
	}

	/**
	 * Whether the document of path was merged with the stored text and no
	 * screen has shown that yet: this one does now.
	 */
	public boolean showsMerge(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.showsMerge();
	}

	/**
	 * How many places the merge the text of path has behind it took from
	 * the stored file by itself, as that alone had changed them.
	 */
	public int takenByMerge(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.document() != null
				? record.side().taken()
				: 0;
	}

	/**
	 * The words of the conflicts open in the document of path, of which
	 * nothing is said where the text before both is not known.
	 */
	public StoredMerge.Words mergeWords(ProjectPath path) {
		FileRecord record = records.get(path);
		String name = record.marks();
		Text text = record.document().text();
		FileRecord.Side now = record.side();
		FileRecord.Side before = record.document().isBehind() || now.again()
				? null
				: record.other();
		return () -> StoredMerge.words(before == null ? null
						: before.text() != null ? before.text()
						: texts.base(path, before.read()), text, name,
				now.text() != null ? now.text() : texts.base(path,
						now.read()));
	}

	/**
	 * Whether another merge has path: one of Git, as last seen, or the update
	 * of a library.
	 */
	public boolean isMerging(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.merging ||
				HalfUpdate.copyOf(path) != null;
	}

	// While path is in conflict, else null; null too when the file was
	// absent. The listener hears when it moves.
	public String seen(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.conflict() != null
				? record.seen
				: null;
	}

	// While its document is in memory, else null. A document without
	// unsaved text whose file is gone or no text keeps its text, but what
	// runs is made of the file as stored.
	public FileTexts.Found found(ProjectPath path) {
		FileRecord record = loaded(path);
		return record != null ? record.found : null;
	}

	/**
	 * Write the current text of each of paths, as its document, else its
	 * journal, else storage has it, to the same path in destination, where
	 * it must not exist yet. A stored file larger than a document may be is
	 * not read, and a text no file can hold is not written. done gets by
	 * path null, else why not. A copy asked for is made and answered also
	 * when the project closes meanwhile.
	 */
	public void copyTo(ProjectStore destination, Collection<ProjectPath> paths,
			Callback<Map<ProjectPath, Said>> done) {
		if (closed) {
			Map<ProjectPath, Said> problems = new LinkedHashMap<>();
			for (ProjectPath path : paths) {
				problems.put(path, Said.of(Said.Kind.FOLDER_CLOSED));
			}
			anyMain.execute(() -> done.done(problems));
			return;
		}
		moment().copyTo(destination, paths, done);
	}

	/** The texts as they are now, for a copy that is made meanwhile. */
	public Moment moment() {
		return new Moment();
	}

	/**
	 * The texts of the project as they were at one moment: what a copy
	 * takes, what it is found to read and what leaves the editor for it
	 * are all of that moment, whatever is typed since.
	 */
	public final class Moment {
		private final Map<ProjectPath, Text> texts = new HashMap<>();
		private final Set<ProjectPath> journaled;
		private final Set<ProjectPath> built = new LinkedHashSet<>();
		// What built is of: a copy of another file takes none of it.
		private final ProjectPath builtFor = usedFor;

		private Moment() {
			beforeReading();
			for (FileRecord record : records.values()) {
				if (record.document() != null) {
					texts.put(record.path, record.document().text());
				}
			}
			journaled = journaled();
			for (Used use : used) {
				built.add(use.path());
			}
		}

		public OpenProject project() {
			return OpenProject.this;
		}

		// The manifests a copy takes, as reads made them.
		private final Map<ProjectPath, byte[]> manifests = new HashMap<>();

		/**
		 * Tell done the files a copy of entry takes: what it reads, run or
		 * not, what the last build read, as a line half typed may end that
		 * reading early, shown, and what {@link Sharing#collect} adds. Null
		 * where this device has not the memory to find them all: a copy would
		 * lack files.
		 */
		public void reads(Builtins builtins, ProjectPath entry,
				ProjectPath shown, Callback<List<ProjectPath>> done) {
			anyWorker.execute(() -> {
				Map<ProjectPath, byte[]> made = new HashMap<>();
				List<ProjectPath> paths = Room.orElse(() ->
						reads(builtins, entry, shown, made), null);
				anyMain.execute(() -> {
					manifests.putAll(made);
					done.done(paths);
				});
			});
		}

		/** The numbers a copy of entry writes. On the queue. */
		OwnNumbers numbers(OwnNumbers.Source source, ProjectPath entry) {
			return source.of(new Edited(texts, journaled), entry);
		}

		private List<ProjectPath> reads(Builtins builtins, ProjectPath entry,
				ProjectPath shown, Map<ProjectPath, byte[]> made) {
			Set<ProjectPath> paths = new LinkedHashSet<>();
			if (entry.equals(builtFor)) {
				paths.addAll(built);
			}
			paths.add(entry);
			paths.add(shown);
			ProjectStore current = new Edited(texts, journaled);
			CapturedFiles read = Sharing.read(current, entry, builtins);
			for (SourceAssembly.Dependency used : read.dependencies()) {
				if (ProjectFiles.isNoMemory(read.read(used.path()))) {
					return null;
				}
			}
			// Also one that cannot be read: it fails the copy.
			for (SourceAssembly.Dependency used : read.dependencies()) {
				if (!used.marks() && current.exists(used.path())) {
					paths.add(used.path());
				}
			}
			Sharing all = Sharing.collect(current, read, entry, paths);
			for (Map.Entry<String, byte[]> file : all.files().entrySet()) {
				ProjectPath path = ProjectPath.of(file.getKey());
				paths.add(path);
				// One that cannot be read fails the copy.
				if (Sharing.isManifest(file.getKey()) &&
						file.getValue() != null &&
						!all.missing().contains(file.getKey())) {
					made.put(path, file.getValue());
				}
			}
			for (String name : all.missing()) {
				if (Sharing.isManifest(name)) {
					paths.add(ProjectPath.of(name));
				}
			}
			return new ArrayList<>(paths);
		}

		/**
		 * Copy the file or folder at from to to beside it, in the store
		 * opening makes on the queue: its texts as they were at this moment,
		 * with the numbers source chose for it, or a folder's main shader. A
		 * folder appears whole or not at all, see
		 * {@link ProjectStore#newFolder}; note names it until then. done
		 * gets null, else why nothing was copied.
		 */
		void copyBeside(Callable<ProjectStore> opening, ProjectPath from,
				ProjectPath to, boolean folder, OwnNumbers.Source source,
				Unzip.Unfinished note, Callback<Said> done) {
			Edited current = new Edited(Map.of(), journaled, true,
					store.walk());
			Set<ProjectPath> unsaved = unsaved();
			anyWorker.execute(() -> {
				Said problem;
				try {
					ProjectStore destination = opening.call();
					ProjectPath entry = folder ? mainShader(from.toString())
							: from;
					// Also without one: the other shaders have theirs.
					OwnNumbers numbers = numbers(source, entry);
					problem = folder
							? copyFolder(destination, from, to, unsaved,
									current, numbers, note)
							: copyFile(destination, from, to, current,
									numbers);
				} catch (OutOfMemoryError e) {
					problem = Said.of(Said.Kind.OUT_OF_MEMORY);
				} catch (Exception e) {
					problem = SafProjectFiles.said(e,
							Said.of(Said.Kind.LOST_FOLDER));
				}
				Said result = problem;
				anyMain.execute(() -> done.done(result));
			});
		}

		// With its photos, unless the copy of another has brought them there.
		private Said copyFile(ProjectStore destination, ProjectPath from,
				ProjectPath to, Edited current, OwnNumbers numbers)
				throws IOException {
			for (Map.Entry<ProjectPath, File> photo :
					numbers.photos(from).entrySet()) {
				if (destination.write(photo.getKey(), OwnNumbers.photo(
						photo.getKey(), photo.getValue()), null) instanceof
						ProjectStore.Refused refused && refused.refusal() !=
						ProjectStore.Refusal.CONFLICT) {
					return refused.said();
				}
			}
			return copy(from, to, null, current, numbers, destination);
		}

		private Said copyFolder(ProjectStore destination, ProjectPath from,
				ProjectPath to, Set<ProjectPath> unsaved, Edited current,
				OwnNumbers numbers, Unzip.Unfinished note) {
			// All of it is known first: nothing is made of what cannot be
			// copied whole.
			Set<ProjectPath> files = new LinkedHashSet<>();
			List<ProjectPath> folders = new ArrayList<>();
			Said problem = find(store.walk(), from, files, folders);
			if (problem != null) {
				return problem;
			}
			// Also the unsaved text of a file storage no longer has.
			for (ProjectPath path : unsaved) {
				if (path.toString().startsWith(from + "/")) {
					files.add(path);
				}
			}
			files.addAll(numbers.photos(from).keySet());
			ProjectStore.NewFolder made = destination.newFolder(to);
			if (made == null) {
				return Said.of(Said.Kind.NOTHING_CREATED);
			}
			made = note.noting(made, Said.Kind.NO_ROOM_TO_COPY);
			ProjectStore.Change change = made.begin();
			if (change instanceof ProjectStore.Refused refused) {
				return refused.said();
			}
			try {
				problem = fill(made, from, files, folders, current, numbers);
			} catch (OutOfMemoryError e) {
				problem = Said.of(Said.Kind.OUT_OF_MEMORY);
			} catch (RuntimeException e) {
				problem = SafProjectFiles.said(e,
						Said.of(Said.Kind.LOST_FOLDER));
			}
			return problem != null &&
					made.undo() instanceof ProjectStore.Refused refused
					? Said.of(Said.Kind.ALSO, problem, Said.of(
							Said.Kind.NOT_REMOVED_SAYS, made.at().toString(),
							refused.said()))
					: problem;
		}

		// Return why not everything in the folder is listed, or null.
		private Said find(ProjectStore read, ProjectPath folder,
				Set<ProjectPath> files, List<ProjectPath> folders) {
			ProjectStore.Listing listing = read.list(folder);
			if (!(listing instanceof ProjectStore.Entries entries)) {
				return Said.of(Said.Kind.NOT_LISTED_NAME,
						folder.getFileName());
			}
			for (ProjectStore.Entry entry : entries.entries()) {
				ProjectParseResult<ProjectPath> path = ProjectPath.parse(
						folder + "/" + entry.name());
				if (!path.isSuccess() || !entry.name().equals(
						path.value().getFileName())) {
					// Of a clone: the copy is a folder of its own.
					if (entry.name().equals(".git")) {
						continue;
					}
					return Said.of(Said.Kind.NAME_NOT_COPIED, entry.name());
				}
				if (entry.folder()) {
					folders.add(path.value());
					Said problem = find(read, path.value(), files, folders);
					if (problem != null) {
						return problem;
					}
				} else {
					files.add(path.value());
				}
			}
			return null;
		}

		// Return why not all of it is in made and that has its name, or null.
		private Said fill(ProjectStore.NewFolder made, ProjectPath from,
				Set<ProjectPath> files, List<ProjectPath> folders,
				Edited current, OwnNumbers numbers) {
			ProjectStore into = new ProjectStore() {
				@Override
				public Read read(ProjectPath path) {
					return null;
				}

				@Override
				public Change write(ProjectPath path, Source source,
						String expected) {
					return made.write(path, source, UNKNOWN);
				}

				@Override
				public Change write(ProjectPath path, byte[] bytes,
						String expected) {
					return made.write(path, out -> out.write(bytes), UNKNOWN);
				}
			};
			int start = from.toString().length() + 1;
			for (ProjectPath path : files) {
				Said problem = copy(path, ProjectPath.of(
						path.toString().substring(start)), null, current,
						numbers, into);
				if (problem != null) {
					return Said.of(Said.Kind.NAMED, path.getFileName(),
							problem);
				}
			}
			for (ProjectPath folder : folders) {
				if (made.createFolder(ProjectPath.of(folder.toString()
						.substring(start))) instanceof
						ProjectStore.Refused refused) {
					return Said.of(Said.Kind.NAMED, folder.getFileName(),
							refused.said());
				}
			}
			return made.end() instanceof ProjectStore.Refused refused
					? refused.said() : null;
		}

		/** See {@link OpenProject#copyTo}. */
		public void copyTo(ProjectStore destination,
				Collection<ProjectPath> paths,
				Callback<Map<ProjectPath, Said>> done) {
			copyTo(destination, paths, OwnNumbers.NONE, done);
		}

		void copyTo(ProjectStore destination,
				Collection<ProjectPath> paths, OwnNumbers numbers,
				Callback<Map<ProjectPath, Said>> done) {
			List<ProjectPath> copied = new ArrayList<>(paths);
			Edited current = new Edited(Map.of(), journaled, true,
					store);
			Map<ProjectPath, byte[]> made = new HashMap<>(manifests);
			anyWorker.execute(() -> {
				Map<ProjectPath, Said> problems = new LinkedHashMap<>();
				for (ProjectPath path : copied) {
					try {
						problems.put(path, copy(path, path, made.get(path),
								current, numbers, destination));
					} catch (OutOfMemoryError e) {
						problems.put(path,
								Said.of(Said.Kind.OUT_OF_MEMORY));
					}
				}
				anyMain.execute(() -> done.done(problems));
			});
		}

		// Return why path is not written to destination, or null. manifest:
		// what a copy has in its place, null for any other file.
		private Said copy(ProjectPath path, ProjectPath to, byte[] manifest,
				Edited current, OwnNumbers numbers,
				ProjectStore destination) {
			Text text = manifest == null ? texts.get(path) : null;
			Said unstorable = text != null
					? FileTexts.unstorable(text) : null;
			if (unstorable != null) {
				return unstorable;
			}
			ProjectStore.Change change;
			File photo = numbers.photos(null).get(path);
			if (photo != null) {
				try {
					change = destination.write(to,
							OwnNumbers.photo(path, photo), null);
				} catch (IOException e) {
					return StoreProblem.said(e);
				}
			} else if (numbers.touches(path)) {
				change = destination.write(to, numbers.into(path, null), null);
			} else if (text != null) {
				change = destination.write(to,
						out -> TextBytes.write(text, out), null);
			} else {
				Read read = manifest != null ? new Content(manifest, "")
						: current.readAlone(path);
				if (!(read instanceof Content content)) {
					return CapturedFiles.said(path, read);
				}
				change = destination.write(to, content.bytes(), null);
			}
			return change instanceof ProjectStore.Refused refused
					? refused.said() : null;
		}

		/**
		 * Read copied, whose unsaved text is in a copy, again from storage,
		 * each unless it was edited since; done after.
		 */
		public void reread(Collection<ProjectPath> copied, Runnable done) {
			int[] waits = {1};
			Callback<Said> one = problem -> {
				if (--waits[0] == 0) {
					done.run();
				}
			};
			Set<ProjectPath> unsaved = unsaved();
			for (ProjectPath path : copied) {
				Document document = document(path);
				if (unsaved.contains(path) && document != null &&
						document.text() == texts.get(path)) {
					++waits[0];
					reload(path, one);
				}
			}
			one.done(null);
		}
	}

	public interface Shared {
		// Null with a problem.
		void done(Sharing sharing, Said problem);
	}

	/**
	 * Collect what is shared for the file at path, see {@link Sharing},
	 * from the texts as they are now, also one storage lost since, with the
	 * numbers chosen for it. Answered also when the project closes
	 * meanwhile.
	 */
	public void share(Builtins builtins, ProjectPath path,
			OwnNumbers.Source numbers, Shared done) {
		beforeReading();
		Map<ProjectPath, Text> texts = snapshot();
		FileRecord record = loaded(path);
		if (record != null) {
			texts.put(path, record.document().text());
		}
		ProjectPath entry = running;
		ProjectStore current = new Edited(texts, journaled(), true, store);
		anyWorker.execute(() -> {
			Sharing sharing = null;
			Said problem = null;
			try {
				sharing = Sharing.of(current, entry, path, builtins);
				sharing = sharing.with(numbers.of(current, sharing.entry()));
			} catch (IOException e) {
				problem = StoreProblem.said(e);
			} catch (OutOfMemoryError e) {
				problem = Said.of(Said.Kind.OUT_OF_MEMORY);
			}
			Sharing shared = sharing;
			Said reason = problem;
			anyMain.execute(() -> done.done(shared, reason));
		});
	}

	public interface Listed {
		// Null with a problem.
		void done(ShareList list, Said problem);
	}

	/**
	 * List what can be shared of folder, null for the root, with the
	 * shader entry, or its own where that is null, see {@link ShareList}
	 * and {@link #share}.
	 */
	public void shareList(Builtins builtins, ProjectPath folder,
			ProjectPath entry, OwnNumbers.Source numbers, Listed done) {
		ProjectPath runs = running;
		list((files, edited) -> ShareList.of(files, folder, entry, runs,
				edited, numbers, builtins), done);
	}

	/** See {@link ShareList#ofAll}. */
	public void shareAll(Builtins builtins, List<ProjectPath> paths,
			OwnNumbers.Source numbers, Listed done) {
		list((files, edited) -> ShareList.ofAll(files, paths, numbers,
				builtins), done);
	}

	private interface Listing {
		ShareList of(ProjectStore files, Set<ProjectPath> edited)
				throws IOException;
	}

	private void list(Listing lists, Listed done) {
		beforeReading();
		Map<ProjectPath, Text> texts = snapshot();
		Set<ProjectPath> journaled = journaled();
		anyWorker.execute(() -> {
			ShareList list = null;
			Said problem = null;
			try {
				Set<ProjectPath> edited = new HashSet<>(texts.keySet());
				edited.addAll(journaled);
				list = lists.of(new Edited(texts, journaled, true, store),
						edited);
			} catch (IOException e) {
				problem = StoreProblem.said(e);
			} catch (OutOfMemoryError e) {
				problem = Said.of(Said.Kind.OUT_OF_MEMORY);
			}
			ShareList listed = list;
			Said reason = problem;
			anyMain.execute(() -> done.done(listed, reason));
		});
	}

	/**
	 * Rename the file or folder at from to to, which must not exist, in
	 * storage and for the project. Every file at or under from keeps its
	 * document, unsaved text, undo and selection under the new path; its
	 * journal, undo history, the file shown and the file chosen to run
	 * follow. A save, reload or check under way is finished first. Storage
	 * is not read: a file that changed elsewhere is renamed as it is and
	 * looked at afterwards. Everyone else learns of it through the listener
	 * and {@link #events}.
	 */
	public void rename(ProjectPath from, ProjectPath to,
			Callback<Moved> done) {
		Journal.Move move = new Journal.Move(from, to);
		Refused refused = refusal(move);
		if (refused != null) {
			main.execute(() -> done.done(refused));
			return;
		}
		// What is typed goes with the journal that is about to follow.
		persist();
		Map<FileRecord, FileRecord.Request> held = new LinkedHashMap<>();
		hold(move, held, () -> {
			Refused late = refusal(move);
			if (late != null) {
				release(held, null);
				done.done(late);
				return;
			}
			texts.move(move, change -> {
				if (change instanceof ProjectStore.Refused failed) {
					release(held, failed.refusal());
					done.done(new Refused(failed.refusal(),
							failed.said()));
				} else {
					if (from.getFolder().equals(to.getFolder())) {
						worker.execute(() -> keepProject(from, to));
					}
					renamed(move, held, done);
					// Its document, if any, sees what keepProject wrote.
					afterWorker(() -> {
						FileRecord open = loaded(ProjectManifest.beside(from));
						if (open != null) {
							open.whenIdle(() -> check(open, new HashSet<>(),
									this::trim));
						}
					});
				}
			});
		});
	}

	/**
	 * {@link #rename} from to to and, unless it is null, the file at beside
	 * to besideTo with it: neither moves when one of the two names is taken.
	 * done gets what became of from, or why neither was renamed.
	 */
	public void rename(ProjectPath from, ProjectPath to, ProjectPath beside,
			ProjectPath besideTo, Callback<Moved> done) {
		if (beside == null) {
			rename(from, to, done);
			return;
		}
		Refused open = refusal(new Journal.Move(beside, besideTo));
		if (open != null) {
			main.execute(() -> done.done(new Refused(open.refusal(),
					open.said(), besideTo)));
			return;
		}
		worker.execute(() -> {
			// Where names ignore case, a change of case finds itself.
			boolean taken = !beside.toString().equalsIgnoreCase(
					besideTo.toString()) && store.exists(besideTo);
			main.execute(() -> {
				if (taken) {
					done.done(new Refused(ProjectStore.Refusal.EXISTS,
							Said.of(Said.Kind.ALREADY_THERE,
									besideTo.toString()), besideTo));
					return;
				}
				// Nobody builds while one of the two has its new name.
				between = true;
				Callback<Moved> both = moved -> {
					between = false;
					done.done(moved);
					announce();
				};
				rename(from, to, first -> {
					if (!(first instanceof Renamed)) {
						both.done(naming(first, to));
						return;
					}
					rename(beside, besideTo, second -> {
						if (!(second instanceof Refused refused)) {
							both.done(first);
							return;
						}
						rename(to, from, back -> both.done(
								back instanceof Refused stuck
										? new Refused(ProjectStore.Refusal.PARTIAL,
										Said.of(Said.Kind.NOT_FOLLOWED,
												from.toString(), to.toString(),
												beside.toString(),
												refused.said(),
												stuck.said()))
										: naming(refused, besideTo)));
					});
				});
			});
		});
	}

	/** Tell done whether updates of libraries in paths wait. */
	public void waiting(List<ProjectPath> paths, Callback<Boolean> done) {
		worker.execute(() -> {
			boolean waits = false;
			for (ProjectPath path : paths) {
				waits |= HalfUpdate.waitsIn(store, path);
			}
			boolean found = waits;
			main.execute(() -> done.done(found));
		});
	}

	// A name that is taken is told with the refusal.
	private static Moved naming(Moved moved, ProjectPath to) {
		return moved instanceof Refused refused &&
				refused.refusal() == ProjectStore.Refusal.EXISTS
				? new Refused(refused.refusal(), refused.said(), to)
				: moved;
	}

	// The manifests keepProject made. On the worker.
	private final Set<ProjectPath> made = new HashSet<>();

	// A main.frag with a lib/ beside it, renamed in its folder, still marks
	// it through a manifest, which goes when the file is main.frag again. One
	// that is there follows in its document (RenameReferences). On the worker.
	private void keepProject(ProjectPath from, ProjectPath to) {
		named = null;
		ProjectPath manifest = ProjectManifest.beside(from);
		ProjectFiles.Read read = store.read(manifest);
		if (isMain(to) && made.remove(manifest)) {
			if (read instanceof Content content && Arrays.equals(
					content.bytes(), entry(from))) {
				store.delete(manifest);
			}
		} else if (read == null && isMain(from) && (store.noProject() == null
				|| !from.getFolder().isEmpty()) && hasLibraries(from)) {
			if (!(store.write(manifest, entry(to), null) instanceof
					ProjectStore.Refused)) {
				named = to;
				made.add(manifest);
			}
		}
	}

	// The file the last rename's manifest was written to name. On the worker.
	private ProjectPath named;

	/** Tell done that file once the last rename is through, or null. */
	public void manifestNamed(Callback<ProjectPath> done) {
		worker.execute(() -> {
			ProjectPath file = named;
			main.execute(() -> done.done(file));
		});
	}

	// What a manifest says is read from its own folder.
	private static byte[] entry(ProjectPath file) {
		return ProjectManifest.standIn(ProjectManifest.FILE,
				ProjectPath.of(file.getFileName()));
	}

	private static boolean isMain(ProjectPath path) {
		return ProjectManifest.MAIN.getFileName().equals(path.getFileName());
	}

	private static boolean isManifest(ProjectPath path) {
		return ProjectManifest.FILE.getFileName().equals(path.getFileName());
	}

	private boolean hasLibraries(ProjectPath main) {
		ProjectStore.Listing listing = store.list(main.getFolder().isEmpty()
				? null : ProjectPath.of(main.getFolder()));
		if (listing instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				if (entry.folder() && entry.name().equals("lib")) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Delete the file or folder at path, in storage and for the project. A
	 * save, reload or check under way is finished first. Unsaved text is
	 * not deleted unasked: when a file at or under path has some that
	 * discard does not name as it is now, nothing is deleted and done gets
	 * {@link Unsaved}. Otherwise the journals and undo histories go with the
	 * stored files in the same task, or are set aside with them, and the documents are closed; one typed
	 * in after the call stays, as unsaved text of a file that is not there.
	 * Everyone else learns of a deletion through the listener and
	 * {@link #events}. Where it cannot be set aside nothing is deleted either
	 * and done gets {@link NoUndo}.
	 */
	public void delete(ProjectPath path, Map<ProjectPath, Integer> discard,
			Callback<Moved> done) {
		delete(path, discard, false, done);
	}

	/**
	 * As {@link #delete}, once the user was told that Undo may not bring it
	 * back: what cannot be set aside goes all the same.
	 */
	public void deleteForGood(ProjectPath path,
			Map<ProjectPath, Integer> discard, Callback<Moved> done) {
		delete(path, discard, true, done);
	}

	private void delete(ProjectPath path, Map<ProjectPath, Integer> discard,
			boolean forGood, Callback<Moved> done) {
		Journal.Move move = new Journal.Move(path, null);
		Refused refused = refusal(move);
		if (refused != null) {
			main.execute(() -> done.done(refused));
			return;
		}
		persist();
		Map<FileRecord, FileRecord.Request> held = new LinkedHashMap<>();
		hold(move, held, () -> {
			Map<ProjectPath, Integer> unsaved = new LinkedHashMap<>();
			boolean asked = true;
			for (FileRecord record : held.keySet()) {
				if (record.unsaved()) {
					unsaved.put(record.path, record.stamp());
					asked &= Integer.valueOf(record.stamp()).equals(
							discard.get(record.path));
				}
			}
			if (!asked) {
				release(held, null);
				done.done(new Unsaved(unsaved));
				return;
			}
			// From here on none of this text is written again.
			for (FileRecord record : held.keySet()) {
				record.discard(true);
			}
			ProjectPath shows = shown != null && move.touches(shown)
					? shown : null;
			ProjectPath ran = shows != null || running != null &&
					move.touches(running) ? running : null;
			texts.delete(path, forGood, deletion -> {
				if (deletion.change() == null) {
					for (FileRecord record : held.keySet()) {
						record.stays();
					}
					release(held, null);
					// What a timer left out meanwhile.
					for (FileRecord record : held.keySet()) {
						flush(record);
					}
					done.done(new NoUndo(path));
				} else if (deletion.change()
						instanceof ProjectStore.Refused failed) {
					for (FileRecord record : held.keySet()) {
						record.discard(false);
					}
					release(held, null);
					if (failed.refusal() == ProjectStore.Refusal.PARTIAL) {
						// Some of the files may be gone.
						refresh(reread -> {
						});
					}
					done.done(new Refused(failed.refusal(),
							failed.said()));
				} else {
					deleted(move, held, deletion.aside() == null ? null
							: new Undo(path, deletion.aside(), shows, ran,
									openedFiles.kept(move)), done);
				}
			});
		});
	}

	/** Tell done what is unsaved at or under paths, as delete asks for it. */
	public void unsaved(List<ProjectPath> paths, Callback<Unsaved> done) {
		persist();
		unsaved(paths, 0, new LinkedHashMap<>(), done);
	}

	private void unsaved(List<ProjectPath> paths, int at,
			Map<ProjectPath, Integer> found, Callback<Unsaved> done) {
		if (at == paths.size()) {
			done.done(new Unsaved(found));
			return;
		}
		Map<FileRecord, FileRecord.Request> held = new LinkedHashMap<>();
		// Once what is being saved is.
		hold(new Journal.Move(paths.get(at), null), held, () -> {
			for (FileRecord record : held.keySet()) {
				if (record.unsaved()) {
					found.put(record.path, record.stamp());
				}
			}
			if (!held.isEmpty()) {
				release(held, null);
			}
			unsaved(paths, at + 1, found, done);
		});
	}

	/** Tell done whether deleting what is at path now would keep its Undo. */
	public void undoable(ProjectPath path, Callback<Boolean> done) {
		worker.execute(() -> {
			boolean kept = texts.undoable(path);
			main.execute(() -> done.done(kept));
		});
	}

	/**
	 * Put back what undo is of, where nothing has its name now; else it is
	 * refused and nothing happens. Text typed in since the deletion stays,
	 * and no save writes it over the file. What ran before runs again. It
	 * may be asked of a project of the session opened since.
	 */
	public void restore(Undo undo, Callback<Moved> done) {
		texts.putBack(undo.aside(), new HashSet<>(records.keySet()), back -> {
			if (back.change() instanceof ProjectStore.Refused refused) {
				done.done(new Refused(refused.refusal(), refused.said()));
				return;
			}
			take(back.journals());
			boolean there = back.path().equals(undo.path());
			if (there) {
				for (Map.Entry<ProjectPath, OpenedFiles.Kept> file :
						undo.opened().entrySet()) {
					openedFiles.putBack(file.getKey(), file.getValue());
				}
			}
			keepSelection(false);
			renew();
			event(new Restored(back.path()));
			updateRunning(() -> {
				if (there && undo.ran() != null && !undo.ran().equals(running)) {
					runThisFile(undo.ran());
				}
				done.done(new Restored(back.path()));
			});
		});
	}

	/** Undo of undo is not asked for anymore: the deletion is final. */
	public void letGo(Undo undo) {
		texts.letGo(undo.aside());
	}

	// The files held are closed, but for those typed in since.
	private void deleted(Journal.Move move,
			Map<FileRecord, FileRecord.Request> held, Undo undo,
			Callback<Moved> done) {
		for (Map.Entry<FileRecord, FileRecord.Request> entry :
				held.entrySet()) {
			FileRecord record = entry.getKey();
			if (record.discarded()) {
				// After every build before: the generation goes up next.
				left.put(record.path, new Closed(null, generation + 1));
				Document document = record.document();
				if (document != null) {
					document.removeListener(record.listener);
					record.drop();
				}
				record.deleted();
				records.remove(record.path);
				recent.remove(record.path);
				// What waited for it finds no file.
				record.end(entry.getValue());
			} else {
				record.orphan();
				end(record, entry.getValue());
				flush(record);
			}
		}
		// The session forgets them; a document that stayed is shown.
		if (shown != null && move.touches(shown)) {
			kept = new Selection(null, kept.chosen(), kept.opened(),
					kept.files());
			shown = loaded(shown) != null ? shown : null;
		}
		if (chosen != null && move.touches(chosen)) {
			kept = new Selection(kept.shown(), null, kept.opened(),
					kept.files());
			chosen = null;
		}
		openedFiles.follow(move);
		languages.follow(move);
		renew();
		worker.execute(() -> follow(sessions, id, move));
		Deleted deleted = new Deleted(move.from(), undo);
		// The event is remembered, and the file is not to be.
		event(new Deleted(move.from(), null));
		keepSelection(false);
		changed();
		trim();
		updateRunning(() -> done.done(deleted));
	}

	/**
	 * What was renamed, deleted or put back after the event numbered
	 * after, 0 for all, oldest first. Only the last few are remembered:
	 * who finds a gap in the numbers looks at everything again.
	 */
	public List<Event> events(int after) {
		List<Event> since = new ArrayList<>();
		for (Event event : events) {
			if (event.number() > after) {
				since.add(event);
			}
		}
		return since;
	}

	// As far as the project knows, or null.
	private Refused refusal(Journal.Move move) {
		ProjectPath to = move.to();
		if (lone != null) {
			return new Refused(ProjectStore.Refusal.UNSUPPORTED,
					Said.of(Said.Kind.ONE_FILE));
		} else if (to == null) {
			return null;
		} else if (move.touches(to)) {
			return new Refused(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.ONTO_ITSELF));
		}
		Journal.Move target = new Journal.Move(to, null);
		for (FileRecord record : records.values()) {
			if (target.touches(record.path)) {
				return new Refused(ProjectStore.Refusal.EXISTS,
						Said.of(Said.Kind.OPEN_OR_UNSAVED,
								record.path.toString()));
			}
		}
		return null;
	}

	// Start an operation of every file held at or under the source of move,
	// each once nothing else works on it, also of those it comes to hold
	// while waiting; then run then.
	private void hold(Journal.Move move,
			Map<FileRecord, FileRecord.Request> held, Runnable then) {
		for (FileRecord record : new ArrayList<>(records.values())) {
			if (move.touches(record.path) && !held.containsKey(record)) {
				record.whenIdle(() -> {
					if (records.get(record.path) == record) {
						held.put(record, record.start(
								FileRecord.Kind.MOVE));
					}
					hold(move, held, then);
				});
				return;
			}
		}
		then.run();
	}

	// When storage had nothing at the path, that is what was seen of every
	// file there.
	private void release(Map<FileRecord, FileRecord.Request> held,
			ProjectStore.Refusal refusal) {
		for (Map.Entry<FileRecord, FileRecord.Request> entry :
				held.entrySet()) {
			if (refusal == ProjectStore.Refusal.ABSENT) {
				entry.getKey().observe(entry.getValue(),
						FileTexts.Found.MISSING, null);
			}
			end(entry.getKey(), entry.getValue());
		}
		changed();
	}

	private void renamed(Journal.Move move,
			Map<FileRecord, FileRecord.Request> held,
			Callback<Moved> done) {
		for (FileRecord record : held.keySet()) {
			records.remove(record.path);
			record.path = move.moved(record.path);
			records.put(record.path, record);
		}
		List<ProjectPath> used = new ArrayList<>(recent);
		recent.clear();
		for (ProjectPath path : used) {
			recent.add(move.moved(path));
		}
		for (ProjectPath path : new ArrayList<>(opening.keySet())) {
			if (move.touches(path)) {
				opening.put(move.moved(path), opening.remove(path));
			}
		}
		if (shown != null) {
			shown = move.moved(shown);
		}
		// The session follows; the file shown is sent again all the same.
		if (chosen != null) {
			if (chosen.equals(kept.chosen())) {
				kept = new Selection(kept.shown(), move.moved(chosen),
						kept.opened(), kept.files());
			}
			chosen = move.moved(chosen);
		}
		if (running != null && move.touches(running)) {
			running = move.moved(running);
			++choice;
		}
		List<Used> built = new ArrayList<>();
		for (Used file : this.used) {
			FileRole role = file.role();
			if (role != null) {
				List<ProjectPath> of = new ArrayList<>();
				for (ProjectPath to : role.of()) {
					ProjectPath moved = move.moved(to);
					if (moved != null) {
						of.add(moved);
					}
				}
				role = new FileRole(role.kind(), of);
			}
			built.add(new Used(move.moved(file.path()), file.image(), role));
		}
		this.used = Collections.unmodifiableList(built);
		usedFor = usedFor != null ? move.moved(usedFor) : null;
		// What was built is of the old paths.
		renew();
		// Behind what was written to them meanwhile.
		openedFiles.follow(move);
		languages.follow(move);
		texts.follow(move);
		worker.execute(() -> follow(sessions, id, move));
		Renamed renamed = new Renamed(move.from(), move.to());
		event(renamed);
		for (Map.Entry<FileRecord, FileRecord.Request> entry :
				held.entrySet()) {
			FileRecord record = entry.getKey();
			end(record, entry.getValue());
			// Renamed as it was: what it is, is seen now.
			if (records.get(record.path) == record) {
				record.whenIdle(() -> check(record, new HashSet<>(),
						() -> {
						}));
			}
		}
		keepSelection(false);
		changed();
		updateRunning(() -> done.done(renamed));
	}

	private void event(Moved change) {
		events.add(new Event(++moves, change));
		// More than one action on a selection makes, which nobody hears of
		// in between.
		if (events.size() > MOST_EVENTS) {
			events.remove(0);
		}
	}

	public ProjectPath running() {
		return running;
	}

	/** What would run by itself, or null: also where a file was chosen. */
	public ProjectPath defaultShader() {
		return running != null && !running.equals(chosen) ? running : null;
	}

	// Also after reopening, until another file is chosen.
	public void runThisFile(ProjectPath path) {
		running = chosen = path;
		dropLanguages();
		++choice;
		renew();
		++reruns;
		changed();
		persist();
		reading.run();
	}

	/**
	 * Run then once no {@link #refresh} is under way, as one is after the
	 * app came back: what runs may still be of the files from before, and
	 * {@link #prepare} drops a build unanswered when the new ones arrive.
	 */
	public void whenRefreshed(Runnable then) {
		if (refreshing == 0) {
			then.run();
		} else {
			refreshed.add(then);
		}
	}

	// Reads no file beyond the largest text a document may have. done gets
	// null when nothing runs.
	public void prepare(Builtins builtins, Callback<Build> done) {
		prepare(builtins, Map.of(), false, done);
	}

	// Of the update whose text was last in the editor, or null.
	private UpdatePicture trying;

	/** What {@link #preparePicture} reads while a text of its is shown. */
	public void tryUpdate(UpdatePicture update) {
		trying = update;
	}

	private UpdatePicture tryingAt(ProjectPath shown) {
		return trying != null && shown != null &&
				trying.copy().equals(HalfUpdate.copyOf(shown))
				? trying : null;
	}

	/** Whether the picture with shown in the editor is of an update. */
	public boolean tries(ProjectPath shown) {
		return tryingAt(shown) != null;
	}

	/** Whether what runs reads shown, a text of an update. */
	public boolean inPicture(ProjectPath shown) {
		return tries(shown) && reads(shown);
	}

	/**
	 * As prepare, for the picture: with a text of an update in the editor,
	 * at shown, its library is read as Update would leave it now, and
	 * where that changes what runs the preparation is temporary.
	 */
	public void preparePicture(Builtins builtins, ProjectPath shown,
			Callback<Build> done) {
		prepare(builtins, Map.of(), false, tryingAt(shown), done);
	}

	/**
	 * With texts in place of their documents' texts for this build only;
	 * then the preparation is temporary and never kept, as the wallpaper's.
	 * When a path of texts has no document a build would read, nothing
	 * runs. With always, done gets the build even when the text changed
	 * meanwhile, which then tells nothing of what is known.
	 */
	public void prepare(Builtins builtins, Map<ProjectPath, Text> texts,
			boolean always, Callback<Build> done) {
		prepare(builtins, texts, always, null, done);
	}

	private void prepare(Builtins builtins, Map<ProjectPath, Text> texts,
			boolean always, UpdatePicture update, Callback<Build> done) {
		// The session's own builds change no text.
		if (texts.isEmpty()) {
			beforeReading();
		}
		Map<ProjectPath, Text> snapshot = snapshot();
		int generation = this.generation;
		for (Map.Entry<ProjectPath, Text> text : texts.entrySet()) {
			ProjectPath path = text.getKey();
			if (!snapshot.containsKey(path)) {
				main.execute(() -> done.done(new Build(null,
						List.of(new ProjectDiagnostic(
								ProjectDiagnostic.Severity.ERROR,
								"not open in the editor", path, 0)),
						generation, null, Map.of())));
				return;
			}
			snapshot.put(path, text.getValue());
		}
		persist();
		ProjectPath entry = running;
		Edited edited = new Edited(snapshot, journaled()).running();
		worker.execute(() -> {
			forgetOthers(entry);
			Preparation prepared = entry != null
					? Preparation.prepare(update != null ? update.over(edited)
							: edited, entry, ProjectLimits.DEFAULT, builtins)
					: null;
			UpdatePicture tried = update != null && prepared != null &&
					(prepared.isNoMemory() ||
							update.changes(prepared.uses())) ? update : null;
			boolean temporary = !texts.isEmpty() || tried != null;
			Preparation preparation = prepared != null && temporary
					? prepared.asTemporary()
					: prepared;
			List<ProjectDiagnostic> nothingRuns = entry == null
					? Preparation.checkManifests(edited,
							snapshot.keySet())
					: List.of();
			// Off the main thread, as it reads every program once more; Definition
			// reads them as long as the texts are these.
			BuiltTrees lines = preparation == null || temporary ? null
					: offTrees(preparation, edited, entry, builtins,
					generation);
			// Not the trees, which a reading of the next texts replaces on this
			// thread.
			BuiltLines told = lines != null ? lines.lines() : null;
			List<Used> read = new ArrayList<>();
			List<ProjectPath> marking = new ArrayList<>();
			if (preparation != null) {
				for (SourceAssembly.Dependency dependency :
						preparation.uses()) {
					ProjectPath path = dependency.path();
					ProjectFiles.Content content =
							preparation.files().get(path);
					if (dependency.marks()) {
						marking.add(path);
					} else if (content != null) {
						// By its bytes, as the build told it.
						boolean image = FileKind.picture(
								content.bytes()) != null;
						read.add(new Used(path, image,
								preparation.roles().get(path)));
					}
				}
			}
			main.execute(() -> {
				// Not delivered when the text or what runs changed.
				if (generation != this.generation) {
					if (always) {
						done.done(new Build(preparation, nothingRuns,
								generation, told, snapshot));
					}
					return;
				}
				used = Collections.unmodifiableList(read);
				marks = marking;
				found = preparation != null
						? preparation.diagnostics() : List.of();
				usedFor = entry;
				changed();
				Build build = new Build(preparation, nothingRuns, generation,
						told, snapshot);
				build.tried = tried;
				done.done(build);
			});
		});
	}

	// In the order read, without files it could not read.
	public List<Used> used() {
		return used;
	}

	/**
	 * Tell done what the name at column of line, from 0, of path means in
	 * what runs, or where what runs compiles no line of path, in path as Run
	 * this file would read it. Read off the main thread from the texts as
	 * they are now, also where they cannot be put together. done gets null
	 * when nothing can be read, and is not called when a text changes
	 * before the answer: an answer is never of an older text. That another
	 * file runs by then changes no text.
	 */
	public void definition(Builtins builtins, ProjectPath path, int line,
			int column, Callback<BuiltTrees.Definition> done) {
		int generation = this.generation;
		int reruns = this.reruns;
		ProjectPath entry = running;
		Edited edited = new Edited(snapshot(), journaled()).running();
		worker.execute(orElse(() -> {
			BuiltTrees read = trees(builtins, entry, edited, generation);
			if (!read.compiles(path)) {
				read = aside = BuiltTrees.of(Preparation.programs(edited,
						path, ProjectLimits.DEFAULT, builtins), aside);
			}
			BuiltTrees.Definition definition = read.programs.isEmpty()
					? null : read.definition(path, line, column);
			main.execute(() -> {
				// A file just opened starts to run once that is known,
				// which must not lose a tap made before.
				if (this.generation - generation == this.reruns - reruns) {
					done.done(definition);
				}
			});
		}, () -> main.execute(() -> done.done(null))));
	}

	/**
	 * Tell done what the names at places mean, and what a rename of the one
	 * at places[anchor] changes, in the programs of what runs and of every
	 * other shader of texts that compiles a file of places: a file that
	 * defines what runs starts at and that no other file names, prepared as
	 * Run this file prepares it, once. Where one that compiles a file of
	 * the rename cannot be put together, the rename is refused. The trees
	 * are read from texts, and from folder for every other file, so the
	 * places and what they mean are of one moment. done gets null when
	 * nothing runs, what runs cannot be put together, or no text of the
	 * folder could be read: a rename would miss the other shaders. It ends between two
	 * shaders, and tells nothing, once it is not wanted.
	 */
	public void uses(Wanted wanted, Builtins builtins, FolderTexts folder,
			Map<ProjectPath, Text> texts, List<BuiltTrees.Place> places,
			int anchor, Callback<BuiltTrees.Uses> done) {
		ProjectPath entry = running;
		ProjectFiles files = new FilesOver(texts.keySet(), Set.of(), path ->
				new Content(TextBytes.of(texts.get(path), Integer.MAX_VALUE),
						"uses", texts.get(path)), folder.files());
		worker.execute(orElse(() -> {
			RenderPlan plan = entry == null || folder.texts().isEmpty()
					? null : Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, builtins).plan();
			List<BuiltTrees> builds = new ArrayList<>();
			Set<ProjectPath> named = new HashSet<>();
			for (List<ProjectPath> names : folder.names().values()) {
				named.addAll(names);
			}
			List<ProjectPath> others = new ArrayList<>();
			for (Map.Entry<ProjectPath, Text> text : texts.entrySet()) {
				ProjectPath path = text.getKey();
				if (!path.equals(entry) && !named.contains(path) &&
						EditorLanguage.runnable(ShaderLanguage.of(
								path.toString()), text.getValue())) {
					others.add(path);
				}
			}
			// Each shader is read once, so what a place means does not depend on
			// the one asked.
			Set<ProjectPath> written = new HashSet<>();
			for (BuiltTrees.Place place : places) {
				written.add(place.file());
			}
			List<ProjectPath> unread = new ArrayList<>();
			if (plan != null) {
				builds.add(BuiltTrees.of(plan, trees));
				for (ProjectPath other : others) {
					if (!wanted.wanted()) {
						return;
					} else if (!reaches(folder.names(), other, written)) {
						continue;
					}
					RenderPlan its = Preparation.prepare(files, other,
							ProjectLimits.DEFAULT, builtins).plan();
					if (its != null) {
						builds.add(BuiltTrees.of(its, null));
					} else {
						unread.add(other);
					}
				}
			}
			BuiltTrees.Uses uses = plan == null ? null : BuiltTrees.uses(
					builds, places, anchor, builtins.names());
			for (ProjectPath other : uses != null ? unread
					: List.<ProjectPath>of()) {
				if (reaches(folder.names(), other, uses.files())) {
					uses = uses.refuse(new BuiltTrees.Refusal(
							OneText.Refused.UNREAD, other, -1));
				}
			}
			if (uses != null && folder.tooLarge() != null) {
				uses = uses.refuse(new BuiltTrees.Refusal(
						OneText.Refused.UNREAD, folder.tooLarge(), -1));
			}
			BuiltTrees.Uses told = uses;
			main.execute(() -> done.done(told));
		}, () -> main.execute(() -> done.done(null))));
	}

	// Whether from, or a file it names, directly or not, is one of to.
	static boolean reaches(Map<ProjectPath, List<ProjectPath>> names,
			ProjectPath from, Set<ProjectPath> to) {
		List<ProjectPath> reached = new ArrayList<>(List.of(from));
		for (int i = 0; i < reached.size(); ++i) {
			if (to.contains(reached.get(i))) {
				return true;
			}
			List<ProjectPath> named = names.get(reached.get(i));
			for (ProjectPath one : named != null ? named
					: List.<ProjectPath>of()) {
				if (!reached.contains(one)) {
					reached.add(one);
				}
			}
		}
		return false;
	}

	/**
	 * Tell done the warnings for the globals that what runs reads and
	 * nothing gives a value, worded by sentence, which takes a name and a
	 * zero, and where whole numbers may have too few bits. Read on the worker from the trees of build, to be asked once its
	 * picture is there. Nothing is told, and the reading ends between two
	 * programs, once the texts or what runs moved on.
	 */
	public void readWarnings(Build build, String sentence,
			Callback<List<ProjectDiagnostic>> done) {
		Wanted wanted = () -> build.generation == generation;
		worker.execute(orElse(() -> {
			List<ProjectDiagnostic> found = wanted.wanted() && trees != null &&
					treesAt == build.generation
					? trees.warnings(sentence, wanted) : null;
			if (found != null) {
				main.execute(() -> {
					if (wanted.wanted()) {
						done.done(found);
					}
				});
			}
		}, () -> {
		}));
	}

	/**
	 * Tell done the names of path, a file with a text in build, that nothing
	 * uses (BuiltTrees.unusedNames), read and told as unsetGlobals. None
	 * for a file that another of the folder includes, or may: a shader that
	 * does not run now may use them.
	 */
	public void unusedNames(Build build, ProjectPath path,
			Callback<List<BuiltTrees.Unused>> done) {
		Wanted wanted = () -> build.generation == generation;
		Callback<List<BuiltTrees.Unused>> tell = names -> {
			if (wanted.wanted()) {
				done.done(names);
			}
		};
		Text text = build.texts().get(path);
		worker.execute(orElse(() -> {
			if (text == null || !wanted.wanted() || trees == null ||
					treesAt != build.generation) {
				return;
			}
			List<BuiltTrees.Unused> found = trees.unusedNames(path, text);
			main.execute(() -> {
				if (found.isEmpty()) {
					tell.done(found);
				} else if (wanted.wanted()) {
					included(path, wanted, included -> tell.done(included
							? List.of() : found));
				}
			});
		}, () -> {
		}));
	}

	// Whether another file of the folder includes path, or may, as one cannot
	// be read or there are too many. Read again only once one changed.
	private void included(ProjectPath path, Wanted wanted,
			Callback<Boolean> done) {
		Map<ProjectPath, Text> others = new HashMap<>(snapshot());
		others.remove(path);
		Includer known = includer;
		if (known != null && known.path().equals(path) &&
				known.others().equals(others)) {
			done.done(known.includes());
			return;
		}
		int asked = refreshing;
		Callback<Boolean> keep = includes -> {
			if (asked == refreshing && wanted.wanted()) {
				includer = new Includer(path, others, includes);
				done.done(includes);
			}
		};
		boolean[] beyond = {false};
		folderTexts(() -> !beyond[0] && wanted.wanted(), true, () -> {
			beyond[0] = true;
			keep.done(true);
		}, folder -> worker.execute(orElse(() -> {
			boolean includes = !folder.failed().isEmpty();
			for (Map.Entry<ProjectPath, List<ProjectPath>> named :
					folder.names().entrySet()) {
				ProjectPath file = named.getKey();
				includes = includes || !file.equals(path) &&
						named.getValue().contains(path) &&
						EditorLanguage.includes(file, folder.texts().get(file),
								folder.files()).contains(path);
			}
			boolean told = includes;
			main.execute(() -> keep.done(told));
		}, () -> {
		})));
	}

	// Read again on the worker when the trees are not of generation.
	private BuiltTrees trees(Builtins builtins, ProjectPath entry,
			Edited edited, int generation) {
		forgetOthers(entry);
		if (treesAt != generation || !edited.snapshot.equals(treesOf)) {
			trees = BuiltTrees.of(entry == null ? List.of() : Preparation
					.programs(edited, entry, ProjectLimits.DEFAULT, builtins),
					trees);
			treesAt = generation;
			treesOf = edited.snapshot;
		}
		return trees;
	}

	/**
	 * The programs that tell the lines not compiled: the plan's of prepared,
	 * or, where every error is of a line that reads a file in, which then
	 * reads as nothing, what source puts together; else null.
	 */
	static List<RenderPlan.Program> offLinesOf(Preparation prepared,
			ProjectFiles source, ProjectPath entry, ProjectLimits limits,
			Builtins builtins) {
		if (prepared.plan() != null) {
			return prepared.plan().allPrograms();
		}
		for (ProjectDiagnostic diagnostic : prepared.diagnostics()) {
			Content content = prepared.files().get(diagnostic.file());
			List<String> read = content != null
					? SourceText.lines(content) : null;
			List<String> lines = read != null ? read : List.of();
			int line = diagnostic.line() - 1;
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR &&
					(line < 0 || line >= lines.size() ||
							!EditorLanguage.readsIn(ShaderLanguage.of(
									diagnostic.file().toString()),
									lines.get(line)))) {
				return null;
			}
		}
		return Preparation.programs(source, entry, limits, builtins);
	}

	// Null where it tells none (offLinesOf).
	private BuiltTrees offTrees(Preparation prepared, Edited edited,
			ProjectPath entry, Builtins builtins, int generation) {
		try {
			List<RenderPlan.Program> programs = offLinesOf(prepared, edited,
					entry, ProjectLimits.DEFAULT, builtins);
			if (programs == null) {
				return null;
			}
			trees = BuiltTrees.of(programs, trees, true);
		} catch (OutOfMemoryError e) {
			forgetTrees();
			return null;
		}
		treesAt = generation;
		treesOf = edited.snapshot;
		return trees;
	}

	// What was read of the shader that ran before is let go before this one
	// is read, not after: two large ones may not fit.
	private void forgetOthers(ProjectPath entry) {
		if (!Objects.equals(entry, treesFor)) {
			forgetTrees();
			treesFor = entry;
		}
	}

	private void forgetTrees() {
		trees = null;
		treesOf = null;
		aside = null;
	}

	// A task of the worker that this device may lack the memory for: then
	// what was read before goes too, and without runs in its place.
	private Runnable orElse(Runnable task, Runnable without) {
		return () -> {
			try {
				task.run();
			} catch (OutOfMemoryError e) {
				forgetTrees();
				without.run();
			}
		};
	}

	/**
	 * Tell done the 0-based lines of path that what runs does not compile on
	 * a context of this language (CompiledSource.language), read from the
	 * texts as a build reads them, none where it cannot tell. It reads on the worker into the trees the scope
	 * and Go to definition read; a later ask ends this one before it reads.
	 */
	public void offLines(Builtins builtins, ProjectPath path,
			int language, Callback<List<Integer>> done) {
		int asked = ++offAsks;
		int generation = this.generation;
		ProjectPath entry = running;
		Edited edited = new Edited(snapshot(), journaled()).running();
		worker.execute(() -> {
			if (asked != offAsks) {
				return;
			}
			BuiltTrees read = entry == null ? null : offTrees(
					Preparation.prepare(edited, entry, ProjectLimits.DEFAULT,
							builtins), edited, entry, builtins, generation);
			List<Integer> off = read != null
					? read.off(path, language) : List.of();
			main.execute(() -> done.done(off));
		});
	}

	/** Whether an answer is still waited for; asked off the main thread. */
	public interface Wanted {
		boolean wanted();
	}

	// names: the files each names as its language reads them; unread: files
	// or folders not read; failed: those of unread that may be text all the
	// same, as they could not be read; tooLarge: the first of them this
	// device has not the memory for, or null.
	public record FolderTexts(Map<ProjectPath, Text> texts,
			Map<ProjectPath, List<ProjectPath>> names, List<String> unread,
			List<String> failed, ProjectPath tooLarge, ProjectStore files) {
		// Where nobody tells them apart, what is unread may be text.
		public FolderTexts(Map<ProjectPath, Text> texts,
				Map<ProjectPath, List<ProjectPath>> names, List<String> unread,
				ProjectPath tooLarge, ProjectStore files) {
			this(texts, names, unread, unread, tooLarge, files);
		}
	}

	/**
	 * Tell done the text of every GLSL file of the folder and its folders,
	 * and of every file one of these names that a build reads, hidden or
	 * not, as a build reads it. Pictures are left out, and a named file
	 * that is not there, as a build fails on it; one that cannot be read,
	 * or does not fit beside the others, is told in unread. Read on the worker; it ends between two files or
	 * folders, and tells nothing, once it is not wanted.
	 */
	public void folderTexts(Wanted wanted, Callback<FolderTexts> done) {
		folderTexts(wanted, false, () -> {
		}, done);
	}

	// How much a reading of who names a file looks at before it says so.
	static final int LOOKED_FILES = 5_000;
	private static final long LOOKED_BYTES = 32L * 1024 * 1024;

	// Whether another file includes path, with the texts of the others as
	// they were; on the main thread.
	private record Includer(ProjectPath path, Map<ProjectPath, Text> others,
			boolean includes) {
	}

	private Includer includer;

	// What was built or read of the files no longer holds, but for an edit.
	private void renew() {
		++generation;
		includer = null;
	}

	// names: only what can name others, the GLSL files. beyond runs on
	// main, once, when there is more than the two bounds; the reading goes
	// on while it is wanted.
	private void folderTexts(Wanted wanted, boolean naming, Runnable beyond,
			Callback<FolderTexts> done) {
		Map<ProjectPath, Text> snapshot = snapshot();
		Set<ProjectPath> journaled = journaled();
		Edited files = new Edited(snapshot, journaled);
		worker.execute(orElse(() -> {
			// Each folder is listed once for all of its files.
			ProjectStore walk = store.walk();
			Edited walking = new Edited(snapshot, journaled, false, walk);
			Map<ProjectPath, Text> texts = new LinkedHashMap<>();
			Map<ProjectPath, List<ProjectPath>> names = new HashMap<>();
			List<ProjectPath> paths = new ArrayList<>();
			List<String> unread = new ArrayList<>();
			ProjectPath tooLarge = null;
			List<String> failed = new ArrayList<>();
			// Of all that is kept: many small texts take what a large one does.
			Room room = new Room();
			boolean full = false;
			// Of what was read as text, for the two bounds.
			int looked = 0;
			long bytes = 0;
			boolean[] told = {false};
			Runnable tell = () -> {
				if (!told[0]) {
					told[0] = true;
					main.execute(beyond);
				}
			};
			if (lone != null) {
				paths.add(lone);
			} else {
				int[] shaders = {0};
				collect(wanted, walk, null, paths, unread, () -> {
					// A folder may hold that many, and then no more is
					// listed for who stops there.
					if (++shaders[0] > LOOKED_FILES) {
						tell.run();
					}
				});
				failed.addAll(unread);
			}
			int walked = paths.size();
			Set<ProjectPath> seen = new HashSet<>(paths);
			for (int i = 0; i < paths.size(); ++i) {
				if (!wanted.wanted()) {
					return;
				}
				ProjectPath path = paths.get(i);
				if (naming && ShaderLanguage.of(path.toString()) !=
						ShaderLanguage.GLSL) {
					continue;
				}
				if (full) {
					// Each would be refused after a collection of its own.
					if (i < walked || walking.exists(path)) {
						unread.add(path.toString());
						failed.add(path.toString());
					}
					continue;
				}
				ProjectFiles.Read got;
				Text read;
				try {
					boolean stored = !snapshot.containsKey(path) &&
							!journaled.contains(path);
					// What no ending tells apart may be a large picture; a
					// listed one is opened once.
					byte[] head = stored && ShaderLanguage.listed(
							path.getFileName()) == null
							? walk.head(path, FileKind.HEAD) : null;
					if (head != null && FileKind.picture(head) != null) {
						continue;
					}
					got = walking.read(path);
					if (stored && got instanceof Content content) {
						if (FileKind.picture(content.bytes()) != null) {
							continue;
						}
						bytes += content.bytes().length;
						++looked;
						if (looked > LOOKED_FILES || bytes > LOOKED_BYTES) {
							tell.run();
						}
					}
					read = textOf(got);
					if (read != null && !snapshot.containsKey(path)) {
						// Two bytes a character, and its lines.
						full = true;
						room.take(4 * ((Content) got).bytes().length);
						full = false;
					}
				} catch (OutOfMemoryError e) {
					got = new ProjectFiles.Failed(ProjectFiles.NO_MEMORY);
					read = null;
				}
				if (read != null) {
					texts.put(path, read);
					List<ProjectPath> named = EditorLanguage.named(
							ShaderLanguage.of(path.toString()), path, read,
							walking);
					names.put(path, named);
					for (ProjectPath include : named) {
						if (seen.add(include)) {
							paths.add(include);
						}
					}
				} else if (i < walked || got != null) {
					unread.add(path.toString());
					// What was read and is no text names nothing.
					if (!(got instanceof Content)) {
						failed.add(path.toString());
					}
					if (tooLarge == null && ProjectFiles.isNoMemory(got)) {
						tooLarge = path;
					}
				}
			}
			ProjectPath first = tooLarge;
			main.execute(() -> done.done(new FolderTexts(texts, names,
					unread, failed, first, files)));
		}, () -> main.execute(() -> done.done(new FolderTexts(Map.of(),
				Map.of(), List.of("/"), List.of(), null, files)))));
	}

	// Null where it is no text.
	static Text textOf(ProjectFiles.Read read) {
		if (!(read instanceof Content content)) {
			return null;
		} else if (content.text() != null) {
			return content.text();
		}
		List<String> lines = SourceText.split(content.bytes());
		return lines != null ? Text.ofLines(lines) : null;
	}

	// lines: every line that names path, or a file below it, from outside
	// it or from path itself, the running shader's file first, then the
	// files it reads, then the others as the folder lists them; users: the
	// other shaders that read it through them, the running one first, else
	// the files that do. A file whose <...> lines need path, a marker, reads
	// it too; givenUp: this device has not the memory for every text, so who
	// else reads it is not known; leaving: the lines of a folder's own files
	// that name what is outside of it, which change as it moves elsewhere.
	// unchecked: the name of a file or folder that could not be read, or
	// says what this version does not understand, so that empty users do
	// not say that nobody reads it; else null.
	public record Readers(List<HostDirectives.Reference> lines,
			List<ProjectPath> users, boolean givenUp, String unchecked,
			ProjectPath beside,
			List<HostDirectives.Reference> besideLines,
			List<HostDirectives.Reference> leaving) {
		// Also those of beside, which change when it follows.
		public List<HostDirectives.Reference> all() {
			List<HostDirectives.Reference> all = new ArrayList<>(lines);
			all.addAll(besideLines);
			return all;
		}
	}

	/**
	 * Tell done who reads path, a file or a folder, from the texts as the
	 * editor has them, as folderTexts reads them, and the walk and the
	 * limits of it: what is told is read. Tells nothing once it is not wanted.
	 */
	public void readers(ProjectPath path, Wanted wanted,
			Callback<Readers> done) {
		readers(path, wanted, () -> {
		}, done);
	}

	/**
	 * The same, and beyond runs once the folder is more than is quickly
	 * looked through; who stops wanting it then does not learn it.
	 */
	public void readers(ProjectPath path, Wanted wanted, Runnable beyond,
			Callback<Readers> done) {
		readers(List.of(path), wanted, beyond,
				told -> done.done(told.get(0)));
	}

	/** The same for each of paths, in their order, read together once. */
	public void readers(List<ProjectPath> paths, Wanted wanted,
			Runnable beyond, Callback<List<Readers>> done) {
		ProjectPath entry = running;
		folderTexts(wanted, true, beyond, folder -> worker.execute(() -> {
			List<Readers> all = new ArrayList<>();
			String[] unchecked = {null};
			boolean[] looked = {false};
			for (ProjectPath path : paths) {
				if (!wanted.wanted()) {
					return;
				}
				// Asked of the storage: known also where the texts do not
				// fit.
				ProjectPath other = ShaderLanguage.besideOf(path);
				ProjectPath beside = other != null && store.exists(other)
						? other : null;
				orElse(() -> {
					if (!looked[0]) {
						unchecked[0] = unchecked(folder);
						looked[0] = true;
					}
					Readers told = readers(folder, path, entry);
					all.add(new Readers(told.lines(), told.users(),
							told.givenUp(), unchecked[0] != null
							? unchecked[0] : told.unchecked(),
							beside, beside == null ? List.of()
							: readers(folder, beside, entry).lines(),
							told.leaving()));
				}, () -> all.add(new Readers(List.of(), List.of(), true,
						null, beside, List.of(), List.of()))).run();
			}
			if (wanted.wanted()) {
				main.execute(() -> done.done(all));
			}
		}));
	}

	private static Readers readers(FolderTexts folder, ProjectPath path,
			ProjectPath entry) {
		Journal.Move at = new Journal.Move(path, null);
		Set<ProjectPath> direct = new LinkedHashSet<>();
		for (ProjectPath file : folder.texts().keySet()) {
			for (ProjectPath named : folder.names().get(file)) {
				// Its own line too, of a shader that reads its last frame.
				if (at.touches(named) &&
						(file.equals(path) || !at.touches(file))) {
					direct.add(file);
					break;
				}
			}
		}
		List<ProjectPath> first = new ArrayList<>();
		List<ProjectPath> then = new ArrayList<>();
		for (ProjectPath file : direct) {
			(entry != null && reaches(folder.names(), entry, Set.of(file))
					? first : then).add(file);
		}
		if (first.remove(entry)) {
			first.add(0, entry);
		}
		first.addAll(then);
		List<HostDirectives.Reference> lines = new ArrayList<>();
		for (ProjectPath file : folder.texts().keySet()) {
			// Unless its project goes with it.
			if (!direct.contains(file) && at.touches(file) &&
					!at.touches(ProjectPath.of(libraries(folder.files(), file,
							null) + "/_"))) {
				first.add(file);
			}
		}
		for (ProjectPath file : first) {
			for (EditorLanguage.Named named : EditorLanguage.namedAt(
					ShaderLanguage.of(file.toString()), file,
					folder.texts().get(file), folder.files())) {
				// A <...> line stays true only while its path does, also in a
				// file that goes with it.
				if (at.touches(named.path()) && (direct.contains(file) ||
						named.library())) {
					lines.add(new HostDirectives.Reference(named.path(), file,
							named.line()));
				}
			}
		}
		direct.remove(path);
		String unchecked = byName(folder, path, direct);
		if (isMain(path) || isManifest(path)) {
			for (Map.Entry<ProjectPath, Text> text :
					folder.texts().entrySet()) {
				if (needs(text.getKey(), text.getValue(), path,
						folder.files())) {
					direct.add(text.getKey());
				}
			}
		}
		// The shaders that read it, through includes too, else the files
		// that read it.
		Set<ProjectPath> users = new LinkedHashSet<>();
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			ProjectPath file = text.getKey();
			if (!at.touches(file) && reaches(folder.names(), file, direct) &&
					EditorLanguage.runnable(ShaderLanguage.of(file.toString()),
							text.getValue())) {
				users.add(file);
			}
		}
		if (users.isEmpty()) {
			users.addAll(direct);
		}
		List<ProjectPath> told = new ArrayList<>(users);
		if (told.remove(entry)) {
			told.add(0, entry);
		}
		return new Readers(lines, told, folder.tooLarge() != null ||
				folder.texts().isEmpty() && (!folder.failed().isEmpty() ||
						// Nothing at all, for want of memory.
						folder.unread().contains("/")),
				unchecked, null, List.of(), leaving(folder, path));
	}

	// Add to readers who reads path, or what is below it, other than by
	// naming it: the pass a vertex shader is named after, those that name a
	// pass by its vertex shader, and a manifest above whose entry it is.
	// Return the name of a manifest that could not be understood, or null.
	private static String byName(FolderTexts folder, ProjectPath path,
			Set<ProjectPath> readers) {
		Journal.Move at = new Journal.Move(path, null);
		String pass = ShaderLanguage.passOf(path.toString());
		if (pass != null) {
			ProjectPath of = ProjectPath.of(pass);
			if (!at.touches(of) && folder.files().exists(of)) {
				readers.add(of);
			}
		}
		String vertex = ShaderLanguage.vertexOf(path.toString());
		if (vertex != null) {
			// The vertex shader of a pass stands for it in a line.
			ProjectPath of = ProjectPath.of(vertex);
			if (folder.files().exists(of)) {
				for (Map.Entry<ProjectPath, List<ProjectPath>> named :
						folder.names().entrySet()) {
					if (!at.touches(named.getKey()) &&
							named.getValue().contains(of)) {
						readers.add(named.getKey());
					}
				}
			}
		}
		if (folder.files().noProject() != null &&
				path.toString().indexOf('/') < 0) {
			return null;
		}
		String unchecked = null;
		for (String above = path.getFolder(); ; ) {
			String below = above.isEmpty() ? "" : above + "/";
			ProjectPath manifest = ProjectPath.of(below + ProjectManifest.FILE);
			// Looked for first: a manifest that is not there is not opened.
			ProjectFiles.Read read = at.touches(manifest) ||
					!folder.files().exists(manifest) ? null
					: folder.files().read(manifest, Document.MAX_BYTES);
			Manifest says = read instanceof Content content
					? manifest(above, content) : null;
			if (read != null && (says == null || says.problem() != null)) {
				unchecked = manifest.getFileName();
			} else if (says != null && at.touches(says.entry()) &&
					// The main.frag beside a manifest is the folder's shader
					// with or without being named.
					!says.entry().toString().equals(
							below + ProjectManifest.MAIN)) {
				readers.add(manifest);
			}
			if (above.isEmpty()) {
				return unchecked;
			}
			int slash = above.lastIndexOf('/');
			above = slash < 0 ? "" : above.substring(0, slash);
		}
	}

	// The name of what keeps the reading of the folder from being complete,
	// or null; null also where it is too large for this device, which is
	// told as such.
	private static String unchecked(FolderTexts folder) {
		if (folder.tooLarge() != null) {
			return null;
		} else if (!folder.failed().isEmpty()) {
			String path = folder.failed().get(0);
			int end = path.endsWith("/") ? path.length() - 1 : path.length();
			int slash = path.lastIndexOf('/', end - 1);
			return end > 0 ? path.substring(slash + 1, end) : path;
		}
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			if (EditorLanguage.saysUnknown(ShaderLanguage.of(
					text.getKey().toString()), text.getKey(),
					text.getValue())) {
				return text.getKey().getFileName();
			}
		}
		return null;
	}

	private static List<HostDirectives.Reference> leaving(FolderTexts folder,
			ProjectPath path) {
		Journal.Move at = new Journal.Move(path, null);
		List<HostDirectives.Reference> lines = new ArrayList<>();
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			ProjectPath file = text.getKey();
			if (!at.touches(file) || file.equals(path)) {
				continue;
			}
			for (EditorLanguage.Named named : EditorLanguage.namedAt(
					ShaderLanguage.of(file.toString()), file,
					text.getValue(), folder.files())) {
				if (!named.library() && !at.touches(named.path())) {
					lines.add(new HostDirectives.Reference(named.path(), file,
							named.line()));
				}
			}
		}
		return lines;
	}

	// Whether path alone makes the project of file, which has <...> lines.
	private static boolean needs(ProjectPath file, Text text,
			ProjectPath path, ProjectFiles files) {
		// The text first: a file without such lines needs no folder listed.
		return !file.equals(path) && readsLibrary(file, text, files) &&
				!Objects.equals(libraries(files, file, null),
						libraries(files, file, path));
	}

	private static boolean readsLibrary(ProjectPath file, byte[] bytes,
			ProjectFiles files) {
		String text = SourceText.decode(bytes);
		return text != null && readsLibrary(file, Text.of(text), files);
	}

	private static boolean readsLibrary(ProjectPath file, Text text,
			ProjectFiles files) {
		for (EditorLanguage.Named named : EditorLanguage.namedAt(
				ShaderLanguage.of(file.toString()), file, text, files)) {
			if (named.library()) {
				return true;
			}
		}
		return false;
	}

	// The folder whose lib/ file uses, were without not there; null for
	// none.
	private static String libraries(ProjectFiles files, ProjectPath file,
			ProjectPath without) {
		ProjectPath marker = ProjectManifest.marker(file, files.noProject(),
				path -> !path.equals(without) && files.exists(path));
		return marker != null ? marker.getFolder() : null;
	}

	/**
	 * The project folder file is in (SPEC 1), "" for the root, or null
	 * where it is in none. Off the main thread.
	 */
	public String projectFolder(ProjectPath file) {
		return lone != null ? null : libraries(store, file, null);
	}

	// Why the root is no project folder, or null.
	public String noProject() {
		return store.noProject();
	}

	/**
	 * Tell done whether the file that was moved from from to to has
	 * {@code <...>} lines that now mean another project's libraries.
	 */
	public void otherLibraries(ProjectPath from, ProjectPath to,
			Callback<Boolean> done) {
		ProjectFiles files = new Edited(snapshot(), journaled());
		worker.execute(orElse(() -> {
			ProjectPath marker = ProjectManifest.marker(from,
					files.noProject(),
					path -> path.equals(from) || files.exists(path));
			String was = marker != null ? marker.getFolder() : null;
			boolean other = !Objects.equals(was, libraries(files, to, null)) &&
					files.read(to) instanceof Content content &&
					readsLibrary(to, content.bytes(), files);
			main.execute(() -> done.done(other));
		}, () -> main.execute(() -> done.done(false))));
	}

	// The root for null; the folders that could not be listed go to unlisted,
	// with a / behind them. shader runs for each file a shader's ending
	// names, as it is found.
	static void collect(Wanted wanted, ProjectStore store,
			ProjectPath folder, List<ProjectPath> paths,
			List<String> unlisted, Runnable shader) {
		if (!wanted.wanted()) {
			return;
		}
		Folder listed = list(store, folder);
		if (listed.problem() != null) {
			unlisted.add(folder != null ? folder + "/" : "/");
		}
		for (Item item : listed.items()) {
			if (ProjectPath.isHidden(item.path().getFileName())) {
				continue;
			} else if (item.folder()) {
				collect(wanted, store, item.path(), paths, unlisted, shader);
			} else if (ShaderLanguage.of(item.path().toString()) ==
					ShaderLanguage.GLSL) {
				paths.add(item.path());
				if (ShaderLanguage.listed(item.path().getFileName()) !=
						null) {
					shader.run();
				}
			}
		}
	}

	// As the programs that compile the file shown compiled it when last
	// read, see scope; none for a file they do not compile.
	public List<Knowledge.Symbol> declared(ProjectPath file) {
		return included.declared(file);
	}

	// Of the same reading: the comment file starts with, or null.
	public String header(ProjectPath file) {
		return included.header(file);
	}

	/**
	 * What the file at path sees of the other files, as {@link IncludedNames}
	 * tells. Read when the scope is asked to, from the texts as they are
	 * then, runnable or not: the programs of what runs if one compiles path,
	 * else path's own, as Run this file would prepare it. It answers from
	 * the last reading. The project reads again by itself after a refresh,
	 * a rename or a change of what runs. A file renamed, or moved with a
	 * folder above it, stays the file asked about. A file that is not GLSL
	 * reads nothing.
	 */
	public Knowledge.Scope scope(ProjectPath path, Builtins builtins) {
		return new Knowledge.Scope() {
			private ProjectPath at = path;
			private int heard = moves;
			private Runnable asked;

			// Where the file is now.
			private ProjectPath path() {
				if (heard != moves) {
					for (Event event : events) {
						if (event.number() > heard && event.change()
								instanceof Renamed renamed) {
							ProjectPath moved = new Journal.Move(
									renamed.from(), renamed.to()).moved(at);
							at = moved != null ? moved : at;
						}
					}
					heard = moves;
				}
				return at;
			}

			@Override
			public List<String> names() {
				return included.names(path());
			}

			@Override
			public int version() {
				return included.version(path());
			}

			@Override
			public ShaderStage stage() {
				ProjectPath file = path();
				FileRole role = null;
				for (Used one : used) {
					role = one.path().equals(file) ? one.role() : role;
				}
				return FileRole.stage(role, file);
			}

			@Override
			public List<Knowledge.Symbol> find(CharSequence word) {
				return included.find(path(), word);
			}

			@Override
			public List<Knowledge.Symbol> declarations() {
				return included.declarations(path());
			}

			@Override
			public List<Knowledge.Symbol> compiled() {
				return included.compiled(path());
			}

			@Override
			public int line(Knowledge.Symbol symbol) {
				return included.line(symbol);
			}

			@Override
			public void read(Runnable heard) {
				// Only GLSL names what other files declare.
				reading = asked = () -> {
					if (language(path()) == ShaderLanguage.GLSL) {
						OpenProject.this.read(path(), builtins, heard);
					}
				};
				reading.run();
			}

			@Override
			public boolean off(int language, Knowledge.Lines heard) {
				offLines(builtins, path(), language, heard::heard);
				return true;
			}

			// Unless another scope has asked since, as that of the next screen.
			@Override
			public void close() {
				if (reading == asked) {
					reading = () -> {
					};
					++readings;
				}
			}
		};
	}

	// On the worker; heard runs once it is what the scope answers. A later
	// reading ends this one before it reads.
	private void read(ProjectPath path, Builtins builtins, Runnable heard) {
		int asked = ++readings;
		int generation = this.generation;
		ProjectPath entry = running;
		Edited edited = new Edited(snapshot(), journaled()).running();
		worker.execute(orElse(() -> {
			if (asked != readings) {
				return;
			}
			IncludedNames read = IncludedNames.of(trees(builtins, entry,
					edited, generation), path);
			if (read != null) {
				aside = null;
			} else {
				aside = BuiltTrees.of(Preparation.programs(edited, path,
						ProjectLimits.DEFAULT, builtins), aside);
				read = IncludedNames.of(aside, path);
			}
			IncludedNames names = read != null ? read : IncludedNames.NONE;
			main.execute(() -> {
				if (asked == readings) {
					included = names;
					heard.run();
				}
			});
		}, () -> main.execute(() -> {
			if (asked == readings) {
				included = IncludedNames.NONE;
				heard.run();
			}
		})));
	}

	// Whether the last build read the file at path or has something to say
	// about it. False while what runs changed and was not built yet, as the
	// last build is of what ran before.
	public boolean reads(ProjectPath path) {
		if (HalfUpdate.copyOf(path) != null) {
			// The text of an update stands for its file.
			path = HalfUpdate.target(path);
		}
		return running != null && running.equals(usedFor) &&
				(usesWithin(path) || foundIn(path));
	}

	private boolean foundIn(ProjectPath path) {
		for (ProjectDiagnostic one : found) {
			if (path.equals(one.file())) {
				return true;
			}
		}
		return false;
	}

	// Whether the last build read the file at path, or one below it, or
	// needs it to be there.
	public boolean usesWithin(ProjectPath path) {
		Journal.Move at = new Journal.Move(path, null);
		for (Used file : used) {
			if (at.touches(file.path())) {
				return true;
			}
		}
		for (ProjectPath marker : marks) {
			if (at.touches(marker)) {
				return true;
			}
		}
		return false;
	}

	public boolean uses(ProjectPath path) {
		for (Used file : used) {
			if (file.path().equals(path)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether path can run: its own text defines what its language starts
	 * at. Until that is known for its text, the answer for its text before,
	 * or UNKNOWN before the first. The text is read on the worker, once per
	 * revision and only the newest asked; the listener hears when the
	 * answer changed.
	 */
	public Runs runs(ProjectPath path) {
		FileRecord record = loaded(path);
		if (record == null) {
			return Runs.NO;
		}
		Document document = record.document();
		int revision = document.revision();
		if (record.runsRevision != revision &&
				record.runsAsked != revision) {
			record.runsAsked = revision;
			Text text = document.text();
			worker.execute(() -> {
				// A newer text was asked meanwhile: only that one is read.
				if (record.runsAsked != revision) {
					return;
				}
				Runs runs = runs(path, text);
				main.execute(() -> {
					if (record.document() == document &&
							document.revision() == revision) {
						record.runs = runs;
						record.runsRevision = revision;
						changed();
					}
				});
			});
		}
		return record.runs;
	}

	// As a tap decides it, see ShaderLanguage.tapRule.
	public static boolean opensRunning(ProjectPath path, Text text) {
		try {
			return EditorLanguage.runsTapped(path.getFileName(), text);
		} catch (OutOfMemoryError e) {
			return true;
		}
	}

	// Of a text this device has not the memory to look through, a build
	// tells more.
	static Runs runs(ProjectPath path, Text text) {
		try {
			return ShaderLanguage.of(path.toString()) !=
					ShaderLanguage.UNSUPPORTED &&
					EditorLanguage.runnable(ShaderLanguage.GLSL, text)
					? Runs.YES : Runs.NO;
		} catch (OutOfMemoryError e) {
			return Runs.YES;
		}
	}

	public void setDiagnostics(Build build,
			List<ProjectDiagnostic> diagnostics) {
		if (build.generation != generation) {
			return;
		}
		this.diagnostics = List.copyOf(diagnostics);
		diagnosed = generation;
		ProjectPath ran = running();
		if (ran != null && build.tried == null) {
			// What the engine said of the build of what runs.
			if (errors() > 0) {
				failed.put(ran, build);
			} else {
				failed.remove(ran);
			}
		}
		changed();
	}

	/**
	 * The files that ran and failed, whose last build is of the texts the
	 * project has now. Kept while the project is open, and lost with it.
	 */
	public Set<ProjectPath> failed() {
		Set<ProjectPath> now = new HashSet<>();
		for (Map.Entry<ProjectPath, Build> one : failed.entrySet()) {
			if (one.getValue().isCurrent(this, one.getKey())) {
				now.add(one.getKey());
			}
		}
		return now;
	}

	// Changes with every change of the texts or of what runs.
	public int generation() {
		return generation;
	}

	public boolean diagnosedNow() {
		return diagnosed == generation;
	}

	/**
	 * Whether what runs was said to be text since it started to: text has
	 * no errors, those of its build included.
	 */
	public boolean runsAsText() {
		return running != null &&
				languages.get(running) == ShaderLanguage.TEXT;
	}

	public List<ProjectDiagnostic> diagnostics() {
		return runsAsText() ? List.of() : diagnostics;
	}

	public List<ProjectDiagnostic> diagnostics(ProjectPath file) {
		List<ProjectDiagnostic> inFile = new ArrayList<>();
		for (ProjectDiagnostic diagnostic : diagnostics()) {
			if (file != null && file.equals(diagnostic.file())) {
				inFile.add(diagnostic);
			}
		}
		return inFile;
	}

	public int errors() {
		int errors = 0;
		for (ProjectDiagnostic diagnostic : diagnostics()) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				++errors;
			}
		}
		return errors;
	}

	private FileRecord record(ProjectPath path) {
		FileRecord record = records.get(path);
		if (record == null) {
			record = new FileRecord(path);
			records.put(path, record);
		}
		return record;
	}

	private FileRecord loaded(ProjectPath path) {
		FileRecord record = records.get(path);
		return record != null && record.document() != null ? record : null;
	}

	// Forget the record when it has nothing left to keep.
	private void end(FileRecord record, FileRecord.Request request) {
		record.end(request);
		if (!record.needed() && records.get(record.path) == record) {
			records.remove(record.path);
		}
	}

	private void open(FileRecord record, long size) {
		FileRecord.Request request = record.start(FileRecord.Kind.OPEN);
		ProjectPath path = record.path;
		texts.open(path, size, opened -> {
			Said problem = null;
			if (opened instanceof FileTexts.Unopened unopened) {
				problem = unopened.reason();
			} else {
				take(record, request, (FileTexts.Opened) opened);
			}
			// A journal that cannot be read is left until it is dismissed or the
			// next snapshot replaces it; that is told also when the stored file
			// cannot be opened in its place.
			if (records.get(path) == record &&
					opened.unreadable() != null) {
				record.unread(opened.unreadable(), opened.damaged());
			}
			List<Callback<Said>> joined = opening.remove(path);
			end(record, request);
			changed();
			// The document stays until everyone who asked for it was told.
			FileRecord told = loaded(path);
			if (told != null) {
				++told.awaited;
			}
			if (joined != null) {
				for (Callback<Said> done : joined) {
					done.done(problem);
				}
			}
			if (told != null) {
				--told.awaited;
			}
			// Only now: a callback may have shown the document.
			trim();
		});
	}

	// Unless it has one; returns whether it took it.
	private boolean take(FileRecord record, FileRecord.Request request,
			FileTexts.Opened opened) {
		Document document = opened.document();
		if (records.get(record.path) != record ||
				!record.adoptOpened(request, document, opened.revision(),
						opened.journal(), opened.id(), opened.noted(),
						opened.side(), opened.other(),
						opened.replaced())) {
			return false;
		}
		record.historyAt = document.revision();
		record.historySelection = document.selection();
		record.historyOther = opened.other();
		record.listener = new Document.Listener() {
			private int revision = document.revision();

			@Override
			public void onChange(Document.Change change, Text before) {
				record.collect(change);
			}

			@Override
			public void onUpdate() {
				if (document.revision() != revision) {
					revision = document.revision();
					++generation;
					// The file shown asks itself after its analysis.
					if (!record.path.equals(shown)) {
						reading.run();
					}
					// Clean again, it is dropped first; not while its listeners are called.
					if (!document.isModified()) {
						record.refuse(null);
						main.execute(OpenProject.this::trim);
					}
				}
				changed();
				schedule(record);
			}
		};
		document.addListener(record.listener);
		recent.remove(record.path);
		recent.add(record.path);
		return true;
	}

	// To create: the text of a document without unsaved text whose file is
	// gone.
	private void write(FileRecord record, boolean create,
			Callback<FileTexts.Save> done) {
		// A file made again expects none there; any other the revision its text
		// is based on. The caller decided which just now, never from what the
		// file looks like later.
		String expected = create ? null : record.base();
		FileRecord.Request request = record.start(FileRecord.Kind.SAVE);
		ProjectPath path = record.path;
		Document document = request.document();
		texts.save(path, document != null ? document.text() : null,
				record.merged(), request.state(), expected, save -> {
					if (records.get(path) != record) {
						// Closed since.
					} else if (save.outcome() instanceof Saved saved) {
						record.adoptSaved(request, saved.revision());
					} else if (save.outcome() instanceof Unreadable damage) {
						record.unread(damage.said(), damage.damaged());
					} else if (save.found() != null) {
						record.merging = save.found().merging();
						record.observe(request, save.found().found(),
								save.found().revision());
					}
					end(record, request);
					flush(record);
					done.done(save);
				});
	}

	// As record is now: nothing else works on it, and nothing is decided
	// before. looked: storage was just looked at for the file shown. done
	// gets null when there was nothing to save.
	private void save(FileRecord record, boolean explicit, boolean looked,
			Callback<Outcome> done) {
		ProjectPath path = record.path;
		if (records.get(path) != record) {
			done.done(null);
		} else if (!record.edited() && record.unreadable() != null) {
			done.done(new Unreadable(record.unreadable(),
					record.damaged()));
		} else if (!record.edited()) {
			// Without unsaved text only the file shown is written, on the user's
			// word, and only where it was just seen gone.
			if (!explicit || record.document() == null ||
					!path.equals(shown)) {
				done.done(null);
			} else if (!looked) {
				Set<ProjectPath> reread = new HashSet<>();
				check(record, reread, () -> {
					if (reread.contains(path)) {
						done.done(new Reread());
					} else {
						record.whenIdle(() -> save(record, true, true,
								done));
					}
				});
			} else if (record.found == FileTexts.Found.MISSING) {
				write(record, true, save -> done.done(
						save.outcome() instanceof Saved saved
								? new Created(saved.revision())
								: save.outcome()));
			} else if (record.found != FileTexts.Found.SAME) {
				done.done(new Failed(
						Said.of(Said.Kind.CANNOT_BE_READ)));
			} else {
				done.done(null);
			}
		} else if (record.conflict() != null) {
			done.done(new Conflict(record.conflict()));
		} else {
			write(record, false, save -> done.done(save.outcome()));
		}
	}

	// The document takes the stored text when it changed, has no unsaved
	// text and is not edited before it arrives; unsaved text storage holds
	// exactly is saved; else keep what was seen.
	private void check(FileRecord record, Set<ProjectPath> reread,
			Runnable then) {
		FileRecord.Request request = record.start(FileRecord.Kind.CHECK);
		ProjectPath path = record.path;
		boolean unsaved = record.edited();
		Callback<FileTexts.Checked> adopt = checked -> {
			record.merging = checked.merging();
			if (records.get(path) != record) {
				// Closed since.
			} else if (checked.equal()) {
				record.adoptSaved(request, checked.revision());
			} else if (checked.text() != null && record.adoptStored(
					request, request.document(), request.revision(),
					checked.text(), checked.revision(), -1, -1, false)) {
				reread.add(path);
			} else {
				record.observe(request, checked.found(),
						checked.revision());
			}
			end(record, request);
			flush(record);
			changed();
			then.run();
		};
		if (unsaved) {
			texts.compare(path, request.base(), request.document() != null
					? request.document().text()
					: null, adopt);
		} else {
			texts.reread(path, request.base(), adopt);
		}
	}

	// Only while its document is still asked at revision at; when expect,
	// only if storage is still at seen.
	private void reload(FileRecord record, Document asked, int at,
			boolean expect, String seen, boolean merge,
			Callback<Said> done) {
		FileRecord.Request request = record.start(FileRecord.Kind.RELOAD);
		ProjectPath path = record.path;
		// Unsaved text is held before it is replaced: its journal is written
		// now, ahead of the reload on the worker, which puts it aside only if
		// it holds exactly this write.
		Document document = record.document();
		boolean typed = document != null && document == asked &&
				document.revision() == at && document.isModified();
		if (typed) {
			flush(record);
		}
		int held = typed ? record.holding() : -1;
		texts.reload(path, held, expect, seen, merge && typed
				? document.text()
				: null, record.side(), reloaded -> {
			FileTexts.Opening opening = reloaded.opening();
			boolean took = false;
			Said problem = null;
			if (records.get(path) != record) {
				// Closed since.
			} else if (opening instanceof FileTexts.Unopened unopened) {
				// What stands in place of the text is seen all the same.
				problem = unopened.reason();
				record.observe(request, unopened.found(),
						unopened.revision());
			} else if (!(opening instanceof FileTexts.Opened opened)) {
				problem = Said.of(Said.Kind.CANNOT_BE_READ);
			} else if (expect && !Objects.equals(seen, opened.revision())) {
				problem = Said.of(Said.Kind.CHANGED_AGAIN);
			} else if (merge) {
				// Typed on meanwhile, it is only asked again.
				took = reloaded.merged() != null && record.adoptMerge(
						request, asked, at, reloaded.merged(),
						opened.text(), opened.revision());
				problem = typed && reloaded.merged() == null
						? Said.of(Said.Kind.CANNOT_MERGE)
						: null;
			} else if (typed && reloaded.aside() < 0) {
				problem = Said.of(Said.Kind.NOT_KEPT_FIRST);
			} else {
				// Typing that came after the request stays, with its journal.
				took = asked == null && record.document() == null &&
						!record.edited()
						? take(record, request, opened)
						: record.adoptStored(request, asked, at,
								opened.text(), opened.revision(),
								// The bar that showed it says so.
								reloaded.aside(), held, expect);
			}
			// What was read and not taken is what storage was seen to hold.
			if (!took && opening instanceof FileTexts.Opened opened) {
				record.observe(request, FileTexts.Found.CHANGED,
						opened.revision());
			}
			if (!took && reloaded.aside() >= 0 &&
					records.get(path) == record) {
				// Not replaced after all: the journal is put back.
				record.putBack();
				texts.putBack(path, reloaded.aside());
			}
			end(record, request);
			flush(record);
			if (took) {
				keepHistory(record);
			}
			changed();
			done.done(problem);
			trim();
		});
	}

	private void use(ProjectPath path) {
		recent.remove(path);
		recent.add(path);
		trim();
	}

	// Drop documents while those besides the one shown take more than the
	// budget, least recently used first. One waits with an operation in
	// flight, while the journal does not hold it as it is, or while a caller
	// is about to be told of it. A document without unsaved text whose file
	// is gone goes whatever the budget, once not shown: it is no file of the
	// folder anymore, and nothing writes it back.
	private void trim() {
		List<ProjectPath> paths = new ArrayList<>(recent);
		for (ProjectPath path : paths) {
			FileRecord record = loaded(path);
			if (record != null && !path.equals(shown) &&
					record.found == FileTexts.Found.MISSING &&
					!record.unsaved() && record.awaited == 0 &&
					record.pending() == null && record.settled()) {
				drop(record);
			}
		}
		long used = 0;
		for (ProjectPath path : paths) {
			FileRecord record = loaded(path);
			if (record != null && !path.equals(shown)) {
				used += cost(record.document());
			}
		}
		for (ProjectPath path : paths) {
			FileRecord record = loaded(path);
			if (used <= budget) {
				break;
			} else if (record == null || path.equals(shown) ||
					record.awaited > 0 || record.pending() != null ||
					!record.settled()) {
				continue;
			}
			used -= cost(record.document());
			drop(record);
		}
	}

	// A file with unsaved text keeps its record, which opens it again from
	// the journal.
	private void drop(FileRecord record) {
		keepHistory(record);
		recent.remove(record.path);
		record.runs = Runs.UNKNOWN;
		record.runsRevision = record.runsAsked = -1;
		left.put(record.path, new Closed(record.document().isModified()
				? null
				: record.base(), generation));
		record.drop().removeListener(record.listener);
		// Never again of the text that a file read anew has.
		failed.remove(record.path);
		if (!record.needed()) {
			records.remove(record.path);
		}
	}

	// With what it selects and what it leads to over a merge, when any of
	// them changed since it was kept, so it is there when the file is opened again, also by another process.
	private void keepHistory(FileRecord record) {
		Document document = record.document();
		FileRecord.Side other = record.keptOther();
		if (document == null ||
				document.revision() == record.historyAt &&
						document.selection().equals(
								record.historySelection) &&
						Objects.equals(other, record.historyOther)) {
			return;
		}
		record.historyAt = document.revision();
		record.historySelection = document.selection();
		record.historyOther = other;
		if (document.historyChars() > Histories.MAX_CHARS) {
			texts.forgetHistory(record.path);
		} else {
			texts.keepHistory(record.path, document.text(),
					new Histories.Kept(document.history(), record.merged(),
							record.side(), other));
		}
	}

	// About: two bytes per character of its text and undo history, one per
	// line.
	static long cost(Document document) {
		Text text = document.text();
		return 2L * text.length() + text.lineCount() +
				2L * document.historyChars();
	}

	// After the delay without a change, and at the latest after the limit
	// since the first one not flushed. A key posts no timer: one waits at a
	// time, and posts the next when a change came meanwhile.
	private void schedule(FileRecord record) {
		++edits;
		awaitPause();
		int timer = ++record.timer;
		if (record.limit == 0) {
			int limit = record.limit = timer;
			later.post(() -> {
				if (record.limit == limit) {
					flush(record);
				}
			}, FLUSH_LIMIT);
			delay(record, limit, timer);
		}
	}

	private void delay(FileRecord record, int limit, int timer) {
		later.post(() -> {
			if (record.limit != limit) {
				return;
			} else if (record.timer == timer) {
				flush(record);
			} else {
				delay(record, limit, record.timer);
			}
		}, FLUSH_DELAY);
	}

	// What changed since it was last sent, or the removal of the journal
	// once it has no unsaved text. Kept once the journal took it.
	private void flush(FileRecord record) {
		flush(record, false);
	}

	// At a fence also what a write on its way was to do, whose answer may
	// never be heard.
	private void flush(FileRecord record, boolean fence) {
		++record.timer;
		record.limit = 0;
		if (records.get(record.path) != record) {
			return;
		}
		FileRecord.Flush flush = record.flush(fence);
		if (flush != null) {
			texts.journal(record.path, flush, written -> {
				record.acknowledge(flush, written);
				if (!record.needed() &&
						records.get(record.path) == record) {
					records.remove(record.path);
				}
				trim();
				changed();
			});
		}
		List<Histories.Read> reads = record.reads();
		if (reads != null) {
			texts.keep(record.path, reads);
		}
		// What a reload replaced is kept while undo or redo lead to it.
		for (int number : record.unreachable()) {
			texts.forget(record.path, number);
		}
		// The history goes with the text, so undo survives the process
		// being killed whenever the text does, also in front. After it:
		// the text never waits for the history to be written.
		keepHistory(record);
	}

	private void afterWorker(Runnable then) {
		worker.execute(() -> main.execute(() -> {
			changed();
			then.run();
		}));
	}

	// Also where it could not be read.
	private Set<ProjectPath> journaled() {
		Set<ProjectPath> journaled = new HashSet<>();
		for (FileRecord record : records.values()) {
			if (record.journaled()) {
				journaled.add(record.path);
			}
		}
		return journaled;
	}

	// A file gone from storage is not built from what was shown.
	private static boolean shown(FileRecord record) {
		Document document = record.document();
		return document != null && (document.isModified() ||
				record.found == FileTexts.Found.SAME ||
				record.found == FileTexts.Found.CHANGED);
	}

	private Map<ProjectPath, Text> snapshot() {
		Map<ProjectPath, Text> snapshot = new HashMap<>();
		for (FileRecord record : records.values()) {
			if (shown(record)) {
				snapshot.put(record.path, record.document().text());
			}
		}
		return snapshot;
	}

	// A choice made meanwhile wins; text changed meanwhile asks again.
	private void updateRunning(Runnable then) {
		int choice = this.choice;
		int generation = this.generation;
		Map<ProjectPath, Text> snapshot = snapshot();
		Set<ProjectPath> journaled = journaled();
		ProjectPath now = running;
		ProjectPath chosen = this.chosen;
		worker.execute(() -> {
			ProjectPath found = Room.orElse(() ->
					findRunning(snapshot, journaled, chosen, now), now);
			main.execute(() -> {
				if (choice != this.choice) {
					then.run();
					return;
				} else if (generation != this.generation) {
					updateRunning(then);
					return;
				}
				if (!Objects.equals(found, running)) {
					running = found;
					dropLanguages();
					++this.choice;
					++this.generation;
					++this.reruns;
				}
				changed();
				// The last reading again, of what runs now.
				reading.run();
				then.run();
			});
		});
	}

	// The one rule: the file last chosen with Run this file if it still
	// exists, else the entry of a valid manifest, else main.frag, else
	// nothing. It asks only whether a file exists, never what is in it; now
	// where this device has not the memory to read the manifest. The session
	// is asked only where nothing was chosen since the project was opened:
	// it gets a choice later while it still writes. On the worker.
	private ProjectPath findRunning(Map<ProjectPath, Text> snapshot,
			Set<ProjectPath> journaled, ProjectPath chosen,
			ProjectPath now) {
		if (lone != null) {
			return lone;
		}
		Edited files = new Edited(snapshot, journaled);
		ProjectPath found = chosen != null ? chosen : sessions.running(id);
		if (found == null || !files.has(found)) {
			found = null;
			ProjectParseResult<ProjectManifest> manifest = null;
			Read read = files.readAlone(ProjectManifest.FILE);
			if (ProjectFiles.isNoMemory(read)) {
				return now;
			} else if (read instanceof Content content) {
				String text = SourceText.decode(content.bytes());
				manifest = text != null ? ProjectManifest.parse(text) : null;
			}
			if (manifest != null && manifest.isSuccess()) {
				found = manifest.value().entry();
			} else if (files.has(ProjectManifest.MAIN)) {
				found = ProjectManifest.MAIN;
			}
		}
		return found;
	}

	private State state() {
		Map<ProjectPath, FileTexts.Found> found = new HashMap<>();
		for (FileRecord record : records.values()) {
			if (record.document() != null &&
					record.found != FileTexts.Found.SAME) {
				found.put(record.path, record.found);
			}
		}
		Map<ProjectPath, Runs> runs = new HashMap<>();
		Map<ProjectPath, Said> unreadable = new HashMap<>();
		Map<ProjectPath, String> merging = new HashMap<>();
		for (FileRecord record : records.values()) {
			// Also one with what is stored: Undo may bring its marks back, or
			// those of the merge before.
			if (record.merging || record.marks() != null) {
				merging.put(record.path, record.marks());
			}
			// A key does not change what is known until it is known.
			if (record.document() != null && record.runs != Runs.UNKNOWN) {
				runs.put(record.path, record.runs);
			}
			if (record.unreadable() != null) {
				unreadable.put(record.path, record.unreadable());
			}
		}
		Map<ProjectPath, String> conflicts = new HashMap<>();
		for (ProjectPath path : conflicts().keySet()) {
			conflicts.put(path, seen(path));
		}
		return new State(unsaved(), stuck(), conflicts, running, used,
				diagnostics, unprotected(), unkept, found, runs, unreadable,
				moves, languages.all(), merging);
	}

	// Unless nothing it hears about changed or a call is on its way.
	private void changed() {
		State state = state();
		if (state.equals(announced)) {
			return;
		}
		announced = state;
		if (listener == null || pending) {
			return;
		}
		pending = true;
		executor.execute(this::announce);
	}

	// One of two files that are renamed together was.
	private boolean between;

	private void announce() {
		pending = false;
		if (!between && listener != null) {
			listener.run();
		}
	}

	private static int compareNames(String a, String b) {
		int order = a.compareToIgnoreCase(b);
		return order != 0 ? order : a.compareTo(b);
	}

	// The project as the editor had it at the snapshot: documents, else
	// journals, else storage, none read beyond the largest text a document
	// may have. Read on the worker.
	private final class Edited implements ProjectStore {
		private final Map<ProjectPath, Text> snapshot;
		private final Set<ProjectPath> journaled;
		// Whether a text no file can hold fails instead of being read as the
		// bytes written for it.
		private final boolean exact;
		private final ProjectStore stored;
		// Of what runs: what ends the marks of the texts merged with the
		// stored one. Null of what does not.
		private Map<ProjectPath, String> merges;

		private Edited(Map<ProjectPath, Text> snapshot,
				Set<ProjectPath> journaled) {
			this(snapshot, journaled, false, store);
		}

		private Edited(Map<ProjectPath, Text> snapshot,
				Set<ProjectPath> journaled, boolean exact,
				ProjectStore stored) {
			this.snapshot = snapshot;
			this.journaled = journaled;
			this.exact = exact;
			this.stored = stored;
		}

		// Read as what runs, see SideThatRuns. On the main thread.
		private Edited running() {
			merges = new HashMap<>();
			for (FileRecord record : records.values()) {
				if (record.merged() != null) {
					merges.put(record.path, StoredMerge.name(record.merged()));
				}
			}
			return this;
		}

		@Override
		public String undecided(ProjectPath path) {
			String undecided = stored.undecided(path);
			return undecided != null || merges == null
					? undecided
					: merges.get(path);
		}

		@Override
		public Read read(ProjectPath path) {
			return read(path, Document.MAX_BYTES);
		}

		@Override
		public String noProject() {
			return stored.noProject();
		}

		@Override
		public boolean exists(ProjectPath path) {
			return snapshot.containsKey(path) || journaled.contains(path) ||
					stored.exists(path);
		}

		// Whether it is there to be run, also where it does not fit into
		// memory now.
		private boolean has(ProjectPath path) {
			if (snapshot.containsKey(path) || journaled.contains(path)) {
				return true;
			}
			Read read = readAlone(path);
			return read instanceof Content || ProjectFiles.isNoMemory(read);
		}

		// For a task that is about this file. A build gets the error, as it
		// is given up whole.
		private Read readAlone(ProjectPath path) {
			return Room.orElse(() -> read(path), new Failed(NO_MEMORY));
		}

		@Override
		public Read read(ProjectPath path, long limit) {
			Read read = readAll(path, limit);
			return merges != null ? SideThatRuns.of(this, path, read) : read;
		}

		private Read readAll(ProjectPath path, long limit) {
			Text text = snapshot.get(path);
			if (text == null && journaled.contains(path)) {
				Journal.Recovered recovered = journal.read(path);
				// Not the stored text in its place: that is older than what the file
				// is marked unsaved for.
				if (recovered != null && recovered.text() == null) {
					return new Failed(recovered.problem());
				}
				text = recovered != null ? recovered.text() : null;
				// A record knows it once the file was opened.
				if (merges != null && text != null &&
						recovered.header().merged() != null) {
					merges.put(path, StoredMerge.name(
							recovered.header().merged()));
				}
			}
			if (text == null) {
				return stored.read(path, limit);
			}
			Said unstorable = exact ? FileTexts.unstorable(text) : null;
			if (unstorable != null) {
				return new Failed(unstorable);
			}
			return content(text, limit);
		}

		private Read content(Text text, long limit) {
			byte[] bytes = TextBytes.of(text, limit);
			if (bytes == null) {
				return new Failed(TOO_LARGE);
			}
			return new Content(bytes,
					"editor:" + ProjectFiles.revision(bytes), text);
		}

		// A text that is being written is in memory and given whole: it can
		// be longer than the file count was taken from.
		@Override
		public byte[] head(ProjectPath path, int count) {
			return snapshot.containsKey(path) || journaled.contains(path)
					? read(path, Document.MAX_BYTES) instanceof Content content
							? content.bytes()
							: null
					: stored.head(path, count);
		}

		// Also of a file larger than read() takes.
		@Override
		public String digest(ProjectPath path) {
			return snapshot.containsKey(path) || journaled.contains(path)
					? ProjectStore.super.digest(path)
					: stored.digest(path);
		}

		@Override
		public Listing list(ProjectPath folder) {
			return stored.list(folder);
		}

		@Override
		public ProjectStore walk() {
			Edited walk = new Edited(snapshot, journaled, exact,
					stored.walk());
			walk.merges = merges;
			return walk;
		}
	}
}
