package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.OperationCanceledException;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.opengl.GpuBitmapTransformer;
import de.markusfisch.android.shadereditor.project.Photo;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.StoreProblem;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The photo of {@link PhotoSheet} while the sheet is there, through a
 * turn of the phone: read once, looked at, written once, and forgotten
 * with the sheet. Its fields change on the main thread, and
 * {@link #changed} tells of it.
 */
public final class PhotoModel extends ViewModel {
	/** The GPU's, of a texture and of a cubemap's face. */
	@VisibleForTesting
	public static Supplier<int[]> limits = GpuBitmapTransformer::textureLimits;

	private static final int SEEN = 2048;

	final MutableLiveData<Object> changed = new MutableLiveData<>();
	/** Null while it is read, and where it cannot be. */
	@Nullable
	Photo photo;
	/** What {@link #look} brought last: a scene, or all of the photo. */
	@Nullable
	Bitmap seen;
	boolean seenAround;
	/** What did not work, in the user's words. */
	@Nullable
	String problem;
	/** The text of the shader and where its paths start. */
	String text;
	ProjectPath edited;
	/** Where the photo is, once it is written. */
	@Nullable
	ProjectPath added;

	private final ExecutorService worker = Executors.newSingleThreadExecutor();
	private final Handler main = new Handler(Looper.getMainLooper());
	private final CancellationSignal gone = new CancellationSignal();
	private CancellationSignal looking = new CancellationSignal();
	private CancellationSignal adding;
	private Photo.Wish shown;
	private boolean started;
	private Context context;
	private String key;
	private FolderInputs inputs;
	// Of the worker, before photo is there.
	private volatile int[] most;
	private volatile Photo opened;

	/** Read the photo at uri for the file intent names, once. */
	void start(@NonNull Context context, @NonNull Uri uri,
			@NonNull Intent intent) {
		if (started) {
			return;
		}
		started = true;
		this.context = context.getApplicationContext();
		key = intent.getStringExtra(AddUniformActivity.PROJECT);
		inputs = new FolderInputs(this.context, intent);
		inputs.open(null, new FolderInputs.Listener() {
			@Override
			public void onFound(@NonNull List<ProjectPath> files) {
				read(uri);
			}

			@Override
			public void onNone(@NonNull String why) {
				// What it says of other files does not hold for a photo.
				if (inputs.text() != null) {
					read(uri);
				} else {
					problem = why;
					changed.setValue(PhotoModel.this);
				}
			}
		});
	}

	private void read(@NonNull Uri uri) {
		text = inputs.text();
		edited = inputs.edited();
		work(gone, () -> {
			opened = Photo.open(context, uri, gone);
			most = limits.get();
			return opened;
		}, photo -> this.photo = photo);
	}

	private interface Work<T> {
		T run() throws IOException;
	}

	// What work made, or in problem why it did not; null once cancelled.
	private record Outcome<T>(T made, String problem) {
	}

	private <T> Outcome<T> attempt(CancellationSignal cancel, Work<T> work) {
		try {
			cancel.throwIfCanceled();
			return new Outcome<>(work.run(), null);
		} catch (OperationCanceledException e) {
			// Nobody waits for it.
			return null;
		} catch (IOException e) {
			return new Outcome<>(null, SaidWords.of(context,
					StoreProblem.said(e)));
		} catch (RuntimeException e) {
			// Of the app that has the photo, or of the GPU: no words of theirs.
			Log.w(PhotoSheet.TAG, e);
			return new Outcome<>(null, SaidWords.of(context,
					StoreProblem.said(new IOException())));
		}
	}

	private <T> void take(CancellationSignal cancel, Outcome<T> outcome,
			Consumer<T> done) {
		if (outcome != null && !cancel.isCanceled()) {
			if (outcome.problem() != null) {
				problem = outcome.problem();
			} else {
				done.accept(outcome.made());
			}
			changed.setValue(this);
		}
	}

	private <T> void work(CancellationSignal cancel, Work<T> work,
			Consumer<T> done) {
		worker.execute(() -> {
			Outcome<T> outcome = attempt(cancel, work);
			main.post(() -> take(cancel, outcome, done));
		});
	}

	@NonNull
	Photo.Plan plan(@NonNull Photo.Wish wish) {
		return photo.plan(wish, most[wish.around() ? 1 : 0]);
	}

	/**
	 * Bring all of the photo into {@link #seen}, or the scene of a wish that
	 * goes around.
	 */
	void look(@NonNull Photo.Wish wish) {
		// Of the faces one is seen, half as high as wide.
		Photo.Wish look = wish.around()
				? new Photo.Wish(wish.turn(), wish.cut(), true, SEEN / 2)
				: new Photo.Wish(null, false, SEEN);
		if (look.equals(shown)) {
			return;
		}
		shown = look;
		problem = null;
		looking.cancel();
		CancellationSignal cancel = looking = new CancellationSignal();
		Photo.Plan plan = plan(look);
		work(cancel, () -> {
			opened.checkExact(most[0]);
			Bitmap bitmap = opened.preview(plan, cancel);
			return look.around() ? ahead(bitmap) : bitmap;
		}, bitmap -> {
			seen = bitmap;
			seenAround = look.around();
		});
	}

	// What one sees inside, looking to -Z, the last face of the strip: its
	// middle rows, and its columns the other way, as a cubemap has them.
	@VisibleForTesting
	static Bitmap ahead(@NonNull Bitmap strip) {
		int side = strip.getHeight();
		Matrix mirror = new Matrix();
		mirror.setScale(-1, 1);
		return Bitmap.createBitmap(strip, side * 5, side / 4, side,
				Math.max(1, side / 2), mirror, false);
	}

	boolean isAdding() {
		return adding != null;
	}

	/** Write the photo as plan says; {@link #added} is where. */
	void add(@NonNull Photo.Plan plan) {
		CancellationSignal cancel = adding = new CancellationSignal();
		problem = null;
		changed.setValue(this);
		Photo photo = this.photo;
		worker.execute(() -> {
			Outcome<byte[]> made = attempt(cancel,
					() -> photo.make(plan, cancel));
			if (made == null || made.problem() != null) {
				main.post(() -> added(cancel, made == null ? null
						: new Outcome<>(null, made.problem())));
				return;
			}
			// The queue all folders are saved by has only the writing.
			List<Outcome<ProjectPath>> placed = new ArrayList<>();
			new Projects(context).change(key, store -> {
				placed.add(attempt(cancel,
						() -> photo.place(made.made(), store, cancel)));
				return new ProjectStore.Done(null);
			}, done -> added(cancel, placed.get(0)));
		});
	}

	private void added(CancellationSignal cancel,
			Outcome<ProjectPath> outcome) {
		adding = null;
		take(cancel, outcome == null || outcome.problem() == null ? outcome
				: new Outcome<>(null, context.getString(
						R.string.nav_cannot_create, photo.stem,
						outcome.problem())), path -> added = path);
	}

	@Override
	protected void onCleared() {
		gone.cancel();
		looking.cancel();
		if (adding != null) {
			adding.cancel();
		}
		if (inputs != null) {
			inputs.close();
		}
		worker.execute(() -> {
			if (opened != null) {
				opened.close();
			}
		});
		worker.shutdown();
	}
}
