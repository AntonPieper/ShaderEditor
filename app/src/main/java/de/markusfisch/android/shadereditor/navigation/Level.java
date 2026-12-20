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
	private static final String COMMUNITY = "community:";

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
		if (name != null && name.startsWith(COMMUNITY)) {
			return ofCommunity(name.substring(COMMUNITY.length())
					.split("/", -1));
		} else if (name == null || !name.startsWith(FOLDER)) {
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

	private static Level ofCommunity(String[] parts) {
		for (String part : parts) {
			if (part.isEmpty()) {
				return null;
			}
		}
		if (parts.length < 2) {
			return null;
		}
		Level level = root(parts[0]).ofCommunity(parts[1]);
		for (int i = 2; i < parts.length; ++i) {
			level = level.enter(parts[i]);
		}
		return level;
	}

	/**
	 * A list of Community that this root of the examples leads into,
	 * such as "all"; {@link #enter} goes deeper. It lists no folder, but
	 * it is in the examples: {@link #key()} is theirs.
	 */
	public Level ofCommunity(String list) {
		return new Level(COMMUNITY + key() + "/" + list, this);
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
		String prefix = name.startsWith(FOLDER)
				? FOLDER
				: name.startsWith(COMMUNITY) ? COMMUNITY : null;
		if (prefix == null) {
			return null;
		}
		int slash = name.indexOf('/');
		return name.substring(prefix.length(),
				slash < 0 ? name.length() : slash);
	}

	/**
	 * The list of Community this level is, such as "kinds/touch", or
	 * null for every other level.
	 */
	public String community() {
		return name.startsWith(COMMUNITY)
				? name.substring(name.indexOf('/') + 1)
				: null;
	}

	/**
	 * The path of this folder from the root of the folder opened
	 * before, or null for that root and for levels outside of it.
	 */
	public String path() {
		int slash = name.startsWith(FOLDER) ? name.indexOf('/') : -1;
		return slash < 0 ? null : name.substring(slash + 1);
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
