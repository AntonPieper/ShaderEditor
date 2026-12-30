package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Leftovers;
import de.markusfisch.android.shadereditor.project.LibrarySettings;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SharedState;
import de.markusfisch.android.shadereditor.project.Sharing;
import de.markusfisch.android.shadereditor.project.StoreProblem;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Sends what runs with one state of it, one at a time. The ZIP is written
 * from the store on a thread of its own, also while the app is left or its
 * screen is made again; what came of it waits for a screen that is seen. An
 * ended process leaves nothing to go on with. Call it on the main thread.
 */
final class StateSending {
	/** What a turn keeps: the one on its way, and who tells of it. */
	public static final class Model extends ViewModel {
		@Nullable
		private Job job;
		@Nullable
		private StateSending screen;

		@Override
		protected void onCleared() {
			if (job != null) {
				job.cancel();
			}
		}
	}

	// Any number: one that was cancelled may still end when the next begins.
	private static final Executor BESIDE = Executors.newCachedThreadPool();

	private final AppCompatActivity activity;
	private final Projects projects;
	private final LibraryShare share;
	private final Model model;
	@Nullable
	private LongWait waits;
	@Nullable
	private Dialog question;
	private boolean destroyed;

	StateSending(@NonNull AppCompatActivity activity,
			@NonNull Projects projects, @NonNull LibraryShare share) {
		this.activity = activity;
		this.projects = projects;
		this.share = share;
		model = new ViewModelProvider(activity).get(Model.class);
		model.screen = this;
		File cache = activity.getCacheDir();
		BESIDE.execute(() -> Leftovers.sweep(projects, cache));
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onStart(@NonNull LifecycleOwner owner) {
				show();
			}
		});
	}

	boolean isBusy() {
		return model.job != null;
	}

	/**
	 * Begin to send what runs of file, or null where nothing does; the state
	 * is still to be told.
	 */
	@Nullable
	Job begin(@NonNull ProjectFile file, @Nullable String key) {
		OpenProject project = file.getProject();
		if (project.running() == null) {
			return null;
		}
		boolean library = projects.isLibrary(key);
		Job job = new Job(model, projects,
				new File(activity.getCacheDir(), LibraryShare.FOLDER),
				project.id(), library || file.isSingle() ? null
				: project.name(), library, file.getQuality());
		model.job = job;
		project.share(UniformTable.builtins(), project.running(),
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> {
					if (shared == null) {
						job.end(null, problem);
					} else {
						job.shared = shared;
						job.next();
					}
				});
		show();
		return job;
	}

	void destroy() {
		destroyed = true;
		if (model.screen == this) {
			model.screen = null;
		}
		unwait();
		if (question != null) {
			question.dismiss();
		}
	}

	private void unwait() {
		if (waits != null) {
			waits.end();
			waits = null;
		}
	}

	private void show() {
		Job job = model.job;
		if (destroyed || job == null || !activity.getLifecycle()
				.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
			return;
		} else if (job.ended) {
			unwait();
			model.job = null;
			if (job.zip != null) {
				share.share(job.zip, activity.getString(
						R.string.share_with_state, job.state.name()), null);
			} else if (job.problem != null) {
				share.failed(job.problem);
			} else {
				Message.show(activity, R.string.states_failed);
			}
		} else if (job.asks()) {
			unwait();
			if (question == null) {
				question = share.ask(job.shared.missing(), List.of(), () -> {
					job.agreed = true;
					job.next();
					show();
				});
				question.setOnDismissListener(d -> {
					question = null;
					if (!destroyed && !job.agreed) {
						job.cancel();
					}
				});
			}
		} else if (waits == null) {
			waits = new LongWait(activity, R.string.states_writing, () -> {
				waits = null;
				job.cancel();
			});
			waits.setDone(job.percent);
			waits.show();
		}
	}

	/** A state on its way, of no screen. */
	static final class Job {
		private final Handler main = new Handler(Looper.getMainLooper());
		private final Model model;
		private final Projects projects;
		private final File folder;
		private final String id;
		@Nullable
		private final String root;
		private final boolean library;
		private final float quality;
		private volatile boolean cancelled;
		// What is sent and the state that goes along, once each is known.
		@Nullable
		private Sharing shared;
		@Nullable
		private SharedState.Outgoing state;
		// That something is missing, see asks().
		private boolean agreed;
		private boolean writing;
		private volatile int percent;
		// Then zip is there, or problem says why not, or no one can.
		private boolean ended;
		@Nullable
		private File zip;
		@Nullable
		private Said problem;

		private Job(@NonNull Model model, @NonNull Projects projects,
				@NonNull File folder, @NonNull String id,
				@Nullable String root, boolean library, float quality) {
			this.model = model;
			this.projects = projects;
			this.folder = folder;
			this.id = id;
			this.root = root;
			this.library = library;
			this.quality = quality;
		}

		/** The state to go along, null where it cannot be had. */
		void pinned(@Nullable SharedState.Outgoing pinned) {
			state = pinned;
			if (pinned == null) {
				end(null, null);
			} else if (cancelled || ended) {
				release();
			} else {
				next();
			}
		}

		boolean isCancelled() {
			return cancelled;
		}

		/** Nothing is sent, and nothing of it stays. */
		void cancel() {
			cancelled = true;
			if (model.job == this) {
				model.job = null;
				if (model.screen != null) {
					model.screen.unwait();
				}
			}
			if (zip != null) {
				BESIDE.execute(() -> Sharing.discard(zip));
			} else if (!writing && state != null) {
				release();
			}
		}

		private void release() {
			BESIDE.execute(state.pinned()::release);
		}

		// Whether something it reads is missing and nobody agreed to that.
		private boolean asks() {
			return state != null && shared != null && !agreed &&
					!shared.missing().isEmpty();
		}

		private void shown() {
			if (model.job == this && model.screen != null) {
				model.screen.show();
			}
		}

		private void next() {
			if (cancelled || ended || writing || state == null ||
					shared == null) {
				return;
			} else if (asks()) {
				shown();
				return;
			}
			writing = true;
			LibrarySettings[] settings = {null};
			projects.onLibrary(files -> {
				settings[0] = library ? files.settings() : null;
				return null;
			}, Said::told, why -> BESIDE.execute(() -> write(settings[0], why)));
		}

		private void write(@Nullable LibrarySettings settings,
				@Nullable Said unread) {
			File written = null;
			Said why = unread;
			try {
				long lacks = state.pinned().lacks();
				if (lacks > 0) {
					why = Said.of(Said.Kind.NEEDS_ROOM,
							(lacks + 999_999) / 1_000_000);
				} else if (why == null) {
					written = shared.write(folder, LibraryShare.name(id,
									shared.entry(), root), root, settings,
							quality, BuildConfig.VERSION_NAME,
							System.currentTimeMillis(), state, this::goesOn);
				}
			} catch (IOException e) {
				why = StoreProblem.said(e);
			} catch (RuntimeException e) {
				why = Said.reason(e.toString());
			} catch (OutOfMemoryError e) {
				why = Said.of(Said.Kind.OUT_OF_MEMORY);
			} finally {
				state.pinned().release();
			}
			File made = written;
			Said problem = why;
			main.post(() -> end(made, problem));
		}

		// Asked again and again while it is written.
		private boolean goesOn() {
			int now = state.pinned().percent();
			if (now != percent) {
				percent = now;
				main.post(() -> {
					if (model.job == this && model.screen != null &&
							model.screen.waits != null) {
						model.screen.waits.setDone(now);
					}
				});
			}
			return !cancelled;
		}

		private void end(@Nullable File zip, @Nullable Said problem) {
			if (ended) {
				return;
			}
			ended = true;
			this.zip = zip;
			this.problem = problem;
			if (cancelled) {
				// It was whole just then.
				cancel();
			} else {
				if (!writing && state != null) {
					release();
				}
				shown();
			}
		}
	}
}
