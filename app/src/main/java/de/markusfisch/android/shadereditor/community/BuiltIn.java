package de.markusfisch.android.shadereditor.community;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/**
 * Which shaders of Community come with the app: the author of the app's
 * examples publishes them there, so a shader's id follows from its path
 * in the examples' folder (FORMAT.md: the author, then the path without
 * .frag or /main.frag). That holds only at the address the app comes
 * with: at another, somebody else may have that author's name, so there
 * nothing is built in.
 */
public final class BuiltIn {
	/** The address of Community the app comes with. */
	public static final URI HOME = URI.create(
			"https://antonpieper.github.io/shadereditor-community/");

	private static final String AUTHOR = "shadereditor/";
	private static final String SHADER = ".frag";

	private final Map<String, String> paths = new HashMap<>();

	private BuiltIn() {
	}

	/**
	 * Those of the folder examples, for the site at the address root,
	 * which is the one asked first, not one it moved to. Reads the files:
	 * call it off the main thread.
	 */
	public static BuiltIn of(URI root, ProjectStore examples) {
		BuiltIn builtIn = new BuiltIn();
		if (!HOME.equals(root) || !(examples.list(null)
				instanceof ProjectStore.Entries entries)) {
			return builtIn;
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			if (!entry.folder()) {
				if (name.endsWith(SHADER)) {
					builtIn.paths.put(AUTHOR + name.substring(0,
							name.length() - SHADER.length()), name);
				}
				continue;
			}
			String main = name + "/" + ProjectManifest.MAIN;
			ProjectPath path = ProjectPath.parse(main).value();
			if (path != null && examples.head(path, 1) != null) {
				builtIn.paths.put(AUTHOR + name, main);
			}
		}
		return builtIn;
	}

	/** The path in the examples' folder of the shader id, or null. */
	public String path(String id) {
		return paths.get(id);
	}
}
