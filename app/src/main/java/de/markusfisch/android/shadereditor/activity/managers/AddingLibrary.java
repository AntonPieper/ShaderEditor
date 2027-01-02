package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.ToLibrary;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * Add to shader, for a library: it is copied, its include line goes into
 * the file shown with the caret in the path, so that the row above the
 * keyboard shows what it holds, and one Undo takes all of it back. A
 * shader in no project first moves into a folder of its own, as Move in
 * the drawer moves it, which that Undo takes back too. One class above 400
 * lines: what is done and what takes it back are read together. Main
 * thread only; the screen is its {@link Host}.
 */
final class AddingLibrary {
	private static final Pattern UNFINISHED =
			Pattern.compile(
			"\\s*(#\\s*include\\s*<(?:(?!//|/\\*)[^>\\s])*)" +
			"\\s*(?:/[/*].*)?");

	interface Host {
		// As Projects.change does: on the queue, the answer here.
		void change(@NonNull String key, @NonNull Projects.Change change,
				@NonNull FileTexts.Callback<ProjectStore.Change> done);

		void hold(@NonNull OpenProject project);

		void release(@NonNull OpenProject project);

		// Whether file of project is in the editor.
		boolean shows(@NonNull OpenProject project, @NonNull ProjectPath file);

		// At line, from 1, and column, from 0, with the keyboard.
		void caret(int line, int column);

		// The text that declares constants is in the file to now: what was
		// chosen for them is theirs there. Before any change asked later.
		default void constantsMoved(@NonNull String key,
				@NonNull ProjectPath from, @NonNull ProjectPath to,
				@NonNull List<String> constants) {
		}

		// The files of the folder key that have unsaved text.
		void unsaved(@NonNull String key,
				@NonNull FileTexts.Callback<Set<ProjectPath>> done);

		// The files of the folder key changed: build and list them again.
		void changed(@NonNull String key);

		// Say message; undo is what its button does, null for no button.
		// A Said among args is said in the reader's words.
		void tell(int message, @Nullable Runnable undo,
				@NonNull Object... args);
	}

	/**
	 * A library of one's own in the folder key, made of cut, whose place in
	 * document goes along with what is typed there until it is done. Or,
	 * with own null, a file beside that of document.
	 */
	static final class Made implements Document.Listener {
		private final String key;
		@Nullable
		private final LibraryAdding.Own own;
		private final ToLibrary cut;
		private final Document document;
		private int at;

		Made(@NonNull String key, @Nullable LibraryAdding.Own own,
				@NonNull ToLibrary cut, @NonNull Document document) {
			this.key = key;
			this.own = own;
			this.cut = cut;
			this.document = document;
			at = cut.start();
			document.addListener(this);
		}

		@Override
		public void onChange(Document.Change change, Text before) {
			at = change.map(at);
		}

		private static void done(@Nullable Made made) {
			if (made != null) {
				made.document.removeListener(made);
			}
		}
	}

	/** What was added, held by the documents that Undo may be asked in. */
	record Link(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryAdding.Added added, @NonNull ProjectPath file,
			@NonNull String name,
			@NonNull List<RenameReferences.Rename> moves,
			@NonNull Map<ProjectPath, Document> changed,
			@NonNull boolean[] taking, @Nullable Made made)
			implements Document.Link {
		// The file taken out of this one, or null where it is a library.
		@Nullable
		private ProjectPath takenOut() {
			return made != null && made.own == null
					? added.written().keySet().iterator().next() : null;
		}

		@NonNull
		private String line() {
			String include = added.includes().get(0);
			return "#include " + (takenOut() != null
					? "\"" + include + "\"" : "<" + include + ">");
		}
	}

	private static final Pattern INCLUDE =
			Pattern.compile("\\s*#\\s*include\\b.*");

	private final Host host;
	// A second tap while the shader moves finds it half way.
	private boolean moving;

	AddingLibrary(@NonNull Host host) {
		this.host = host;
	}

	// Add source to the project of the file path, which is in the editor,
	// with an include line for each of chosen. path, which is in no project,
	// first moves to home if there is one. source is what made makes, whose
	// line then stands where its code stood, or made is null.
	void add(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @Nullable LibraryAdding.Home home,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen, @Nullable Made made) {
		if (moving) {
			Made.done(made);
			return;
		}
		List<RenameReferences.Rename> moves = new ArrayList<>();
		Runnable add = () -> add(key, project,
				home != null ? home.main() : path, source, chosen, moves, made);
		if (made == null && home == null) {
			add.run();
			return;
		}
		moving = true;
		host.hold(project);
		String name = source.name();
		Runnable next = () -> {
			moving = home != null;
			add.run();
			host.release(project);
		};
		Runnable move = home == null ? next : () -> move(key, project, path,
				home.main(), name, moves, made, !home.vertex()
				? next : () -> move(key, project, vertex(path),
				vertex(home.main()), name, moves, made, next));
		if (made == null) {
			move.run();
		} else {
			own(key, project, path, name, made, move);
		}
	}

	// The code of cut, of document at path, goes to the new file to beside
	// it. The file is written first, so that the code is never nowhere.
	void takeOut(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull ProjectPath to,
			@NonNull ToLibrary cut, @NonNull Document document) {
		Made made = new Made(key, null, cut, document);
		String name = to.getFileName();
		Map<ProjectPath, byte[]> written = new HashMap<>();
		host.hold(project);
		host.constantsMoved(key, path, to, cut.functions());
		host.change(key, store -> {
			try {
				written.put(to, (cut.code() + "\n").replace("\n",
						store.endsWithCr(path) ? "\r\n" : "\n").getBytes(
						StandardCharsets.UTF_8));
			} catch (IOException e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						Said.caught(e));
			}
			return store.write(to, written.get(to), null);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				Made.done(made);
				host.tell(R.string.nav_cannot_create, null, name,
						refused.said());
				host.release(project);
				return;
			}
			include(new Link(key, project, new LibraryAdding.Added(true,
					List.of(name), List.of(), null, Map.of(), Map.of(), null,
					written), path, name, List.of(), new HashMap<>(),
					new boolean[1], made), name);
		});
	}

	// Next, unless a shader of another project includes path: the <...> line
	// would look in the lib/ of that one. A pass looks in that of its own.
	private void own(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull String name,
			@NonNull Made made, @NonNull Runnable next) {
		project.readers(path, () -> true, told -> {
			if (told.givenUp()) {
				stay(key, project, List.of(), name, made,
						"cannot tell which files use " + path.getFileName());
				return;
			}
			RenameReferences.load(project, told.lines(),
					new RenameReferences.Rename(key, project, path, path),
					() -> {
				Set<ProjectPath> readers = new LinkedHashSet<>();
				for (HostDirectives.Reference line : told.lines()) {
					Document reader = project.document(line.file());
					// One that cannot be looked at may include it.
					if (reader == null ||
							line.line() > reader.text().lineCount() ||
							INCLUDE.matcher(reader.text().line(
									line.line() - 1)).matches()) {
						readers.addAll(told.users());
						readers.add(line.file());
					}
				}
				ProjectPath[] other = {null};
				host.change(key, store -> {
					other[0] = LibraryAdding.elsewhere(store, path, readers);
					return new ProjectStore.Done(null);
				}, change -> {
					if (other[0] != null) {
						stay(key, project, List.of(), name, made, other[0] +
								" is in another project and uses " +
								path.getFileName());
					} else {
						next.run();
					}
				});
			});
		});
	}

	@NonNull
	private static ProjectPath vertex(@NonNull ProjectPath pass) {
		return ProjectPath.of(ShaderLanguage.vertexOf(pass.toString()));
	}

	// As Move in the drawer does it, with the lines that name the file and
	// its own; then next. Refused, what moved before moves back.
	private void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath from, @NonNull ProjectPath to,
			@NonNull String name,
			@NonNull List<RenameReferences.Rename> moves,
			@Nullable Made made, @NonNull Runnable next) {
		project.readers(from, () -> true, told -> {
			if (told.givenUp()) {
				stay(key, project, moves, name, made, "cannot tell which files use " +
						from.getFileName());
				return;
			}
			var rename = new RenameReferences.Rename(key, project, from, to);
			RenameReferences.load(project, told.lines(), rename, () -> {
				ProjectPath includer = includer(project, told, from);
				if (includer != null) {
					// Its <...> lines would look beside the includer.
					stay(key, project, moves, name, made, includer + " includes " +
							from.getFileName());
					return;
				}
				ProjectPath running = project.running();
				project.rename(from, to, moved -> {
					if (moved instanceof OpenProject.Refused refused) {
						stay(key, project, moves, name, made, refused.said());
						return;
					}
					moves.add(rename);
					RenameReferences.change(project, told.lines(), from, to,
							rename, next);
					FolderActions.follow(project, running, from, to);
				});
			});
		});
	}

	@Nullable
	private static ProjectPath includer(@NonNull OpenProject project,
			@NonNull OpenProject.Readers told, @NonNull ProjectPath path) {
		for (HostDirectives.Reference reference : told.lines()) {
			Document document = reference.path().equals(path) &&
					!reference.file().equals(path)
					? project.document(reference.file()) : null;
			if (document != null && INCLUDE.matcher(document.text()
					.line(reference.line() - 1)).matches()) {
				return reference.file();
			}
		}
		return null;
	}

	// Nothing was added: what moved goes back, and why is told.
	private void stay(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<RenameReferences.Rename> moves,
			@NonNull String name, @Nullable Made made,
			@NonNull Object why) {
		Made.done(made);
		host.tell(R.string.library_cannot_add, null, name, why);
		moveBack(key, project, moves, moves.size() - 1, () -> {
			moving = false;
			host.release(project);
		});
	}

	// The moves from i down, the last first, and then the folder that was made
	// for them, where it is empty; then done.
	private void moveBack(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<RenameReferences.Rename> moves, int i,
			@NonNull Runnable done) {
		if (i < 0) {
			if (moves.isEmpty()) {
				done.run();
				return;
			}
			ProjectPath folder = ProjectPath.of(
					moves.get(0).to.getFolder());
			host.change(key, store -> store.list(folder)
					instanceof ProjectStore.Entries entries &&
					entries.entries().isEmpty()
					? store.delete(folder) : new ProjectStore.Done(null),
					change -> {
						host.changed(key);
						done.run();
					});
			return;
		}
		RenameReferences.Rename rename = moves.get(i);
		ProjectPath running = project.running();
		RenameReferences.takeBack(rename, moved -> {
			if (moved instanceof OpenProject.Refused refused) {
				host.tell(R.string.nav_cannot_move, null,
						rename.to.getFileName(), refused.said());
				done.run();
				return;
			}
			FolderActions.follow(project, running, rename.to, rename.from);
			moveBack(key, project, moves, i - 1, done);
		});
	}

	private void add(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@NonNull List<RenameReferences.Rename> moves,
			@Nullable Made made) {
		LibraryAdding.Edited edited = edited(project);
		String name = source.name();
		LibraryAdding.Added[] added = {null};
		host.hold(project);
		host.change(key, store -> {
			try {
				if (made != null) {
					made.own.create();
				}
				added[0] = LibraryAdding.add(store, path, edited, source,
						chosen);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				if (made != null) {
					made.own.takeBack();
				}
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.said());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				if (moves.isEmpty()) {
					Made.done(made);
					host.tell(R.string.library_cannot_add, null, name,
							refused.said());
					host.release(project);
				} else {
					stay(key, project, moves, name, made, refused.said());
				}
				return;
			}
			Link link = new Link(key, project, added[0], path, name, moves,
					new HashMap<>(), new boolean[1], made);
			for (RenameReferences.Rename move : moves) {
				move.of = link;
			}
			if (!moves.isEmpty()) {
				moving = false;
			}
			if (added[0].names().isEmpty()) {
				include(link, name);
			} else {
				name(link, name);
			}
		});
	}

	// The manifests of project that have unsaved text, as they read now.
	@NonNull
	static LibraryAdding.Edited edited(@NonNull OpenProject project) {
		Map<ProjectPath, String> unsaved = new HashMap<>();
		for (ProjectPath changed : project.unsaved()) {
			// A manifest is small, another text may be large.
			Document document = changed.getFileName().equals(
					ProjectManifest.FILE.toString())
					? project.document(changed) : null;
			if (document != null) {
				unsaved.put(changed, document.text().toString());
			}
		}
		return unsaved::get;
	}

	// The manifest that was there names the library in its document, as
	// that reads now.
	private void name(@NonNull Link link, @NonNull String name) {
		ProjectPath manifest = link.added().manifest();
		name(link.project(), manifest, link.added().names(), link.added().was(),
				link,
				(named, why) -> {
					if (named != null) {
						link.changed().put(manifest, named.document());
						include(link, name);
						return;
					}
					// Without its line the library would stay half added.
					host.tell(R.string.library_cannot_add, null, name, why);
					takeBack(link);
					host.release(link.project());
				});
	}

	// The text of a manifest before and after its lines came.
	record Named(@NonNull Document document, @NonNull String before,
			@NonNull String after) {
	}

	interface NamedThen {
		// why: with no named.
		void done(@Nullable Named named, @Nullable Said why);
	}

	// The manifest names entries, in its document as that reads now, with
	// link if not null; or why it cannot. was: what it said of the libraries
	// when the change that leads here began: where another app or window has
	// written one of those lines since, nothing is written over it.
	static void name(@NonNull OpenProject project,
			@NonNull ProjectPath manifest,
			@NonNull Map<String, String> entries,
			@NonNull Map<String, String> was, @Nullable Document.Link link,
			@NonNull NamedThen then) {
		project.load(manifest, ProjectStore.UNKNOWN, problem -> {
			Document document = project.document(manifest);
			if (document == null) {
				then.done(null, problem);
				return;
			}
			String there = document.text().toString();
			String text;
			if (project.conflict(manifest) != null) {
				then.done(null, Said.of(Said.Kind.CHANGED_ELSEWHERE,
						manifest.toString()));
				return;
			}
			try {
				if (LibraryAdding.saysElse(LibraryAdding.libraries(there,
						manifest), entries, was)) {
					then.done(null, changedSince(manifest));
					return;
				}
				text = LibraryAdding.named(there, manifest, entries);
			} catch (LibraryAdding.Refused e) {
				then.done(null, e.said());
				return;
			}
			if (link != null || !text.equals(there)) {
				document.beginBatch();
				document.take(Text.of(text), false);
				if (link != null) {
					document.link(link);
				}
				document.endBatch();
			}
			then.done(new Named(document, there, text), null);
		});
	}

	// The line into the file, unless it was closed while copying: then
	// nothing stays.
	private void include(@NonNull Link link, @NonNull String name) {
		OpenProject project = link.project();
		project.refresh(reread -> {
			Document document = project.document(link.file());
			if (document == null || !host.shows(project, link.file())) {
				host.tell(R.string.library_cannot_add, null, name,
						Said.of(Said.Kind.WAS_CLOSED,
								link.file().toString()));
				takeBack(link);
				host.release(project);
				return;
			}
			if (link.made() != null) {
				replace(link, link.made(), document, name);
				return;
			}
			if (link.added().includes().isEmpty()) {
				// It was missing: the lines are there.
				host.changed(link.key());
				host.tell(link.added().copied() ? R.string.library_added
						: R.string.library_was_there, link.added().copied()
						? () -> undo(link) : null, name);
				host.release(project);
				return;
			}
			// The lines that are not there yet, as one step. The first goes
			// where an include is being typed at the caret, which it
			// takes away when the file has it already. A pass is not
			// included: the file reads it.
			Matcher typed = typed(document);
			document.beginBatch();
			String line = null;
			List<ProjectPath> passes = new ArrayList<>();
			boolean wrote = false;
			// A line, or a pass that is read, that the file did not have.
			boolean put = false;
			for (String include : link.added().includes()) {
				if (LibraryAdding.isPass(include)) {
					passes.add(pass(link, include));
					continue;
				}
				line = "#include <" + include + ">";
				boolean there = find(document.text(), line) > -1;
				if (typed != null) {
					replace(document, typed, there ? "" : line);
					typed = null;
					wrote = true;
				} else if (!there) {
					AddUniform.apply(document, line);
					wrote = true;
				}
				if (!there) {
					put = true;
					owe(link, document, include, line);
				}
			}
			if (typed != null) {
				// Only passes were chosen.
				replace(document, typed, "");
				wrote = true;
			}
			// Where the lines of the last pass that is new end.
			int read = -1;
			for (ProjectPath pass : passes) {
				String text = document.text().toString();
				ProjectPath place = HalfUpdate.place(link.file());
				if (InsertTexture.reads(text, place, pass)) {
					continue;
				}
				InsertTexture.Lines lines = InsertTexture.of(text,
						place.toString(), pass.toString());
				int at = AddUniform.apply(document, lines.statement());
				read = at + lines.statement().length();
				wrote = true;
				put = true;
			}
			if (wrote && link.added().copied()) {
				document.link(link);
				link.changed().put(link.file(), document);
			}
			document.endBatch();
			if (line != null) {
				show(link, document, find(document.text(), line), line);
			} else {
				if (read > -1) {
					int row = document.text().lineOf(read);
					host.caret(row + 1, read - document.text().lineStart(row));
				}
				host.changed(link.key());
			}
			if (!link.moves().isEmpty()) {
				RenameReferences.Rename move = link.moves().get(0);
				String folder = move.to.getFolder();
				host.tell(R.string.library_added_moved, () -> undo(link), name,
						move.from.getFileName(),
						folder.substring(folder.lastIndexOf('/') + 1));
			} else if (link.added().copied()) {
				host.tell(R.string.library_added, () -> undo(link), name);
			} else {
				String include = link.added().includes().get(0);
				String there = "lib/" + include.substring(0,
						include.indexOf('/'));
				if (put) {
					host.tell(R.string.library_there_used, null, there,
							link.file().getFileName());
				} else {
					host.tell(R.string.library_was_there, null, there);
				}
			}
			host.release(project);
		});
	}

	// Below line the functions that include leaves to write and the file does
	// not have. An include gets none: its shader may have them.
	private static void owe(@NonNull Link link, @NonNull Document document,
			@NonNull String include, @NonNull String line) {
		if (link.file().toString().endsWith(ShaderLanguage.INCLUDE)) {
			return;
		}
		for (LibraryAdding.Owed owed : link.added().owed()) {
			Text text = document.text();
			int at = find(text, line);
			if (at < 0 || !owed.include().equals(include) ||
					Pattern.compile("\\b" + owed.name() + "\\s*\\(").matcher(
							String.join("\n", code(text))).find()) {
				continue;
			}
			int row = text.lineOf(at);
			int end = text.lineStart(row) + text.line(row).length();
			document.replace(end, end, Text.of("\n\n" + owed.text()));
		}
	}

	// The pass chosen, "noise/pass.frag", in the lib/ beside the manifest.
	@NonNull
	private static ProjectPath pass(@NonNull Link link,
			@NonNull String include) {
		String folder = link.added().manifest().getFolder();
		return ProjectPath.of((folder.isEmpty() ? "" : folder + "/") +
				"lib/" + include);
	}

	// The caret before the closing bracket, where the names and Open show.
	private void show(@NonNull Link link, @NonNull Document document,
			int at, @NonNull String line) {
		int row = document.text().lineOf(at);
		host.caret(row + 1,
				at + line.length() - 1 - document.text().lineStart(row));
		host.changed(link.key());
	}

	// The line where the code of the library made stands.
	private void replace(@NonNull Link link, @NonNull Made made,
			@NonNull Document document, @NonNull String name) {
		String line = link.line();
		document.beginBatch();
		int at = made.document == document
				? made.cut.replace(document, made.at, line) : -1;
		if (at > -1) {
			document.link(link);
			link.changed().put(link.file(), document);
		}
		document.endBatch();
		if (at > -1) {
			Made.done(made);
			show(link, document, at, line);
			host.changed(made.key);
			if (made.own == null) {
				host.tell(R.string.to_file_done, () -> undo(link), name);
			} else {
				host.tell(R.string.to_library_done, () -> undo(link),
						String.join(", ", made.cut.functions()), name);
			}
		} else {
			host.tell(R.string.library_cannot_add, null, name,
					link.file() + " was changed");
			takeBack(link);
		}
		host.release(link.project());
	}

	// Where a line of text starts with include, or -1. Line by line: a
	// file may be too large for one string more.
	static int find(@NonNull Text text, @NonNull String include) {
		// The lines without comments, read once one holds include.
		List<String> code = null;
		for (int i = 0, n = text.lineCount(); i < n; ++i) {
			if (!text.line(i).contains(include)) {
				continue;
			}
			code = code != null ? code : code(text);
			int at = code.get(i).indexOf(include);
			if (at > -1 && code.get(i).substring(0, at).trim().isEmpty()) {
				return text.lineStart(i) + at;
			}
		}
		return -1;
	}

	// The files of look that the file at path, its text document, reads
	// already: an include line, or for a pass an input.
	@NonNull
	static Set<String> included(@NonNull Document document,
			@NonNull ProjectPath path, @NonNull LibraryAdding.Look look) {
		Set<String> included = new HashSet<>();
		ProjectPath there = look.there();
		if (there == null) {
			return included;
		}
		String text = null;
		for (LibraryAdding.Include include : look.files()) {
			boolean is;
			if (LibraryAdding.isPass(include.file())) {
				text = text != null ? text : document.text().toString();
				is = InsertTexture.reads(text, HalfUpdate.place(path),
						ProjectPath.of(there + "/" + include.file()));
			} else {
				is = find(document.text(), "#include <" + there.getFileName() +
						"/" + include.file() + ">") > -1;
			}
			if (is) {
				included.add(include.file());
			}
		}
		return included;
	}

	// The include being typed in the line of the caret, from its # to
	// the end of the path, a comment behind it left out; null where the
	// line is none.
	@Nullable
	static Matcher typed(@NonNull Document document) {
		Text text = document.text();
		int row = text.lineOf(document.selection().head());
		if (!UNFINISHED.matcher(text.line(row)).lookingAt()) {
			return null;
		}
		Matcher typed = UNFINISHED.matcher(code(text).get(row));
		return typed.matches() ? typed : null;
	}

	// The part of the caret's line that typed found, by line.
	private static void replace(@NonNull Document document,
			@NonNull Matcher typed, @NonNull String line) {
		Text text = document.text();
		int start = text.lineStart(text.lineOf(document.selection().head()));
		document.replace(start + typed.start(1), start + typed.end(1),
				Text.of(line));
	}

	@NonNull
	private static List<String> code(@NonNull Text text) {
		return PreprocessorScan.scan(new AbstractList<>() {
			@Override
			public String get(int i) {
				return text.line(i);
			}

			@Override
			public int size() {
				return text.lineCount();
			}
		}, null).code();
	}

	// All of it, or nothing and why.
	void undo(@NonNull Link link) {
		// Asked again while, or after, it is done.
		if (link.taking()[0]) {
			return;
		}
		// The steps of each document, the last first.
		Map<Document, List<Document.Link>> steps = new LinkedHashMap<>();
		Map<Document, ProjectPath> paths = new HashMap<>();
		for (Map.Entry<ProjectPath, Document> changed :
				link.changed().entrySet()) {
			steps.put(changed.getValue(), new ArrayList<>(List.of(link)));
			paths.put(changed.getValue(), changed.getKey());
		}
		for (int i = link.moves().size() - 1; i >= 0; --i) {
			RenameReferences.Rename move = link.moves().get(i);
			for (Map.Entry<Document, ProjectPath> changed :
					move.changed.entrySet()) {
				List<Document.Link> of = steps.get(changed.getKey());
				if (of == null) {
					of = new ArrayList<>();
					steps.put(changed.getKey(), of);
				}
				of.add(move);
				paths.put(changed.getKey(), changed.getValue());
			}
		}
		for (Map.Entry<Document, List<Document.Link>> step :
				steps.entrySet()) {
			ProjectPath path = paths.get(step.getKey());
			// Also not when it left memory, as with its project.
			if (link.project().document(path) != step.getKey() ||
					!step.getKey().endsWith(step.getValue())) {
				host.tell(R.string.library_not_undone, null, link.name(),
						changedSince(path));
				return;
			}
		}
		for (ProjectPath unsaved : link.project().unsaved()) {
			if (link.takenOut() == null && link.added().wrote(unsaved)) {
				host.tell(R.string.library_not_undone, null, link.name(),
						changedSince(unsaved));
				return;
			}
		}
		takeBack(link);
	}

	@NonNull
	private static Said changedSince(@NonNull ProjectPath path) {
		return Said.of(Said.Kind.CHANGED_AFTER, path.toString());
	}

	// First the lines, then the files: only once the text without the lines
	// is kept, as what is typed meanwhile may leave a line that needs them.
	private void takeBack(@NonNull Link link) {
		Made.done(link.made());
		link.taking()[0] = true;
		host.hold(link.project());
		host.change(link.key(), store -> {
			// Or the shader could not go back after its library went.
			for (RenameReferences.Rename move : link.moves()) {
				if (store.exists(move.from)) {
					return new ProjectStore.Refused(
							ProjectStore.Refusal.FAILED, Said.of(
							Said.Kind.NAME_EXISTS, move.from.toString()));
				}
			}
			// A file taken out stays then, with what was changed in it.
			Said changed = link.takenOut() != null ? null
					: link.added().changed(store);
			return changed == null ? new ProjectStore.Done(null)
					: new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
							changed);
		}, change -> {
			Said why = change instanceof ProjectStore.Refused refused
					? refused.said() : null;
			for (Map.Entry<ProjectPath, Document> changed :
					link.changed().entrySet()) {
				if (why == null && !changed.getValue().endsWith(link)) {
					why = changedSince(changed.getKey());
				}
			}
			if (why != null) {
				link.taking()[0] = false;
				host.tell(R.string.library_not_undone, null, link.name(), why);
				host.release(link.project());
				return;
			}
			if (link.takenOut() != null) {
				host.constantsMoved(link.key(), link.takenOut(), link.file(),
						link.made().cut.functions());
			}
			for (Document document : link.changed().values()) {
				document.undoLinked(link);
			}
			if (link.made() == null) {
				removeCopy(link);
				return;
			}
			link.project().flush(() -> {
				if (link.takenOut() != null) {
					removeTakenOut(link, link.takenOut());
				} else if (isKept(link)) {
					removeCopy(link);
				} else {
					host.tell(R.string.to_library_kept, null, link.name());
					host.changed(link.key());
					host.release(link.project());
				}
			});
		});
	}

	// Whether the text that has the functions again is what a restart finds.
	private static boolean isKept(@NonNull Link link) {
		String line = link.line();
		for (Document document : link.changed().values()) {
			if (find(document.text(), line) > -1) {
				return false;
			}
		}
		return link.project().unprotected() == null;
	}

	// The file taken out, unless it is more than what came back: changed,
	// read by another one too, or the only place that is kept.
	private void removeTakenOut(@NonNull Link link,
			@NonNull ProjectPath file) {
		OpenProject project = link.project();
		project.refresh(read -> project.readers(file, () -> true, told -> {
			boolean[] gone = {isKept(link) && !told.givenUp() &&
					told.unchecked() == null && told.lines().isEmpty() &&
					!project.unsaved().contains(file)};
			host.change(link.key(), store -> {
				gone[0] = gone[0] && link.added().changed(store) == null &&
						store.delete(file) instanceof ProjectStore.Done;
				return new ProjectStore.Done(null);
			}, change -> project.refresh(reread -> {
				if (!gone[0]) {
					host.tell(R.string.to_file_kept, null, link.name());
				}
				host.changed(link.key());
				host.release(project);
			}));
		}));
	}

	private void removeCopy(@NonNull Link link) {
		Said[] changed = {null};
		host.change(link.key(), store -> {
			changed[0] = link.added().takeBack(store);
			return new ProjectStore.Done(null);
		}, change -> {
			if (changed[0] != null) {
				host.tell(R.string.library_not_undone, null, link.name(),
						changed[0]);
			}
			link.project().refresh(reread -> moveBack(link.key(),
					link.project(), link.moves(),
					link.moves().size() - 1, () -> {
						host.changed(link.key());
						if (link.made() != null) {
							remove(link);
						} else {
							host.release(link.project());
						}
					}));
		});
	}

	// The library made, once its code is kept where the shader is now:
	// until then it is nowhere else.
	private void remove(@NonNull Link link) {
		Made made = link.made();
		String folder = made.own.source().folder() + "/";
		link.project().flush(() -> host.unsaved(made.key, unsaved -> {
			boolean[] gone = {isKept(link)};
			for (ProjectPath path : unsaved) {
				gone[0] &= !path.toString().startsWith(folder);
			}
			host.change(made.key, store -> {
				gone[0] = gone[0] && made.own.takeBack();
				return new ProjectStore.Done(null);
			}, change -> {
				if (!gone[0]) {
					host.tell(R.string.to_library_kept, null, link.name());
				}
				host.changed(made.key);
				host.release(link.project());
			});
		}));
	}
}
