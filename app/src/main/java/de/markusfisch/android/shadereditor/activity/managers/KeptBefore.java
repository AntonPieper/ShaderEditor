package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What ran before a state was opened, one for each shader, in the app's
 * own storage, which no backup takes: never in the folder, which may be
 * somebody's Git. It is put aside first and takes the place of the one
 * before only once the state has started, so what is refused costs
 * nothing. Not for the main thread.
 */
final class KeptBefore {
	// So many shaders, those opened in last: each may take megabytes.
	private static final int MOST = 10;
	private static final String ASIDE = "aside";

	private final File folder;

	KeptBefore(@NonNull File storage) {
		folder = new File(storage, "before");
	}

	private File file(@NonNull String key, @NonNull ProjectPath running) {
		// Of any path a name every storage takes.
		return new File(folder, ProjectFiles.revision((key + "/" + running)
				.getBytes(StandardCharsets.UTF_8))
				.replaceAll("[^0-9a-zA-Z]", ""));
	}

	/** Puts state and its picture aside. */
	void put(@NonNull ShaderState state, @NonNull String from,
			@Nullable byte[] picture) throws IOException {
		if (!folder.isDirectory() && !folder.mkdirs()) {
			throw new IOException("the app's storage cannot be written");
		}
		File aside = new File(folder, ASIDE);
		try (var out = new DataOutputStream(new FileOutputStream(aside))) {
			out.writeInt(picture != null ? picture.length : 0);
			if (picture != null) {
				out.write(picture);
			}
			ShaderStateFile.write(state, from, out);
		} catch (IOException e) {
			drop();
			throw e;
		}
	}

	/** What was put aside is what ran before in the shader running. */
	void take(@NonNull String key, @NonNull ProjectPath running) {
		File file = file(key, running);
		// Not every storage replaces a file.
		if (!new File(folder, ASIDE).renameTo(file) && file.delete()) {
			new File(folder, ASIDE).renameTo(file);
		}
		File[] all = folder.listFiles();
		if (all != null && all.length > MOST) {
			Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(),
					b.lastModified()));
			for (int i = 0; i < all.length - MOST; ++i) {
				all[i].delete();
			}
		}
	}

	/** What was put aside is not needed. */
	void drop() {
		new File(folder, ASIDE).delete();
	}

	boolean has(@NonNull String key, @NonNull ProjectPath running) {
		return file(key, running).isFile();
	}

	/** When it was left, or 0. */
	long left(@NonNull String key, @NonNull ProjectPath running) {
		return file(key, running).lastModified();
	}

	@Nullable
	byte[] picture(@NonNull String key, @NonNull ProjectPath running) {
		try (var in = open(key, running)) {
			byte[] picture = picture(in);
			return picture.length > 0 ? picture : null;
		} catch (IOException e) {
			return null;
		}
	}

	@NonNull
	ShaderState read(@NonNull String key, @NonNull ProjectPath running)
			throws IOException, StateRefused {
		try (var in = open(key, running)) {
			picture(in);
			return ShaderStateFile.read(in);
		}
	}

	@NonNull
	private DataInputStream open(@NonNull String key,
			@NonNull ProjectPath running) throws IOException {
		return new DataInputStream(new FileInputStream(file(key, running)));
	}

	@NonNull
	private static byte[] picture(@NonNull DataInputStream in)
			throws IOException {
		byte[] picture = new byte[in.readInt()];
		in.readFully(picture);
		return picture;
	}
}
