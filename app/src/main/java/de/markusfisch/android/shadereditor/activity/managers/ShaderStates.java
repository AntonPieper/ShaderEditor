package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Dialog;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Supplier;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SharedState;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.RenameDialog;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The states of a shader that keeps (keep=yes), in a sheet: a tap goes to
 * one, which writes what runs first; New and Duplicate are of the one that
 * runs, and holding one offers to rename, duplicate or delete it, with Undo.
 * Main thread only.
 */
public final class ShaderStates {
	// From here on the sheet says how much they take.
	private static final long LARGE = 100_000_000;
	// The longest side of a tile that came from elsewhere, in pixels.
	private static final int LARGEST_TILE = 1024;

	/**
	 * What a turn keeps: the Undo of the last deletion, who tells it, and the
	 * way back it closed or cut off.
	 */
	public static final class Model extends ViewModel {
		@Nullable
		private Gone gone;
		private boolean told = true;
		@Nullable
		private ShaderStates screen;
		@Nullable
		private Sought sought;
		// The sheet of a state too large to be sent, until it is put away.
		@Nullable
		private Large large;
	}

	private record Large(@NonNull Keep keep, @NonNull String name,
			@NonNull KeptStore.TooLarge why) {
	}

	// The way back that is to stand again: of which shader, with the texts it
	// had, and at which time, null for now.
	private record Sought(@NonNull String project,
			@NonNull ProjectPath running,
			@NonNull Map<ProjectPath, Text> texts,
			@Nullable GoBackSheet.Time time) {
		// Whether file still runs that shader, none of it edited.
		boolean isOf(@Nullable ProjectFile file) {
			if (file == null || !project.equals(file.getProject().id()) ||
					!running.equals(file.getProject().running())) {
				return false;
			}
			for (var text : texts.entrySet()) {
				var document = file.getProject().document(text.getKey());
				if (document != null && document.text() != text.getValue()) {
					return false;
				}
			}
			return true;
		}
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
	private final States states;
	private final Model model;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService disk = Executors.newSingleThreadExecutor();
	@Nullable
	private Snackbar said;
	@Nullable
	private BottomSheetDialog sheet;
	// How many states there are, 0 while the shader keeps none.
	private int count;
	// Which look the count is of.
	private int looks;
	@Nullable
	private Dialog largeSheet;
	// The wait for the state that is being sent.
	@Nullable
	private LongWait sending;
	// Whether the way back is being read for its sheet.
	private boolean opening;
	private volatile boolean destroyed;

	/** What else a change of the state concerns. */
	interface States {
		// It does: what was offered for the one before ends.
		void wentElsewhere();

		void restart();

		// What the shader keeps went back to then.
		void wentBack(@NonNull String then);

		// Put the code aside while the picture is looked at, or give it
		// back as it was.
		void setAside(boolean aside);

		// Send what runs with this state, whose wait goes on, or without
		// one where both are null. False where something else is being
		// shared: then nothing is done.
		boolean share(@Nullable SharedState.Outgoing state,
				@Nullable LongWait waits);

		// Open the file at entry of the folder key, which a state arrived
		// for, and have the drawer read its folder anew.
		void show(@NonNull String key, @NonNull ProjectPath entry);
	}

	ShaderStates(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open,
			@NonNull States states) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.states = states;
		model = new ViewModelProvider(activity).get(Model.class);
		model.screen = this;
		main.post(this::tell);
		main.post(this::showLarge);
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onPause(@NonNull LifecycleOwner owner) {
				if (!activity.isChangingConfigurations()) {
					model.sought = null;
				} else if (opening && model.sought == null) {
					model.sought = sought(null);
				}
			}
		});
	}

	@Nullable
	private Sought sought(@Nullable GoBackSheet.Time time) {
		ProjectFile file = open.get();
		OpenProject project = file != null ? file.getProject() : null;
		return project == null || project.running() == null ? null
				: new Sought(project.id(), project.running(),
						project.texts(), time);
	}

	/** A picture was drawn: a way back that a turn closed stands again. */
	void drawn() {
		Sought sought = model.sought;
		if (sought == null || opening) {
			return;
		}
		if (sought.isOf(open.get())) {
			showGoBack(sought);
		} else {
			model.sought = null;
		}
	}

	void destroy() {
		destroyed = true;
		if (sending != null) {
			sending.end();
		}
		if (model.screen == this) {
			model.screen = null;
		}
		// The screen made again shows it anew.
		if (largeSheet != null) {
			largeSheet.setOnDismissListener(null);
			largeSheet.dismiss();
			largeSheet = null;
		}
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
		int look = ++looks;
		ProjectFile file = open.get();
		// Of an update that is being decided nothing is kept.
		if (file == null || file.getProject().running() == null ||
				file.getProject().tries(file.getPath())) {
			return;
		}
		OpenProject project = file.getProject();
		ProjectPath running = project.running();
		project.prepare(UniformTable.builtins(), build -> {
			var plan = build != null ? build.preparation().plan() : null;
			boolean keeps = false;
			if (plan != null) {
				for (var pass : plan.passes()) {
					// What is shared makes no states of its own.
					keeps |= pass.keep() != null &&
							(pass.keep().locations() & ~pass.keep().shared()) != 0;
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
							// Not of a shader opened since.
							if (!destroyed && look == looks) {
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
				store.open(running), stem(project, running));
	}

	/** Shows the way back of what runs. */
	void showGoBack() {
		showGoBack((Sought) null);
	}

	// again: the way back to stand again, which says nothing if it cannot.
	private void showGoBack(@Nullable Sought again) {
		ProjectFile file = open.get();
		if (destroyed || file == null ||
				file.getProject().running() == null) {
			return;
		}
		Shader shader = shader(file.getProject(),
				file.getProject().running());
		if (shader == null) {
			return;
		}
		view.setHeld(true);
		opening = true;
		Keep.Way[] way = {null};
		view.onKept(shader.keep, () -> way[0] = shader.keep.way(), problem -> {
			// The screen made again asks anew.
			if (destroyed) {
				view.setHeld(false);
				return;
			}
			opening = false;
			model.sought = null;
			if (problem != null || another(shader.keep)) {
				view.setHeld(false);
				if (problem != null && again == null) {
					failed();
				}
				return;
			}
			showGoBack(shader, way[0], again != null ? again.time() : null);
		});
	}

	private void showGoBack(@NonNull Shader shader, @NonNull Keep.Way way,
			@Nullable GoBackSheet.Time wanted) {
		var keep = shader.keep;
		states.setAside(true);
		GoBackSheet.show(activity, keep, way, new GoBackSheet.Picture() {
			@Override
			public void show(@Nullable Map<String, byte[]> picture,
					@NonNull Runnable done, @NonNull Runnable ended) {
				view.preview(keep, picture, done, ended);
			}

			@Override
			public void end() {
				view.endPreview();
			}
		}, new GoBackSheet.Choice() {
			@Override
			public void earlier(int id, @NonNull String said) {
				states.setAside(false);
				goBack(shader, () -> keep.goBack(way, id), said);
			}

			@Override
			public void seconds(int place, @NonNull String said) {
				states.setAside(false);
				goBack(shader, () -> keep.goBackTo(way, place), said);
			}

			@Override
			public void turned(@Nullable GoBackSheet.Time chosen) {
				model.sought = sought(chosen);
			}
		}, () -> {
			states.setAside(false);
			view.setHeld(false);
		}, wanted);
	}

	private void goBack(@NonNull Shader shader, @NonNull Work work,
			@NonNull String said) {
		view.onKept(shader.keep, work::run, problem -> {
			view.setHeld(false);
			ShaderStates screen = model.screen;
			if (problem != null) {
				failed();
			} else if (screen != null && !screen.another(shader.keep)) {
				screen.states.wentBack(said);
			}
		});
	}

	/** Shows the sheet of what runs. */
	void show() {
		ProjectFile file = open.get();
		if (destroyed || file == null ||
				file.getProject().running() == null) {
			return;
		}
		Shader shader = shader(file.getProject(),
				file.getProject().running());
		if (shader == null) {
			return;
		}
		shoot(shader.keep, shader.store, shader.open);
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

	// Takes the picture of what runs now, for its tile, also where it is gone
	// from right after.
	private void shoot(@NonNull Keep keep, @NonNull KeptStore store,
			@NonNull KeptStore.Open open) {
		ProjectFile file = this.open.get();
		if (file != null && file.getProject().tries(file.getPath())) {
			// What is drawn is no state of it.
			return;
		}
		int turn = keep.turn();
		view.requestThumbnail(picture -> {
			if (picture == null || destroyed) {
				return;
			}
			int number;
			try {
				// Asked here: once this returns another state may run.
				number = keep.running();
			} catch (IOException e) {
				// Its tile has none.
				return;
			}
			// Else it may be of another state.
			if (turn != keep.turn()) {
				return;
			}
			disk.execute(() -> {
				try {
					store.setPicture(open, number, picture);
					main.post(() -> {
						if (sheet != null && !destroyed) {
							StatesSheet.refresh(sheet);
						}
					});
				} catch (IOException e) {
					// As above.
				}
			});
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
					() -> {
						if (!runs) {
							goTo(shader, number);
						}
					}, runs,
					List.of(List.of(
							Act.rename(activity, () -> rename(shader, number,
									name)),
							new Act(activity.getString(
									R.string.states_duplicate),
									R.drawable.ic_content_copy,
									() -> duplicate(shader, number)),
							new Act(activity.getString(R.string.share_selection),
									R.drawable.ic_share,
									() -> share(shader, number, name))),
							List.of(Act.delete(activity,
									() -> delete(shader, number, name))))));
		}
		String title = activity.getString(R.string.states_title);
		if (size >= LARGE) {
			title = activity.getString(R.string.states_title_size, title,
					Formatter.formatShortFileSize(activity, size));
		}
		String runningName = "";
		for (KeptStore.State state : states) {
			if (state.number() == running) {
				runningName = name(shader, state);
			}
		}
		String named = runningName;
		sheet = StatesSheet.show(activity, title, List.of(
				new Act(activity.getString(R.string.states_new),
						R.drawable.ic_add, () -> begin(shader)),
				new Act(activity.getString(R.string.states_duplicate),
						R.drawable.ic_content_copy,
						() -> duplicate(shader, running)),
				new Act(activity.getString(R.string.share_selection),
						R.drawable.ic_share,
						() -> share(shader, running, named))), tiles);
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
		return written == 0 ? null : ChangeTimes.ago(activity, written,
				System.currentTimeMillis()).toString();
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

	// Once what runs was written; then runs after on success. Where another
	// state runs then, the screen there is now hears of it.
	private void work(@NonNull Shader shader, @NonNull Work work,
			@Nullable Runnable after) {
		int turn = shader.keep.turn();
		view.onKept(shader.keep, work::run, problem -> {
			ShaderStates screen = model.screen;
			if (problem == null && screen != null &&
					turn != shader.keep.turn() && !screen.another(shader.keep)) {
				screen.states.wentElsewhere();
			}
			if (problem != null) {
				failed();
			} else if (after != null) {
				after.run();
			}
		});
	}

	private void failed() {
		if (!destroyed) {
			Message.show(activity, R.string.states_failed);
		}
	}

	// Whether another shader than keep's runs now: a sheet can outlive its
	// shader, and nothing of another one is to end or start anew then. No
	// other one does while the screen is still made.
	private boolean another(@NonNull Keep keep) {
		ProjectFile file = open.get();
		OpenProject project = file != null ? file.getProject() : null;
		ProjectPath running = project != null ? project.running() : null;
		return running != null &&
				holds.picture(project, running).keep() != keep;
	}

	private void goTo(@NonNull Shader shader, int number) {
		work(shader, () -> shader.keep.goTo(number), null);
	}

	// One that nobody touched starts anew as with Restart, which has Undo:
	// it may hold a picture that came without a finger.
	private void begin(@NonNull Shader shader) {
		int turn = shader.keep.turn();
		work(shader, () -> shader.keep.begin(), () -> {
			if (turn == shader.keep.turn() && !destroyed &&
					!another(shader.keep)) {
				states.restart();
			}
		});
	}

	// What another phone sent as the tile, or null where that is no picture
	// of the size of one: a few KB can be one that no memory holds.
	@Nullable
	private static byte[] tile(@Nullable byte[] shot) {
		if (shot == null) {
			return null;
		}
		var bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(shot, 0, shot.length, bounds);
		return bounds.outWidth > 0 && bounds.outWidth <= LARGEST_TILE &&
				bounds.outHeight > 0 && bounds.outHeight <= LARGEST_TILE
				? shot : null;
	}

	// What keep=yes marks in what runs goes along, of the state number.
	private void share(@NonNull Shader shader, int number,
			@NonNull String name) {
		// Where what is shared is put, which is emptied after a day: a send
		// that never ends leaves no copy for good.
		var folder = new File(activity.getCacheDir(),
				"share/state-" + System.nanoTime());
		SharedState.Outgoing[] out = {null};
		var cancelled = new AtomicBoolean();
		var waits = new LongWait(activity, R.string.states_writing,
				() -> cancelled.set(true));
		sending = waits;
		waits.show();
		view.onKept(shader.keep, () -> out[0] = shader.keep.share(number,
				view.keptNames(shader.keep), name, folder, cancelled),
				problem -> {
			if (problem != null || destroyed || waits.isCancelled() ||
					another(shader.keep)) {
				waits.end();
			}
			if (waits.isCancelled()) {
				if (out[0] != null) {
					out[0].discard();
				}
			} else if (problem instanceof KeptStore.NoRoom room) {
				if (!destroyed) {
					Message.show(activity, activity.getString(
							R.string.not_shared, activity.getString(
									R.string.said_needs_room,
									SizeWords.of(activity, room.bytes))));
				}
			} else if (problem instanceof KeptStore.TooLarge large) {
				// A turn may have come while it was measured.
				model.large = new Large(shader.keep, name, large);
				if (model.screen != null) {
					model.screen.showLarge();
				}
			} else if (problem != null) {
				failed();
			} else if (destroyed || another(shader.keep)) {
				out[0].discard();
			} else {
				states.share(out[0], waits);
			}
		});
	}

	/** What runs may be another shader now: nothing stands over that one. */
	void ran() {
		if (largeSheet != null && model.large != null &&
				another(model.large.keep)) {
			largeSheet.dismiss();
		}
	}

	// Says how large the state is, and offers the shader without it.
	private void showLarge() {
		Large large = model.large;
		if (destroyed || largeSheet != null || large == null) {
			return;
		} else if (another(large.keep)) {
			model.large = null;
			return;
		}
		largeSheet = ShareSheet.tooLarge(activity, large.name, large.why,
				() -> states.share(null, null), () -> {
					largeSheet = null;
					model.large = null;
				});
	}

	/**
	 * Take in the state zip carries: it joins the shader of the same files
	 * and runs, else the shader is added with it. done runs in the end, and
	 * discards zip. Cancelling zip gives it up: no state comes of it then,
	 * but a shader that was added by then stays.
	 */
	void takeIn(@NonNull Unzip zip, @NonNull Runnable done) {
		String library = holds.projects().libraryKey();
		SharedState state = zip.state();
		if (library == null || state == null) {
			done.run();
			Message.show(activity, activity.getString(
					R.string.states_not_taken, SaidWords.of(activity,
							Said.of(Said.Kind.NO_LIBRARY_LISTING))));
			return;
		}
		holds.projects().arrive(zip, library, arrival -> {
			if (destroyed) {
				if (zip.isCancelled()) {
					done.run();
				}
				return;
			} else if (zip.isCancelled()) {
				done.run();
				if (arrival.added() && arrival.problem() == null) {
					onlyShader(arrival);
				}
				return;
			} else if (arrival.problem() != null) {
				done.run();
				Message.show(activity, activity.getString(
						R.string.states_not_taken,
						SaidWords.of(activity, arrival.problem())));
				return;
			}
			holds.look(arrival.key(), opened -> {
				OpenProject project = opened.project();
				// The screen made again starts it over.
				if (destroyed) {
					if (project != null) {
						holds.release(project);
					}
				} else if (project == null) {
					done.run();
					failed();
				} else {
					join(project, arrival, state, zip, done);
				}
			});
		});
	}

	// The shader is there, and its state was given up.
	private void onlyShader(@NonNull Projects.Arrival arrival) {
		states.show(arrival.key(), arrival.entry());
		Message.show(activity, R.string.states_cancelled_shader);
	}

	// What runs is written, so that it is known whether it holds the same;
	// then the state is added, off the thread that draws, and gone to as by
	// a tap.
	private void join(@NonNull OpenProject project,
			@NonNull Projects.Arrival arrival, @NonNull SharedState state,
			@NonNull Unzip zip, @NonNull Runnable done) {
		Keep keep = holds.picture(project, arrival.entry()).keep();
		KeptStore store = holds.projects().kept(arrival.key());
		if (store == null) {
			holds.release(project);
			done.run();
			failed();
			return;
		}
		KeptStore.Open open = store.open(arrival.entry());
		// A name the app gave says nothing, and this phone may have it: the
		// state is then called as the next one here is.
		String stem = stem(project, arrival.entry());
		String sent = state.name();
		String own = sent == null || sent.matches(Pattern.quote(
				stem(project, state.entry())) +
				"( [0-9]+)?") ? null : sent;
		if (!another(keep)) {
			// The state that arrives takes its place.
			shoot(keep, store, open);
		}
		view.onKept(keep, keep::settle, unwritten -> {
			if (zip.isCancelled()) {
				holds.release(project);
				done.run();
				if (!destroyed && arrival.added()) {
					onlyShader(arrival);
				}
				return;
			}
			if (destroyed || unwritten != null) {
				holds.release(project);
				if (!destroyed) {
					done.run();
					failed();
				}
				return;
			}
			disk.execute(() -> {
				KeptStore.Arrived arrived = null;
				try {
					arrived = store.arrive(open, arrival.values(),
							// Without its bytes it is not added at all.
							value -> zip.isCancelled() ? null
									: state.bytes(value),
							own, tile(state.shot()), arrival.added());
					// Given up as the last of it was written.
					if (zip.isCancelled() && arrived.added()) {
						store.remove(open, arrived.number());
					}
					if (arrived.added() && arrived.number() == arrived.ran()) {
						keep.forget();
					}
				} catch (IOException | OutOfMemoryError e) {
					arrived = null;
				}
				KeptStore.Arrived result = arrived;
				main.post(() -> {
					if (destroyed) {
						holds.release(project);
						if (zip.isCancelled()) {
							done.run();
						}
					} else if (zip.isCancelled()) {
						holds.release(project);
						done.run();
						if (arrival.added()) {
							onlyShader(arrival);
						}
					} else if (result == null) {
						holds.release(project);
						done.run();
						if (arrival.added()) {
							states.show(arrival.key(), arrival.entry());
							Message.show(activity,
									R.string.states_only_shader);
						} else {
							failed();
						}
					} else {
						goToArrived(project, arrival, keep, store, open,
								result, result.name() != null ? result.name()
										: result.number() == 1 ? stem
										: stem + " " + result.number(), stem, done);
					}
				});
			});
		});
	}

	private void goToArrived(@NonNull OpenProject project,
			@NonNull Projects.Arrival arrival, @NonNull Keep keep,
			@NonNull KeptStore store, @NonNull KeptStore.Open open,
			@NonNull KeptStore.Arrived arrived, @NonNull String name,
			@NonNull String stem, @NonNull Runnable done) {
		view.onKept(keep, () -> {
			try {
				keep.goTo(arrived.number());
			} catch (IOException e) {
				// Then it did not arrive at all.
				if (arrived.added()) {
					store.remove(open, arrived.number());
				}
				throw e;
			}
		}, problem -> {
			done.run();
			holds.release(project);
			if (problem != null) {
				failed();
				return;
			}
			ShaderStates screen = model.screen;
			if (screen == null) {
				return;
			}
			screen.states.show(arrival.key(), arrival.entry());
			screen.states.wentElsewhere();
			if (arrival.added()) {
				Message.show(screen.activity, screen.activity.getString(
						R.string.states_shader_added, stem));
			} else if (arrived.added() || arrived.number() != arrived.ran()) {
				screen.offerArrived(keep, arrived, name);
			} else {
				Message.show(screen.activity, screen.activity.getString(
						R.string.library_was_there, stem));
			}
		});
	}

	// The message with Undo of a state that joined a shader, or of going
	// back to one it had.
	private void offerArrived(@NonNull Keep keep,
			@NonNull KeptStore.Arrived arrived, @NonNull String name) {
		said = Message.make(activity, activity.getString(
				arrived.added() ? R.string.states_added
						: R.string.go_back_went, name), Snackbar.LENGTH_LONG);
		Message.hold(said.setAction(R.string.undo, v -> {
			view.onKept(keep, () -> {
				if (arrived.added()) {
					keep.drop(arrived.number(), arrived.ran());
				} else {
					keep.goTo(arrived.ran());
				}
			},
					problem -> {
						ShaderStates screen = model.screen;
						if (screen == null) {
							return;
						} else if (problem != null) {
							screen.failed();
						} else if (!screen.another(keep)) {
							screen.states.wentElsewhere();
						}
					});
		}));
	}

	private void duplicate(@NonNull Shader shader, int number) {
		work(shader, () -> shader.keep.copy(number), this::show);
	}

	private void rename(@NonNull Shader shader, int number,
			@NonNull String name) {
		RenameDialog.show(activity, R.string.nav_rename, R.string.nav_rename,
				name, null, null, null, to -> {
			String trimmed = to.trim();
			if (!trimmed.isEmpty() && !destroyed) {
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
			// Also where the screen turned meanwhile.
			model.gone = new Gone(shader.keep, deleted[0], name);
			model.told = false;
			if (model.screen != null) {
				model.screen.tell();
			}
		});
	}

	private void tell() {
		Gone gone = model.gone;
		if (destroyed || model.told || gone == null) {
			return;
		}
		model.told = true;
		offer(gone, activity.getString(R.string.nav_deleted, gone.name));
	}

	// The message with Undo, which is offered until it was done.
	private void offer(@NonNull Gone gone, @NonNull String text) {
		said = Message.make(activity, text, Snackbar.LENGTH_LONG);
		Message.hold(said.setAction(R.string.undo, v -> {
			int turn = gone.keep.turn();
			view.onKept(gone.keep, () -> gone.keep.restore(gone.deleted),
					problem -> {
						ShaderStates screen = model.screen;
						if (problem == null) {
							if (model.gone == gone) {
								model.gone = null;
							}
							if (screen != null && turn != gone.keep.turn() &&
									!screen.another(gone.keep)) {
								screen.states.wentElsewhere();
							}
						} else if (screen != null && model.gone == gone) {
							screen.offer(gone, screen.activity.getString(
									R.string.states_failed));
						}
					});
		}));
	}

	// What the shader of project is called.
	@NonNull
	private static String stem(@NonNull OpenProject project,
			@NonNull ProjectPath running) {
		return Naming.stem(Kept.of(project.id()).called(running.toString(),
				project.name()), "main");
	}
}
