package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * What every folder of a place holds, from one reading of all of it: how
 * many files, and its shaders, those of its folders among them. A shader
 * is told as the headings of a level tell it, by its name, so that what
 * stands inside a folder adds up to what is said of it. A folder with a
 * main.frag is one shader, wherever it lies, with its files as parts; the
 * root is none, where a main.frag is one shader of many.
 */
public final class Contents {
	/**
	 * A file by its path: a shader, with the time it or any of its parts
	 * was changed, or an image beside one.
	 */
	public record Entry(String path, boolean image, long changed) {
		/** Its name; a shader with parts is called as its folder is. */
		String name() {
			String shown = hasParts() ? parent(path) : path;
			return shown.substring(shown.lastIndexOf('/') + 1);
		}

		/** Whether it is the main.frag of a folder that is one shader. */
		boolean hasParts() {
			return isMain(path) && !parent(path).isEmpty();
		}
	}

	/**
	 * What a folder holds: how many files, those below it too, and when
	 * the newest of them was changed, 0 where none has a time; its
	 * main.frag, if it is one shader, else null; and its shaders, the one
	 * changed last first, or beside main its parts: passes, then images,
	 * by name. It is a library where it holds a file of its own name,
	 * glow/glow.glsl, as {@code <glow/glow.glsl>} includes it.
	 */
	public static final class Folder {
		final List<Entry> entries = new ArrayList<>();
		int files;
		long changed;
		Entry main;
		boolean library;
	}

	private final Map<String, Folder> folders = new HashMap<>();

	/**
	 * @param in    the folder that was read, "" for the root
	 * @param items all that was found below it, folders too
	 */
	public Contents(String in, List<OpenProject.Item> items) {
		// When each folder that is one shader was changed.
		Map<String, Long> projects = new HashMap<>();
		folders.put(in, new Folder());
		for (OpenProject.Item item : items) {
			String path = item.path().toString();
			if (item.folder()) {
				folders.put(path, new Folder());
			} else if (isMain(path) && !parent(path).isEmpty()) {
				projects.put(parent(path), 0L);
			}
		}
		for (OpenProject.Item item : items) {
			for (String at = item.path().toString(); !item.folder() &&
					!at.equals(in); ) {
				at = parent(at);
				Long changed = projects.get(at);
				if (changed != null) {
					projects.put(at, Math.max(changed, item.modified()));
				}
			}
		}
		for (OpenProject.Item item : items) {
			if (!item.folder()) {
				add(in, item, projects);
			}
		}
		for (Folder folder : folders.values()) {
			Collections.sort(folder.entries, (a, b) -> {
				int order = folder.main != null
						? Boolean.compare(a.image, b.image)
						: Long.compare(b.changed, a.changed);
				if (order == 0) {
					order = String.CASE_INSENSITIVE_ORDER.compare(a.name(),
							b.name());
				}
				return order != 0 ? order : a.path.compareTo(b.path);
			});
		}
	}

	/**
	 * What items hold, where the files named in touched were changed
	 * at the time said there if that is later than the reading's: what
	 * this app saved since it read, which it knows without reading again.
	 */
	public static Contents told(String in, List<OpenProject.Item> items,
			Map<String, Long> touched) {
		List<OpenProject.Item> told = new ArrayList<>(items.size());
		for (OpenProject.Item item : items) {
			Long time = touched.get(item.path().toString());
			told.add(time != null && time > item.modified()
					? new OpenProject.Item(item.path(), item.folder(),
					item.size(), time)
					: item);
		}
		return new Contents(in, told);
	}

	/**
	 * Forgets the saves made before a walk began: it saw those files,
	 * which may have been deleted or renamed since. Those made since
	 * stay.
	 */
	public static void forgetSaves(Map<String, Long> touched, long began) {
		for (Iterator<Long> it = touched.values().iterator(); it.hasNext(); ) {
			if (it.next() < began) {
				it.remove();
			}
		}
	}

	/** What the folder at path holds, or null where it was not read. */
	public Folder of(String path) {
		return folders.get(path);
	}

	/**
	 * What is said of how much the folder at path holds: "14 shaders", or
	 * "7 files" where it is one shader or has none; null for nothing.
	 */
	public String count(String path, FolderListing.Words words) {
		Folder folder = folders.get(path);
		return folder == null || folder.files == 0
				? null
				: folder.main == null && !folder.entries.isEmpty()
				? words.holdsShaders(folder.entries.size())
				: words.holdsFiles(folder.files);
	}

	/**
	 * The same of a folder of which only its own listing is read, first
	 * for the first level, where a main.frag is one shader of many: null
	 * where it has folders, as nobody knows what these hold.
	 */
	public static String count(Reading reading, boolean first,
			FolderListing.Words words) {
		// Counted as it is from the level above.
		String in = first ? "" : "in/";
		List<OpenProject.Item> items = new ArrayList<>();
		if (!first) {
			items.add(new OpenProject.Item(ProjectPath.of("in"), true, 0, 0));
		}
		for (Reading.Entry entry : reading.visible()) {
			if (entry.folder()) {
				return null;
			}
			items.add(new OpenProject.Item(ProjectPath.parse(
					in + entry.name()).value(), false, entry.size(),
					entry.modified()));
		}
		return new Contents("", items).count(first ? "" : "in", words);
	}

	// Counts the file in every folder it is below.
	private void add(String in, OpenProject.Item file,
			Map<String, Long> projects) {
		String path = file.path().toString();
		String name = file.path().getFileName();
		boolean shader = new Reading.Entry(name, false, 0, file.size())
				.group() == Row.Group.SHADER;
		boolean image = !shader && file.size() <= Face.LARGEST &&
				FileKind.hint(name, null) == FileKind.PICTURE;
		Long project = isMain(path) ? projects.get(parent(path)) : null;
		Entry entry = new Entry(path, image, Math.max(0, project != null
				? project
				: file.modified()));
		if (namesLibrary(path)) {
			folders.get(parent(path)).library = true;
		}
		String at = path;
		do {
			at = parent(at);
			Folder folder = folders.get(at);
			++folder.files;
			folder.changed = Math.max(folder.changed, file.modified());
			if (!projects.containsKey(at)) {
				if (shader) {
					folder.entries.add(entry);
				}
			} else if (isMain(path) && parent(path).equals(at)) {
				folder.main = entry;
			} else {
				if (shader || image) {
					folder.entries.add(entry);
				}
				// Above this folder it is only a part of it.
				shader = false;
			}
		} while (!at.equals(in));
	}

	/** Whether the file at path makes the folder it is in a library. */
	static boolean namesLibrary(String path) {
		String holder = parent(path);
		return !holder.isEmpty() && path.substring(holder.length() + 1)
				.equals(holder.substring(holder.lastIndexOf('/') + 1) +
						ShaderLanguage.INCLUDE);
	}

	private static boolean isMain(String path) {
		return Order.isMain(path.substring(path.lastIndexOf('/') + 1));
	}

	private static String parent(String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}
}
