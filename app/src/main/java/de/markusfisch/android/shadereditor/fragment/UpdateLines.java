package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.OldLines;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The fix of a row on a host line as it was written before: writes those of
 * every file of the folder as they are written now. Undo in any of the
 * files takes back all of it.
 */
final class UpdateLines implements CodeView.RowFix {
	static final class Update implements Document.Link {
		private final Map<Document, ProjectPath> changed =
				new LinkedHashMap<>();
	}

	/** The files that change, as they are then; why others stay. */
	record Found(@NonNull Map<ProjectPath, String> now,
			@NonNull List<String> left) {
	}

	interface Documents {
		@Nullable
		Document of(@NonNull ProjectPath file);
	}

	private static final Executor FINDER = Executors.newSingleThreadExecutor();
	// The name of a shader that has no folder.
	private static final ProjectPath ONE = ProjectPath.of("main.frag");

	@NonNull
	private final View view;
	@NonNull
	private final FileFixes.Host host;
	@NonNull
	private final CodeView.RowFix other;

	UpdateLines(@NonNull View view, @NonNull FileFixes.Host host,
			@NonNull CodeView.RowFix other) {
		this.view = view;
		this.host = host;
		this.other = other;
	}

	@NonNull
	@Override
	public List<CodeView.Fix> fixes(int line,
			@NonNull List<String> messages) {
		List<CodeView.Fix> fixes = new ArrayList<>();
		if (isOld(line)) {
			fixes.add(CodeView.Fix.of(context().getString(
					host.links() != null ? R.string.fix_update_files
							: R.string.fix_update)));
		}
		fixes.addAll(other.fixes(line, messages));
		return fixes;
	}

	@Override
	public void apply(int line, @NonNull List<String> messages, int index) {
		if (!isOld(line) || index-- > 0) {
			other.apply(line, messages, index);
			return;
		}
		FileLinks links = host.links();
		if (links == null) {
			find(new OpenProject.FolderTexts(
					Map.of(ONE, host.document().text()), Map.of(), List.of(),
					null, file -> null), null);
		} else {
			links.folderTexts(() -> true, folder -> find(folder, links));
		}
	}

	// links is null for a shader that has no folder.
	private void find(@NonNull OpenProject.FolderTexts folder,
			@Nullable FileLinks links) {
		Executor main = ContextCompat.getMainExecutor(context());
		FINDER.execute(() -> {
			Found found = find(folder);
			main.execute(() -> {
				if (links == null) {
					write(found, folder, file -> host.document());
					return;
				}
				links.load(new ArrayList<>(found.now().keySet()),
						problem -> {
					if (problem != null) {
						tell(context().getString(R.string.lines_not_updated,
								problem));
					} else {
						write(found, folder, links::document);
					}
				});
			});
		});
	}

	void write(@NonNull Found found,
			@NonNull OpenProject.FolderTexts folder,
			@NonNull Documents documents) {
		List<String> told = new ArrayList<>();
		String changed = write(found, folder.texts(), documents,
				host.links() != null ? new Update() : null);
		if (changed != null) {
			told.add(context().getString(R.string.update_changed, changed));
		} else if (!found.left().isEmpty()) {
			told.add(context().getString(R.string.lines_not_updated,
					String.join("\n", found.left())));
		}
		if (!folder.unread().isEmpty()) {
			told.add(context().getString(R.string.uses_unread,
					String.join(", ", folder.unread())));
		}
		if (!told.isEmpty()) {
			tell(String.join("\n", told));
		}
	}

	private boolean isOld(int line) {
		Text text = host.document().text();
		FileLinks links = host.links();
		return line < text.lineCount() && OldLines.has(links != null
				? links.file() : ONE, text.line(line));
	}

	// Not on the main thread: it reads every line of the folder.
	@NonNull
	static Found find(@NonNull OpenProject.FolderTexts folder) {
		Map<ProjectPath, String> now = new LinkedHashMap<>();
		List<String> left = new ArrayList<>();
		for (Map.Entry<ProjectPath, Text> entry : folder.texts().entrySet()) {
			ProjectPath file = entry.getKey();
			String was = Room.orElse(entry.getValue()::toString, null);
			OldLines.Updated updated = was == null ? null
					: Room.orElse(() -> OldLines.update(file, was,
					folder.files(), UniformTable.builtins()), null);
			if (updated == null) {
				left.add(file + ": " + ProjectFiles.NO_MEMORY);
			} else if (updated.problem() != null) {
				left.add(updated.problem());
			} else if (!updated.text().equals(was)) {
				now.put(file, updated.text());
			}
		}
		return new Found(now, left);
	}

	// All of found, one step in each file, or nothing where a file is not
	// what it was found in: that one's name.
	@Nullable
	static String write(@NonNull Found found,
			@NonNull Map<ProjectPath, Text> texts,
			@NonNull Documents documents, @Nullable Update update) {
		for (ProjectPath file : found.now().keySet()) {
			Document document = documents.of(file);
			if (document == null || !document.text().toString().equals(
					texts.get(file).toString())) {
				return file.toString();
			}
		}
		for (Map.Entry<ProjectPath, String> entry : found.now().entrySet()) {
			Document document = documents.of(entry.getKey());
			write(document, entry.getValue(), update);
			if (update != null) {
				update.changed.put(document, entry.getKey());
			}
		}
		return null;
	}

	private static void write(@NonNull Document document,
			@NonNull String now, @Nullable Update update) {
		String was = document.text().toString();
		int start = 0;
		int end = Math.min(was.length(), now.length());
		while (start < end && was.charAt(start) == now.charAt(start)) {
			++start;
		}
		int tail = 0;
		while (tail < end - start && was.charAt(was.length() - 1 - tail) ==
				now.charAt(now.length() - 1 - tail)) {
			++tail;
		}
		document.beginBatch();
		document.replace(start, was.length() - tail,
				Text.of(now.substring(start, now.length() - tail)));
		// Without a folder it is a step like any other.
		if (update != null) {
			document.link(update);
		}
		document.endBatch();
	}

	void undo(@NonNull Update update) {
		FileLinks links = host.links();
		Document stuck = null;
		for (Map.Entry<Document, ProjectPath> entry :
				update.changed.entrySet()) {
			if (links == null ||
					links.document(entry.getValue()) != entry.getKey()) {
				stuck = entry.getKey();
			}
		}
		stuck = stuck != null ? stuck
				: WordUses.takeBack(update.changed.keySet(), update);
		if (stuck != null) {
			tell(context().getString(R.string.update_not_undone,
					update.changed.get(stuck).getFileName()));
		}
	}

	private void tell(@NonNull String message) {
		Message.make(view, message, Snackbar.LENGTH_LONG).show();
	}

	@NonNull
	private Context context() {
		return view.getContext();
	}
}
