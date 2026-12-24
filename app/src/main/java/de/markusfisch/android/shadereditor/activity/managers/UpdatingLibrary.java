package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;

/**
 * Compare with my library: what differs and which calls would break is
 * shown first, then one of the two takes the other's place, with one Undo
 * for all of it. Main thread only.
 */
final class UpdatingLibrary {
	/** The screen's questions. */
	interface Asker {
		/** Whether an answer may still be shown. */
		boolean alive();

		/** Show what was compared; chosen is told which side to do. */
		void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen);

		/** The library was at path: ask for the folder it is in now. */
		void whereIs(@NonNull ProjectPath copy, @NonNull String path);
	}

	/** The screen's sheet and dialog. */
	static final class Dialogs implements Asker {
		private final Activity activity;
		private final NavigationDrawer drawer;
		private final UpdatingLibrary updating;
		private final String key;
		@Nullable
		private BottomSheetDialog sheet;

		Dialogs(@NonNull Activity activity, @NonNull NavigationDrawer drawer,
				@NonNull UpdatingLibrary updating, @NonNull String key) {
			this.activity = activity;
			this.drawer = drawer;
			this.updating = updating;
			this.key = key;
		}

		void close() {
			if (sheet != null) {
				sheet.dismiss();
			}
		}

		@Override
		public boolean alive() {
			return !activity.isFinishing() && !activity.isDestroyed();
		}

		@Override
		public void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen) {
			sheet = LibraryUpdateSheet.show(activity, compared, project,
					chosen);
		}

		@Override
		public void whereIs(@NonNull ProjectPath copy, @NonNull String path) {
			String name = copy.getFileName();
			String title = activity.getString(R.string.library_where, name);
			new MaterialAlertDialogBuilder(activity)
					.setTitle(title)
					.setMessage(activity.getString(R.string.library_moved_away,
							path, name))
					.setNegativeButton(android.R.string.cancel, null)
					.setPositiveButton(R.string.library_choose_folder,
							(d, which) -> drawer.chooseLibrary(title,
									(level, chosen) -> updating.compare(key,
											copy, level.key(), level.path(),
											this)))
					.show();
		}
	}

	// To open a folder's project, which is held until it is let go.
	interface Projects {
		void look(@NonNull String key, @NonNull Looked looked);
	}

	interface Looked {
		void opened(@Nullable OpenProject project, @Nullable String problem);
	}

	private final AddingLibrary.Host host;
	private final Projects projects;
	// A tap while one is compared or done asks for nothing more.
	private boolean busy;

	UpdatingLibrary(@NonNull AddingLibrary.Host host,
			@NonNull Projects projects) {
		this.host = host;
		this.projects = projects;
	}

	/** Compare the folder copy, in a lib/ of the folder key, with its library. */
	void compare(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull Asker asker) {
		compare(key, copy, (ProjectPath) null, asker);
	}

	/** The library is now at path of the folder in, as was chosen. */
	void compare(@NonNull String key, @NonNull ProjectPath copy,
			@Nullable String in, @Nullable String path,
			@NonNull Asker asker) {
		if (!key.equals(in) || path == null) {
			host.tell(R.string.library_cannot_compare, null,
					copy.getFileName(), "this folder is not beside the project");
			return;
		}
		compare(key, copy, ProjectPath.parse(path).value(), asker);
	}

	private void compare(@NonNull String key, @NonNull ProjectPath copy,
			@Nullable ProjectPath library, @NonNull Asker asker) {
		if (busy) {
			return;
		}
		busy = true;
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy = false;
				host.tell(R.string.library_cannot_compare, null,
						copy.getFileName(), String.valueOf(problem));
				return;
			}
			project.folderTexts(() -> true, texts ->
					compare(key, project, texts, copy, library, asker));
		});
	}

	private void compare(@NonNull String key, @NonNull OpenProject project,
			@NonNull OpenProject.FolderTexts texts, @NonNull ProjectPath copy,
			@Nullable ProjectPath library, @NonNull Asker asker) {
		String name = copy.getFileName();
		LibraryUpdate.Compared[] compared = {null};
		String[] gone = {null};
		host.change(key, store -> {
			try {
				compared[0] = LibraryUpdate.compare(store, texts,
						UniformTable.builtins(), copy, library,
						System.currentTimeMillis());
				return new ProjectStore.Done(null);
			} catch (LibraryUpdate.Gone e) {
				gone[0] = e.path;
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return refused(e.getMessage());
			} catch (OutOfMemoryError e) {
				return refused(ProjectFiles.NO_MEMORY);
			}
		}, change -> {
			busy = false;
			LibraryUpdate.Compared found = compared[0];
			if (change instanceof ProjectStore.Refused refused) {
				host.tell(R.string.library_cannot_compare, null, name,
						refused.reason());
			} else if (!asker.alive()) {
				host.release(project);
				return;
			} else if (gone[0] != null) {
				asker.whereIs(copy, shown(copy, gone[0]));
			} else if (library != null) {
				// Asked for once: the manifest says it from now on.
				name(project, found.manifest(), found.origin(), (named, why) -> {
					if (named == null) {
						host.tell(R.string.library_cannot_compare, null, name,
								String.valueOf(why));
					} else {
						host.changed(key);
						show(key, project, found, asker);
					}
					host.release(project);
				});
				return;
			} else {
				show(key, project, found, asker);
			}
			host.release(project);
		});
	}

	// The folder a manifest's path means, as the drawer's path shows it.
	@NonNull
	static String shown(@NonNull ProjectPath copy, @NonNull String path) {
		ProjectPath manifest = LibraryUpdate.manifestOf(copy);
		ProjectPath folder = manifest == null ? null
				: ProjectPath.resolve(manifest, path).value();
		return folder != null ? folder.toString().replace("/", " / ") : path;
	}

	private void show(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Compared compared, @NonNull Asker asker) {
		if (compared.same()) {
			host.tell(R.string.library_same, null,
					compared.copy().getFileName());
			return;
		}
		String in = compared.manifest().getFolder();
		asker.show(compared, in.isEmpty() ? project.name()
				: in.substring(in.lastIndexOf('/') + 1), (side, keep) ->
				apply(key, compared.copy().getFileName(), side, keep));
	}

	private static ProjectStore.Refused refused(String reason) {
		return new ProjectStore.Refused(ProjectStore.Refusal.FAILED, reason);
	}

	private void apply(@NonNull String key, @NonNull String name,
			@NonNull LibraryUpdate.Side side, boolean keep) {
		if (busy) {
			return;
		}
		busy = true;
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy = false;
				host.tell(R.string.library_not_updated, null, name,
						String.valueOf(problem));
				return;
			}
			LibraryUpdate.Applied[] applied = {null};
			host.change(key, store -> {
				try {
					applied[0] = LibraryUpdate.apply(store, side, keep);
					return new ProjectStore.Done(null);
				} catch (LibraryAdding.Refused e) {
					return refused(e.getMessage());
				}
			}, change -> {
				busy = false;
				if (change instanceof ProjectStore.Refused refused) {
					host.tell(R.string.library_not_updated, null, name,
							refused.reason());
					host.release(project);
					return;
				}
				LibraryUpdate.Applied done = applied[0];
				// The new files show in the editor; Undo there leads back to
				// what was not saved.
				reload(project, new ArrayList<>(done.unsaved().keySet()), side,
						() -> named(key, name, project, side, done));
			});
		});
	}

	private static void reload(@NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull LibraryUpdate.Side side,
			@NonNull Runnable done) {
		if (paths.isEmpty()) {
			project.refresh(read -> done.run());
			return;
		}
		ProjectPath path = paths.remove(0);
		if (side.written().get(path) == null) {
			// Of a file that goes, the text stays open, as after any delete.
			reload(project, paths, side, done);
			return;
		}
		project.reload(path, problem -> reload(project, paths, side, done));
	}

	private void named(@NonNull String key, @NonNull String name,
			@NonNull OpenProject project, @NonNull LibraryUpdate.Side side,
			@NonNull LibraryUpdate.Applied applied) {
		ProjectPath manifest = LibraryUpdate.manifestOf(side.target());
		if (side.names().isEmpty() || manifest == null) {
			told(key, name, project, applied, null, null);
			return;
		}
		// The library runs without its line, so a manifest that cannot be
		// read now undoes nothing.
		name(project, manifest, side.names(), (named, why) ->
				told(key, name, project, applied, manifest, named));
	}

	private void told(@NonNull String key, @NonNull String name,
			@NonNull OpenProject project,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable Named named) {
		boolean[] undone = {false};
		host.changed(key);
		host.tell(R.string.library_updated, () -> {
			if (!undone[0]) {
				undone[0] = true;
				undo(key, applied, manifest, named);
			}
		}, name);
		host.release(project);
	}

	// The text of the manifest before and after its lines came.
	private record Named(String before, String after) {
	}

	private interface NamedThen {
		void done(@Nullable Named named, @Nullable String why);
	}

	// The manifest names entries, in its document as that reads now.
	private static void name(@NonNull OpenProject project,
			@NonNull ProjectPath manifest,
			@NonNull Map<String, String> entries, @NonNull NamedThen then) {
		project.load(manifest, ProjectStore.UNKNOWN, problem -> {
			Document document = project.document(manifest);
			if (document == null) {
				then.done(null, problem);
				return;
			}
			String before = document.text().toString();
			try {
				String after = LibraryAdding.named(before, manifest, entries);
				write(document, after);
				then.done(new Named(before, after), null);
			} catch (LibraryAdding.Refused e) {
				then.done(null, e.getMessage());
			}
		});
	}

	private static void write(@NonNull Document document,
			@NonNull String text) {
		if (!document.text().toString().equals(text)) {
			document.replace(0, document.text().length(), Text.of(text));
		}
	}

	// All of it, or nothing and why.
	private void undo(@NonNull String key,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable Named named) {
		projects.look(key, (project, problem) -> {
			if (project == null) {
				host.tell(R.string.library_not_put_back, null, problem);
				return;
			}
			if (named == null) {
				undo(key, project, applied, null, null);
				return;
			}
			project.load(manifest, ProjectStore.UNKNOWN, unread ->
					undo(key, project, applied, manifest, named));
		});
	}

	private void undo(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable Named named) {
		Map<ProjectPath, String> texts = applied.unsaved();
		String changed = null;
		Document names = manifest != null ? project.document(manifest) : null;
		if (named != null && (names == null ||
				!names.text().toString().equals(named.after()))) {
			changed = manifest.toString();
		}
		for (ProjectPath path : project.unsaved()) {
			Document document = project.document(path);
			// The text of a file that went is still the one it had.
			if (applied.wrote(path) && !(document != null &&
					document.text().toString().equals(texts.get(path)))) {
				changed = path.toString();
			}
		}
		if (changed != null) {
			host.tell(R.string.library_not_put_back, null, changed);
			host.release(project);
			return;
		}
		String[] left = {null};
		host.change(key, store -> {
			left[0] = applied.takeBack(store);
			return new ProjectStore.Done(null);
		}, change -> {
			if (left[0] != null) {
				host.tell(R.string.library_not_put_back, null, left[0]);
			} else if (names != null) {
				write(names, named.before());
			}
			project.refresh(read -> write(project,
					left[0] != null ? new ArrayList<>()
							: new ArrayList<>(texts.entrySet()), () -> {
						host.changed(key);
						host.release(project);
					}));
		});
	}

	// What was not saved is unsaved text again.
	private static void write(@NonNull OpenProject project,
			@NonNull List<Map.Entry<ProjectPath, String>> texts,
			@NonNull Runnable done) {
		if (texts.isEmpty()) {
			done.run();
			return;
		}
		Map.Entry<ProjectPath, String> text = texts.remove(0);
		project.load(text.getKey(), ProjectStore.UNKNOWN, problem -> {
			Document document = project.document(text.getKey());
			if (document != null) {
				write(document, text.getValue());
			}
			write(project, texts, done);
		});
	}
}
