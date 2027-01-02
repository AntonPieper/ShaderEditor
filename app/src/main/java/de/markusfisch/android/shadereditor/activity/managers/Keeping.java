package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.film.FilmFolder;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * "Save on the phone" in Android's share sheet: a picture or a film that is
 * shared is kept by one tap. From Android 10 on it goes into the gallery,
 * before that to the place the system's save dialog asks for; neither needs a
 * permission. Main thread only, but for the copy.
 */
public final class Keeping {
	/** What the button in Android's sheet starts the main screen with. */
	static final String ACTION = MainActivity.class.getName() + ".KEEP";
	/** The path of the file to keep. */
	static final String FILE = "keep_file";
	private static final String ASKED = "keeping";
	// A file that is being copied is not copied beside itself.
	private static final Set<String> COPYING =
			Collections.newSetFromMap(new ConcurrentHashMap<>());
	private static final Executor COPIES = Executors.newSingleThreadExecutor();

	private record Done(int says, @Nullable Uri uri, @Nullable String type) {
	}

	/** What a turn keeps: what is to be said of a copy. */
	public static final class State extends ViewModel {
		final MutableLiveData<Done> done = new MutableLiveData<>();
	}

	private final AppCompatActivity activity;
	private final State state;
	private final ActivityResultLauncher<Intent> create;
	// The file whose place the save dialog asks for.
	@Nullable
	private String asked;

	/** Make it in the screen's onCreate: it asks for a result. */
	Keeping(@NonNull AppCompatActivity activity) {
		this.activity = activity;
		var registry = activity.getSavedStateRegistry();
		Bundle saved = registry.consumeRestoredStateForKey(ASKED);
		if (saved != null) {
			asked = saved.getString(FILE);
		}
		registry.registerSavedStateProvider(ASKED, () -> {
			Bundle out = new Bundle();
			out.putString(FILE, asked);
			return out;
		});
		create = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				this::placed);
		state = new ViewModelProvider(activity).get(State.class);
		state.done.observe(activity, done -> {
			if (done != null) {
				state.done.setValue(null);
				tell(done);
			}
		});
	}

	/** The button's intent for a picture or a film. */
	@NonNull
	static Intent intent(@NonNull Context context, @NonNull File file) {
		return new Intent(context, MainActivity.class).setAction(ACTION)
				.putExtra(FILE, file.getPath());
	}

	/** Whether intent is the button's, which is then answered. */
	boolean take(@Nullable Intent intent) {
		if (intent == null || !ACTION.equals(intent.getAction())) {
			return false;
		}
		// Not once more when the screen is made again.
		intent.setAction(null);
		if ((intent.getFlags() &
				Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
			return true;
		}
		// Any app may start the screen: only a file of what we share.
		File file = own(intent.getStringExtra(FILE));
		if (file == null) {
			say(R.string.keep_gone);
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			copy(file, null);
		} else if (!file.getPath().equals(asked)) {
			ask(file);
		}
		return true;
	}

	@Nullable
	private File own(@Nullable String path) {
		if (path == null) {
			return null;
		}
		try {
			// Through links and "..": where it really lies.
			File file = new File(path).getCanonicalFile();
			File folder = file.getParentFile();
			File root = folder != null ? folder.getParentFile() : null;
			return file.isFile() && type(file.getName()) != null &&
					root != null && (root.equals(new File(
					activity.getCacheDir(), LibraryShare.FOLDER)
					.getCanonicalFile()) || root.equals(FilmFolder.films(
					activity.getFilesDir()).getCanonicalFile()))
					? file
					: null;
		} catch (IOException e) {
			return null;
		}
	}

	@Nullable
	private static String type(@NonNull String name) {
		return name.endsWith(".png") ? "image/png"
				: name.endsWith(".mp4") ? "video/mp4" : null;
	}

	private void ask(@NonNull File file) {
		asked = file.getPath();
		try {
			create.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT)
					.addCategory(Intent.CATEGORY_OPENABLE)
					.setType(type(file.getName()))
					.putExtra(Intent.EXTRA_TITLE, file.getName()));
		} catch (ActivityNotFoundException e) {
			asked = null;
			say(R.string.keep_failed);
		}
	}

	private void placed(@NonNull ActivityResult result) {
		String path = asked;
		asked = null;
		Uri uri = result.getData() != null ? result.getData().getData() : null;
		if (result.getResultCode() != Activity.RESULT_OK || uri == null) {
			return;
		}
		File file = own(path);
		if (file == null) {
			// The target is not touched: it may be a file of the user's.
			say(R.string.keep_gone);
			return;
		}
		copy(file, uri);
	}

	// chosen: where the save dialog said, before Android 10; else null.
	private void copy(@NonNull File file, @Nullable Uri chosen) {
		String path = file.getPath();
		if (!COPYING.add(path)) {
			return;
		}
		ContentResolver resolver =
				activity.getApplicationContext().getContentResolver();
		var done = state.done;
		COPIES.execute(() -> {
			try {
				done.postValue(copied(resolver, file, chosen));
			} finally {
				COPYING.remove(path);
			}
		});
	}

	@NonNull
	private static Done copied(@NonNull ContentResolver resolver,
			@NonNull File file, @Nullable Uri chosen) {
		String type = type(file.getName());
		Uri uri = chosen;
		boolean begun = false;
		// Opened first: a file tidied away leaves no entry.
		try (InputStream in = new FileInputStream(file)) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				uri = entry(resolver, file.getName(), type);
			}
			if (uri == null) {
				throw new IOException(file.getName());
			}
			try (OutputStream out = resolver.openOutputStream(uri)) {
				if (out == null) {
					throw new IOException(file.getName());
				}
				begun = true;
				DirectoryProjectFiles.copy(in, out);
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				ContentValues whole = new ContentValues();
				whole.put(MediaStore.MediaColumns.IS_PENDING, 0);
				if (resolver.update(uri, whole, null, null) != 1) {
					throw new IOException(file.getName());
				}
				return new Done(R.string.keep_in_gallery, uri, type);
			}
			return new Done(R.string.keep_saved, uri, type);
		} catch (IOException | RuntimeException e) {
			// The gallery's entry is ours; what the dialog gave only once
			// it was written into.
			if (uri != null && (chosen == null || begun)) {
				try {
					if (chosen != null) {
						DocumentsContract.deleteDocument(resolver, uri);
					} else {
						resolver.delete(uri, null, null);
					}
				} catch (IOException | RuntimeException again) {
					// It stays; a pending entry of the gallery is unseen.
				}
			}
			return new Done(R.string.keep_failed, null, null);
		}
	}

	// A new entry of the gallery, unseen until it is whole.
	@Nullable
	@RequiresApi(Build.VERSION_CODES.Q)
	private static Uri entry(@NonNull ContentResolver resolver,
			@NonNull String name, @Nullable String type) {
		boolean film = "video/mp4".equals(type);
		ContentValues values = new ContentValues();
		values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
		values.put(MediaStore.MediaColumns.MIME_TYPE, type);
		values.put(MediaStore.MediaColumns.RELATIVE_PATH,
				(film ? Environment.DIRECTORY_MOVIES
						: Environment.DIRECTORY_PICTURES) + "/Shader Editor");
		values.put(MediaStore.MediaColumns.IS_PENDING, 1);
		return resolver.insert(film
				? MediaStore.Video.Media.getContentUri(
				MediaStore.VOLUME_EXTERNAL_PRIMARY)
				: MediaStore.Images.Media.getContentUri(
				MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
	}

	private void say(int sentence) {
		state.done.setValue(new Done(sentence, null, null));
	}

	private void tell(@NonNull Done done) {
		if (done.uri == null) {
			Message.stay(activity, activity.getString(done.says));
			return;
		}
		Snackbar bar = Message.make(activity,
				activity.getString(done.says), Snackbar.LENGTH_LONG);
		bar.setAction(R.string.keep_view, v -> view(done));
		Message.hold(bar);
	}

	private void view(@NonNull Done done) {
		try {
			activity.startActivity(new Intent(Intent.ACTION_VIEW)
					.setDataAndType(done.uri, done.type)
					.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
		} catch (ActivityNotFoundException | SecurityException e) {
			// Not show(): the message tapped is still the held one.
			Message.stay(activity,
					activity.getString(R.string.cannot_open_content));
		}
	}
}
