package de.markusfisch.android.shadereditor.navigation;

/**
 * One list the drawer can show, and the level above it, the part
 * before it in the path. The drawer has one column: a tap goes into a
 * level, a part of the path goes out of it.
 */
public record Level(String name, Level up) {
	/**
	 * The top, above every root: the app's own storage, whose files
	 * are at its own root once its session is known.
	 */
	public static final Level TOP = new Level("folders", null);

	private static final String FOLDER = "folder:";

	/**
	 * What the level of all shaders of a folder is called in its path:
	 * no file is, and it needs no escape where a level is kept.
	 */
	public static final String ALL = "\uE000all";

	/** The root of a folder opened before, known to its source by key. */
	public static Level root(String key) {
		return new Level(FOLDER + key, TOP);
	}

	/**
	 * The level a name of {@link #name()} stands for, or null when it
	 * stands for none.
	 */
	public static Level of(String name) {
		if (TOP.name.equals(name)) {
			return TOP;
		}
		if (name == null || !name.startsWith(FOLDER)) {
			return null;
		}
		String[] parts = name.substring(FOLDER.length()).split("/", -1);
		Level level = null;
		for (String part : parts) {
			if (part.isEmpty()) {
				return null;
			}
			level = level == null ? root(part) : level.enter(part);
		}
		return level;
	}

	/**
	 * The folder at path of the folder opened before with key, its root
	 * when path is null or empty.
	 */
	public static Level folder(String key, String path) {
		return path == null || path.isEmpty()
				? root(key)
				: of(FOLDER + key + "/" + path);
	}

	/** The folder child in this folder. */
	public Level enter(String child) {
		return new Level(name + "/" + child, this);
	}

	/**
	 * The key of the folder opened before this level is in, or null
	 * when it is in none.
	 */
	public String key() {
		if (!name.startsWith(FOLDER)) {
			return null;
		}
		int slash = name.indexOf('/');
		return name.substring(FOLDER.length(),
				slash < 0 ? name.length() : slash);
	}

	/**
	 * The path of this folder from the root of the folder opened
	 * before, or null for that root and for levels outside of it.
	 */
	public String path() {
		int slash = name.startsWith(FOLDER) ? name.indexOf('/') : -1;
		return slash < 0 ? null : name.substring(slash + 1);
	}

	/** Whether this is the level that lists all shaders of a folder. */
	public boolean isAll() {
		return ALL.equals(path());
	}

	/** Whether this level is below the other one, at any depth. */
	public boolean isBelow(Level other) {
		for (Level level = up; level != null; level = level.up) {
			if (level.equals(other)) {
				return true;
			}
		}
		return false;
	}
}
