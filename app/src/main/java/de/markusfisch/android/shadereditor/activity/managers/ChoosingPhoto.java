package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.OperationCanceledException;
import android.util.DisplayMetrics;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.ViewModelProvider;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.PhotoModel;
import de.markusfisch.android.shadereditor.graphics.PictureSize;
import de.markusfisch.android.shadereditor.opengl.ImageOrientation;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Photo;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.StoreProblem;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * Takes a photo from Android's own choice for a control of a shader (SPEC
 * 3.3 rule 8): no larger than a screen can show of it, without where and
 * when it was taken, kept beside what else is chosen. It waits here for the
 * panel of its shader, which a turn or the end of the process may have
 * taken down meanwhile. Main thread only.
 */
public final class ChoosingPhoto {
	/** A photo that is kept, and what it was chosen for. */
	public record Made(@NonNull Adjusting.Shader shader,
			@NonNull Control.Key control, @NonNull Control.Value value) {
	}

	// Somewhat more than the screen, which a photo is cut to, and 28 MB of
	// a texture at most.
	private static final int MOST = 3072;
	// A provider that does not answer holds up nothing else.
	private static final Executor READING = Executors.newCachedThreadPool();

	/** What a turn keeps; whom a photo is for, the end of the process too. */
	public static final class State extends AndroidViewModel {
		private static final String ASKED = "photo_asked";

		private final SavedStateHandle asked;
		private final MutableLiveData<Job> job = new MutableLiveData<>();

		public State(@NonNull Application app,
				@NonNull SavedStateHandle asked) {
			super(app);
			this.asked = asked;
		}

		@Override
		protected void onCleared() {
			if (job.getValue() != null) {
				job.getValue().cancel.cancel();
			}
		}
	}

	private static final class Job {
		private final CancellationSignal cancel = new CancellationSignal();
		private final Adjusting.Shader shader;
		private final Control.Key control;
		// One of them once it is done.
		private Made made;
		private Said problem;

		private Job(@NonNull String[] asked) {
			shader = new Adjusting.Shader(asked[0], ProjectPath.of(asked[1]));
			control = new Control.Key(ProjectPath.of(asked[2]), asked[3]);
		}
	}

	private final AppCompatActivity activity;
	private final Runnable listener;
	private final State state;
	private final ActivityResultLauncher<String> picker;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable showWait = this::showWait;
	@Nullable
	private AlertDialog dialog;

	/** Before activity is started; listener: {@link #made} has one. */
	public ChoosingPhoto(@NonNull AppCompatActivity activity,
			@NonNull Runnable listener) {
		this.activity = activity;
		this.listener = listener;
		state = new ViewModelProvider(activity).get(State.class);
		picker = activity.registerForActivityResult(
				new ActivityResultContracts.GetContent(), this::onPicked);
		state.job.observe(activity, this::show);
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onDestroy(@NonNull LifecycleOwner owner) {
				hide();
			}
		});
	}

	/** Have one chosen for control of shader. */
	public void choose(@NonNull Adjusting.Shader shader,
			@NonNull Control.Key control) {
		state.asked.set(State.ASKED, new String[]{shader.folder(),
				shader.path().toString(), control.file().toString(),
				control.constant()});
		try {
			picker.launch("image/*");
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.nav_cannot_pick);
		}
	}

	/** The one chosen last, until it is {@link #taken}, or null. */
	@Nullable
	public Made made() {
		Job job = state.job.getValue();
		return job != null ? job.made : null;
	}

	public void taken() {
		state.job.setValue(null);
	}

	@VisibleForTesting
	void onPicked(@Nullable Uri uri) {
		String[] asked = state.asked.get(State.ASKED);
		if (uri == null || asked == null) {
			return;
		}
		var job = new Job(asked);
		state.job.setValue(job);
		var state = this.state;
		DisplayMetrics screen = activity.getResources().getDisplayMetrics();
		int longest = Math.min(MOST, Math.max(screen.widthPixels,
				screen.heightPixels) * 4 / 3);
		READING.execute(() -> {
			try (Photo photo = Photo.open(state.getApplication(), uri,
					job.cancel)) {
				if (photo.exact == null) {
					keep(state, job, photo.make(photo.plan(new Photo.Wish(
							null, false, longest), PhotoModel.limits.get()[0]),
							job.cancel), photo.ending());
					return;
				}
				// Numbers, not a photo.
				job.problem = Said.of(Said.Kind.NOT_OPENED_FILE);
			} catch (OperationCanceledException e) {
				return;
			} catch (IOException e) {
				job.problem = StoreProblem.said(e);
			} catch (RuntimeException e) {
				// What a provider throws is its own choice.
				job.problem = Said.caught(e);
			} catch (OutOfMemoryError e) {
				job.problem = Said.of(Said.Kind.OUT_OF_MEMORY);
			}
			// Not of this screen, which a turn may end before.
			new Handler(Looper.getMainLooper()).post(() -> answer(state, job));
		});
	}

	private static void keep(@NonNull State state, @NonNull Job job,
			@NonNull byte[] photo, @NonNull String ending) {
		new Projects(state.getApplication()).keepPhoto(job.shader.folder(),
				photo, ending, value -> {
			if (value != null) {
				job.made = new Made(job.shader, job.control, value);
			} else {
				job.problem = Said.of(Said.Kind.CHOSEN_NOT_KEPT);
			}
			answer(state, job);
		});
	}

	private static void answer(@NonNull State state, @NonNull Job job) {
		// Unless it was given up, or another was chosen since.
		if (!job.cancel.isCanceled() && state.job.getValue() == job) {
			state.job.setValue(job);
		}
	}

	private void show(@Nullable Job job) {
		hide();
		if (job == null) {
			return;
		} else if (job.made != null) {
			listener.run();
		} else if (job.problem != null) {
			taken();
			Message.show(activity, SaidWords.of(activity, job.problem));
		} else {
			main.postDelayed(showWait, WaitDialog.SHOW_AFTER_MILLIS);
		}
	}

	private void showWait() {
		var job = state.job.getValue();
		if (job != null) {
			dialog = WaitDialog.show(activity,
					activity.getString(R.string.photo_loading), () -> {
				job.cancel.cancel();
				taken();
			});
			dialog.setCanceledOnTouchOutside(false);
		}
	}

	private void hide() {
		main.removeCallbacks(showWait);
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	/**
	 * Tell done value's photo, or where it is none the picture shader ran
	 * with last, width pixels wide; null where there is none.
	 */
	void picture(@NonNull Adjusting.Shader shader,
			@NonNull Control.Value value, int width,
			@NonNull Consumer<Bitmap> done) {
		var projects = new Projects(activity.getApplicationContext());
		READING.execute(() -> {
			Bitmap picture = null;
			if (value.photo() == null) {
				var previews = projects.previews(shader.folder());
				var ran = previews != null ? previews.get(shader.path()) : null;
				picture = ran != null
						? PictureSize.decode(ran.png(), width) : null;
			} else if (value.read() instanceof ProjectFiles.Content content &&
					content.all() instanceof ProjectFiles.Content all) {
				picture = ImageFaces.upright(
						PictureSize.decode(all.bytes(), width),
						ImageOrientation.of(all.bytes()));
			}
			var decoded = picture;
			main.post(() -> done.accept(decoded));
		});
	}
}
