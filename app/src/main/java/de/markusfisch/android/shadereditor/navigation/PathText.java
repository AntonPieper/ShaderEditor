package de.markusfisch.android.shadereditor.navigation;

/**
 * Names joined by a slash for the eye, in the direction of the app: a
 * name in Arabic or Hebrew stays whole in its place and the slash stays
 * behind it, on the side where the path goes on, as the text before it
 * does not decide where it stands.
 */
public final class PathText {
	// Left-to-right embedding and its end; both are older than isolates.
	private static final char LTR = '\u202a';
	private static final char END = '\u202c';
	// A space that does not break, so that the slash stays with its name.
	private static final String SEPARATOR = "\u00a0/";

	private PathText() {
	}

	/** A part of a path, with the slash behind it when more follows. */
	public static String part(String name, boolean more) {
		return LTR + name + (more ? SEPARATOR : "") + END;
	}

	/** Where the slash of {@link #part} starts, for a name of this length. */
	public static int separatorAt(int nameLength) {
		return 1 + nameLength;
	}

	/** Names, joined as {@link #part} does, with spaces around the slash. */
	public static String join(String... names) {
		StringBuilder joined = new StringBuilder();
		for (int i = 0; i < names.length; ++i) {
			if (i > 0) {
				joined.append(" / ");
			}
			joined.append(LTR).append(names[i]).append(END);
		}
		return joined.toString();
	}

	/** A path of a file, each name of it embedded as {@link #part} does. */
	public static String embed(String path) {
		StringBuilder embedded = new StringBuilder();
		for (String name : path.split("/", -1)) {
			if (embedded.length() > 0) {
				embedded.append('/');
			}
			embedded.append(LTR).append(name).append(END);
		}
		return embedded.toString();
	}

	/** Where the character at index of path stands in {@link #embed}. */
	public static int shift(String path, int index) {
		int slashes = 0;
		for (int i = 0; i < index; ++i) {
			if (path.charAt(i) == '/') {
				++slashes;
			}
		}
		return index + 1 + 2 * slashes;
	}
}
