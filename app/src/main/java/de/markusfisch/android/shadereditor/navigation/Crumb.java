package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One part of the path at the top of the drawer, and the level a tap
 * on it goes to.
 */
public record Crumb(String name, Level level) {
	/**
	 * The parts from the top down to level, level last: the top is
	 * named top, the root of a folder opened before root, and every
	 * folder in it by its own name. The root is the top itself, and no
	 * part of its own, when root is null.
	 */
	public static List<Crumb> path(Level level, String top, String root) {
		return path(level, top, root, null);
	}

	/** The same, where the level of all shaders is called all. */
	public static List<Crumb> path(Level level, String top, String root,
			String all) {
		List<Crumb> crumbs = new ArrayList<>();
		for (Level at = level; at != null; at = at.up()) {
			String path = at.path();
			if (at.up() != null && path == null && root == null) {
				continue;
			}
			crumbs.add(new Crumb(at.up() == null
					? top
					: path == null
					? root
					: at.isAll() && all != null
					? all
					: path.substring(path.lastIndexOf('/') + 1), at));
		}
		Collections.reverse(crumbs);
		return crumbs;
	}

	/**
	 * The names of the parts of a path, to say where something is; a
	 * root whose name is not known yet is left out.
	 */
	public static List<String> names(List<Crumb> path) {
		List<String> names = new ArrayList<>();
		for (Crumb crumb : path) {
			if (!crumb.name.isEmpty()) {
				names.add(crumb.name);
			}
		}
		return names;
	}
}
