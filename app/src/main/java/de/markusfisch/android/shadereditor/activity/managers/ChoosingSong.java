package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.webkit.MimeTypeMap;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.AppTextures;
import de.markusfisch.android.shadereditor.project.ContentDocumentResolver;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * Takes a song from Android's own list of files into the folder of a
 * shader. Why it does not fit is said before anything is written; what
 * runs goes on over a turn, and a song read whole is written at once, so
 * that no half of one is left. Main thread only.
 */
public final class ChoosingSong {
	public interface Listener {
		/** The song name is beside shader now. */
		void onSong(@NonNull ProjectPath shader, @NonNull String name);
	}

	// Android 6 calls OGG and FLAC no audio.
	private static final String[] TYPES = {
			"audio/*", "application/ogg", "application/x-flac"};
	// A provider that does not answer holds up nothing else.
	private static final Executor READING = Executors.newCachedThreadPool();
	@VisibleForTesting
	static Song.Opener opener = SongDecoder::open;

	/** What a turn keeps; whom a song is for, the end of the process too. */
	public static final class State extends AndroidViewModel {
		private static final String KEY = "song_key";
		private static final String SHADER = "song_shader";

		private final SavedStateHandle asked;
		// The newest, and null once somebody has its answer.
		private final MutableLiveData<Job> job = new MutableLiveData<>();

		public State(@NonNull Application app,
				@NonNull SavedStateHandle asked) {
			super(app);
			this.asked = asked;
		}

		@VisibleForTesting
		boolean isAnswered() {
			return job.getValue() == null || job.getValue().done;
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
		private final String key;
		private final ProjectPath shader;
		private String name = "";
		private boolean done;
		// Why it did not fit, a dialog's title, or 0.
		private int title;
		// Then why, or what else went wrong, or 0; it may name the song and
		// what storage said.
		private int why;
		private Said said;
		// How large it is in bytes, 0 where nobody says, or how long in
		// seconds.
		private long size;

		private Job(@NonNull String key, @NonNull ProjectPath shader) {
			this.key = key;
			this.shader = shader;
		}
	}

	private final AppCompatActivity activity;
	private final Listener listener;
	private final State state;
	private final ActivityResultLauncher<String[]> picker;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable showWait = this::showWait;
	@Nullable
	private AlertDialog dialog;

	/** Before activity is started. */
	public ChoosingSong(@NonNull AppCompatActivity activity,
			@NonNull Listener listener) {
		this.activity = activity;
		this.listener = listener;
		state = new ViewModelProvider(activity).get(State.class);
		picker = activity.registerForActivityResult(
				new ActivityResultContracts.OpenDocument(), this::onPicked);
		state.job.observe(activity, this::show);
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onDestroy(@NonNull LifecycleOwner owner) {
				hide();
			}
		});
	}

	/** Have one chosen for shader in the folder key. */
	public void choose(@NonNull String key, @NonNull ProjectPath shader) {
		state.asked.set(State.KEY, key);
		state.asked.set(State.SHADER, shader.toString());
		try {
			picker.launch(TYPES);
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.nav_cannot_pick);
		}
	}

	private void onPicked(@Nullable Uri uri) {
		String key = state.asked.get(State.KEY);
		String shader = state.asked.get(State.SHADER);
		if (uri == null || key == null || shader == null) {
			return;
		}
		var job = new Job(key, ProjectPath.of(shader));
		state.job.setValue(job);
		var state = this.state;
		READING.execute(() -> {
			byte[] song = null;
			try {
				song = read(state.getApplication(), uri, job);
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				// What a provider throws is its own choice.
				job.why = R.string.nav_cannot_open_file;
			}
			var bytes = song;
			// Not of this screen, which a turn may end before.
			new Handler(Looper.getMainLooper()).post(() -> {
				if (bytes != null) {
					write(state, job, bytes);
				} else {
					answer(state, job);
				}
			});
		});
	}

	// The song, or null where job says why it is none.
	@Nullable
	private static byte[] read(@NonNull Application app, @NonNull Uri uri,
			@NonNull Job job) throws IOException {
		var resolver = app.getContentResolver();
		String type = resolver.getType(uri);
		String ending = type != null ? MimeTypeMap.getSingleton()
				.getExtensionFromMimeType(type) : null;
		job.name = NewSound.songName(Projects.displayName(resolver, uri),
				ending != null ? "." + ending : "");
		job.size = Projects.size(resolver, uri);
		byte[] bytes = job.size > FileKind.SOUND_MOST ? null
				: ContentDocumentResolver.read(resolver, uri,
						FileKind.SOUND_MOST, job.cancel);
		if (bytes == null) {
			job.title = R.string.song_large;
			job.why = job.size > FileKind.SOUND_MOST
					? R.string.song_large_why : R.string.said_song_large;
			return null;
		}
		try {
			var song = opener.open(bytes);
			double micros = song.micros();
			song.close();
			if (micros > Song.MOST_MINUTES * 60e6) {
				job.title = R.string.song_long;
				job.why = R.string.song_long_why;
				job.size = (long) Math.ceil(micros / 1e6);
				return null;
			}
		} catch (Song.Unplayable e) {
			job.why = R.string.song_no_sound;
			return null;
		} catch (IllegalStateException e) {
			// Others hold what it needs: it may play later.
		}
		return bytes;
	}

	private static void write(@NonNull State state, @NonNull Job job,
			@NonNull byte[] bytes) {
		new Projects(state.getApplication()).change(job.key, store -> {
			var placed = AppTextures.place(store, job.shader.getFolder(),
					job.name, bytes, job.cancel);
			if (placed.path() == null) {
				job.why = R.string.nav_cannot_create;
				job.said = placed.problem();
			} else {
				job.name = placed.path().getFileName();
			}
			return new ProjectStore.Done(null);
		}, change -> answer(state, job));
	}

	private static void answer(@NonNull State state, @NonNull Job job) {
		job.done = true;
		if (!job.cancel.isCanceled()) {
			state.job.setValue(job);
		}
	}

	private void show(@Nullable Job job) {
		hide();
		if (job == null) {
			return;
		}
		if (!job.done) {
			main.postDelayed(showWait, WaitDialog.SHOW_AFTER_MILLIS);
		} else if (job.title != 0) {
			ask(job);
		} else {
			state.job.setValue(null);
			if (job.why == 0) {
				listener.onSong(job.shader, job.name);
			} else {
				Message.hold(Message.make(activity, activity.getString(
						job.why, job.name, job.said != null
								? SaidWords.of(activity, job.said) : ""),
								Snackbar.LENGTH_LONG)
						.setAction(R.string.song_choose_another,
								v -> choose(job.key, job.shader)));
			}
		}
	}

	private void showWait() {
		var job = state.job.getValue();
		if (job != null) {
			dialog = WaitDialog.show(activity, activity.getString(
					R.string.song_reading), () -> {
				// Told at once, whatever the provider does with it.
				state.job.setValue(null);
				READING.execute(job.cancel::cancel);
			});
			dialog.setCanceledOnTouchOutside(false);
		}
	}

	private void ask(@NonNull Job job) {
		String what = job.title == R.string.song_long
				? DateUtils.formatElapsedTime(job.size)
				: job.why == R.string.song_large_why
						? megabytes(job.size) : job.name;
		String most = job.title == R.string.song_long
				? "" + Song.MOST_MINUTES
				: megabytes(FileKind.SOUND_MOST);
		dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(job.title, job.name))
				.setMessage(activity.getString(job.why, what, most))
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> d.cancel())
				.setPositiveButton(R.string.song_choose_another,
						(d, which) -> {
							state.job.setValue(null);
							choose(job.key, job.shader);
						})
				.setOnCancelListener(d -> state.job.setValue(null))
				.show();
	}

	private void hide() {
		main.removeCallbacks(showWait);
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	// Rounded up: what is too large does not look as if it fits.
	@NonNull
	private static String megabytes(long bytes) {
		var format = NumberFormat.getInstance();
		format.setMaximumFractionDigits(1);
		format.setRoundingMode(RoundingMode.CEILING);
		return format.format(bytes / 1048576.0);
	}
}
