package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.TextView;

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

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.film.SmallerSong;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.AppTextures;
import de.markusfisch.android.shadereditor.project.ContentDocumentResolver;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Sharing;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * Takes a song from Android's own list of files into the folder of a
 * shader. One that is too large or too long is offered made smaller, before
 * anything is written; what runs goes on over a turn, and a song read whole
 * is written at once, so that no half of one is left. Main thread only.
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

	private interface Reading {
		@Nullable
		byte[] read(@NonNull Application app) throws IOException;
	}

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
		// What went wrong, or 0; it may name the song and what was said.
		private int why;
		private Said said;
		// Set where it does not fit: what would be made of it.
		private SmallerSong smaller;
		// How large it is in bytes, 0 where nobody says.
		private long size;
		// Set while it is made smaller: how far, of 100.
		private MutableLiveData<Integer> percent;
		private boolean firstMinutes;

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
		take(job, app -> read(app, uri, job));
	}

	private void make(@NonNull Job asked) {
		var job = new Job(asked.key, asked.shader);
		job.name = NewSound.title(asked.name) + ".m4a";
		job.percent = new MutableLiveData<>(0);
		job.firstMinutes = asked.smaller.isTooLong();
		var smaller = asked.smaller;
		take(job, app -> {
			File made = smaller.make(app, job.percent::postValue, job.cancel);
			try (var in = new DataInputStream(new FileInputStream(made))) {
				var bytes = new byte[(int) made.length()];
				in.readFully(bytes);
				return bytes;
			} finally {
				// The copy is made of the bytes.
				Sharing.discard(made);
			}
		});
	}

	// What reading gives is written beside the shader of job.
	private void take(@NonNull Job job, @NonNull Reading reading) {
		state.job.setValue(job);
		var state = this.state;
		READING.execute(() -> {
			byte[] song = null;
			try {
				song = reading.read(state.getApplication());
			} catch (SmallerSong.Failed e) {
				job.said = e.said;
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
		if (bytes != null) {
			try {
				var song = opener.open(bytes);
				double micros = song.micros();
				song.close();
				if (micros <= Song.MOST_MINUTES * 60e6) {
					return bytes;
				}
			} catch (Song.Unplayable e) {
				job.why = R.string.song_no_sound;
				return null;
			} catch (IllegalStateException e) {
				// Others hold what it needs: it may play later.
				return bytes;
			}
		}
		try {
			job.smaller = SmallerSong.ask(app, uri, job.name, job.cancel);
		} catch (SmallerSong.Failed e) {
			// What only streams cannot be asked, but why it was is true.
			if (e.said.kind() != Said.Kind.NOT_READ_SAYS) {
				throw e;
			}
			job.said = bytes == null
					? Said.of(Said.Kind.SONG_LARGE, job.name,
							megabytes(FileKind.SOUND_MOST))
					: Said.of(Said.Kind.SONG_LONG, job.name,
							"" + Song.MOST_MINUTES);
		}
		return null;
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
		} else if (job.smaller != null) {
			ask(job);
		} else {
			state.job.setValue(null);
			if (job.why == 0 && job.said == null) {
				listener.onSong(job.shader, job.name);
			} else {
				String said = job.said != null
						? SaidWords.of(activity, job.said) : "";
				Message.hold(Message.make(activity, job.why == 0 ? said
								: activity.getString(job.why, job.name, said),
								Snackbar.LENGTH_LONG)
						.setAction(R.string.song_choose_another,
								v -> choose(job.key, job.shader)));
			}
		}
	}

	private void showWait() {
		var job = state.job.getValue();
		if (job == null) {
			return;
		}
		String title = job.percent == null
				? activity.getString(R.string.song_reading)
				: job.firstMinutes
						? activity.getString(R.string.song_taking,
								"" + Song.MOST_MINUTES)
						: activity.getString(R.string.song_making);
		var shown = WaitDialog.show(activity, title, () -> {
			state.job.setValue(null);
			// At once, so that a read that ends now is not written.
			job.cancel.cancel();
		});
		shown.setCanceledOnTouchOutside(false);
		dialog = shown;
		if (job.percent != null) {
			// Else the phone sleeps while a long song is made.
			if (shown.getWindow() != null) {
				shown.getWindow().addFlags(
						WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			}
			// The words seen alone: TalkBack takes a new title of the
			// window for a new window, and speaks each.
			TextView seen = shown.findViewById(
					androidx.appcompat.R.id.alertTitle);
			var format = NumberFormat.getPercentInstance();
			job.percent.observe(activity, percent -> {
				seen.setText(title + " " + format.format(percent / 100.0));
				if (percent > 0) {
					WaitDialog.setDone(shown, percent);
				}
			});
		}
	}

	private void ask(@NonNull Job job) {
		var smaller = job.smaller;
		boolean tooLong = smaller.isTooLong();
		String most = tooLong ? "" + Song.MOST_MINUTES
				: megabytes(FileKind.SOUND_MOST);
		String why = tooLong
				? activity.getString(R.string.song_long_why,
						DateUtils.formatElapsedTime(
								(smaller.micros() + 999999) / 1000000), most)
				: activity.getString(job.size > FileKind.SOUND_MOST
								? R.string.song_large_why
								: R.string.song_large_unsaid_why,
						megabytes(job.size), most,
						megabytes(smaller.bytes()));
		dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(tooLong ? R.string.song_long
						: R.string.song_large, job.name))
				.setMessage(why)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> d.cancel())
				.setPositiveButton(tooLong ? activity.getString(
								R.string.song_first_minutes, most)
								: activity.getString(
								R.string.song_make_smaller),
						(d, which) -> make(job))
				.setOnCancelListener(d -> state.job.setValue(null))
				.show();
		// At large text it takes two lines instead of being cut.
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setSingleLine(false);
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
	static String megabytes(long bytes) {
		var format = NumberFormat.getInstance();
		format.setMaximumFractionDigits(1);
		format.setRoundingMode(RoundingMode.CEILING);
		return format.format(bytes / 1048576.0);
	}
}
