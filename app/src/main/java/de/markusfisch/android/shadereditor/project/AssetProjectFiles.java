package de.markusfisch.android.shadereditor.project;

import android.content.res.AssetManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A folder of files that come with the app, such as the examples: what
 * lies under one folder of its assets. It is read-only, and its bytes
 * change only with the app, so it needs no grant and is never stale.
 */
public final class AssetProjectFiles implements ProjectStore {
	private final AssetManager assets;
	private final String root;
	// The files' paths below root, read when first asked for.
	private volatile List<String> files;

	private AssetProjectFiles(AssetManager assets, String root) {
		this.assets = assets;
		this.root = root;
	}

	/** The files under folder root of the app's assets. */
	public static AssetProjectFiles of(AssetManager manager, String root) {
		return new AssetProjectFiles(manager, root);
	}

	/**
	 * The paths below root of all its files, none when this build of the app
	 * has no such folder. The build writes them to root.index: assets tell a
	 * folder from a file only by listing it, and each listing reads through
	 * every entry of the app and of Android. Throws when the build wrote no
	 * list for root, see listedAssets in build.gradle.kts.
	 */
	public List<String> files() throws IOException {
		List<String> read = files;
		if (read == null) {
			try (InputStream in = assets.open(root + ".index")) {
				String all = new String(DirectoryProjectFiles.readBytes(in,
						-1, Long.MAX_VALUE), StandardCharsets.UTF_8);
				read = all.isEmpty() ? List.of() : List.of(all.split("\n"));
			}
			files = read;
		}
		return read;
	}

	@Override
	public Read read(ProjectPath path) {
		return read(path, Long.MAX_VALUE);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		try (InputStream in = assets.open(asset(path))) {
			byte[] bytes = DirectoryProjectFiles.readBytes(in, -1, limit);
			return bytes == null
					? new Failed(TOO_LARGE)
					: new Content(bytes, ProjectFiles.revision(bytes));
		} catch (FileNotFoundException e) {
			return null;
		} catch (IOException e) {
			return new Failed(SafProjectFiles.said(e,
					Said.reason(e.getMessage())).english());
		}
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		try (InputStream in = assets.open(asset(path))) {
			return DirectoryProjectFiles.head(in, count);
		} catch (IOException e) {
			return null;
		}
	}

	@Override
	public Listing list(ProjectPath folder) {
		String below = folder != null ? folder + "/" : "";
		try {
			// Each name in the folder, and whether it is a folder itself.
			Map<String, Boolean> names = new LinkedHashMap<>();
			for (String file : files()) {
				if (file.startsWith(below)) {
					int slash = file.indexOf('/', below.length());
					names.put(file.substring(below.length(),
							slash < 0 ? file.length() : slash), slash > -1);
				}
			}
			if (names.isEmpty()) {
				// The assets hold no empty folders.
				return null;
			}
			List<Entry> entries = new ArrayList<>();
			for (Map.Entry<String, Boolean> name : names.entrySet()) {
				entries.add(new Entry(StoreProblem.nfc(name.getKey()),
						name.getValue()));
			}
			return new Entries(entries);
		} catch (IOException e) {
			return new Unlisted(SafProjectFiles.said(e,
					Said.reason(e.getMessage())));
		}
	}

	private String asset(ProjectPath path) {
		return root + "/" + path;
	}
}
