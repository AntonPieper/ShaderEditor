package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * What every folder of a place holds, from one reading of all of it: how
 * many files, and its shaders, those of its folders among them. A shader
 * is told as the headings of a level tell it, by its name, so that what
 * stands inside a folder adds up to what is said of it. A folder with a
 * main shader is one shader, wherever it lies, with its files as parts; the
 * root is none, where a main.frag is one shader of many.
 */
public final class Contents {
	/**
	 * A file by its path: a shader, with the time it or any of its parts
	 * was changed, or an image beside one. project is the folder whose
	 * main shader it is, or null.
	 */
	public record Entry(String path, boolean image, long changed,
			String project) {
		/** One of which only its path is known: a main.frag is its folder. */
		public Entry(String path, boolean image, long changed) {
			this(path, image, changed,
					isMain(path) && !parent(path).isEmpty()
							? parent(path)
							: null);
		}

		/** Its name; a shader with parts is called as its folder is. */
		String name() {
			String shown = hasParts() ? project : path;
			return shown.substring(shown.lastIndexOf('/') + 1);
		}

		/** Whether it is the main shader of a folder that is one. */
		boolean hasParts() {
			return project != null;
		}

		/** The main shader as its folder names it: "main.frag". */
		String part() {
			return path.substring(project.length() + 1);
		}
	}

	/**
	 * What a folder holds: how many files, those below it too, and when
	 * the newest of them was changed, 0 where none has a time; its
	 * main shader, if it is one shader, else null; whether it has a manifest
	 * and yet no main shader, nor is a library; and its shaders, the one
	 * changed last first, or beside main its parts: passes, then images,
	 * by name. It is a library where it holds a file of its own name,
	 * glow/glow.glsl, as {@code <glow/glow.glsl>} includes it.
	 */
	public static final class Folder {
		final List<Entry> entries = new ArrayList<>();
		int files;
		long changed;
		Entry main;
		boolean manifest;
		boolean library;

		boolean lacksMain() {
			return manifest && main == null && !library;
		}
	}

	private final Map<String, Folder> folders = new HashMap<>();

	/** As below, where no manifest names a shader. */
	public Contents(String in, List<OpenProject.Item> items) {
		this(in, items, Map.of());
	}

	/**
	 * @param in      the folder that was read, "" for the root
	 * @param items   all that was found below it, folders too
	 * @param entries what the valid manifests name, from the root, by the
	 *                folders they are in
	 */
	public Contents(String in, List<OpenProject.Item> items,
			Map<String, ProjectPath> entries) {
		// The main shader of each folder that is one shader, and when that
		// was changed.
		Map<String, String> mains = new HashMap<>();
		Map<String, Long> projects = new HashMap<>();
		Set<String> files = new HashSet<>();
		Set<String> marked = new HashSet<>(entries.keySet());
		folders.put(in, new Folder());
		for (OpenProject.Item item : items) {
			String path = item.path().toString();
			if (item.folder()) {
				folders.put(path, new Folder());
				continue;
			}
			files.add(path);
			if (isMain(path)) {
				marked.add(parent(path));
			}
		}
		marked.remove("");
		for (String folder : marked) {
			ProjectPath main = ProjectManifest.mainShader(folder,
					entries.get(folder), at -> files.contains(at.toString()));
			if (main != null) {
				mains.put(folder, main.toString());
				projects.put(folder, 0L);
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
				add(in, item, mains, projects);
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
			Map<String, ProjectPath> entries, Map<String, Long> touched) {
		List<OpenProject.Item> told = new ArrayList<>(items.size());
		for (OpenProject.Item item : items) {
			Long time = touched.get(item.path().toString());
			told.add(time != null && time > item.modified()
					? new OpenProject.Item(item.path(), item.folder(),
					item.size(), time)
					: item);
		}
		return new Contents(in, told, entries);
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
	 * The same of a folder of which only its own listing is read: null
	 * where it has folders, as nobody knows what these hold.
	 */
	public static String count(Reading reading, FolderListing.Words words) {
		List<OpenProject.Item> items = new ArrayList<>();
		for (Reading.Entry entry : reading.visible()) {
			if (entry.folder()) {
				return null;
			}
			items.add(new OpenProject.Item(ProjectPath.parse(entry.name())
					.value(), false, entry.size(), entry.modified()));
		}
		return new Contents("", items).count("", words);
	}

	// Counts the file in every folder it is below.
	private void add(String in, OpenProject.Item file,
			Map<String, String> mains, Map<String, Long> projects) {
		String path = file.path().toString();
		String name = file.path().getFileName();
		boolean shader = new Reading.Entry(name, false, 0, file.size())
				.group() == Row.Group.SHADER;
		boolean image = !shader && file.size() <= Face.LARGEST &&
				FileKind.hint(name, null) == FileKind.PICTURE;
		Entry entry = new Entry(path, image, Math.max(0, file.modified()),
				null);
		if (namesLibrary(path)) {
			folders.get(parent(path)).library = true;
		}
		if (name.equals(ProjectManifest.FILE.toString())) {
			folders.get(parent(path)).manifest = true;
		}
		String at = path;
		do {
			at = parent(at);
			Folder folder = folders.get(at);
			++folder.files;
			folder.changed = Math.max(folder.changed, file.modified());
			String main = mains.get(at);
			if (main == null) {
				if (shader) {
					folder.entries.add(entry);
				}
			} else if (main.equals(path)) {
				// Above it the folder is this shader, also where the file is
				// a part of a folder between.
				entry = new Entry(path, false, projects.get(at), at);
				folder.main = entry;
				shader = true;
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
