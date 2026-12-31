package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.SongRow;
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

	private enum Step {
		READING, THERE, LARGE, LONG, NO_SOUND, UNREAD, REFUSED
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
		private volatile String name = "";
		private Step step = Step.READING;
		// In bytes for LARGE, 0 where nobody said, and seconds for LONG.
		private long size;
		private Said why;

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
		var projects = new Projects(state.getApplication());
		READING.execute(() -> {
			byte[] song = null;
			try {
				song = read(state.getApplication(), uri, job);
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				// What a provider throws is its own choice.
				job.step = Step.UNREAD;
			}
			var bytes = song;
			// Not of this screen, which a turn may end before.
			new Handler(Looper.getMainLooper()).post(() -> {
				if (job.cancel.isCanceled()) {
					return;
				} else if (bytes == null) {
					state.job.setValue(job);
				} else {
					write(state, projects, job, bytes);
				}
			});
		});
	}

	// The song, or null for the reason in the step of job.
	@Nullable
	private static byte[] read(@NonNull Application app, @NonNull Uri uri,
			@NonNull Job job) throws IOException {
		var resolver = app.getContentResolver();
		String title = uri.getLastPathSegment();
		long size = 0;
		try (var row = resolver.query(uri, new String[]{
				OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null,
				null, null, job.cancel)) {
			if (row != null && row.moveToFirst()) {
				title = row.getString(0);
				size = row.getLong(1);
			}
		}
		String type = resolver.getType(uri);
		String ending = type != null ? MimeTypeMap.getSingleton()
				.getExtensionFromMimeType(type) : null;
		job.name = NewSound.songName(title,
				ending != null ? "." + ending : "");
		if (size > FileKind.SOUND_MOST) {
			job.size = size;
			job.step = Step.LARGE;
			return null;
		}
		var out = new ByteArrayOutputStream((int) Math.max(1 << 16, size));
		try (var file = resolver.openAssetFileDescriptor(uri, "r",
				job.cancel)) {
			if (file == null) {
				throw new IOException();
			}
			try (var in = file.createInputStream()) {
				var buffer = new byte[1 << 16];
				for (int n; (n = in.read(buffer)) > -1; ) {
					job.cancel.throwIfCanceled();
					out.write(buffer, 0, n);
					if (out.size() > FileKind.SOUND_MOST) {
						job.step = Step.LARGE;
						return null;
					}
				}
			}
		}
		var bytes = out.toByteArray();
		return plays(bytes, job) ? bytes : null;
	}

	private static boolean plays(@NonNull byte[] bytes, @NonNull Job job) {
		try {
			var song = opener.open(bytes);
			job.size = song.micros() / 1000000;
			boolean isLong = song.micros() > Song.MOST_MINUTES * 60000000L;
			song.close();
			if (isLong) {
				job.step = Step.LONG;
			}
			return !isLong;
		} catch (Song.Unplayable e) {
			job.step = Step.NO_SOUND;
			return false;
		} catch (IllegalStateException e) {
			// Others hold what it needs: it may play later.
			return true;
		}
	}

	private static void write(@NonNull State state,
			@NonNull Projects projects, @NonNull Job job,
			@NonNull byte[] bytes) {
		ProjectPath[] made = {null};
		projects.change(job.key, store -> put(store, job, bytes, made),
				change -> {
			if (job.cancel.isCanceled()) {
				if (made[0] != null &&
						change instanceof ProjectStore.Done done) {
					projects.change(job.key, store -> store.delete(made[0],
							done.revision()), gone -> {
					});
				}
				return;
			}
			job.step = Step.THERE;
			if (change instanceof ProjectStore.Refused refused) {
				job.step = Step.REFUSED;
				job.why = refused.said();
			}
			state.job.setValue(job);
		});
	}

	// Under a free name, made then; the same file is there once.
	@NonNull
	private static ProjectStore.Change put(@NonNull ProjectStore store,
			@NonNull Job job, @NonNull byte[] bytes,
			@NonNull ProjectPath[] made) {
		ProjectPath folder = ShaderInputs.folder(job.shader);
		var listing = store.list(folder);
		if (job.cancel.isCanceled() ||
				!(listing instanceof ProjectStore.Entries listed)) {
			return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
					listing instanceof ProjectStore.Unlisted unlisted
							? unlisted.said()
							: Said.of(Said.Kind.CANNOT_OPEN));
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry entry : listed.entries()) {
			names.add(entry.name());
			if (!entry.folder() && (entry.size() == bytes.length ||
					entry.size() == ProjectStore.UNKNOWN &&
							entry.name().equals(job.name)) &&
					store.read(at(folder, entry.name()), bytes.length)
							instanceof ProjectStore.Content there &&
					Arrays.equals(there.bytes(), bytes)) {
				job.name = entry.name();
				return new ProjectStore.Done(null);
			}
		}
		int dot = job.name.lastIndexOf('.');
		job.name = new Naming(names).unused(dot > 0
						? job.name.substring(0, dot) : job.name,
				dot > 0 ? job.name.substring(dot) : "");
		made[0] = at(folder, job.name);
		return store.write(made[0], bytes, null);
	}

	@NonNull
	private static ProjectPath at(@Nullable ProjectPath folder,
			@NonNull String name) {
		return ProjectPath.of(folder != null ? folder + "/" + name : name);
	}

	private void show(@Nullable Job job) {
		hide();
		if (job == null) {
			return;
		}
		switch (job.step) {
			case READING -> main.postDelayed(showWait,
					WaitDialog.SHOW_AFTER_MILLIS);
			case THERE -> {
				state.job.setValue(null);
				listener.onSong(job.shader, job.name);
			}
			case LARGE -> ask(job, R.string.song_large, job.size > 0
					? activity.getString(R.string.song_large_why,
							megabytes(job.size),
							megabytes(FileKind.SOUND_MOST))
					: activity.getString(R.string.said_song_large, job.name,
							megabytes(FileKind.SOUND_MOST)));
			case LONG -> ask(job, R.string.song_long, activity.getString(
					R.string.song_long_why, SongRow.time(job.size),
					"" + Song.MOST_MINUTES));
			case NO_SOUND -> say(job, activity.getString(
					R.string.song_no_sound, job.name));
			case UNREAD -> say(job, activity.getString(
					R.string.nav_cannot_open_file));
			case REFUSED -> say(job, activity.getString(
					R.string.nav_cannot_create, job.name,
					SaidWords.of(activity, job.why)));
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

	private void ask(@NonNull Job job, int title, @NonNull String why) {
		dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(title, job.name))
				.setMessage(why)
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

	private void say(@NonNull Job job, @NonNull String why) {
		state.job.setValue(null);
		Message.hold(Message.make(activity, why, Snackbar.LENGTH_LONG)
				.setAction(R.string.song_choose_another,
						v -> choose(job.key, job.shader)));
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
