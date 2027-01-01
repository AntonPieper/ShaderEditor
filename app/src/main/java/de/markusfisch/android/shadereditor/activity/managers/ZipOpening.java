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
import com.google.android.material.snackbar.Snackbar;

import java.util.List;
import java.util.UUID;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.project.ZipFound;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.ZipUpdateSheet;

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

		/** Save what is typed in folder; then gets why it is not. */
		void settle(@NonNull String key, @NonNull ProjectPath folder,
				@NonNull Consumer<Said> then);

		/** What is decided in the editor is known again, for the picture. */
		void onFound();

		/** Decide what the ZIP of found and the user changed, from text on. */
		void onDecide(@NonNull ZipFound found, @NonNull ProjectPath text);

		/**
		 * The files and values in folder of key may have changed, and nothing
		 * waits there: open what runs then.
		 */
		void onUpdated(@NonNull String key, @NonNull ProjectPath folder,
				@Nullable ProjectPath runs, boolean open);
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
		// Whether its name is known, and looked for among those that came.
		private boolean named;
		private boolean sought;
		// Whether it is known if a ZIP of its name came before, and that.
		private boolean asked;
		@Nullable
		private Projects.Came came;
		// What it does to that, once it is looked at.
		private boolean looks;
		// Whether its shader was looked for by what it says, once read.
		private boolean known;
		@Nullable
		private ZipFound found;
		private boolean updating;
		// Whether the wallpaper that is of it comes along.
		private boolean wallpaper = true;
		// The folder whose texts are decided in the editor, with its key,
		// until the sheet is asked for again.
		@Nullable
		private String decides;
		@Nullable
		private Projects.Updated updated;
		// It goes into a new folder, and what the chooser says of it.
		private boolean beside;
		@Nullable
		private String why;

		private Job(@NonNull Uri uri, @NonNull String name,
				@NonNull String id) {
			this.uri = uri;
			this.id = id;
			this.name = name;
		}
	}

	// What a provider may take to say the name before it is not waited for.
	private static final int NAME_MILLIS = 500;
	private static final String URI = "uri";
	private static final String ID = "id";
	private static final String NAME = "name";
	private static final String CHOOSER = "chooser";
	private static final String BESIDE = "beside";
	private static final String WALLPAPER = "wallpaper";
	private static final String DECIDES = "decides";

	@Nullable
	private static Job job;
	// Ended, but what it left could not be removed: still to be said.
	@Nullable
	private static Job left;
	// What the process before left and could not be removed: likewise.
	@Nullable
	private static Said stays;
	// The update that can be taken back, offered by each screen made since.
	@Nullable
	private static Projects.Updated last;
	// What the picture reads while it is decided, also once its sheet went.
	@Nullable
	private static Unzip seen;
	// The one of the screen in front.
	@Nullable
	private static ZipOpening front;

	private final AppCompatActivity activity;
	private final Projects projects;
	private final Host host;
	@Nullable
	private FolderChooser chooser;
	@Nullable
	private ZipUpdateSheet sheet;
	// The message that offers to take the last one back, while it is there.
	@Nullable
	private Snackbar undo;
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
		projects.setOnWallpaper(LibraryLooks::showsInstalled);
		projects.sweepUnzips(UniformTable.builtins(), ZipOpening::stays);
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
				job.beside = state.getBoolean(BESIDE);
				job.wallpaper = state.getBoolean(WALLPAPER);
				job.decides = state.getString(DECIDES);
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
		state.putBoolean(BESIDE, job.beside);
		state.putBoolean(WALLPAPER, job.wallpaper);
		state.putString(DECIDES, job.decides);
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
		if (sheet != null) {
			sheet.dismiss();
		}
		if (front == this) {
			front = null;
			// Not asked for by any screen to come.
			if (activity.isFinishing() && job != null && job.into == null &&
					!job.updating) {
				drop();
			} else if (job != null && job.found == null) {
				// Its answer may not come any more.
				job.looks = false;
			}
		}
	}

	/** Whether a folder is being chosen for a ZIP. */
	boolean isChoosing() {
		return chooser != null;
	}

	/** Open the ZIP at uri, called name if that is known. */
	void open(@NonNull Uri uri, @Nullable String name) {
		if (job != null && (job.into != null || job.updating)) {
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
			if (job != started) {
				return;
			}
			started.state = state;
			started.named = !state;
			shown();
		}, problem -> {
			if (job != started) {
				return;
			}
			started.read = true;
			started.unusable = problem;
			if (problem == null && started.zip.state() == null) {
				// Also where it said that it carries one.
				started.named = true;
				if (started.into != null) {
					unpack(projects, started, started.into);
				}
			}
			shown();
		});
		Handler main = new Handler(Looper.getMainLooper());
		soon(started);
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

	private static void soon(@NonNull Job of) {
		new Handler(Looper.getMainLooper()).postDelayed(() -> know(of, null),
				NAME_MILLIS);
	}

	private static void know(@NonNull Job of, @Nullable Projects.Came came) {
		// Also where the chooser is there by then, unless it was used.
		if (!of.asked || came != null && !of.beside) {
			of.asked = true;
			of.came = came;
			shown();
		}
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
		job.beside = true;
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

	// Ends it; what it made goes. An update that is written is still told.
	private void drop() {
		unwait();
		if (job.updated != null) {
			offer(job.updated);
			if (front != null) {
				front.undo = null;
				front.notWallpaper(job.updated);
			}
		}
		if (job.zip != seen) {
			projects.discard(job.zip);
		}
		job = null;
	}

	private void see(@Nullable Unzip zip) {
		if (seen != null && seen != zip) {
			projects.discard(seen);
		}
		seen = zip;
	}

	private void offer(@NonNull Projects.Updated updated) {
		if (last != null) {
			projects.endUpdate(last);
		}
		last = updated;
	}

	private void close() {
		FolderChooser open = chooser;
		chooser = null;
		if (open != null) {
			open.dismiss();
		}
		ZipUpdateSheet asks = sheet;
		sheet = null;
		if (asks != null) {
			asks.dismiss();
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
		if (last != null && undo == null) {
			offerUndo(last);
		}
		Job of = job;
		if (of == null) {
			return;
		} else if (of.decides != null) {
			if (of.read && ready && of.found == null && !of.looks &&
					of.unusable == null && of.zip.state() == null) {
				// Another process began it.
				of.looks = true;
				projects.find(of.zip, UniformTable.builtins(), found -> {
					if (job == of && of.decides != null && found != null &&
							found.why() == null && !found.same()) {
						of.found = found;
						if (front != null) {
							front.host.onFound();
						}
					}
				});
			}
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
		if (ready && of.named && !of.sought) {
			// Before the library is known it would not be looked through.
			of.sought = true;
			of.asked = false;
			soon(of);
			projects.came(of.name, came -> know(of, came));
		}
		if (ready && of.read && of.came == null && !of.beside && !of.known) {
			of.known = true;
			projects.came(of.zip, came -> {
				if (came != null) {
					know(of, came);
				}
			});
		}
		if (!of.asked && !of.beside) {
			return;
		} else if (of.came != null && !of.beside) {
			if (ready) {
				ask(of, of.came);
			}
			return;
		}
		if (chooser == null) {
			if (!ready && saved == null) {
				return;
			}
			close();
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
			if (of.why != null) {
				chooser.refuse(of.why);
			}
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

	// The sheet stands from the first moment, and says more as it is known.
	private void ask(@NonNull Job of, @NonNull Projects.Came came) {
		if (of.updated != null || of.found != null && of.found.same()) {
			job = null;
			close();
			ShaderEditorApp.preferences.setUnpacked(of.id);
			projects.discard(of.zip);
			see(null);
			if (of.updated == null) {
				// Held, as the file that opens may take long to be read.
				Message.hold(Message.make(activity, activity.getString(
						R.string.library_up_to_date,
						of.found.folder().getFileName()),
						Snackbar.LENGTH_LONG));
			} else {
				offer(of.updated);
				offerUndo(last);
			}
			if (of.updated != null) {
				notWallpaper(of.updated);
			}
			host.onUpdated(of.found.key(), of.found.folder(),
					of.found.runs(), true);
			return;
		}
		if (sheet == null) {
			close();
			ZipUpdateSheet[] own = {null};
			sheet = own[0] = new ZipUpdateSheet(activity,
					came.folder().getFileName(), chosen(of), () -> {
				// Cancelled, unless it was closed here or with its screen.
				if (!destroyed && sheet == own[0] && job == of) {
					sheet = null;
					drop();
				}
			});
		}
		if (of.read && !of.looks) {
			of.looks = true;
			look(of, came);
		}
		sheet.show(of.found, of.updating, isWallpaper(of.found) ? of.wallpaper
				: null);
	}

	@NonNull
	private ZipUpdateSheet.Chosen chosen(@NonNull Job of) {
		return new ZipUpdateSheet.Chosen() {
			@Override
			public void update() {
				sure(of, R.string.library_update_now,
						() -> ZipOpening.this.update(of));
			}

			@Override
			public void beside() {
				ZipOpening.beside(of, null);
			}

			@Override
			public void wallpaper(boolean too) {
				of.wallpaper = too;
			}

			@Override
			public void decide(@NonNull HalfUpdate.Clash clash,
					@Nullable HalfUpdate.Choice choice) {
				sure(of, R.string.merge_decide,
						() -> ZipOpening.this.decide(of, clash, choice));
			}

			@Override
			public void abort() {
				ZipFound found = of.found;
				askAbort(R.string.library_abort_lost, () -> {
					if (job == of) {
						close();
						drop();
					}
					ZipOpening.this.abort(found.key(), found.folder());
				});
			}
		};
	}

	// Asks first where that loses what was decided of another ZIP.
	private void sure(@NonNull Job of, int does, @NonNull Runnable then) {
		ZipFound found = of.found;
		if (!found.replaces()) {
			then.run();
			return;
		}
		new MaterialAlertDialogBuilder(activity)
				.setMessage(R.string.library_abort_lost)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> shown())
				.setPositiveButton(does, (d, which) -> {
					if (job == of && of.found == found && sheet != null) {
						then.run();
					}
				})
				.setOnCancelListener(d -> shown())
				.show();
	}

	// In its text, for no choice.
	private void decide(@NonNull Job of, @NonNull HalfUpdate.Clash clash,
			@Nullable HalfUpdate.Choice choice) {
		ZipFound found = of.found;
		settle(of, found.key(), found.folder(), () -> projects.decide(of.zip,
				found, clash, choice, UniformTable.builtins(), done -> {
					if (job != of || of.updating || of.beside ||
							choice == null && of.found != found) {
						return;
					} else if (done.why() != null) {
						cannot(of, done.why());
						return;
					}
					of.found = done.found();
					if (choice == null && found.shows(of.found) &&
							front != null) {
						of.decides = found.key() + "/" + found.folder();
						front.close();
						front.host.onDecide(of.found, found.text(clash));
					}
					shown();
				}));
	}

	/** What the ZIP does whose texts in folder of key are decided, or null. */
	@Nullable
	static ZipFound decided(@NonNull String key,
			@NonNull ProjectPath folder) {
		return job != null && (key + "/" + folder).equals(job.decides)
				? job.found : null;
	}

	/** The ZIP of {@link #decided}, where that is not null. */
	@NonNull
	Unzip unpacked() {
		see(job.zip);
		return job.zip;
	}

	/** Back from the editor: the sheet says what the update does now. */
	void goOn(@NonNull String key, @NonNull ProjectPath folder) {
		boolean here = job != null &&
				(key + "/" + folder).equals(job.decides);
		if (here && job.unusable == null) {
			job.decides = null;
			job.found = null;
			job.looks = false;
			show();
			return;
		} else if (here) {
			// Another process began it, and this one may not read the ZIP.
			drop();
		}
		askAbort(R.string.zip_open_again, () -> abort(key, folder));
	}

	private void askAbort(int why, @NonNull Runnable yes) {
		new MaterialAlertDialogBuilder(activity)
				.setMessage(why)
				.setNegativeButton(R.string.library_keep_deciding, null)
				.setPositiveButton(R.string.library_abort,
						(d, which) -> yes.run())
				.show();
	}

	private void abort(@NonNull String key, @NonNull ProjectPath folder) {
		projects.change(key, store -> {
			try {
				HalfUpdate.abort(store, folder);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.said());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				say(SaidWords.of(activity, refused.said()));
			} else {
				see(null);
				host.onUpdated(key, folder, null, false);
			}
		});
	}

	// Whether Android shows a copy of it.
	private boolean isWallpaper(@Nullable ZipFound found) {
		Shown is = LiveWallpaper.shown(activity, found != null
				? found.copies() : Copies.NONE);
		return is.home() != null || is.lock() != null;
	}

	// By what it says it may be another of that name.
	private void look(@NonNull Job of, @NonNull Projects.Came named) {
		projects.came(of.zip, is -> lookAt(of, is != null ? is : named));
	}

	private void lookAt(@NonNull Job of, @NonNull Projects.Came came) {
		settle(of, came.key(), came.folder(), () -> projects.find(of.zip,
				UniformTable.builtins(), found -> {
					if (found == null) {
						beside(of, activity.getString(R.string.zip_other,
								came.folder().getFileName()));
					} else {
						of.found = found;
						if (found.why() != null) {
							cannot(of, found.why());
						}
						shown();
					}
				}));
	}

	private void settle(@NonNull Job of, @NonNull String key,
			@NonNull ProjectPath folder, @NonNull Runnable then) {
		host.settle(key, folder, why -> {
			if (why != null) {
				cannot(of, why);
			} else if (job == of) {
				then.run();
			}
		});
	}

	private void cannot(@NonNull Job of, @NonNull Said why) {
		beside(of, activity.getString(R.string.library_not_updated,
				(of.found != null ? of.found.folder() : of.came.folder())
						.getFileName(),
				SaidWords.of(activity, why)));
	}

	private static void beside(@NonNull Job of, @Nullable String why) {
		of.why = why;
		of.beside = true;
		shown();
	}

	private void update(@NonNull Job of) {
		ZipFound found = of.found;
		sheet.show(found, true, null);
		boolean wallpaper = of.wallpaper && isWallpaper(found);
		settle(of, found.key(), found.folder(), () -> {
			if (of.updating || of.beside || of.updated != null ||
					of.found != found) {
				// Answered on the screen that came since.
				return;
			}
			of.updating = true;
			shown();
			projects.update(of.zip, found, wallpaper,
					UniformTable.builtins(), done -> {
				of.updating = false;
				if (done.writing() != null) {
					of.updated = done;
				} else if (done.why() != null) {
					cannot(of, done.why());
					return;
				} else {
					// Asked anew, as it is now.
					of.found = done.found();
				}
				shown();
			});
		});
	}

	private void offerUndo(@NonNull Projects.Updated of) {
		ZipFound found = of.found();
		Snackbar bar = Message.make(activity, activity.getString(
				of.wallpaper() ? R.string.zip_updated_wallpaper
						: R.string.library_updated,
				found.folder().getFileName()),
				Snackbar.LENGTH_LONG);
		undo = bar;
		bar.setAction(R.string.undo, v -> {
			Message.letGo();
			// What was typed since is not to be lost.
			host.settle(found.key(), found.folder(), why -> {
				if (last != of) {
					return;
				}
				last = null;
				if (why != null) {
					projects.endUpdate(of);
					notUndone(why);
					return;
				}
				projects.undo(of, problem -> {
					if (front != null) {
						front.host.onUpdated(found.key(), found.folder(),
								null, false);
						front.notUndone(problem);
						front.notWallpaper(of);
					}
				});
			});
		});
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar gone, int event) {
				if (undo != bar || event == DISMISS_EVENT_ACTION) {
					return;
				}
				undo = null;
				// The screen that is left, or turned, offers it again.
				if (last == of && !destroyed && activity.getLifecycle()
						.getCurrentState().isAtLeast(
								Lifecycle.State.STARTED)) {
					last = null;
					projects.endUpdate(of);
				}
			}
		});
		Message.hold(bar);
	}

	private void notWallpaper(@NonNull Projects.Updated of) {
		if (of.notWallpaper() != null) {
			say(activity.getString(R.string.cannot_install_wallpaper,
					SaidWords.of(activity, of.notWallpaper())));
		}
	}

	private void notUndone(@Nullable Said why) {
		if (why != null) {
			say(activity.getString(R.string.library_not_put_back,
					SaidWords.of(activity, why)));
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
