package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.Samples;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * The pictures that come with the examples, put into the examples'
 * store of pictures by path, as any folder keeps the pictures of its
 * shaders, marked as bundled: only where it has none yet, so a picture
 * taken when an example ran on this phone stays, and a run replaces a
 * bundled one. The drawer then shows the examples
 * as any folder, and knows nothing of them. The pictures come from
 * two places: assets/example-pictures, which lies beside the tree of
 * examples and has a picture at the path of its example, ending in
 * .webp; and Samples, for an example without one there, because it
 * looks as in the list of release builds.
 */
final class ExamplePictures {
	private static final String PICTURES = "example-pictures";
	private static final String WEBP = ".webp";
	private static final Executor READING =
			Executors.newSingleThreadExecutor();
	// The session filled in this process, so that a rotation reads none of
	// the pictures back. On main.
	private static String filled;
	// Who is told once its pictures are kept, or null when none are on
	// their way. On main.
	private static List<Runnable> waiting;

	private ExamplePictures() {
	}

	/**
	 * Fill the store. kept is called on the main thread once the pictures
	 * are there, also for a screen made again while they are on their way:
	 * what was read of the examples before then has none.
	 */
	static void fill(@NonNull Context context, @NonNull Projects projects,
			@NonNull Runnable kept) {
		Context app = context.getApplicationContext();
		Handler main = new Handler(Looper.getMainLooper());
		projects.examples(app.getString(R.string.nav_explore), key -> {
			if (key == null) {
				return;
			} else if (key.equals(filled)) {
				if (waiting != null) {
					waiting.add(kept);
				}
				return;
			}
			filled = key;
			List<Runnable> told = new ArrayList<>(List.of(kept));
			waiting = told;
			Runnable done = () -> {
				if (waiting == told) {
					waiting = null;
				}
				for (Runnable one : told) {
					one.run();
				}
			};
			READING.execute(() -> {
				Previews previews = projects.previews(key);
				if (previews == null) {
					main.post(done);
					return;
				}
				Map<String, Integer> shared = new LinkedHashMap<>();
				for (Samples.Sample sample : Samples.ALL) {
					shared.put(sample.path(), sample.thumbId());
				}
				List<String> paths;
				try {
					paths = AssetProjectFiles.of(app.getAssets(),
							Projects.EXAMPLES).files();
				} catch (IOException e) {
					main.post(done);
					return;
				}
				Map<ProjectPath, byte[]> missing = new LinkedHashMap<>();
				for (String name : paths) {
					if (!name.endsWith(".frag")) {
						continue;
					}
					ProjectPath path = ProjectPath.parse(name).value();
					Previews.Picture stored = path != null
							? previews.get(path)
							: null;
					if (path == null || (stored != null && Previews
							.NOT_CAPTURED.equals(stored.revision()))) {
						continue;
					}
					Integer id = shared.get(name);
					byte[] picture = id != null
							? read(app, id)
							: read(app.getAssets(), PICTURES + "/" +
							name.substring(0, name.length() - ".frag".length())
							+ WEBP);
					// A capture stays; the bundled picture, kept before it
					// was marked so, is marked now.
					if (picture != null && (stored == null ||
							Arrays.equals(stored.png(), picture))) {
						missing.put(path, picture);
					}
				}
				// Once the last is kept, the drawer reads them.
				int[] left = {missing.size()};
				if (missing.isEmpty()) {
					main.post(done);
				}
				for (Map.Entry<ProjectPath, byte[]> picture :
						missing.entrySet()) {
					// Marked as bundled: a capture of the example as it
					// runs here replaces it.
					projects.setPreview(key, picture.getKey(),
							Previews.NOT_CAPTURED, picture.getValue(),
							problem -> {
								if (--left[0] == 0) {
									main.post(done);
								}
							});
				}
			});
		});
	}

	private static byte[] read(@NonNull Context context, int id) {
		try {
			return read(context.getResources().openRawResource(id));
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static byte[] read(@NonNull AssetManager assets,
			@NonNull String path) {
		try {
			return read(assets.open(path));
		} catch (IOException e) {
			return null;
		}
	}

	private static byte[] read(@NonNull InputStream stream) {
		try (InputStream in = stream) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > 0; ) {
				out.write(buffer, 0, n);
			}
			return out.toByteArray();
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}
}
