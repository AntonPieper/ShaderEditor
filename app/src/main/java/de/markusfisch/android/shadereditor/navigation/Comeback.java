package de.markusfisch.android.shadereditor.navigation;

/**
 * The level a file was tapped on, kept while that file is the one in the
 * editor: the drawer opens on it again, at the place it was left, whether
 * it was Recent, all shaders, Explore or the folder of the file.
 */
public record Comeback(Item.Place file, Level level) {
	/** Nothing was tapped yet. */
	public static final Comeback NONE = new Comeback(null, null);

	/** Where the drawer opens when open is in the editor. */
	public Level level(Item.Place open, Level otherwise) {
		return open != null && open.equals(file) ? level : otherwise;
	}
}
