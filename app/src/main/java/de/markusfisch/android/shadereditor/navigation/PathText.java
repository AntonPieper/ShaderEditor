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
}
