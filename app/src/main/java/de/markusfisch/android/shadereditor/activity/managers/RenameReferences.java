package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * Changes the lines of every file of the folder that name a renamed or
 * moved file, as {@link OpenProject#readers} told them, and those of a
 * moved file itself that name others from its folder, and nothing else.
 * Each file changes in its document, as one step of the rename: a file
 * not in memory is loaded first, and its change is unsaved text like any
 * other, saved as the project saves. A line that no longer names the file
 * is left as it is.
 * A folder is renamed as a file is: the lines that name a file under it
 * change, and so do the lines of the files under it that the build read,
 * which may leave the folder and come in again.
 */
final class RenameReferences {
	// One action: Undo in any of those files takes back all of it or
	// nothing.
	static final class Rename implements Document.Link {
		// With their files when they changed.
		final Map<Document, ProjectPath> changed = new LinkedHashMap<>();
		final String key;
		final OpenProject project;
		final ProjectPath from;
		final ProjectPath to;
		// The other of X.frag and X.vert, renamed with them, or null. from
		// is the pass then, whichever of the two was chosen.
		final ProjectPath beside;
		final ProjectPath besideTo;
		// The text files under from that the last build read, as they were
		// called: all their lines are looked at.
		final List<ProjectPath> inside = new ArrayList<>();
		// The manifest with a key for from, which follows it; or null.
		final ProjectPath manifest;
		// The manifest that may name from as its entry, or null.
		final ProjectPath entryManifest;
		// The entry that manifest was changed to name, or null.
		ProjectPath named;
		// The larger action this move is a step of: its Undo takes all of
		// that back. Null for a move or rename of its own.
		@Nullable
		Document.Link of;
		// The lines written by the action so far, of all its steps.
		Map<Document, Set<Integer>> rewritten = new HashMap<>();
		boolean taking;

		Rename(@NonNull String key, @NonNull OpenProject project,
				@NonNull ProjectPath from, @NonNull ProjectPath to) {
			this(key, project, from, to, null);
		}

		// at is renamed to target; other is the file that is there beside
		// it, see OpenProject.Readers, and follows when the ending stays.
		Rename(@NonNull String key, @NonNull OpenProject project,
				@NonNull ProjectPath at, @NonNull ProjectPath target,
				@Nullable ProjectPath other) {
			ProjectPath otherTo = other != null && follows(at, target)
					? ShaderLanguage.besideOf(target) : null;
			boolean vertex = otherTo != null &&
					ShaderLanguage.passOf(at.toString()) != null;
			this.key = key;
			this.project = project;
			from = vertex ? other : at;
			to = vertex ? otherTo : target;
			beside = otherTo == null ? null : vertex ? at : other;
			besideTo = otherTo == null ? null : vertex ? target : otherTo;
			manifest = ProjectManifest.ofLibrary(from, to);
			entryManifest = ProjectManifest.ofEntry(from, to);
			if (project.reads(from)) {
				for (OpenProject.Used used : project.used()) {
					if (!used.image() && (used.role() == null ||
							used.role().kind() != FileRole.Kind.SONG) &&
							!used.path().equals(from) &&
							Moves.within(used.path().toString(),
									from.toString())) {
						inside.add(used.path());
					}
				}
			}
		}

		// Whether the other of X.frag and X.vert goes with at to target: it
		// stays where the ending changes.
		static boolean follows(@NonNull ProjectPath at,
				@NonNull ProjectPath target) {
			return ShaderLanguage.besideOf(target) != null &&
					(ShaderLanguage.vertexOf(at.toString()) == null) ==
							(ShaderLanguage.vertexOf(target.toString()) == null);
		}

		// As OpenProject.otherLibraries, of each file that moved.
		void otherLibraries(@NonNull FileTexts.Callback<Boolean> done) {
			project.otherLibraries(from, to, one -> {
				if (one || beside == null) {
					done.done(one);
				} else {
					project.otherLibraries(beside, besideTo, done);
				}
			});
		}

		void run(@NonNull FileTexts.Callback<OpenProject.Moved> done) {
			project.rename(from, to, beside, besideTo, done);
		}

		// Where the file at path is after the rename.
		@NonNull
		ProjectPath moved(@NonNull ProjectPath path) {
			ProjectPath moved = renamed(path, from, to);
			return beside != null ? renamed(moved, beside, besideTo) : moved;
		}

		// To another folder.
		boolean moves() {
			return !from.getFolder().equals(to.getFolder());
		}
	}

	private static final int SHOWN = 3;

	private RenameReferences() {
	}

	// What the dialog names: files in the order they were told, each
	// with its lines ascending, no more than limit lines in all; more is
	// how many were left out.
	record Shown(Map<ProjectPath, List<Integer>> files, int more) {
	}

	@NonNull
	static Shown shown(@NonNull List<HostDirectives.Reference> references,
			int limit) {
		Map<ProjectPath, SortedSet<Integer>> byFile = new LinkedHashMap<>();
		for (HostDirectives.Reference reference : references) {
			SortedSet<Integer> lines = byFile.get(reference.file());
			if (lines == null) {
				lines = new TreeSet<>();
				byFile.put(reference.file(), lines);
			}
			lines.add(reference.line());
		}
		Map<ProjectPath, List<Integer>> files = new LinkedHashMap<>();
		int left = limit;
		int all = 0;
		for (Map.Entry<ProjectPath, SortedSet<Integer>> entry :
				byFile.entrySet()) {
			all += entry.getValue().size();
			List<Integer> lines = new ArrayList<>(entry.getValue());
			if (left > 0) {
				files.put(entry.getKey(), lines.subList(0,
						Math.min(left, lines.size())));
				left -= files.get(entry.getKey()).size();
			}
		}
		return new Shown(files, all - (limit - left));
	}

	// Null when there are none; a long list is cut short.
	@Nullable
	static CharSequence sentence(@NonNull Context context,
			@NonNull List<HostDirectives.Reference> references) {
		if (references.isEmpty()) {
			return null;
		}
		return context.getString(R.string.rename_also,
				lines(context, references));
	}

	// "line 3 of main.frag, …", a long list cut short.
	@NonNull
	static String lines(@NonNull Context context,
			@NonNull List<HostDirectives.Reference> references) {
		Shown shown = shown(references, SHOWN);
		List<String> named = new ArrayList<>();
		for (Map.Entry<ProjectPath, List<Integer>> entry :
				shown.files().entrySet()) {
			List<Integer> lines = entry.getValue();
			String name = entry.getKey().getFileName();
			named.add(lines.size() == 1
					? context.getString(R.string.rename_also_line,
					lines.get(0), name)
					: context.getString(R.string.rename_also_lines,
					TextUtils.join(", ", lines), name));
		}
		String list = String.join(", ", named);
		return shown.more() > 0
				? context.getString(R.string.rename_also_more, list,
				shown.more())
				: list;
	}

	// The files whose lines will change, in memory before from is renamed to
	// to: read after it, a build would find the old lines.
	static void load(@NonNull OpenProject project,
			@NonNull List<HostDirectives.Reference> references,
			@NonNull Rename rename, @NonNull Runnable done) {
		Set<ProjectPath> files = lines(references, rename).keySet();
		if (files.isEmpty()) {
			done.run();
			return;
		}
		int[] waiting = {files.size()};
		for (ProjectPath file : files) {
			project.load(file, ProjectStore.UNKNOWN, problem -> {
				if (--waiting[0] == 0) {
					done.run();
				}
			});
		}
	}

	// from was renamed to to already. done runs once all lines changed: at
	// once, before anything is built, when their files are in memory.
	static void change(@NonNull OpenProject project,
			@NonNull List<HostDirectives.Reference> references,
			@NonNull ProjectPath from, @NonNull ProjectPath to,
			@NonNull Rename rename, @NonNull Runnable done) {
		Map<ProjectPath, List<Integer>> byFile = lines(references, rename);
		if (byFile.isEmpty()) {
			done.run();
			return;
		}
		// What each line named, for those that only say a library.
		Map<ProjectPath, Map<Integer, ProjectPath>> named =
				new LinkedHashMap<>();
		for (HostDirectives.Reference reference : references) {
			Map<Integer, ProjectPath> of = named.get(reference.file());
			if (of == null) {
				of = new LinkedHashMap<>();
				named.put(reference.file(), of);
			}
			of.put(reference.line(), reference.path());
		}
		int[] waiting = {byFile.size()};
		for (Map.Entry<ProjectPath, List<Integer>> entry :
				byFile.entrySet()) {
			ProjectPath was = entry.getKey();
			// A file that names itself was renamed with it, and one under a
			// folder with that.
			ProjectPath file = rename.moved(was);
			Runnable change = () -> {
				Document document = project.document(file);
				if (document != null && (was.equals(rename.manifest)
						? rekey(document, rename)
						: was.equals(rename.entryManifest)
						? reenter(document, rename)
						: change(document, was, entry.getValue(),
								named.get(was), from, to, rename) > 0)) {
					rename.changed.put(document, file);
				}
				if (--waiting[0] == 0) {
					done.run();
				}
			};
			// keepProject may just have written that manifest, which a load
			// looks for again.
			if (!was.equals(rename.entryManifest) &&
					project.document(file) != null) {
				change.run();
			} else {
				project.load(file, ProjectStore.UNKNOWN,
						problem -> change.run());
			}
		}
	}

	// By file, as it was called before; null for all of its lines.
	@NonNull
	private static Map<ProjectPath, List<Integer>> lines(
			@NonNull List<HostDirectives.Reference> references,
			@NonNull Rename rename) {
		Map<ProjectPath, List<Integer>> byFile = new LinkedHashMap<>();
		for (HostDirectives.Reference reference : references) {
			List<Integer> lines = byFile.get(reference.file());
			if (lines == null) {
				lines = new ArrayList<>();
				byFile.put(reference.file(), lines);
			}
			lines.add(reference.line());
		}
		// Every line of a text that moved, built or not.
		if (rename.moves() && FileKind.hint(rename.from.getFileName(),
				null) != FileKind.PICTURE) {
			byFile.put(rename.from, null);
			if (rename.beside != null) {
				byFile.put(rename.beside, null);
			}
		}
		for (ProjectPath file : rename.inside) {
			byFile.put(file, null);
		}
		// Loaded and changed as the others, if it is there.
		if (rename.manifest != null) {
			byFile.put(rename.manifest, null);
		}
		if (rename.entryManifest != null) {
			byFile.put(rename.entryManifest, null);
		}
		return byFile;
	}

	private static boolean rekey(@NonNull Document document,
			@NonNull Rename rename) {
		return apply(document, rename, ProjectManifest.rename(
				document.text().toString(), rename.from.getFileName(),
				rename.to.getFileName()));
	}

	private static boolean reenter(@NonNull Document document,
			@NonNull Rename rename) {
		if (!apply(document, rename, ProjectManifest.retarget(
				document.text().toString(), rename.from.getFileName(),
				rename.to.getFileName()))) {
			return false;
		}
		rename.named = rename.to;
		return true;
	}

	private static boolean apply(@NonNull Document document,
			@NonNull Rename rename, @Nullable ProjectManifest.Edit edit) {
		if (edit == null) {
			return false;
		}
		document.beginBatch();
		document.replace(edit.start(), edit.end(), Text.of(edit.text()));
		document.link(rename);
		document.endBatch();
		return true;
	}

	// The file whose lines of renames, done one after the other, were changed
	// since, so that they cannot be taken back; null when they can.
	@Nullable
	static ProjectPath changedSince(@NonNull List<Rename> renames) {
		// The steps of each document, the last first, and where it is now.
		Map<Document, List<Rename>> steps = new LinkedHashMap<>();
		Map<Document, ProjectPath> paths = new HashMap<>();
		for (Rename rename : renames) {
			for (Map.Entry<Document, ProjectPath> path : paths.entrySet()) {
				path.setValue(rename.moved(path.getValue()));
			}
			for (Map.Entry<Document, ProjectPath> entry :
					rename.changed.entrySet()) {
				List<Rename> of = steps.get(entry.getKey());
				if (of == null) {
					of = new ArrayList<>();
					steps.put(entry.getKey(), of);
				}
				of.add(0, rename);
				paths.put(entry.getKey(), entry.getValue());
			}
		}
		for (Map.Entry<Document, List<Rename>> step : steps.entrySet()) {
			ProjectPath path = paths.get(step.getKey());
			if (renames.get(0).project.document(path) != step.getKey() ||
					!step.getKey().endsWith(step.getValue())) {
				return path;
			}
		}
		return null;
	}

	// The file and its lines in every file, or nothing.
	static void takeBack(@NonNull Rename rename,
			@NonNull FileTexts.Callback<OpenProject.Moved> done) {
		rename.taking = true;
		rename.project.rename(rename.to, rename.from, rename.besideTo,
				rename.beside, moved -> {
			rename.taking = false;
			if (moved instanceof OpenProject.Renamed) {
				for (Document document : rename.changed.keySet()) {
					document.undoLinked(rename);
				}
			}
			done.done(moved);
		});
	}

	// file is its path before from became to; lines from 1, null for all;
	// one step, of link when it is not null. Returns how many changed.
	static int change(@NonNull Document document, @NonNull ProjectPath file,
			@Nullable List<Integer> lines, @NonNull ProjectPath from,
			@NonNull ProjectPath to, @Nullable Document.Link link) {
		return change(document, file, lines, null, from, to, link);
	}

	private static int change(@NonNull Document document,
			@NonNull ProjectPath file, @Nullable List<Integer> lines,
			@Nullable Map<Integer, ProjectPath> named,
			@NonNull ProjectPath from, @NonNull ProjectPath to,
			@Nullable Document.Link link) {
		int changed = 0;
		document.beginBatch();
		int count = lines != null ? lines.size() : document.text().lineCount();
		for (int i = 0; i < count; ++i) {
			int line = lines != null ? lines.get(i) : i + 1;
			Text text = document.text();
			if (line < 1 || line > text.lineCount()) {
				continue;
			}
			ProjectPath meant = named != null ? named.get(line) : null;
			Rename rename = link instanceof Rename r ? r : null;
			Set<Integer> written = rename != null
					? rename.rewritten.get(document) : null;
			boolean retargeted = retarget(document, line, file, from, to,
					meant, written != null && written.contains(line));
			// The second file of a pair, on the line as the first left it.
			if (rename != null && rename.beside != null) {
				retargeted |= retarget(document, line,
						renamed(file, from, to), rename.beside, rename.besideTo,
						meant != null ? renamed(meant, from, to) : null,
						retargeted);
			}
			if (retargeted && rename != null) {
				if (written == null) {
					written = new HashSet<>();
					rename.rewritten.put(document, written);
				}
				written.add(line);
			}
			if (retargeted) {
				++changed;
			}
		}
		if (link != null) {
			document.link(link);
		}
		document.endBatch();
		return changed;
	}

	private static boolean retarget(@NonNull Document document, int line,
			@NonNull ProjectPath file, @NonNull ProjectPath from,
			@NonNull ProjectPath to, @Nullable ProjectPath named,
			boolean anew) {
		Text text = document.text();
		HostCompletion.Choice choice = HostCompletion.retarget(
				text.line(line - 1), file, from, to, named, anew);
		if (choice == null) {
			return false;
		}
		int start = text.lineStart(line - 1);
		document.replace(start + choice.start(), start + choice.end(),
				Text.of(choice.text()));
		return true;
	}

	@NonNull
	private static ProjectPath renamed(@NonNull ProjectPath path,
			@NonNull ProjectPath from, @NonNull ProjectPath to) {
		return ProjectPath.parse(Moves.renamed(path.toString(),
				from.toString(), to.toString())).value();
	}
}
