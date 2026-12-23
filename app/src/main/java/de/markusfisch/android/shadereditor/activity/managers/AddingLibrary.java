package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.AbstractList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * Add to shader, for a library: it is copied, its include line goes into
 * the file shown with the caret in the path, so that the row above the
 * keyboard shows what it holds, and one Undo takes all of it back. Main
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

		// The files of the folder key changed: build and list them again.
		void changed(@NonNull String key);

		// Say message; undo is what its button does, null for no button.
		void tell(int message, @Nullable Runnable undo,
				@NonNull Object... args);
	}

	/** What was added, held by the documents that Undo may be asked in. */
	record Link(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryAdding.Added added, @NonNull ProjectPath file,
			@NonNull Map<ProjectPath, Document> changed,
			@NonNull boolean[] taking)
			implements Document.Link {
	}

	private final Host host;

	AddingLibrary(@NonNull Host host) {
		this.host = host;
	}

	// Add source to the project of the file path, which is in the editor,
	// with an include line for each of chosen, or for its entry. bundled
	// holds the app's libraries.
	void add(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen) {
		LibraryAdding.Edited edited = edited(project);
		String name = source.name();
		LibraryAdding.Added[] added = {null};
		host.hold(project);
		host.change(key, store -> {
			try {
				added[0] = LibraryAdding.add(store, path, edited, source,
						chosen);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				host.tell(R.string.library_cannot_add, null, name,
						refused.reason());
				host.release(project);
				return;
			}
			Link link = new Link(key, project, added[0], path,
					new HashMap<>(), new boolean[1]);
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
		link.project().load(manifest, ProjectStore.UNKNOWN, problem -> {
			Document document = link.project().document(manifest);
			String why = String.valueOf(problem);
			if (document != null) {
				String there = document.text().toString();
				try {
					String text = LibraryAdding.named(there, manifest,
							link.added().names());
					document.beginBatch();
					document.replace(0, there.length(), Text.of(text));
					document.link(link);
					document.endBatch();
					link.changed().put(manifest, document);
					include(link, name);
					return;
				} catch (LibraryAdding.Refused e) {
					why = e.getMessage();
				}
			}
			// Without its line the library would stay half added.
			host.tell(R.string.library_cannot_add, null, name, why);
			takeBack(link);
			host.release(link.project());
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
						link.file() + " was closed");
				takeBack(link);
				host.release(project);
				return;
			}
			// The lines that are not there yet, as one step. The first goes
			// where an include is being typed at the caret, which it
			// takes away when the file has it already.
			Matcher typed = typed(document);
			document.beginBatch();
			String line = null;
			boolean wrote = false;
			for (String include : link.added().includes()) {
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
			}
			if (wrote && link.added().copied()) {
				document.link(link);
				link.changed().put(link.file(), document);
			}
			document.endBatch();
			// Before the closing bracket, where the names and Open show.
			int at = find(document.text(), line);
			int row = document.text().lineOf(at);
			host.caret(row + 1,
					at + line.length() - 1 - document.text().lineStart(row));
			host.changed(link.key());
			if (link.added().copied()) {
				host.tell(R.string.library_added, () -> undo(link), name);
			}
			host.release(project);
		});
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

	// The include being typed in the line of the caret, from its # to
	// the end of the path, a comment behind it left out; null where the
	// line is none.
	@Nullable
	private static Matcher typed(@NonNull Document document) {
		Text text = document.text();
		int row = text.lineOf(document.selection().head());
		if (!UNFINISHED.matcher(text.line(row)).lookingAt()) {
			return null;
		}
		Matcher typed = UNFINISHED.matcher(code(text).get(row));
		return typed.matches() ? typed : null;
	}

	// The part of the caret's line that typed found, by line; a line left
	// empty goes.
	private static void replace(@NonNull Document document,
			@NonNull Matcher typed, @NonNull String line) {
		Text text = document.text();
		int row = text.lineOf(document.selection().head());
		int start = text.lineStart(row);
		int from = start + typed.start(1);
		int to = start + typed.end(1);
		if (line.isEmpty() && from == start + typed.start() &&
				to == start + text.line(row).length() &&
				row + 1 < text.lineCount()) {
			from = start;
			to = text.lineStart(row + 1);
		}
		document.replace(from, to, Text.of(line));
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
		for (Map.Entry<ProjectPath, Document> changed :
				link.changed().entrySet()) {
			// Also not when it left memory, as with its project.
			if (link.project().document(changed.getKey()) !=
					changed.getValue() || !changed.getValue().endsWith(link)) {
				host.tell(R.string.library_not_undone, null,
						changed.getKey().toString());
				return;
			}
		}
		for (ProjectPath unsaved : link.project().unsaved()) {
			if (link.added().wrote(unsaved)) {
				host.tell(R.string.library_not_undone, null,
						unsaved.toString());
				return;
			}
		}
		takeBack(link);
	}

	private void takeBack(@NonNull Link link) {
		link.taking()[0] = true;
		host.hold(link.project());
		host.change(link.key(), store -> {
			String changed = link.added().takeBack(store);
			return changed == null ? new ProjectStore.Done(null)
					: new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
							changed);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				link.taking()[0] = false;
				host.tell(R.string.library_not_undone, null,
						refused.reason());
				host.release(link.project());
				return;
			}
			for (Map.Entry<ProjectPath, Document> changed :
					link.changed().entrySet()) {
				// Typed in while the files were removed: its line stays.
				if (!changed.getValue().endsWith(link)) {
					host.tell(R.string.library_not_undone, null,
							changed.getKey().toString());
				}
				changed.getValue().undoLinked(link);
			}
			link.project().refresh(reread -> {
				host.changed(link.key());
				host.release(link.project());
			});
		});
	}
}
