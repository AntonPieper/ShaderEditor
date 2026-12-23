package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OldLines;
import de.markusfisch.android.shadereditor.project.OpenProject;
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
			write(host.document(), ONE, null);
			return;
		}
		links.folderTexts(() -> true, folder -> {
			List<ProjectPath> old = old(folder);
			links.load(old, problem -> {
				if (problem != null) {
					tell(context().getString(R.string.lines_not_updated,
							problem));
				} else {
					update(links, old);
				}
			});
		});
	}

	private boolean isOld(int line) {
		Text text = host.document().text();
		FileLinks links = host.links();
		return line < text.lineCount() && OldLines.has(links != null
				? links.file() : ONE, text.line(line));
	}

	@NonNull
	private static List<ProjectPath> old(
			@NonNull OpenProject.FolderTexts folder) {
		List<ProjectPath> old = new ArrayList<>();
		for (Map.Entry<ProjectPath, Text> entry : folder.texts().entrySet()) {
			String text = entry.getValue().toString();
			if (!OldLines.update(entry.getKey(), text).equals(text)) {
				old.add(entry.getKey());
			}
		}
		return old;
	}

	private static void update(@NonNull FileLinks links,
			@NonNull List<ProjectPath> files) {
		Update update = new Update();
		for (ProjectPath file : files) {
			Document document = links.document(file);
			if (document != null && write(document, file, update)) {
				update.changed.put(document, file);
			}
		}
	}

	// One step, of link when it is not null; false when nothing was old.
	static boolean write(@NonNull Document document,
			@NonNull ProjectPath file, Update link) {
		String was = document.text().toString();
		String now = OldLines.update(file, was);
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
		if (was.equals(now)) {
			return false;
		}
		document.beginBatch();
		document.replace(start, was.length() - tail,
				Text.of(now.substring(start, now.length() - tail)));
		if (link != null) {
			document.link(link);
		}
		document.endBatch();
		return true;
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
