package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/**
 * Changes the lines of the running shader that name a renamed or moved
 * file, as its last build knew them, and those of a moved file itself that
 * name others from its folder, and nothing else. Each file changes in its
 * document, as one step of the rename: a file not in memory is loaded
 * first, and its change is unsaved text like any other, saved as the
 * project saves. A line that no longer names the file is left as it is.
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
		boolean taking;

		Rename(@NonNull String key, @NonNull OpenProject project,
				@NonNull ProjectPath from, @NonNull ProjectPath to) {
			this.key = key;
			this.project = project;
			this.from = from;
			this.to = to;
		}

		// To another folder.
		boolean moves() {
			return !from.getFolder().equals(to.getFolder());
		}
	}

	private RenameReferences() {
	}

	// Null when there are none.
	@Nullable
	static CharSequence sentence(@NonNull Context context,
			@NonNull List<HostDirectives.Reference> references) {
		if (references.isEmpty()) {
			return null;
		}
		List<String> lines = new ArrayList<>();
		for (HostDirectives.Reference reference : references) {
			lines.add(context.getString(R.string.rename_also_line,
					reference.line(), reference.file().getFileName()));
		}
		return context.getString(R.string.rename_also,
				String.join(", ", lines));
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
		int[] waiting = {byFile.size()};
		for (Map.Entry<ProjectPath, List<Integer>> entry :
				byFile.entrySet()) {
			ProjectPath was = entry.getKey();
			// A file that names itself was renamed with it.
			ProjectPath file = was.equals(from) ? to : was;
			Runnable change = () -> {
				Document document = project.document(file);
				if (document != null && change(document, was,
						entry.getValue(), from, to, rename) > 0) {
					rename.changed.put(document, file);
				}
				if (--waiting[0] == 0) {
					done.run();
				}
			};
			if (project.document(file) != null) {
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
		}
		return byFile;
	}

	// The file whose lines of rename were changed since, so that it cannot be
	// taken back; null when it can.
	@Nullable
	static ProjectPath changedSince(@NonNull Rename rename) {
		for (Map.Entry<Document, ProjectPath> entry :
				rename.changed.entrySet()) {
			if (rename.project.document(entry.getValue()) != entry.getKey() ||
					!entry.getKey().endsWith(rename)) {
				return entry.getValue();
			}
		}
		return null;
	}

	// The file and its lines in every file, or nothing.
	static void takeBack(@NonNull Rename rename,
			@NonNull FileTexts.Callback<OpenProject.Moved> done) {
		rename.taking = true;
		rename.project.rename(rename.to, rename.from, moved -> {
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
		int changed = 0;
		document.beginBatch();
		int count = lines != null ? lines.size() : document.text().lineCount();
		for (int i = 0; i < count; ++i) {
			int line = lines != null ? lines.get(i) : i + 1;
			Text text = document.text();
			if (line < 1 || line > text.lineCount()) {
				continue;
			}
			HostCompletion.Choice choice = HostCompletion.retarget(
					text.line(line - 1), file, from, to);
			if (choice != null) {
				int start = text.lineStart(line - 1);
				document.replace(start + choice.start(),
						start + choice.end(), Text.of(choice.text()));
				++changed;
			}
		}
		if (link != null) {
			document.link(link);
		}
		document.endBatch();
		return changed;
	}
}
