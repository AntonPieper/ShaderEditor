package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.BundledVersions;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.UpdateLog;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * Compare with my library: what differs and which calls would break is
 * shown first, then one of the two takes the other's place, with one Undo
 * for all of it. A published library is asked for at the site first, and
 * only a newer one takes the copy's place. Main thread only.
 */
final class UpdatingLibrary {
	/** The screen's questions. */
	interface Asker {
		/** The copy is compared, until one of the others; cancel ends it. */
		void compares(@NonNull ProjectPath copy,
				@Nullable ProjectPath library, @NonNull Runnable cancel);

		/** It is not, or both are the same: nothing is asked. */
		void ended();

		/**
		 * Show what was compared, in the sheet that stands already where one
		 * does; chosen is told which side to do.
		 */
		void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen);

		/** What the person ticked of keeping the old files, else null. */
		@Nullable
		default Boolean keeps() {
			return null;
		}

		/** Files of it are missing: it is compared in the same version too. */
		boolean isHalf();

		/** The library was at path: ask for the folder it is in now. */
		void whereIs(@NonNull ProjectPath copy, @NonNull String path);

		/** Ask to give up its update, so that it stays version: then yes. */
		void abandon(@NonNull ProjectPath copy, int version,
				@Nullable Said why, @NonNull Runnable yes);

		/** Decide the conflicts of the file at path of key. */
		void edit(@NonNull String key, @NonNull ProjectPath path);

		/** What waited for copy goes: show the file it was of instead. */
		void leave(@NonNull String key, @NonNull ProjectPath copy);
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
		private static final String HALF = "updates_half";
		private static final String KEEP = "updates_keep";

		private final Activity activity;
		private final NavigationDrawer drawer;
		private final UpdatingLibrary updating;
		private final String key;
		private final boolean half;
		private final Handler handler = new Handler(Looper.getMainLooper());
		private Runnable cancel = () -> {
		};
		private ProjectPath copy;
		@Nullable
		private ProjectPath library;
		@Nullable
		private Dialog dialog;
		// What dialog shows, and what asks over it.
		@Nullable
		private LibraryUpdateSheet sheet;
		@Nullable
		private Dialog asks;
		@Nullable
		private Bundle choice;
		// The tick the person set, else null.
		@Nullable
		private Boolean keep;

		Dialogs(@NonNull Activity activity, @NonNull NavigationDrawer drawer,
				@NonNull UpdatingLibrary updating, @NonNull String key,
				boolean half) {
			this.activity = activity;
			this.drawer = drawer;
			this.updating = updating;
			this.key = key;
			this.half = half;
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
			Dialogs dialogs = new Dialogs(activity, drawer, updating, key,
					state.getBoolean(HALF));
			dialogs.choice = state.getBundle(CHOICE);
			dialogs.keep = state.containsKey(KEEP)
					? state.getBoolean(KEEP) : null;
			String library = state.getString(LIBRARY);
			updating.compare(key, ProjectPath.of(state.getString(COPY)),
					library != null ? ProjectPath.of(library) : null, dialogs);
			return dialogs;
		}

		@Nullable
		@Override
		public Boolean keeps() {
			if (!(dialog instanceof BottomSheetDialog)) {
				return keep;
			}
			CompoundButton box = dialog.findViewById(R.id.library_keep);
			return box.getTag() != null ? box.isChecked() : null;
		}

		void save(@NonNull Bundle state) {
			if (copy == null) {
				return;
			}
			state.putString(KEY, key);
			state.putBoolean(HALF, half);
			state.putString(COPY, copy.toString());
			state.putString(LIBRARY, library != null ? library.toString()
					: null);
			state.putBundle(CHOICE, dialog instanceof BottomSheetDialog
					? dialog.onSaveInstanceState() : choice);
			Boolean set = keeps();
			if (set != null) {
				state.putBoolean(KEEP, set);
			}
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
				set(WaitDialog.show(activity, activity.getString(
						R.string.library_comparing, copy.getFileName()),
						this::close));
			}, WaitDialog.SHOW_AFTER_MILLIS);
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
				sheet = null;
			}
			if (asks != null) {
				asks.dismiss();
				asks = null;
			}
			copy = null;
		}

		@Override
		public void show(@NonNull LibraryUpdate.Compared compared,
				@NonNull String project,
				@NonNull LibraryUpdateSheet.Chosen chosen) {
			if (sheet != null) {
				if (sheet.dialog.isShowing()) {
					sheet.update(compared, chosen);
				}
				return;
			}
			ended();
			copy = compared.copy();
			sheet = LibraryUpdateSheet.show(activity, compared, project,
					chosen);
			set(sheet.dialog);
			if (choice != null) {
				dialog.onRestoreInstanceState(choice);
				choice = null;
			}
			if (keep != null) {
				CompoundButton box = dialog.findViewById(R.id.library_keep);
				box.setChecked(keep);
				box.setTag(true);
				keep = null;
			}
		}

		@Override
		public boolean isHalf() {
			return half;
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

		@Override
		public void abandon(@NonNull ProjectPath copy, int version,
				@Nullable Said why, @NonNull Runnable yes) {
			String name = copy.getFileName();
			// Of one's own there is no version.
			boolean own = why == null && version == 0;
			asks = new MaterialAlertDialogBuilder(activity)
					.setTitle(own ? R.string.library_merge_abort_ask
							: R.string.library_abort_ask)
					.setMessage(own ? activity.getString(
							R.string.library_merge_abort_what, name)
							: why == null ? activity.getString(
							R.string.library_abort_what, name, version)
							: activity.getString(R.string.library_cannot_compare,
									name, SaidWords.of(activity, why)) +
									"\n\n" + activity.getString(
									R.string.library_abort_lost))
					.setNegativeButton(why == null
							? R.string.library_keep_deciding
							: R.string.library_abort_not, null)
					.setPositiveButton(own ? R.string.library_merge_abort
							: R.string.library_abort,
							(d, which) -> yes.run())
					.show();
		}

		@Override
		public void edit(@NonNull String key, @NonNull ProjectPath path) {
			drawer.decide(key, path);
		}

		@Override
		public void leave(@NonNull String key, @NonNull ProjectPath copy) {
			drawer.leaveUpdate(key, copy);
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
		void opened(@Nullable OpenProject project, @Nullable Said problem);
	}

	private final AddingLibrary.Host host;
	private final Projects projects;
	private final Threads threads;
	@Nullable
	private final CommunityLibraries.Fetcher community;
	// The libraries the app brings, and what it brought before.
	private final ProjectStore bundled;
	private final ProjectStore earlier;
	// The folder that keeps the old files, %s the one they are from.
	private final String old;
	// A tap while one is compared or done asks for nothing more.
	private boolean busy;

	UpdatingLibrary(@NonNull AddingLibrary.Host host,
			@NonNull Projects projects, @NonNull Threads threads,
			@Nullable CommunityLibraries.Fetcher community,
			@NonNull ProjectStore bundled, @NonNull ProjectStore earlier,
			@NonNull String old) {
		this.earlier = earlier;
		this.old = old;
		this.community = community;
		this.bundled = bundled;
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
					copy.getFileName(), Said.of(Said.Kind.NOT_BESIDE));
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
		Runnable[] loading = {null};
		asker.compares(copy, library, () -> {
			busy &= !wanted.getAndSet(false);
			if (loading[0] != null) {
				loading[0].run();
			}
		});
		compare(key, copy, library, null, null, null, wanted, loading, asker);
	}

	// source: the published library as the site has it, else null; base: the
	// version the copy is of, as the site has it, else null; asked: what the
	// manifest said when they were asked for.
	private void compare(@NonNull String key, @NonNull ProjectPath copy,
			@Nullable ProjectPath library,
			@Nullable LibraryAdding.Source source,
			@Nullable LibraryAdding.Source base, @Nullable String asked,
			@NonNull AtomicBoolean wanted, @NonNull Runnable[] loading,
			@NonNull Asker asker) {
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy &= !wanted.get();
				cannot(copy, problem, wanted, asker);
				return;
			}
			read(project, copy, copy, (texts, changed) -> {
				if (changed == null) {
					compare(key, project, texts, copy, library, source, base,
							asked, wanted, loading, asker);
					return;
				}
				busy &= !wanted.get();
				cannot(copy, changed, wanted, asker);
				host.release(project);
			});
		});
	}

	private interface Read {
		void done(@Nullable OpenProject.FolderTexts texts,
				@Nullable Said changed);
	}

	// The texts of project as they are now. What is typed in either, in the
	// manifest that names the copy or in what is decided is saved first: what
	// is compared is what is stored, and an Undo has it. changed: some of it
	// is not saved, or lies over a file that somebody else changed since.
	private static void read(@NonNull OpenProject project,
			@NonNull ProjectPath copy, @NonNull ProjectPath library,
			@NonNull Read read) {
		save(project, copy, library, why -> {
			if (why != null) {
				read.done(null, why);
			} else {
				project.folderTexts(() -> true,
						texts -> read.done(texts, null));
			}
		});
	}

	// Save what is typed in either; then gets why some of it is not.
	static void save(@NonNull OpenProject project,
			@NonNull ProjectPath copy, @NonNull ProjectPath library,
			@NonNull Consumer<Said> then) {
		int[] left = {1};
		Said[] problem = {null};
		Runnable saved = () -> {
			if (--left[0] > 0) {
				return;
			}
			project.refresh(reread -> {
				for (ProjectPath path : project.conflicts().keySet()) {
					if (problem[0] == null && isOf(path, copy, library)) {
						problem[0] = Said.of(Said.Kind.CHANGED_ELSEWHERE,
								path.toString());
					}
				}
				then.accept(problem[0]);
			});
		};
		for (ProjectPath path : project.unsaved()) {
			if (isOf(path, copy, library)) {
				++left[0];
				project.save(path, outcome -> {
					Said why = why(path, outcome);
					// Its update is over, so nothing asks for it.
					if (why != null && (why.kind() != Said.Kind.IS_GONE ||
							HalfUpdate.copyOf(path) == null)) {
						problem[0] = why;
					}
					saved.run();
				});
			}
		}
		saved.run();
	}

	private static boolean isOf(@NonNull ProjectPath path,
			@NonNull ProjectPath copy, @NonNull ProjectPath library) {
		return path.equals(LibraryUpdate.manifestOf(copy)) ||
				path.toString().startsWith(copy + "/") ||
				path.toString().startsWith(library + "/");
	}

	// Why path is not saved, or null.
	@Nullable
	private static Said why(@NonNull ProjectPath path,
			@Nullable OpenProject.Outcome outcome) {
		return outcome instanceof OpenProject.Failed failed ? failed.said()
				: outcome instanceof OpenProject.Conflict ? Said.of(
				Said.Kind.CHANGED_ELSEWHERE, path.toString()) : null;
	}

	private LibraryUpdate.Compared compared(@NonNull ProjectStore store,
			@NonNull OpenProject.FolderTexts texts, @NonNull ProjectPath copy,
			@Nullable ProjectPath library,
			@Nullable LibraryAdding.Source source,
			@Nullable LibraryAdding.Source base, @Nullable String asked)
			throws LibraryAdding.Refused, LibraryUpdate.Gone,
			LibraryUpdate.Published {
		long now = System.currentTimeMillis();
		return LibraryUpdate.isMerge(asked)
				? LibraryUpdate.merging(store, texts, copy, library, now, old)
				: source != null ? LibraryUpdate.comparePublished(store, texts,
				copy, asked, source, base, earlier, now, old)
				: LibraryUpdate.compare(store, texts, copy, library, now, old);
	}

	// Ask the site for what published names; no more than its version comes
	// where that is not newer. One that is there in part is compared anyway.
	private void load(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull LibraryUpdate.Published published, @NonNull String seen,
			@NonNull AtomicBoolean wanted, @NonNull Runnable[] loading,
			@NonNull Asker asker) {
		String name = copy.getFileName();
		if (published.stale) {
			busy &= !wanted.get();
			asker.ended();
			asker.abandon(copy, LibraryAdding.version(published.value), null,
					() -> abort(key, copy, seen, asker));
			return;
		} else if (published.half != null) {
			compare(key, copy, null, published.half.source, null,
					published.value, wanted, loading, asker);
			return;
		}
		if (LibraryAdding.isBundled(published.value)) {
			String library = published.id().substring(
					published.id().indexOf('/') + 1);
			// Never back to an older one than a newer app wrote.
			if (LibraryAdding.version(published.value) >
					BundledVersions.version(library)) {
				busy &= !wanted.get();
				asker.ended();
				host.tell(R.string.library_newer_app, null, name);
				return;
			}
			compare(key, copy, null, LibraryAdding.Source.bundled(bundled,
					library), null, published.value, wanted, loading, asker);
			return;
		}
		if (community == null) {
			busy &= !wanted.get();
			cannot(copy, "Community is not in this app", wanted, asker);
			return;
		}
		int version = LibraryAdding.version(published.value);
		loading[0] = community.fetch(published.id(),
				published.cut || asker.isHalf() ? 0 : version,
				published.base,
				(found, failure) -> {
			if (!wanted.get()) {
				return;
			}
			String now = found != null ? found.library().name() : null;
			String was = published.id().substring(
					published.id().indexOf('/') + 1);
			if (now != null && now.equals(was) && found.source() != null &&
					found.library().version() >= version) {
				compare(key, copy, null, found.source(), found.base(),
						published.value, wanted, loading, asker);
				return;
			}
			busy = false;
			asker.ended();
			// What was cut off has no other version to be finished with.
			if (failure != null) {
				host.tell(published.cut && failure.why() ==
								Site.Failure.Why.GONE && !failure.needsNewerApp()
								? R.string.library_half_gone
								: CommunityLibraries.why(failure), null, name,
						failure.said());
			} else if (!now.equals(was)) {
				host.tell(published.cut ? R.string.library_half_renamed
						: R.string.library_renamed, null, name, now);
			} else {
				host.tell(R.string.library_up_to_date, null, name);
			}
		});
	}

	private void cannot(@NonNull ProjectPath copy, @NonNull Object why,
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
			@Nullable ProjectPath library,
			@Nullable LibraryAdding.Source source,
			@Nullable LibraryAdding.Source base, @Nullable String asked,
			@NonNull AtomicBoolean wanted, @NonNull Runnable[] loading,
			@NonNull Asker asker) {
		if (!wanted.get()) {
			host.release(project);
			return;
		}
		LibraryUpdate.Compared[] compared = {null};
		String[] gone = {null};
		LibraryUpdate.Published[] published = {null};
		boolean[] waits = {false};
		boolean[] lies = {false};
		String[] seen = {""};
		host.change(key, store -> {
			try {
				waits[0] = LibraryUpdate.canAbort(store, copy);
				seen[0] = HalfUpdate.seen(store, copy);
				lies[0] = UpdateLog.lies(store, copy);
				if (lies[0]) {
					return new ProjectStore.Done(null);
				}
				compared[0] = compared(store, texts, copy, library, source,
						base, asked);
				Said no = compared[0].take().refused();
				return (source != null || compared[0].merges()) && no != null
						? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, no)
						: new ProjectStore.Done(null);
			} catch (LibraryUpdate.Published e) {
				published[0] = e;
				return new ProjectStore.Done(null);
			} catch (LibraryUpdate.Gone e) {
				gone[0] = e.path;
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.said());
			} catch (OutOfMemoryError e) {
				return refused(ProjectFiles.NO_MEMORY);
			}
		}, change -> {
			if (lies[0] && wanted.get()) {
				// Before anything else: what was cut off.
				finish(key, project, copy, store -> {
				}, new Finished() {
					@Override
					public void done(@NonNull UpdateLog log,
							@Nullable Said why) {
						boolean quiet = why == null && log.kept().isEmpty() &&
								(log.isUndo() || !log.changes());
						if (quiet && wanted.get()) {
							compare(key, copy, library, source, base, asked,
									wanted, loading, asker);
						} else if (!quiet) {
							if (wanted.get()) {
								busy = false;
								asker.ended();
							}
							told(key, copy, log, why);
						}
					}

					@Override
					public void failed(@NonNull Said why, boolean half) {
						if (wanted.get()) {
							busy = false;
							asker.ended();
						}
						if (waits[0] && wanted.get()) {
							// What waits is damaged: else nothing ended it.
							asker.abandon(copy, 0, why,
									() -> abort(key, copy, seen[0], asker));
							return;
						}
						host.tell(half ? R.string.library_half
								: R.string.library_not_updated, null,
								copy.getFileName(), why);
					}
				}, asker);
				return;
			}
			if (published[0] != null && wanted.get()) {
				host.release(project);
				load(key, copy, published[0], seen[0], wanted, loading,
						asker);
				return;
			}
			if (wanted.get() && !(change instanceof ProjectStore.Refused) &&
					compared[0] != null && !compared[0].same()) {
				threads.work(() -> {
					LibraryUpdate.Compared looked = null;
					Said why = ProjectFiles.NO_MEMORY;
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
							show(key, project, found, source, seen[0], asker);
						}
						host.release(project);
					});
				});
				return;
			}
			busy &= !wanted.get();
			if (change instanceof ProjectStore.Refused refused &&
					waits[0] && wanted.get()) {
				// Else nothing could end it.
				asker.ended();
				asker.abandon(copy, 0, refused.said(),
						() -> abort(key, copy, seen[0], asker));
			} else if (change instanceof ProjectStore.Refused refused) {
				cannot(copy, refused.said(), wanted, asker);
			} else if (wanted.get() && gone[0] != null) {
				asker.whereIs(copy, shown(copy, gone[0]));
			} else if (wanted.get()) {
				same(key, project, compared[0], asker);
				return;
			}
			host.release(project);
		});
	}

	private void same(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Compared compared, @NonNull Asker asker) {
		asker.ended();
		ProjectPath copy = compared.copy();
		String name = copy.getFileName();
		if (compared.merges()) {
			// All that waited is there already.
			host.tell(R.string.library_updated, null, name);
		} else if (compared.published() == null) {
			host.tell(R.string.library_same, null, name);
		} else if (compared.published().equals(compared.was())) {
			host.tell(R.string.library_up_to_date, null, name);
		} else {
			// No file differs: only the manifest says another version.
			host.tell(R.string.library_is_version, null, name,
					LibraryAdding.version(compared.published()));
		}
		if (!compared.take().says() && !compared.canAbort()) {
			host.release(project);
			return;
		}
		finish(key, project, copy, store -> UpdateLog.begin(store, compared,
				compared.take(), false), new Finished() {
			@Override
			public void done(@NonNull UpdateLog log, @Nullable Said why) {
				if (why != null) {
					failed(why, false);
				}
			}

			@Override
			public void failed(@NonNull Said why, boolean half) {
				host.tell(R.string.library_not_updated, null, name, why);
			}
		}, asker);
	}

	private interface Finished {
		// why: the manifest does not say it, or somebody else changed that.
		void done(@NonNull UpdateLog log, @Nullable Said why);

		// half: it goes on with the next look at the copy.
		void failed(@NonNull Said why, boolean half);
	}

	// Do what UpdateLog has for copy, once begins has run: its files, then
	// the manifest's lines, then what waited goes. Releases project.
	private void finish(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath copy, @NonNull Work begins,
			@NonNull Finished then, @Nullable Asker asker) {
		ProjectPath manifest = LibraryUpdate.manifestOf(copy);
		UpdateLog[] log = {null};
		boolean[] half = {false};
		boolean[] names = {false};
		if (asker != null) {
			project.startUpdate(copy);
		}
		host.change(key, store -> {
			try {
				begins.run(store);
				log[0] = UpdateLog.finish(store, copy);
				// Where none is any more, or it is in no lib/, nothing does.
				names[0] = manifest != null &&
						store.read(manifest) != null;
				return new ProjectStore.Done(null);
			} catch (LibraryUpdate.Half e) {
				half[0] = true;
				return refused(e.said());
			} catch (LibraryAdding.Refused e) {
				return refused(e.said());
			} catch (OutOfMemoryError e) {
				return refused(ProjectFiles.NO_MEMORY);
			}
		}, change -> project.refresh(read -> {
			if (change instanceof ProjectStore.Refused refused) {
				host.changed(key);
				host.release(project);
				then.failed(refused.said(), half[0]);
				return;
			}
			if (!log[0].isUndo() && asker != null) {
				// First: what is typed as the editor leaves goes along.
				project.forgetUpdate(copy);
				asker.leave(key, copy);
			}
			name(project, manifest, names[0] ? log[0] : null, (why, waits) ->
					host.change(key, store -> {
						try {
							if (!waits) {
								log[0].end(store);
							}
							return new ProjectStore.Done(null);
						} catch (LibraryAdding.Refused e) {
							return refused(e.said());
						}
					}, ended -> {
						// For a screen made since: it is over now.
						if (!log[0].isUndo()) {
							project.forgetUpdate(copy);
						} else {
							project.startUpdate(copy);
						}
						host.changed(key);
						host.release(project);
						then.done(log[0], ended instanceof
								ProjectStore.Refused refused
								? refused.said() : why);
					}));
		}));
	}

	private interface NamedThen {
		// waits: it cannot be said now, and may be later.
		void done(@Nullable Said why, boolean waits);
	}

	// The manifest says what log, if any, has for it, and is saved.
	private static void name(@NonNull OpenProject project,
			@Nullable ProjectPath manifest, @Nullable UpdateLog log,
			@NonNull NamedThen then) {
		if (log == null) {
			then.done(null, false);
			return;
		}
		project.load(manifest, ProjectStore.UNKNOWN, problem -> {
			Document document = project.document(manifest);
			if (document == null || project.conflict(manifest) != null) {
				then.done(document == null ? problem : Said.of(
						Said.Kind.CHANGED_ELSEWHERE, manifest.toString()),
						true);
				return;
			}
			String there = document.text().toString();
			try {
				Map<String, String> says = LibraryAdding.entries(there,
						manifest);
				String text = LibraryAdding.named(there, manifest,
						log.names(says));
				if (!text.equals(there)) {
					document.replace(0, there.length(), Text.of(text));
				}
				Said other = log.saysElse(says) ? Said.of(
						Said.Kind.CHANGED_SINCE, manifest.toString()) : null;
				project.save(manifest, outcome -> {
					Said why = why(manifest, outcome);
					then.done(why != null ? why : other, why != null);
				});
			} catch (LibraryAdding.Refused e) {
				then.done(e.said(), true);
			}
		});
	}

	// What log did, with its Undo.
	private void told(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull UpdateLog log, @Nullable Said why) {
		String name = copy.getFileName();
		Runnable undo = log.isUndo() || !log.changes() ? null
				: undo(key, copy, log);
		String kept = "";
		for (ProjectPath folder : log.kept()) {
			kept += (kept.isEmpty() ? "" : ", ") +
					LibraryUpdateSheet.shown(folder);
		}
		ProjectPath old = log.replaced();
		if (why != null) {
			// The files are there, the manifest's lines are not.
			host.tell(R.string.library_half, undo, name, log.withKept(why));
		} else if (!kept.isEmpty()) {
			host.tell(R.string.library_kept, undo, name, old == null ? kept
					: Said.of(Said.Kind.ALSO, Said.reason(kept), Said.of(
							Said.Kind.OLD_IN, LibraryUpdateSheet.shown(old))));
		} else if (old != null && log.version() > 0) {
			host.tell(R.string.library_replaced, undo, name,
					log.version(), LibraryUpdateSheet.shown(old));
		} else if (!log.isUndo()) {
			host.tell(log.version() > 0 ? R.string.library_is_version
					: R.string.library_updated, undo, name, log.version());
		}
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
			public byte[] head(ProjectPath path, int count) {
				return ask(key, () -> files.head(path, count), new byte[0]);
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

	// seen: what waited, see HalfUpdate.seen.
	private void show(@NonNull String key, @NonNull OpenProject project,
			@NonNull LibraryUpdate.Compared compared,
			@Nullable LibraryAdding.Source source,
			@NonNull String seen, @NonNull Asker asker) {
		// The only one of a sheet with sides that has files to decide.
		LibraryUpdate.Compared merge = compared.merge() != null
				? compared.merge() : compared;
		asker.show(compared, shader(compared.copy(), project),
				new LibraryUpdateSheet.Chosen() {
			@Override
			public void apply(@NonNull LibraryUpdate.Side side,
					boolean keep) {
				UpdatingLibrary.this.apply(key, compared.of(side), source,
						side, seen, keep, asker);
			}

			@Override
			public void putAway(boolean keep) {
				// Where nothing waits, the next sheet starts anew.
				if (!seen.isEmpty()) {
					change(key, compared.copy(), seen, store ->
							HalfUpdate.keep(store, compared.copy(), keep),
							asker, host::release);
				}
			}

			@Override
			public void decide(@Nullable String file) {
				String first = file;
				for (HalfUpdate.Clash clash : merge.take().clashes()) {
					if (first == null && clash.isText() && clash.open() > 0) {
						first = clash.file();
					}
				}
				ProjectPath path = merge.half().merged(first);
				begin(key, merge, seen, null, null, asker, () ->
						asker.edit(key, path));
			}

			@Override
			public void choose(@NonNull HalfUpdate.Clash clash,
					@NonNull HalfUpdate.Choice choice) {
				begin(key, merge, seen, clash, choice, asker, () -> {
					busy = true;
					compare(key, compared.copy(), null, source,
							merge.base(), merge.was(),
							new AtomicBoolean(true), new Runnable[]{null},
							asker);
				});
			}

			@Override
			public void abort() {
				asker.abandon(compared.copy(), LibraryAdding.version(
						compared.was()), null, () ->
						UpdatingLibrary.this.abort(key, compared.copy(), seen,
								asker));
			}
		});
	}

	// What the shader that has copy in its lib/ is called; null for a folder
	// that has no name.
	@Nullable
	static String shader(@NonNull ProjectPath copy,
			@NonNull OpenProject project) {
		String in = LibraryUpdate.manifestOf(copy).getFolder();
		return in.isEmpty() ? project.name()
				: in.substring(in.lastIndexOf('/') + 1);
	}

	// Write what is decided so far, and choice of clash, if any; then done,
	// once open files read as they are now.
	private void begin(@NonNull String key,
			@NonNull LibraryUpdate.Compared compared, @NonNull String seen,
			@Nullable HalfUpdate.Clash clash,
			@Nullable HalfUpdate.Choice choice, @NonNull Asker asker,
			@NonNull Runnable done) {
		List<ProjectPath> written = new ArrayList<>();
		Boolean keep = asker.keeps();
		change(key, compared.copy(), seen, store -> {
			written.addAll(compared.half().write(store,
					compared.take().clashes()));
			if (keep != null) {
				HalfUpdate.keep(store, compared.copy(), keep);
			}
			if (clash != null) {
				HalfUpdate.choose(store, compared.copy(), clash.file(),
						clash.yours(), choice);
			}
		}, asker, project -> reload(project, written, () -> {
			host.changed(key);
			host.release(project);
			done.run();
		}));
	}

	// What is typed in the files that go is of no use, but for its Undo.
	private void abort(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull String seen, @NonNull Asker asker) {
		asker.ended();
		change(key, copy, seen, store -> LibraryUpdate.abort(store, copy),
				asker, project -> {
			project.forgetUpdate(copy);
			asker.leave(key, copy);
			project.refresh(read -> {
				host.changed(key);
				host.release(project);
			});
		});
	}

	private interface Work {
		void run(@NonNull ProjectStore store) throws LibraryAdding.Refused;
	}

	private interface Worked {
		void done(@NonNull OpenProject project);
	}

	// Whether seen is what waits still. Another window may have begun,
	// decided or given up since: then nothing is done, and it compares again.
	private static boolean isSeen(@NonNull ProjectStore store,
			@NonNull ProjectPath copy, @NonNull String seen,
			@NonNull boolean[] again) throws LibraryAdding.Refused {
		again[0] = !HalfUpdate.seen(store, copy).equals(seen);
		return !again[0];
	}

	private void refused(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull Said why, boolean again, @NonNull Asker asker) {
		host.tell(R.string.library_not_updated, null, copy.getFileName(),
				why);
		if (again) {
			asker.ended();
			compare(key, copy, asker);
		}
	}

	// work in what waits for copy, on the queue, if it is what was seen; done
	// releases the project.
	private void change(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull String seen, @NonNull Work work, @NonNull Asker asker,
			@NonNull Worked done) {
		if (busy) {
			return;
		}
		busy = true;
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy = false;
				asker.ended();
				host.tell(R.string.library_not_updated, null,
						copy.getFileName(), problem);
				return;
			}
			boolean[] again = {false};
			read(project, copy, copy, (texts, unsaved) -> host.change(key,
					store -> {
				try {
					if (!isSeen(store, copy, seen, again)) {
						throw LibraryUpdate.changed(copy);
					}
					work.run(store);
					return new ProjectStore.Done(null);
				} catch (LibraryAdding.Refused e) {
					return refused(e.said());
				} catch (OutOfMemoryError e) {
					return refused(ProjectFiles.NO_MEMORY);
				}
			}, change -> {
				busy = false;
				if (change instanceof ProjectStore.Refused refused) {
					asker.ended();
					host.release(project);
					refused(key, copy, refused.said(), again[0], asker);
					return;
				}
				done.done(project);
			}));
		});
	}

	private static ProjectStore.Refused refused(Said reason) {
		return new ProjectStore.Refused(ProjectStore.Refusal.FAILED, reason);
	}

	private void apply(@NonNull String key,
			@NonNull LibraryUpdate.Compared compared,
			@Nullable LibraryAdding.Source source,
			@NonNull LibraryUpdate.Side shown, @NonNull String seen,
			boolean keep, @NonNull Asker asker) {
		if (busy) {
			return;
		}
		busy = true;
		ProjectPath copy = compared.copy();
		projects.look(key, (project, problem) -> {
			if (project == null) {
				busy = false;
				refused(key, copy, problem, false, asker);
				return;
			}
			// What was typed or written since the sheet came up was not shown.
			read(project, copy, compared.library(), (texts, changed) -> {
				if (changed != null) {
					busy = false;
					refused(key, copy, changed, false, asker);
					host.release(project);
					return;
				}
				boolean[] again = {false};
				finish(key, project, copy, store -> {
					if (!isSeen(store, copy, seen, again)) {
						throw LibraryUpdate.changed(copy);
					}
					try {
						UpdateLog.begin(store, compared, compared.again(shown,
								compared(store, texts, copy, compared.library(),
										source, compared.base(),
										compared.was())), keep);
					} catch (LibraryUpdate.Gone e) {
						// Moved or deleted since the sheet.
						throw LibraryUpdate.changed(compared.library());
					} catch (LibraryUpdate.Published e) {
						throw LibraryUpdate.changed(compared.manifest());
					}
				}, new Finished() {
					@Override
					public void done(@NonNull UpdateLog log,
							@Nullable Said why) {
						busy = false;
						told(key, copy, log, why);
					}

					@Override
					public void failed(@NonNull Said why, boolean half) {
						busy = false;
						if (half) {
							host.tell(R.string.library_half, null,
									copy.getFileName(), why);
						} else {
							refused(key, copy, why, again[0], asker);
						}
					}
				}, asker);
			});
		});
	}

	private static void reload(@NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull Runnable done) {
		if (paths.isEmpty()) {
			project.refresh(read -> done.run());
			return;
		}
		ProjectPath path = paths.remove(0);
		project.reload(path, problem -> reload(project, paths, done));
	}

	// All of it, or nothing and why; done once, and offered again where it
	// fails.
	private Runnable undo(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull UpdateLog log) {
		boolean[] undone = {false};
		return () -> {
			if (undone[0]) {
				return;
			}
			undone[0] = true;
			projects.look(key, (project, problem) -> {
				if (project == null) {
					notPutBack(key, copy, log, problem);
					return;
				}
				read(project, copy, log.target(), (texts, changed) -> {
					if (changed != null) {
						notPutBack(key, copy, log, changed);
						host.release(project);
						return;
					}
					finish(key, project, copy, log::undo, new Finished() {
						@Override
						public void done(@NonNull UpdateLog back,
								@Nullable Said why) {
							told(key, copy, back, why);
						}

						@Override
						public void failed(@NonNull Said why, boolean half) {
							notPutBack(key, copy, log, why);
						}
					}, null);
				});
			});
		};
	}

	private void notPutBack(@NonNull String key, @NonNull ProjectPath copy,
			@NonNull UpdateLog log, @NonNull Said why) {
		host.tell(R.string.library_not_put_back, undo(key, copy, log), why);
	}
}
