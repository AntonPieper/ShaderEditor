package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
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

		/** Show the sheet of the update of copy, a folder of key. */
		void compare(@NonNull String key, @NonNull ProjectPath copy);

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
	void setShown(@Nullable String key, @Nullable ProjectPath path) {
		// It is no part of the picture until it is in the library.
		if (deciding.setShown(path, false)) {
			this.key = key;
			shown = null;
			look(null);
		}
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
		look(null);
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

	private void look(@Nullable Runnable then) {
		change(store -> {
		}, then);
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
						e.getMessage());
			} catch (OutOfMemoryError e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						ProjectFiles.NO_MEMORY.english());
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
			deciding.show(shown != null ? this : null);
			if (then != null && shown != null) {
				then.run();
			}
		});
	}

	@NonNull
	@Override
	public Side yours() {
		return new Side(activity.getString(R.string.merge_yours),
				R.drawable.ic_phone, "", cut(shown.yours()));
	}

	@NonNull
	@Override
	public Side theirs() {
		return new Side(activity.getString(R.string.library_version,
				shown.version()), R.drawable.ic_package, "",
				cut(shown.theirs()));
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
