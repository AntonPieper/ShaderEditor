package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.UpdatePicture;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.project.ZipFound;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The update of a library that waits around the file in the editor, as last
 * looked at. Its conflicts are decided in the text, see {@link Deciding}.
 */
final class UpdateMerge implements FileMerge {
	/** The screen it is on. */
	interface Host {
		/** Show the file at path of key in the editor; what runs stays. */
		void show(@NonNull String key, @NonNull ProjectPath path);

		/** The picture reads other files than before. */
		void picture();

		/** Show the sheet of the update of copy, a folder of key. */
		void compare(@NonNull String key, @NonNull ProjectPath copy);

		/** What a ZIP does to folder of key, where it is that, or null. */
		@Nullable
		ZipFound byZip(@NonNull String key, @NonNull ProjectPath folder);

		/** That ZIP, where {@link #byZip} finds what it does. */
		@NonNull
		Unzip unpacked();

		@Nullable
		CodeView code();

		boolean isCodeCovered();
	}

	private record Words(String base, String ours, String its)
			implements Texts {
		@NonNull
		@Override
		public ConflictWords read() {
			return new ConflictWords(base, ours, its, true);
		}
	}

	// In what waits, on the queue.
	private interface Work {
		void run(@NonNull ProjectStore store) throws LibraryAdding.Refused;
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final Host host;
	private final Deciding deciding;
	// The folder of the file in the editor, and what waits around it.
	private String key;
	@Nullable
	private HalfUpdate.Shown shown;
	// What was read of the update of a text that comes into the editor.
	private String comingKey;
	private ProjectPath comingPath;
	@Nullable
	private HalfUpdate.Shown coming;
	// What was last read of each text looked at: one still in memory comes
	// with nothing read before it, see ProjectFileManager#switchTo.
	private final Map<String, HalfUpdate.Shown> seen = new HashMap<>();

	UpdateMerge(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.activity = activity;
		this.holds = holds;
		this.host = host;
		deciding = new Deciding(activity, new Deciding.Host() {
			@Override
			public void edit(@NonNull ProjectPath path) {
				host.show(key, path);
			}

			@Nullable
			@Override
			public CodeView code() {
				return host.code();
			}

			@Override
			public boolean isCodeCovered() {
				return host.isCodeCovered();
			}
		}, this::withProject);
	}

	/** The editor shows the file at path of key, or none of an update. */
	void setShown(@Nullable String key, @Nullable ProjectPath path,
			boolean inPicture) {
		if (deciding.setShown(path, inPicture)) {
			this.key = key;
			shown = null;
			// With its bands in the frame that first shows the text.
			if (path != null) {
				shown = coming != null && comingPath.equals(path) &&
						comingKey.equals(key) ? coming
						: seen.get(key + "/" + path);
			}
			if (shown != null) {
				deciding.show(this);
			}
			coming = null;
			look();
		}
	}

	/** Read the update the file at path of key is of, if any; then run. */
	void read(@NonNull String key, @NonNull ProjectPath path,
			@NonNull Runnable then) {
		if (HalfUpdate.copyOf(path) == null) {
			then.run();
			return;
		}
		HalfUpdate.Shown[] found = {null};
		holds.projects().change(key, store -> {
			try {
				found[0] = HalfUpdate.shown(store, path);
			} catch (LibraryAdding.Refused | OutOfMemoryError e) {
				// Said once it shows, when it is looked at again.
			}
			return new ProjectStore.Done(null);
		}, change -> {
			comingKey = key;
			comingPath = path;
			coming = found[0];
			then.run();
		});
	}

	/** The file of key in the editor that is of an update, or null. */
	@Nullable
	ProjectPath path(@NonNull String key) {
		return key.equals(this.key) ? deciding.path() : null;
	}

	/** Show the first conflict of the file at path of key. */
	void edit(@NonNull String key, @NonNull ProjectPath path) {
		this.key = key;
		deciding.edit(path);
		// The one in the editor may have been merged again.
		look();
	}

	private void withProject(@NonNull Consumer<OpenProject> work) {
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			work.accept(project);
			if (project != null) {
				holds.release(project);
			}
		});
	}

	/** Look at the update of the file in the editor again, if it has one. */
	void look() {
		look(null);
	}

	private void look(@Nullable Runnable then) {
		change(store -> {
		}, then);
	}

	// Read what Update would do now, for the picture to run it.
	private void picture() {
		String of = key;
		ProjectPath path = deciding.path();
		holds.look(of, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				return;
			}
			ZipFound zip = host.byZip(of, HalfUpdate.copyOf(path));
			Unzip from = zip != null ? host.unpacked() : null;
			if (zip == null && shown != null && shown.isZip()) {
				// Its sheet stands, or went: the picture stays as it was.
				host.picture();
				holds.release(project);
				return;
			}
			project.folderTexts(() -> true, texts -> {
						UpdatePicture[] found = {null};
						holds.projects().change(of, store -> {
							try {
								found[0] = zip != null
										? UpdatePicture.of(store, zip, from)
										: UpdatePicture.of(store, texts,
												path);
							} catch (LibraryAdding.Refused |
									OutOfMemoryError e) {
								// The picture stays as it is without it.
							}
							return new ProjectStore.Done(null);
						}, change -> {
							if (of.equals(key) && path.equals(deciding.path())) {
								project.tryUpdate(found[0]);
								host.picture();
								// What runs may read the same files as before.
								deciding.setShown(path, project.inPicture(path));
							}
							holds.release(project);
						});
					});
		});
	}

	// Do work, look at the update again, and run then in one.
	private void change(@NonNull Work work, @Nullable Runnable then) {
		String of = key;
		ProjectPath path = deciding.path();
		if (path == null) {
			return;
		}
		HalfUpdate.Shown[] found = {null};
		holds.projects().change(of, store -> {
			try {
				work.run(store);
				found[0] = HalfUpdate.shown(store, path);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.said());
			} catch (OutOfMemoryError e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						ProjectFiles.NO_MEMORY);
			}
		}, change -> {
			if (!of.equals(key) || !path.equals(deciding.path())) {
				return;
			}
			if (change instanceof ProjectStore.Refused refused) {
				Message.show(activity, activity.getString(
						R.string.library_not_updated,
						HalfUpdate.copyOf(path).getFileName(),
						SaidWords.of(activity, refused.said())));
				return;
			}
			shown = found[0];
			if (shown != null) {
				seen.put(of + "/" + path, shown);
			} else {
				seen.remove(of + "/" + path);
			}
			deciding.show(shown != null ? this : null);
			// Also where none waits any more, as another window ended it.
			picture();
			if (then != null && shown != null) {
				then.run();
			}
		});
	}

	@NonNull
	@Override
	public Side yours() {
		OpenProject project = shown.isOwn() ? holds.held(key) : null;
		String shader = project != null ? UpdatingLibrary.shader(
				HalfUpdate.copyOf(deciding.path()), project) : null;
		return new Side(shader != null ? shader : activity.getString(R.string.merge_yours),
				R.drawable.ic_phone, "", cut(shown.yours()));
	}

	@NonNull
	@Override
	public Side theirs() {
		return new Side(shown.isOwn()
				? activity.getString(R.string.library_side)
				: shown.isZip() ? activity.getString(R.string.zip_side)
				: activity.getString(R.string.library_version,
						shown.version()), shown.isOwn()
				? R.drawable.ic_book_2 : R.drawable.ic_package, "", cut(shown.theirs()));
	}

	private static boolean cut(String text) {
		return !text.isEmpty() && !text.endsWith("\n");
	}

	@NonNull
	@Override
	public Texts texts() {
		return new Words(shown.base(), shown.yours(), shown.theirs());
	}

	@NonNull
	@Override
	public String name() {
		return shown.name();
	}

	@Override
	public boolean isSettled() {
		return shown.settled();
	}

	@Nullable
	@Override
	public Set<String> own() {
		return shown.own();
	}

	@NonNull
	@Override
	public String onwards() {
		return activity.getString(shown.next() != null
				? R.string.merge_next_file
				: shown.isOwn() ? R.string.library_to_merge
				: R.string.library_to_update);
	}

	@Override
	public void goOn() {
		look(() -> {
			if (shown.next() != null) {
				deciding.edit(shown.next());
			} else {
				showFiles();
			}
		});
	}

	@Override
	public void showFiles() {
		host.compare(key, HalfUpdate.copyOf(deciding.path()));
	}

	@Override
	public void settle() {
		ProjectPath path = deciding.path();
		change(store -> HalfUpdate.settle(store, path, true), null);
	}

	@Override
	public void bringBack() {
		ProjectPath path = deciding.path();
		change(store -> HalfUpdate.settle(store, path, false), () -> {
			deciding.put(shown.marked());
			deciding.showFirst();
		});
	}
}
