package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import com.google.android.material.snackbar.Snackbar;

import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Add to shader, for a library: it is copied, its include line goes into
 * the file shown with the caret in the path, so that the row above the
 * keyboard shows what it holds, and one Undo takes all of it back.
 */
final class AddingLibrary {
	/** What was added, held by the documents that Undo may be asked in. */
	record Link(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryAdding.Added added, @NonNull ProjectPath file,
			@NonNull Map<ProjectPath, Document> changed)
			implements Document.Link {
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final EditorFragment editor;
	// The files of the folder key changed: build and list them again.
	private final Consumer<String> changedFiles;

	AddingLibrary(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull EditorFragment editor,
			@NonNull Consumer<String> changedFiles) {
		this.activity = activity;
		this.holds = holds;
		this.editor = editor;
		this.changedFiles = changedFiles;
	}

	// shown: the file in the editor, asked again when the copy is done.
	void add(@NonNull String key, @NonNull String name,
			@NonNull Supplier<ProjectFile> shown) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
		OpenProject project = file.getProject();
		ProjectPath path = file.getPath();
		Map<ProjectPath, String> unsaved = new HashMap<>();
		for (ProjectPath changed : project.unsaved()) {
			Document document = project.document(changed);
			if (document != null) {
				unsaved.put(changed, document.text().toString());
			}
		}
		LibraryAdding.Added[] added = {null};
		holds.hold(project);
		holds.projects().change(key, store -> {
			try {
				added[0] = LibraryAdding.add(store, path, unsaved::get,
						new LibraryAdding.Source(AssetProjectFiles.of(
								activity.getAssets(), LibraryAdding.BUNDLED),
								ProjectPath.of(name), name,
								"shadereditor/" + name + "@1"));
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				Message.show(activity, activity.getString(
						R.string.library_cannot_add, name, refused.reason()));
				holds.release(project);
				return;
			}
			ProjectManifest.Edit edit = added[0].edit();
			Link link = new Link(key, project, added[0], path,
					new HashMap<>());
			Runnable include = () -> project.refresh(reread -> {
				ProjectFile now = shown.get();
				if (now != null && now.getProject() == project &&
						now.getPath().equals(path)) {
					include(link, name);
				} else {
					takeBack(link);
				}
				holds.release(project);
			});
			if (edit == null) {
				include.run();
				return;
			}
			ProjectPath manifest = added[0].manifest();
			project.load(manifest, ProjectStore.UNKNOWN, problem -> {
				Document document = project.document(manifest);
				// Without its line the library would stay half added.
				if (document == null) {
					Message.show(activity, activity.getString(
							R.string.library_cannot_add, name,
							String.valueOf(problem)));
					takeBack(link);
					holds.release(project);
					return;
				}
				document.beginBatch();
				document.replace(edit.start(), Math.min(edit.end(),
						document.text().length()), Text.of(edit.text()));
				document.link(link);
				document.endBatch();
				link.changed().put(manifest, document);
				include.run();
			});
		});
	}

	private void include(@NonNull Link link, @NonNull String name) {
		Document document = link.project().document(link.file());
		if (document == null) {
			return;
		}
		String line = "#include <" + link.added().include() + ">";
		int at = document.text().toString().indexOf(line);
		if (at < 0) {
			document.beginBatch();
			at = AddUniform.apply(document, line);
			if (link.added().copied()) {
				document.link(link);
				link.changed().put(link.file(), document);
			}
			document.endBatch();
		}
		// Before the closing bracket, where the names and Open show.
		int row = document.text().lineOf(at);
		editor.navigateTo(row + 1,
				at + line.length() - 1 - document.text().lineStart(row));
		editor.showKeyboard();
		changedFiles.accept(link.key());
		if (link.added().copied()) {
			Message.make(activity, activity.getString(R.string.library_added,
							name),
					Snackbar.LENGTH_LONG)
					.setAction(R.string.undo, v -> undo(link)).show();
		}
	}

	// All of it, or nothing and why.
	void undo(@NonNull Link link) {
		for (Map.Entry<ProjectPath, Document> changed :
				link.changed().entrySet()) {
			if (!changed.getValue().endsWith(link)) {
				tell(changed.getKey().toString());
				return;
			}
		}
		for (ProjectPath unsaved : link.project().unsaved()) {
			if (link.added().wrote(unsaved)) {
				tell(unsaved.toString());
				return;
			}
		}
		takeBack(link);
	}

	private void takeBack(@NonNull Link link) {
		holds.hold(link.project());
		holds.projects().change(link.key(), store -> {
			String changed = link.added().takeBack(store);
			return changed == null ? new ProjectStore.Done(null)
					: new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
							changed);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				tell(refused.reason());
				holds.release(link.project());
				return;
			}
			for (Document document : link.changed().values()) {
				document.undoLinked(link);
			}
			link.project().refresh(reread -> {
				changedFiles.accept(link.key());
				holds.release(link.project());
			});
		});
	}

	private void tell(@NonNull String changed) {
		Message.show(activity, activity.getString(
				R.string.library_not_undone, changed));
	}
}
