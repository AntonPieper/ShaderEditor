package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.FileKind;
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
		/** The copy is compared, until one of the others; cancel ends it. */
		void compares(@NonNull ProjectPath copy,
				@Nullable ProjectPath library, @NonNull Runnable cancel);

		/** It is not, or both are the same: nothing is asked. */
		void ended();

		/** Show what was compared; chosen is told which side to do. */
		void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen);

		/** The library was at path: ask for the folder it is in now. */
		void whereIs(@NonNull ProjectPath copy, @NonNull String path);
	}

	/**
	 * The screen's sheet and dialogs, one at a time. A screen made again
	 * compares again and has the same choice.
	 */
	static final class Dialogs implements Asker {
		private static final String COPY = "updates_copy";
		private static final String LIBRARY = "updates_library";
		private static final String KEY = "updates_key";
		private static final String CHOICE = "updates_choice";
		// A comparison that is done by then shows no dialog of its own.
		private static final int SHOW_AFTER_MILLIS = 400;

		private final Activity activity;
		private final NavigationDrawer drawer;
		private final UpdatingLibrary updating;
		private final String key;
		private final Handler handler = new Handler(Looper.getMainLooper());
		private Runnable cancel = () -> {
		};
		private ProjectPath copy;
		@Nullable
		private ProjectPath library;
		@Nullable
		private Dialog dialog;
		@Nullable
		private Bundle choice;

		Dialogs(@NonNull Activity activity, @NonNull NavigationDrawer drawer,
				@NonNull UpdatingLibrary updating, @NonNull String key) {
			this.activity = activity;
			this.drawer = drawer;
			this.updating = updating;
			this.key = key;
		}

		/** Compares as the screen before did when it saved state, or null. */
		@Nullable
		static Dialogs restore(@NonNull Activity activity,
				@NonNull NavigationDrawer drawer,
				@NonNull UpdatingLibrary updating, @NonNull Bundle state) {
			String key = state.getString(KEY);
			if (key == null) {
				return null;
			}
			Dialogs dialogs = new Dialogs(activity, drawer, updating, key);
			dialogs.choice = state.getBundle(CHOICE);
			String library = state.getString(LIBRARY);
			updating.compare(key, ProjectPath.of(state.getString(COPY)),
					library != null ? ProjectPath.of(library) : null, dialogs);
			return dialogs;
		}

		void save(@NonNull Bundle state) {
			if (copy == null) {
				return;
			}
			state.putString(KEY, key);
			state.putString(COPY, copy.toString());
			state.putString(LIBRARY, library != null ? library.toString()
					: null);
			state.putBundle(CHOICE, dialog instanceof BottomSheetDialog
					? dialog.onSaveInstanceState() : choice);
		}

		/** The screen goes: nothing more is asked, no window is left. */
		void close() {
			cancel.run();
			ended();
		}

		@Override
		public void compares(@NonNull ProjectPath copy,
				@Nullable ProjectPath library, @NonNull Runnable cancel) {
			this.copy = copy;
			this.library = library;
			this.cancel = cancel;
			handler.postDelayed(() -> {
				LinearProgressIndicator progress =
						new LinearProgressIndicator(activity);
				progress.setIndeterminate(true);
				int margin = activity.getResources().getDimensionPixelSize(
						R.dimen.se_margin_sheet);
				progress.setPadding(margin, margin, margin, 0);
				set(new MaterialAlertDialogBuilder(activity)
						.setTitle(activity.getString(
								R.string.library_comparing, copy.getFileName()))
						.setView(progress)
						.setNegativeButton(android.R.string.cancel,
								(d, which) -> d.cancel())
						.setOnCancelListener(d -> close())
						.show());
			}, SHOW_AFTER_MILLIS);
		}

		// Dismissed by the user, it does not come back.
		private void set(@NonNull Dialog dialog) {
			this.dialog = dialog;
			dialog.setOnDismissListener(d -> copy = null);
		}

		@Override
		public void ended() {
			handler.removeCallbacksAndMessages(null);
			if (dialog != null) {
				dialog.setOnDismissListener(null);
				dialog.dismiss();
				dialog = null;
			}
			copy = null;
		}

		@Override
		public void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen) {
			ended();
			copy = compared.copy();
			set(LibraryUpdateSheet.show(activity, compared, project, chosen));
			if (choice != null) {
				dialog.onRestoreInstanceState(choice);
				choice = null;
			}
		}

		@Override
		public void whereIs(@NonNull ProjectPath copy, @NonNull String path) {
			ended();
			this.copy = copy;
			String name = copy.getFileName();
			String title = activity.getString(R.string.library_where, name);
			set(new MaterialAlertDialogBuilder(activity)
					.setTitle(title)
					.setMessage(activity.getString(R.string.library_moved_away,
							path, name))
					.setNegativeButton(android.R.string.cancel, null)
					.setPositiveButton(R.string.library_choose_folder,
							(d, which) -> drawer.chooseLibrary(title,
									(level, chosen) -> updating.compare(key,
											copy, level.key(), level.path(),
											this)))
					.show());
		}
	}

	/** Where the calls are looked at, beside every open project's queue. */
	interface Threads {
		void work(@NonNull Runnable task);

		void main(@NonNull Runnable task);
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
	private final Threads threads;
	// A tap while one is compared or done asks for nothing more.
	private boolean busy;

	UpdatingLibrary(@NonNull AddingLibrary.Host host,
			@NonNull Projects projects, @NonNull Threads threads) {
		this.host = host;
		this.projects = projects;
		this.threads = threads;
	}

	boolean isBusy() {
		return busy;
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
		AtomicBoolean wanted = new AtomicBoolean(true);
		// Another may start at once: this one ends without a word.
		asker.compares(copy, library, () -> busy &= !wanted.getAndSet(false));
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy &= !wanted.get();
				cannot(copy, String.valueOf(problem), wanted, asker);
				return;
			}
			project.folderTexts(() -> true, texts ->
					compare(key, project, texts, copy, library, wanted, asker));
		});
	}

	private void cannot(@NonNull ProjectPath copy, @NonNull String why,
			@NonNull AtomicBoolean wanted, @NonNull Asker asker) {
		if (wanted.get()) {
			asker.ended();
			host.tell(R.string.library_cannot_compare, null,
					copy.getFileName(), why);
		}
	}

	// The files on the queue, as any change; then their calls beside it.
	private void compare(@NonNull String key, @NonNull OpenProject project,
			@NonNull OpenProject.FolderTexts texts, @NonNull ProjectPath copy,
			@Nullable ProjectPath library, @NonNull AtomicBoolean wanted,
			@NonNull Asker asker) {
		if (!wanted.get()) {
			host.release(project);
			return;
		}
		LibraryUpdate.Compared[] compared = {null};
		String[] gone = {null};
		host.change(key, store -> {
			try {
				compared[0] = LibraryUpdate.compare(store, texts, copy,
						library, System.currentTimeMillis());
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
			if (wanted.get() && compared[0] != null && !compared[0].same()) {
				threads.work(() -> {
					LibraryUpdate.Compared looked = null;
					String why = ProjectFiles.NO_MEMORY;
					try {
						looked = compared[0].looked(texts,
								onQueue(key, texts.files()),
								UniformTable.builtins(), wanted::get);
					} catch (OutOfMemoryError e) {
						// Told below, unless it is not wanted.
					}
					LibraryUpdate.Compared found = looked;
					threads.main(() -> {
						busy &= !wanted.get();
						if (found == null) {
							cannot(copy, why, wanted, asker);
						} else if (wanted.get()) {
							show(key, project, found, library != null, asker);
						}
						host.release(project);
					});
				});
				return;
			}
			busy &= !wanted.get();
			if (change instanceof ProjectStore.Refused refused) {
				cannot(copy, refused.reason(), wanted, asker);
			} else if (wanted.get() && gone[0] != null) {
				asker.whereIs(copy, shown(copy, gone[0]));
			} else if (wanted.get()) {
				same(key, project, compared[0], library != null, asker);
				return;
			}
			host.release(project);
		});
	}

	private void same(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Compared compared, boolean moved,
			@NonNull Asker asker) {
		asker.ended();
		host.tell(R.string.library_same, null,
				compared.copy().getFileName());
		if (!moved) {
			host.release(project);
			return;
		}
		// Asked for once: the manifest says it from now on.
		AddingLibrary.name(project, compared.manifest(), compared.origin(),
				null, (named, why) -> {
					host.changed(key);
					host.release(project);
				});
	}

	// What is no text of the folder, for a thread that is not the queue's:
	// one file at a time between what others ask of it, and each once. Of a
	// picture only what tells that it is one.
	private ProjectFiles onQueue(@NonNull String key,
			@NonNull ProjectStore files) {
		Map<ProjectPath, ProjectFiles.Read> reads = new HashMap<>();
		Map<ProjectPath, Boolean> there = new HashMap<>();
		return new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				if (!reads.containsKey(path)) {
					reads.put(path, ask(key, () -> {
						byte[] head = files.head(path, FileKind.HEAD);
						return head != null && FileKind.picture(head) != null
								? new Content(head, "head") : files.read(path);
					}, new Failed("it was not read")));
				}
				return reads.get(path);
			}

			@Override
			public String noProject() {
				return files.noProject();
			}

			@Override
			public boolean exists(ProjectPath path) {
				if (!there.containsKey(path)) {
					there.put(path, ask(key, () -> files.exists(path), false));
				}
				return there.get(path);
			}
		};
	}

	private <T> T ask(@NonNull String key, @NonNull Callable<T> question,
			@NonNull T unknown) {
		FutureTask<T> task = new FutureTask<>(question);
		host.change(key, store -> {
			task.run();
			return new ProjectStore.Done(null);
		}, change -> {
		});
		try {
			return task.get();
		} catch (ExecutionException | InterruptedException e) {
			return unknown;
		}
	}

	// The folder a manifest's path means, as the drawer's path shows it.
	@NonNull
	static String shown(@NonNull ProjectPath copy, @NonNull String path) {
		ProjectPath manifest = LibraryUpdate.manifestOf(copy);
		ProjectPath folder = manifest == null ? null
				: ProjectPath.resolve(manifest, path).value();
		return folder != null ? LibraryUpdateSheet.shown(folder) : path;
	}

	// moved: the library is where it was chosen, which the manifest says
	// once one of the two is done.
	private void show(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Compared compared, boolean moved,
			@NonNull Asker asker) {
		String in = compared.manifest().getFolder();
		asker.show(compared, in.isEmpty() ? project.name()
				: in.substring(in.lastIndexOf('/') + 1), (side, keep) -> {
			Map<String, String> names = new LinkedHashMap<>(side.names());
			if (moved) {
				names.putAll(compared.origin());
			}
			apply(key, compared, side, names, keep);
		});
	}

	private static ProjectStore.Refused refused(String reason) {
		return new ProjectStore.Refused(ProjectStore.Refusal.FAILED, reason);
	}

	private void apply(@NonNull String key,
			@NonNull LibraryUpdate.Compared compared,
			@NonNull LibraryUpdate.Side side,
			@NonNull Map<String, String> names, boolean keep) {
		if (busy) {
			return;
		}
		busy = true;
		String name = compared.copy().getFileName();
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy = false;
				host.tell(R.string.library_not_updated, null, name,
						String.valueOf(problem));
				return;
			}
			LibraryUpdate.Applied[] applied = {null};
			boolean[] half = {false};
			host.change(key, store -> {
				try {
					applied[0] = LibraryUpdate.apply(store, side, keep);
					return new ProjectStore.Done(null);
				} catch (LibraryUpdate.Half e) {
					half[0] = true;
					return refused(e.getMessage());
				} catch (LibraryAdding.Refused e) {
					return refused(e.getMessage());
				}
			}, change -> {
				busy = false;
				if (change instanceof ProjectStore.Refused refused) {
					host.tell(half[0] ? R.string.library_half
							: R.string.library_not_updated, null, name,
							refused.reason());
					project.refresh(read -> {
						host.changed(key);
						host.release(project);
					});
					return;
				}
				LibraryUpdate.Applied done = applied[0];
				// The new files show in the editor; Undo there leads back to
				// what was not saved.
				reload(project, new ArrayList<>(done.unsaved().keySet()), side,
						() -> named(key, name, project, compared.manifest(),
								names, done));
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
			@NonNull OpenProject project, @NonNull ProjectPath manifest,
			@NonNull Map<String, String> names,
			@NonNull LibraryUpdate.Applied applied) {
		if (names.isEmpty()) {
			told(key, name, project, applied, null, null);
			return;
		}
		// The library runs without its line, so a manifest that cannot be
		// read now undoes nothing.
		AddingLibrary.name(project, manifest, names, null, (named, why) ->
				told(key, name, project, applied, manifest, named));
	}

	private void told(@NonNull String key, @NonNull String name,
			@NonNull OpenProject project,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable AddingLibrary.Named named) {
		host.changed(key);
		host.tell(R.string.library_updated, undo(key, applied, manifest,
				named), name);
		host.release(project);
	}

	private static void write(@NonNull Document document,
			@NonNull String text) {
		if (!document.text().toString().equals(text)) {
			document.replace(0, document.text().length(), Text.of(text));
		}
	}

	// All of it, or nothing and why; done once, and offered again where it
	// fails.
	private Runnable undo(@NonNull String key,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable AddingLibrary.Named named) {
		boolean[] undone = {false};
		return () -> {
			if (undone[0]) {
				return;
			}
			undone[0] = true;
			projects.look(key, (project, problem) -> {
				if (project == null) {
					host.tell(R.string.library_not_put_back, undo(key, applied,
							manifest, named), problem);
				} else if (named == null) {
					undo(key, project, applied, null, null);
				} else {
					project.load(manifest, ProjectStore.UNKNOWN, unread ->
							undo(key, project, applied, manifest, named));
				}
			});
		};
	}

	private void undo(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Applied applied,
			@Nullable ProjectPath manifest, @Nullable AddingLibrary.Named named) {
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
			host.tell(R.string.library_not_put_back, undo(key, applied,
					manifest, named), changed);
			host.release(project);
			return;
		}
		String[] left = {null};
		host.change(key, store -> {
			left[0] = applied.takeBack(store);
			return new ProjectStore.Done(null);
		}, change -> {
			if (left[0] != null) {
				host.tell(R.string.library_not_put_back, undo(key, applied,
						manifest, named), left[0]);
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
