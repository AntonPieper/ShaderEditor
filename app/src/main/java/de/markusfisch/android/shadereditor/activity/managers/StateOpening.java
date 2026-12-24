package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Opens a saved state: from a sheet of those beside the shader that
 * runs, or by a tap on its file. What ran before is kept as "Before",
 * the first of the sheet, and Undo opens it; what is refused leaves
 * what runs as it is. Main thread only.
 */
final class StateOpening {
	/** The screen it is opened in. */
	interface Host {
		/** Runs the shader at path; {@link #ran} hears of it. */
		void openShader(@NonNull String key, @NonNull ProjectPath path);

		/** A state was started: what lies over the picture goes. */
		void started();

		/** An answer with Undo names the shader it is of as its file. */

		void answer(@NonNull StateActions.Answer answer);

		/** The folder key has a file less. */
		void changed(@NonNull String key);
	}

	/** A state beside the shader, as its folder lists it. */
	record Saved(@NonNull ProjectPath path, long modified) {
	}

	private interface Reading {
		@NonNull
		ShaderState read(@NonNull ProjectStore files)
				throws IOException, StateRefused;
	}

	// What is wanted, and the file it is in, null for Before.
	private record Wanted(@NonNull String key, @NonNull String name,
			@Nullable ProjectPath file) {
	}

	// A state waiting for its shader to run.
	private record Waiting(@NonNull Wanted wanted, @NonNull ProjectPath shader,
			@NonNull ShaderState state) {
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final ShaderViewManager view;
	private final Supplier<ProjectFile> open;
	private final Host host;
	private final KeptBefore before;
	private final Handler main = new Handler(Looper.getMainLooper());
	private boolean busy;
	// Whether there is one to open for the shader that runs.
	private boolean found;
	@Nullable
	private Waiting waiting;
	@Nullable
	private BottomSheetDialog sheet;
	@Nullable
	private AlertDialog says;

	StateOpening(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open, @NonNull Host host) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.host = host;
		before = new KeptBefore(activity.getNoBackupFilesDir());
	}

	void destroy() {
		main.removeCallbacksAndMessages(null);
		if (sheet != null) {
			sheet.dismiss();
		}
		if (says != null) {
			says.dismiss();
		}
	}

	boolean isBusy() {
		return busy;
	}

	boolean hasFound() {
		return found;
	}

	/** Looks whether there is something to open; then runs changed. */
	void look(@NonNull Runnable changed) {
		String key = key();
		ProjectPath running = running();
		if (key == null || running == null) {
			found = false;
			return;
		}
		boolean[] any = {false};
		later(key, files -> any[0] = before.has(key, running) ||
				!saved(files, running).isEmpty(), () -> {
			if (key.equals(key()) && running.equals(running())) {
				found = any[0];
				changed.run();
			}
		});
	}

	/** Shows what can be opened: Before, then the newest first. */
	void choose() {
		String key = key();
		ProjectPath running = running();
		if (key == null || running == null || busy ||
				sheet != null && sheet.isShowing()) {
			return;
		}
		List<Saved> saved = new ArrayList<>();
		long[] left = {0};
		Previews[] pictures = {null};
		later(key, files -> {
			saved.addAll(saved(files, running));
			left[0] = before.left(key, running);
			Previews kept = holds.projects().previews(key);
			pictures[0] = kept != null ? kept.listed() : null;
		}, () -> {
			if (activity.isDestroyed() || !running.equals(running())) {
				return;
			}
			long now = System.currentTimeMillis();
			List<StatesSheet.Tile> tiles = new ArrayList<>();
			if (left[0] > 0) {
				tiles.add(new StatesSheet.Tile(
						activity.getString(R.string.state_before),
						ChangeTimes.describe(activity, left[0], now),
						() -> before.picture(key, running), this::undo));
			}
			for (Saved one : saved) {
				tiles.add(new StatesSheet.Tile(
						StateActions.name(one.path()),
						ChangeTimes.describe(activity, one.modified(), now),
						() -> picture(pictures[0], one.path()),
						() -> startFile(key, running, one.path())));
			}
			if (!tiles.isEmpty()) {
				sheet = StatesSheet.show(activity, tiles);
			}
		});
	}

	@Nullable
	private static byte[] picture(@Nullable Previews pictures,
			@NonNull ProjectPath path) {
		Previews.Picture picture = pictures != null ? pictures.get(path)
				: null;
		return picture != null ? picture.png() : null;
	}

	/** Opens what ran before; what runs is Before then. */
	void undo() {
		String key = key();
		ProjectPath running = running();
		if (key != null && running != null) {
			start(new Wanted(key, activity.getString(R.string.state_before),
					null), running, files -> before.read(key, running));
		}
	}

	/**
	 * Opens the file at path of the folder key: in the shader it was
	 * saved from, or, where that is not beside it, in the one that runs
	 * beside it.
	 */
	void openFile(@NonNull String key, @NonNull ProjectPath path) {
		if (busy) {
			return;
		}
		Wanted wanted = new Wanted(key, StateActions.name(path), path);
		ProjectPath running = key.equals(key()) ? running() : null;
		ShaderState[] state = {null};
		ProjectPath[] shader = {null};
		busy = true;
		read(key, files -> {
			state[0] = read(files, path);
			shader[0] = shaderOf(files, path, state[0].savedFrom(), running);
		}, why -> {
			busy = false;
			if (why != null) {
				refuse(wanted, why, null);
			} else if (shader[0] == null) {
				say(R.string.state_not_from_title, wanted, notFrom(wanted,
						state[0].savedFrom()), false);
			} else if (shader[0].equals(running)) {
				startFile(key, running, path);
			} else {
				waiting = new Waiting(wanted, shader[0], state[0]);
				host.openShader(key, shader[0]);
			}
		}, wanted);
	}

	// Beside the file at path: the one its state was saved from, else
	// running, else null.
	@Nullable
	static ProjectPath shaderOf(@NonNull ProjectStore files,
			@NonNull ProjectPath path, @Nullable String savedFrom,
			@Nullable ProjectPath running) {
		String name = savedFrom != null
				? savedFrom.substring(savedFrom.lastIndexOf('/') + 1) : "";
		for (ProjectStore.Entry entry : list(files, path.getFolder())) {
			if (!entry.folder() && entry.name().equals(name)) {
				return StateActions.beside(path, name);
			}
		}
		return running != null &&
				running.getFolder().equals(path.getFolder()) ? running : null;
	}

	/** The plan of running of file was set. */
	void ran(@NonNull ProjectFile file, @NonNull ProjectPath running) {
		Waiting waits = waiting;
		waiting = null;
		if (waits == null || !running.equals(waits.shader()) ||
				!file.getProject().id().equals(waits.wanted().key())) {
			return;
		}
		String from = waits.state().savedFrom();
		// It ran nothing yet that Undo could bring back.
		view.startFrom(waits.state().runBy(running), refused ->
				main.post(() -> started(waits.wanted(), running, refused,
						from, false)));
	}

	private void startFile(@NonNull String key, @NonNull ProjectPath running,
			@NonNull ProjectPath path) {
		start(new Wanted(key, StateActions.name(path), path), running,
				files -> read(files, path));
	}

	// What runs is put into storage before the other is read: a small
	// phone has no room for both.
	private void start(@NonNull Wanted wanted, @NonNull ProjectPath running,
			@NonNull Reading reading) {
		if (busy) {
			return;
		}
		busy = true;
		String own = StateActions.from(holds.projects(),
				open.get().getProject(), running);
		view.takeState((state, refused, picture) -> {
			ShaderState[] was = {state};
			main.post(() -> {
				if (refused != null) {
					busy = false;
					refuse(wanted, refused, null);
					return;
				}
				boolean kept = was[0] != null;
				ShaderState[] next = {null};
				read(wanted.key(), files -> {
					if (kept) {
						ShaderState seen = was[0].seenFrom(running);
						was[0] = null;
						before.put(seen, own, picture);
					}
					next[0] = reading.read(files);
				}, why -> {
					if (why != null || !running.equals(running())) {
						busy = false;
						drop(wanted.key());
						if (why != null) {
							refuse(wanted, why, null);
						}
						return;
					}
					String from = next[0].savedFrom();
					view.startFrom(next[0].runBy(running), no ->
							main.post(() -> {
						busy = false;
						started(wanted, running, no, from, kept);
					}));
				}, wanted);
			});
		});
	}

	// kept: what ran is put aside.
	private void started(@NonNull Wanted wanted, @NonNull ProjectPath running,
			@Nullable StateRefused refused, @Nullable String from,
			boolean kept) {
		if (refused != null && !refused.isLost()) {
			if (kept) {
				drop(wanted.key());
			}
			refuse(wanted, refused, from);
			return;
		}
		host.started();
		int undo = kept ? R.string.undo : 0;
		StateActions.Answer answer = refused != null
				? new StateActions.Answer(0, null, refused, undo,
						wanted.key(), running)
				: new StateActions.Answer(R.string.state_opened,
						wanted.name(), null, undo, wanted.key(), running);
		later(wanted.key(), files -> {
			if (kept) {
				before.take(wanted.key(), running);
			}
		}, () -> {
			found |= kept;
			host.answer(answer);
		});
	}

	private void drop(@NonNull String key) {
		later(key, files -> before.drop(), () -> {
		});
	}

	private void refuse(@NonNull Wanted wanted, @NonNull StateRefused refused,
			@Nullable String from) {
		if (refused.isOvertaken()) {
			return;
		}
		String text = refused.say(activity.getResources());
		ProjectFile file = open.get();
		ProjectPath running = running();
		switch (refused.why()) {
			case OTHER_SHADER -> {
				// The same one, edited since, is no other.
				boolean other = from != null && file != null &&
						running != null && !from.equals(StateActions.from(
						holds.projects(), file.getProject(), running));
				say(other ? R.string.state_not_from_title
						: R.string.state_no_fit_title, wanted, other
						? notFrom(wanted, from) : text, false);
			}
			case OTHER_SIZE -> say(R.string.state_no_fit_title, wanted, text,
					false);
			case UNREADABLE -> say(R.string.state_unreadable_title, wanted,
					text, wanted.file() != null);
			case NEWER -> say(R.string.state_newer_title, wanted, text, false);
			default -> say(R.string.state_not_opened_title, wanted, text,
					false);
		}
	}

	@NonNull
	private String notFrom(@NonNull Wanted wanted, @Nullable String from) {
		String shader = String.valueOf(from);
		String main = "/" + ProjectManifest.MAIN;
		return activity.getString(R.string.state_not_from, wanted.name(),
				shader.endsWith(main) ? shader.substring(0,
						shader.length() - main.length()) : shader);
	}

	private void say(@StringRes int title, @NonNull Wanted wanted,
			@NonNull String text, boolean delete) {
		if (activity.isDestroyed()) {
			return;
		}
		var dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(title, wanted.name()))
				.setMessage(text)
				.setPositiveButton(android.R.string.ok, null);
		if (delete) {
			dialog.setNegativeButton(R.string.delete,
					(d, which) -> delete(wanted));
		}
		says = dialog.show();
	}

	private void delete(@NonNull Wanted wanted) {
		holds.look(wanted.key(), opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				cannotDelete(wanted, opened.problem());
				return;
			}
			project.delete(wanted.file(), Map.of(), moved -> {
				holds.release(project);
				if (moved instanceof OpenProject.Refused refused) {
					cannotDelete(wanted, refused.reason());
				} else {
					host.changed(wanted.key());
				}
			});
		});
	}

	private void cannotDelete(@NonNull Wanted wanted,
			@Nullable String reason) {
		Message.show(activity, activity.getString(R.string.nav_cannot_delete,
				wanted.name(), reason));
	}

	@Nullable
	private String key() {
		ProjectFile file = open.get();
		return file != null ? file.getProject().id() : null;
	}

	@Nullable
	private ProjectPath running() {
		ProjectFile file = open.get();
		return file != null ? file.getProject().running() : null;
	}

	private interface Work {
		void run(@NonNull ProjectStore files);
	}

	private interface Read {
		void run(@NonNull ProjectStore files)
				throws IOException, StateRefused;
	}

	// On the projects' queue, then done here.
	private void later(@NonNull String key, @NonNull Work work,
			@NonNull Runnable done) {
		holds.projects().change(key, files -> {
			work.run(files);
			return new ProjectStore.Done(null);
		}, change -> done.run());
	}

	// As later(); done gets why it is refused, or null. The storage's own
	// reason is said here.
	private void read(@NonNull String key, @NonNull Read work,
			@NonNull Consumer<StateRefused> done, @NonNull Wanted wanted) {
		StateRefused[] why = {null};
		holds.projects().change(key, files -> {
			try {
				work.run(files);
				return new ProjectStore.Done(null);
			} catch (StateRefused e) {
				why[0] = e;
				return new ProjectStore.Done(null);
			} catch (IOException e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						String.valueOf(e.getMessage()));
			} catch (OutOfMemoryError e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						ProjectFiles.NO_MEMORY);
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				busy = false;
				drop(key);
				say(R.string.state_not_opened_title, wanted, refused.reason(),
						false);
			} else {
				done.accept(why[0]);
			}
		});
	}

	@NonNull
	private static ShaderState read(@NonNull ProjectStore files,
			@NonNull ProjectPath path) throws IOException, StateRefused {
		ProjectFiles.Read read = files.read(path);
		if (!(read instanceof ProjectFiles.Content content)) {
			throw new IOException(read instanceof ProjectFiles.Failed failed
					? failed.reason() : "the file is gone");
		}
		return ShaderStateFile.read(new ByteArrayInputStream(
				content.bytes()));
	}

	/** The states beside running, the newest first. */
	@NonNull
	static List<Saved> saved(@NonNull ProjectStore files,
			@NonNull ProjectPath running) {
		List<Saved> saved = new ArrayList<>();
		for (ProjectStore.Entry entry : list(files, running.getFolder())) {
			if (!entry.folder() && entry.name().endsWith(FileKind.STATE) &&
					!ProjectPath.isHidden(entry.name())) {
				saved.add(new Saved(StateActions.beside(running, entry.name()),
						entry.modified()));
			}
		}
		Collections.sort(saved, (a, b) -> Long.compare(b.modified(), a.modified()));
		return saved;
	}

	// None where it cannot be listed.
	@NonNull
	private static List<ProjectStore.Entry> list(@NonNull ProjectStore files,
			@NonNull String folder) {
		return files.list(folder.isEmpty() ? null : ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries
				? entries.entries() : List.of();
	}
}
