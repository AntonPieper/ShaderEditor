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
	// Any number: one that was cancelled may still end when the next begins.
	private static final Executor BESIDE = Executors.newCachedThreadPool();

	// Of the process: it goes on over every new screen, and the front one tells.
	@Nullable
	private static Job job;
	@Nullable
	private static StateSending front;

	private final AppCompatActivity activity;
	private final Projects projects;
	private final LibraryShare share;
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
		front = this;
		var app = activity.getApplicationContext();
		BESIDE.execute(() -> Leftovers.sweep(projects, app.getCacheDir(),
				app.getNoBackupFilesDir()));
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onStart(@NonNull LifecycleOwner owner) {
				show();
			}
		});
	}

	boolean isBusy() {
		return job != null;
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
		Job started = new Job(projects,
				new File(activity.getCacheDir(), LibraryShare.FOLDER),
				project.id(), library || file.isSingle() ? null
				: project.name(), library, file.getQuality());
		job = started;
		project.share(UniformTable.builtins(), project.running(),
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> {
					if (shared == null) {
						started.end(null, problem);
					} else {
						started.shared = shared;
						started.next();
					}
				});
		show();
		return started;
	}

	void destroy() {
		destroyed = true;
		if (front == this) {
			front = null;
			// No screen is to come that would tell of it.
			if (activity.isFinishing() && job != null) {
				job.cancel();
			}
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
		Job of = job;
		if (destroyed || of == null || !activity.getLifecycle()
				.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
			return;
		} else if (of.ended) {
			unwait();
			job = null;
			if (of.zip != null) {
				share.share(of.zip, activity.getString(
						R.string.share_with_state, of.state.name()), null);
			} else if (of.problem != null) {
				share.failed(of.problem);
			} else {
				Message.show(activity, R.string.states_failed);
			}
		} else if (of.asks()) {
			unwait();
			if (question == null) {
				question = share.ask(of.shared.missing(), List.of(), () -> {
					of.agreed = true;
					of.next();
					show();
				});
				question.setOnDismissListener(d -> {
					question = null;
					if (!destroyed && !of.agreed) {
						of.cancel();
					}
				});
			}
		} else if (waits == null) {
			waits = new LongWait(activity, R.string.states_writing, () -> {
				waits = null;
				of.cancel();
			});
			waits.setDone(of.percent);
			waits.show();
		}
	}

	/** A state on its way, of no screen. */
	static final class Job {
		private final Handler main = new Handler(Looper.getMainLooper());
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

		private Job(@NonNull Projects projects,
				@NonNull File folder, @NonNull String id,
				@Nullable String root, boolean library, float quality) {
			this.projects = projects;
			this.folder = folder;
			this.id = id;
			this.root = root;
			this.library = library;
			this.quality = quality;
		}

		/** The state to go along, null where it cannot be had. */
		void pinned(@Nullable SharedState.Outgoing pinned,
				@Nullable Said why) {
			state = pinned;
			if (pinned == null) {
				end(null, why);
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
			if (job == this) {
				job = null;
				if (front != null) {
					front.unwait();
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
			if (job == this && front != null) {
				front.show();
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
					if (job == this && front != null && front.waits != null) {
						front.waits.setDone(now);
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
