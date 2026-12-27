package de.markusfisch.android.shadereditor.project;

import de.markusfisch.android.shadereditor.editor.Document;

/**
 * Resource bounds of one build. Each is checked before the read,
 * expansion or allocation it guards; exceeding one is an error that
 * names the limit, and input is never truncated silently. Zero is a
 * valid limit that admits nothing.
 *
 * @param includeDepth      how deeply includes may nest below the entry
 * @param sourceBytes       UTF-8 bytes of one assembled source
 * @param includeExpansions {@code #include} lines expanded for one
 *                          assembled source, also when they add no text
 * @param filesRead         distinct files read for one build
 * @param imagePixels       decoded pixels of one image
 */
public record ProjectLimits(
		int includeDepth,
		int sourceBytes,
		int includeExpansions,
		int filesRead,
		int imagePixels) {
	// What the editor holds, a build takes. A pass is a file, so a build
	// reads about as many files as a frame has runs.
	public static final ProjectLimits DEFAULT = new ProjectLimits(
			16, (int) Document.MAX_BYTES, 20000, 512, 4096 * 4096);
}
