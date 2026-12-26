package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.text.format.Formatter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Supplier;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.RenameDialog;

/**
 * The states of a shader that keeps (keep=yes), in a sheet: a tap goes to
 * one, which writes what runs first; New and Duplicate are of the one that
 * runs, and holding one offers to rename, duplicate or delete it, with Undo.
 * Main thread only.
 */
public final class ShaderStates {
	// From here on the sheet says how much they take.
	private static final long LARGE = 100_000_000;

	/** What a turn keeps: the Undo of the last deletion. */
	public static final class Model extends ViewModel {
		@Nullable
		private Gone gone;
		private boolean told = true;
	}

	private record Gone(@NonNull Keep keep, @NonNull Keep.Deleted deleted,
			@NonNull String name) {
	}

	// What the shader that runs keeps, and where.
	private record Shader(@NonNull Keep keep, @NonNull KeptStore store,
			@NonNull KeptStore.Open open, @NonNull String stem) {
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final ShaderViewManager view;
	private final Supplier<ProjectFile> open;
	// A state is gone to: what was offered for the one before ends.
	private final Runnable wentElsewhere;
	private final Model model;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService disk = Executors.newSingleThreadExecutor();
	@Nullable
	private Snackbar said;
	// How many states there are, 0 while the shader keeps none.
	private int count;
	private boolean destroyed;

	ShaderStates(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open,
			@NonNull Runnable wentElsewhere) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.wentElsewhere = wentElsewhere;
		model = new ViewModelProvider(activity).get(Model.class);
		main.post(this::tell);
	}

	void destroy() {
		destroyed = true;
		// A turn tells it again, as its Undo is not to be lost.
		if (said != null && said.isShownOrQueued()) {
			model.told = false;
		}
		disk.shutdown();
	}

	/** How many states the sheet's entry shows, 0 for no entry. */
	int count() {
		return count;
	}

	/** Looks whether what runs keeps anything, then runs changed. */
	void look(@NonNull Runnable changed) {
		count = 0;
		ProjectFile file = open.get();
		if (file == null || file.getProject().running() == null) {
			return;
		}
		OpenProject project = file.getProject();
		ProjectPath running = project.running();
		project.prepare(UniformTable.builtins(), build -> {
			var plan = build != null ? build.preparation().plan() : null;
			boolean keeps = false;
			if (plan != null) {
				for (var pass : plan.passes()) {
					keeps |= pass.keep() != null;
				}
			}
			Shader shader = shader(project, running);
			// A text that does not parse says nothing of it: what is kept
			// does.
			boolean unsaid = plan == null;
			boolean kept = keeps;
			if (shader != null && !destroyed) {
				disk.execute(() -> {
					try {
						if (!kept && !(unsaid &&
								shader.store.size(shader.open) > 0)) {
							return;
						}
						int found = shader.keep.states().size();
						main.post(() -> {
							if (!destroyed) {
								count = found;
								changed.run();
							}
						});
					} catch (IOException e) {
						// No entry: nothing can be done with them now.
					}
				});
			}
		});
	}

	@Nullable
	private Shader shader(@NonNull OpenProject project,
			@NonNull ProjectPath running) {
		KeptStore store = holds.projects().kept(project.id());
		return store == null ? null : new Shader(
				holds.picture(project, running).keep(), store,
				store.open(running), StateActions.stem(running,
						project.name()));
	}

	/** Shows the sheet of what runs. */
	void show() {
		ProjectFile file = open.get();
		if (file == null || file.getProject().running() == null) {
			return;
		}
		Shader shader = shader(file.getProject(),
				file.getProject().running());
		if (shader == null) {
			return;
		}
		// Of what runs now, for its tile and for the one it is gone from.
		view.requestThumbnail(picture -> {
			if (picture != null) {
				disk.execute(() -> {
					try {
						shader.store.setPicture(shader.open,
								shader.keep.running(), picture);
					} catch (IOException e) {
						// Its tile has none.
					}
				});
			}
		});
		disk.execute(() -> {
			try {
				int running = shader.keep.running();
				List<KeptStore.State> states = shader.keep.states();
				long size = shader.store.size(shader.open);
				main.post(() -> show(shader, running, states, size));
			} catch (IOException e) {
				main.post(this::failed);
			}
		});
	}

	private void show(@NonNull Shader shader, int running,
			@NonNull List<KeptStore.State> states, long size) {
		if (destroyed) {
			return;
		}
		List<StatesSheet.Tile> tiles = new ArrayList<>();
		for (KeptStore.State state : states) {
			int number = state.number();
			String name = name(shader, state);
			boolean runs = number == running;
			tiles.add(new StatesSheet.Tile(name,
					runs ? activity.getString(R.string.states_running)
							: when(state.written()),
					() -> picture(shader, number),
					() -> goTo(shader, number), runs,
					List.of(List.of(
							Act.rename(activity, () -> rename(shader, number,
									name)),
							new Act(activity.getString(
									R.string.states_duplicate),
									R.drawable.ic_content_copy,
									() -> duplicate(shader, number))),
							List.of(Act.delete(activity,
									() -> delete(shader, number, name))))));
		}
		String title = activity.getString(R.string.states_title);
		if (size >= LARGE) {
			title = activity.getString(R.string.states_title_size, title,
					Formatter.formatShortFileSize(activity, size));
		}
		StatesSheet.show(activity, title, List.of(
				new Act(activity.getString(R.string.states_new),
						R.drawable.ic_add, () -> work(shader, () -> shader.keep.begin(),
								null)),
				new Act(activity.getString(R.string.states_duplicate),
						R.drawable.ic_content_copy,
						() -> duplicate(shader, running))), tiles);
	}

	@NonNull
	private static String name(@NonNull Shader shader,
			@NonNull KeptStore.State state) {
		return state.name() != null ? state.name()
				: state.number() == 1 ? shader.stem
				: shader.stem + " " + state.number();
	}

	@Nullable
	private String when(long written) {
		return written == 0 ? null : DateUtils.getRelativeTimeSpanString(
				written, System.currentTimeMillis(),
				DateUtils.MINUTE_IN_MILLIS).toString();
	}

	@Nullable
	private static byte[] picture(@NonNull Shader shader, int number) {
		try {
			return shader.store.picture(shader.open, number);
		} catch (IOException e) {
			return null;
		}
	}

	private interface Work {
		void run() throws IOException;
	}

	// Once what runs was written; then runs after on success.
	private void work(@NonNull Shader shader, @NonNull Work work,
			@Nullable Runnable after) {
		view.onKept(shader.keep, work::run, problem -> {
			if (destroyed) {
				return;
			}
			if (problem != null) {
				failed();
				return;
			}
			wentElsewhere.run();
			if (after != null) {
				after.run();
			}
		});
	}

	private void failed() {
		if (!destroyed) {
			Message.show(activity, R.string.states_failed);
		}
	}

	private void goTo(@NonNull Shader shader, int number) {
		work(shader, () -> shader.keep.goTo(number), null);
	}

	private void duplicate(@NonNull Shader shader, int number) {
		work(shader, () -> shader.keep.copy(number), this::show);
	}

	private void rename(@NonNull Shader shader, int number,
			@NonNull String name) {
		RenameDialog.show(activity, R.string.nav_rename, R.string.nav_rename,
				name, null, null, null, to -> {
			String trimmed = to.trim();
			if (!trimmed.isEmpty()) {
				disk.execute(() -> {
					try {
						shader.store.name(shader.open, number, trimmed);
						main.post(this::show);
					} catch (IOException e) {
						main.post(this::failed);
					}
				});
			}
		});
	}

	private void delete(@NonNull Shader shader, int number,
			@NonNull String name) {
		Keep.Deleted[] deleted = {null};
		work(shader, () -> deleted[0] = shader.keep.delete(number), () -> {
			model.gone = new Gone(shader.keep, deleted[0], name);
			model.told = false;
			tell();
		});
	}

	private void tell() {
		Gone gone = model.gone;
		if (destroyed || model.told || gone == null) {
			return;
		}
		model.told = true;
		said = Message.make(activity, activity.getString(R.string.nav_deleted,
				gone.name), Snackbar.LENGTH_LONG);
		Message.hold(said.setAction(R.string.undo, v -> {
			model.gone = null;
			view.onKept(gone.keep, () -> gone.keep.restore(gone.deleted),
					problem -> {
						if (problem != null) {
							failed();
						}
					});
		}));
	}
}
