package de.markusfisch.android.shadereditor.activity.managers;

import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.os.BundleCompat;
import androidx.core.util.Consumer;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.UUID;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Opens a ZIP like a folder: the chooser of a folder asks where to,
 * while the ZIP is read behind it, and shows how far it is; then the
 * drawer shows the new folder. One at a time. It belongs to the process,
 * so it goes on over a new screen, and what became of it waits for a
 * screen that is seen. A process that ended starts over with the
 * chooser as it was. Call it on the main thread.
 */
final class ZipOpening {
	interface Host {
		/**
		 * Show the chooser, as it was saved in state if that is not null.
		 *
		 * @param chosen    gets the folder, as often as one is chosen
		 * @param dismissed runs once the chooser is gone
		 */
		@NonNull
		FolderChooser choose(@Nullable Bundle state,
				@NonNull Consumer<Level> chosen,
				@NonNull Runnable dismissed);

		/** Show the new folder at path of key. */
		void onUnpacked(@NonNull String key, @NonNull ProjectPath path);

		/**
		 * Take in the state zip carries, then run done, which also
		 * discards it. It goes to no folder that somebody chooses.
		 */
		void onState(@NonNull Unzip zip, @NonNull Runnable done);
	}

	private static final class Job {
		private final Uri uri;
		// Tells it from every other, over processes.
		private final String id;
		// Until its provider says it: from its address.
		private String name;
		private Unzip zip;
		private boolean read;
		// How much of its state is taken in.
		private int percent;
		// Why it cannot be unpacked anywhere.
		@Nullable
		private Said unusable;
		// Where it goes, once chosen, and why that refused it.
		@Nullable
		private Level into;
		@Nullable
		private Said refused;
		private int written;
		@Nullable
		private Unzip.Result done;
		// It says that it carries a state: nobody chooses where that goes.
		private boolean state;

		private Job(@NonNull Uri uri, @NonNull String name,
				@NonNull String id) {
			this.uri = uri;
			this.id = id;
			this.name = name;
		}
	}

	private static final String URI = "uri";
	private static final String ID = "id";
	private static final String NAME = "name";
	private static final String CHOOSER = "chooser";

	@Nullable
	private static Job job;
	// Ended, but what it left could not be removed: still to be said.
	@Nullable
	private static Job left;
	// What the process before left and could not be removed: likewise.
	@Nullable
	private static Said stays;
	// The one of the screen in front.
	@Nullable
	private static ZipOpening front;

	private final AppCompatActivity activity;
	private final Projects projects;
	private final Host host;
	@Nullable
	private FolderChooser chooser;
	// The chooser as it was, until it is shown again.
	@Nullable
	private Bundle saved;
	// Whether the library is known, where a ZIP goes by default.
	private boolean ready;
	private boolean destroyed;
	// The job whose state this screen takes in, so that the one made again
	// starts it over.
	@Nullable
	private Job taking;
	// The wait for a state, which is read and then taken in.
	@Nullable
	private LongWait waits;

	ZipOpening(@NonNull AppCompatActivity activity,
			@NonNull Projects projects, @NonNull Host host) {
		this.activity = activity;
		this.projects = projects;
		this.host = host;
		front = this;
		projects.sweepUnzips(ZipOpening::stays);
	}

	/** Go on with what the screen before had, saved in state, if any. */
	void restore(@Nullable Bundle state) {
		if (state != null) {
			Uri uri = BundleCompat.getParcelable(state, URI, Uri.class);
			String id = state.getString(ID, "");
			// It may have been done after this was saved.
			if (job == null && uri != null &&
					!ShaderEditorApp.preferences.wasUnpacked(id)) {
				start(uri, state.getString(NAME, ""), id);
			}
			if (job != null) {
				saved = state.getBundle(CHOOSER);
			}
		}
		// What is done while nobody looks waits: the state saved then has
		// the ZIP still.
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onStart(@NonNull LifecycleOwner owner) {
				show();
			}
		});
	}

	@Nullable
	Bundle save() {
		if (job == null) {
			return null;
		}
		Bundle state = new Bundle();
		state.putParcelable(URI, job.uri);
		state.putString(NAME, job.name);
		state.putString(ID, job.id);
		Bundle chosen = saved;
		if (chooser != null) {
			chosen = new Bundle();
			chooser.save(chosen);
		}
		state.putBundle(CHOOSER, chosen);
		return state;
	}

	/** The library is known. */
	void setReady() {
		ready = true;
		show();
	}

	void destroy() {
		destroyed = true;
		unwait();
		if (front == this) {
			front = null;
			// Not asked for by any screen to come.
			if (activity.isFinishing() && job != null && job.into == null) {
				drop();
			}
		}
	}

	/** Whether a folder is being chosen for a ZIP. */
	boolean isChoosing() {
		return chooser != null;
	}

	/** Open the ZIP at uri, called name if that is known. */
	void open(@NonNull Uri uri, @Nullable String name) {
		if (job != null && job.into != null) {
			if (!destroyed) {
				Message.show(activity, activity.getString(
						R.string.nav_unpack_waits, job.name));
			}
			return;
		}
		if (job != null) {
			// Another was shared before a folder was chosen.
			drop();
			if (front != null) {
				front.close();
			}
		}
		String last = uri.getLastPathSegment();
		start(uri, name != null && !name.trim().isEmpty() ? name
				: last != null ? last.substring(last.lastIndexOf('/') + 1)
				: activity.getString(R.string.nav_untitled),
				UUID.randomUUID().toString());
		shown();
	}

	private void start(@NonNull Uri uri, @NonNull String name,
			@NonNull String id) {
		Job started = new Job(uri, name, id);
		Projects projects = this.projects;
		job = started;
		started.zip = projects.unzip(uri, name, activity.getString(
				R.string.nav_untitled), told -> {
			if (job == started) {
				started.name = told;
				named();
			}
		}, state -> {
			if (job == started && state) {
				started.state = true;
				shown();
			}
		}, problem -> {
			if (job != started) {
				return;
			}
			started.read = true;
			started.unusable = problem;
			if (problem == null && started.into != null &&
					started.zip.state() == null) {
				unpack(projects, started, started.into);
			}
			shown();
		});
		Handler main = new Handler(Looper.getMainLooper());
		started.zip.setOnDone(percent -> main.post(() -> {
			started.percent = percent;
			if (job == started && front != null && front.waits != null) {
				front.waits.setDone(percent);
				if (percent == 100) {
					front.unwait();
				}
			}
		}));
	}

	private static void named() {
		if (front != null && front.chooser != null && job != null) {
			front.chooser.unpack(job.name);
		}
	}

	private void use(@NonNull Level level) {
		if (job == null || job.into != null) {
			return;
		}
		job.into = level;
		job.refused = null;
		if (job.read) {
			unpack(projects, job, level);
		}
		show();
	}

	private static void unpack(@NonNull Projects projects, @NonNull Job of,
			@NonNull Level into) {
		String key = into.key();
		String path = into.path();
		of.written = 0;
		projects.unpack(of.zip, key,
				path != null ? ProjectPath.parse(path).value() : null,
				path == null && projects.isLibrary(key)
						? NewFile.LIBRARY_NAMES
						: List.of(),
				written -> {
					of.written = written;
					if (job == of) {
						shown();
					}
				}, result -> {
					ProjectPath folder = result.folder();
					if (job != of) {
						// Cancelled: before its last step, or between that
						// and this.
						if (folder != null) {
							projects.takeBack(of.zip, gone -> {
								if (gone instanceof
										ProjectStore.Refused refused) {
									leave(of, Said.of(
											Said.Kind.NOT_REMOVED_SAYS,
											folder.toString(),
											refused.said()));
								}
							});
						} else if (result.problem() != null) {
							leave(of, result.problem());
						}
						return;
					} else if (folder == null) {
						// It can go into another folder.
						of.into = null;
						of.refused = result.problem();
					} else {
						of.done = result;
						ShaderEditorApp.preferences.setUnpacked(of.id);
						projects.discard(of.zip);
					}
					shown();
				});
	}

	private static void leave(@NonNull Job of, @NonNull Said why) {
		of.refused = why;
		left = of;
		shown();
	}

	private static void stays(@NonNull Said why) {
		stays = stays != null ? Said.of(Said.Kind.ALSO, stays, why) : why;
		shown();
	}

	// Ends it; what it made goes.
	private void drop() {
		unwait();
		projects.discard(job.zip);
		job = null;
	}

	private void close() {
		FolderChooser open = chooser;
		chooser = null;
		if (open != null) {
			open.dismiss();
		}
	}

	private static void shown() {
		if (front != null) {
			front.show();
		}
	}

	private void show() {
		if (destroyed || !activity.getLifecycle().getCurrentState()
				.isAtLeast(Lifecycle.State.STARTED)) {
			return;
		}
		if (left != null && left.refused != null) {
			say(refusal(left, left.refused));
			left = null;
		}
		if (stays != null) {
			say(SaidWords.of(activity, stays));
			stays = null;
		}
		Job of = job;
		if (of == null) {
			return;
		} else if (of.unusable != null) {
			drop();
			close();
			say(refusal(of, of.unusable));
			return;
		} else if (of.done != null && of.into != null) {
			if (!ready) {
				// The drawer goes to the library once that is known.
				return;
			}
			job = null;
			close();
			host.onUnpacked(of.into.key(), of.done.folder());
			if (of.done.unkept()) {
				Message.show(activity, activity.getString(
						R.string.library_qualities_not_kept));
			}
			return;
		}
		if (of.read && of.zip.state() != null) {
			take(of);
			return;
		} else if (of.state && !of.read) {
			// The chooser was shown before that was known: it is not wanted,
			// unless its list names a state it does not have.
			close();
			await(of);
			return;
		}
		unwait();
		if (chooser == null) {
			if (!ready && saved == null) {
				return;
			}
			FolderChooser[] own = {null};
			chooser = own[0] = host.choose(saved, this::use, () -> {
				// Cancelled, unless it was closed here, which is heard of
				// when another may be open already, or with its screen.
				if (!destroyed && chooser != null && chooser == own[0] &&
						job == of) {
					chooser = null;
					drop();
				}
			});
			chooser.unpack(of.name);
			saved = null;
		}
		if (of.refused != null) {
			// Once: another folder may be shown the next time.
			chooser.refuse(refusal(of, of.refused));
			of.refused = null;
		}
		if (of.into != null) {
			chooser.setBusy(of.read && of.zip.files() > 0
					? activity.getString(R.string.nav_unpacking_files,
							of.written, of.zip.files())
					: activity.getString(R.string.nav_unpacking));
		}
	}

	private void await(@NonNull Job of) {
		// At 100 the state is in: nothing is left to cancel.
		if (waits == null && of.percent < 100) {
			waits = new LongWait(activity, R.string.states_taking_in,
					() -> giveUp(of));
			waits.setDone(of.percent);
			waits.show();
		}
	}

	// Cancel: while it is read all of it goes; while it is taken in, what
	// does that stops, and then discards it.
	private void giveUp(@NonNull Job of) {
		waits = null;
		if (job != of) {
			return;
		}
		if (!of.read) {
			drop();
		} else {
			of.zip.cancel();
			job = null;
			ShaderEditorApp.preferences.setUnpacked(of.id);
		}
	}

	private void unwait() {
		if (waits != null) {
			waits.end();
			waits = null;
		}
	}

	private void take(@NonNull Job of) {
		await(of);
		if (!ready || taking == of) {
			return;
		}
		taking = of;
		close();
		host.onState(of.zip, () -> {
			// Another may be read by now, with a wait of its own.
			if (job == of) {
				unwait();
			}
			ShaderEditorApp.preferences.setUnpacked(of.id);
			projects.discard(of.zip);
			if (job == of) {
				job = null;
			}
		});
	}

	private void say(@NonNull String message) {
		new MaterialAlertDialogBuilder(activity)
				.setMessage(message)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	@NonNull
	private String refusal(@NonNull Job of, @NonNull Said why) {
		return activity.getString(R.string.nav_not_unpacked, of.name,
				SaidWords.of(activity, why));
	}
}
