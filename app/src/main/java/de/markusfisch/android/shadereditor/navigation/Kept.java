package de.markusfisch.android.shadereditor.navigation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What was read of all the folders of a place, by its key, and what the
 * drawer says of it: it belongs to the place, not to the screen that
 * shows it, so a screen made again after a turn finds it as it was.
 * It holds no view, context or handler. Main thread, but for the fields
 * that say so.
 */
public final class Kept {
	private static final Map<String, Kept> PLACES = new HashMap<>();

	/** What the last walk read, or null. Any thread. */
	public volatile Contents known;
	/** What the last walk listed, or null. */
	public volatile List<OpenProject.Item> items;
	/**
	 * What folders are called in the reader's language, by their paths, as
	 * the last walk read it.
	 */
	public Map<String, String> called = Map.of();
	/** The files saved here since, by time. */
	public final Map<String, Long> touched = new ConcurrentHashMap<>();
	/** What each manifest named when it was read, by its path. */
	public final Map<String, Named> named = new ConcurrentHashMap<>();
	/** What {@link Tags} said of each file when it was read, by its path. */
	public final Map<String, Tagged> tagged = new ConcurrentHashMap<>();
	/** Whether there was more than it reads: nothing is known then. */
	public boolean tooMuch;
	/** What the folders hold and what the first level says of it. */
	public final Holdings holdings = new Holdings();

	/** The shader the manifest at file names, null where it is not valid. */
	public record Named(OpenProject.Item file, ProjectPath entry) {
	}

	/** The words of file, as it was listed when they were read. */
	public record Tagged(OpenProject.Item file, Set<String> words) {
	}

	private Kept() {
	}

	/** The folder whose main shader the file at path is, or null. */
	public String folder(String path) {
		return Contents.folder(known, holdings.mains, path);
	}

	/**
	 * What the file at path is called alone: a main shader as its folder
	 * is. A main.frag that lies in no folder is that of project, null for
	 * none that has a name of its own, as the library.
	 */
	public String called(String path, String project) {
		String folder = folder(path);
		String shown = folder != null ? folder : path;
		return project != null && path.equals(ProjectManifest.MAIN.toString())
				? project : shown.substring(shown.lastIndexOf('/') + 1);
	}

	/** What is kept of the place with key, made when there is none. */
	public static Kept of(String key) {
		Kept kept = PLACES.get(key);
		if (kept == null) {
			kept = new Kept();
			PLACES.put(key, kept);
		}
		return kept;
	}
}
