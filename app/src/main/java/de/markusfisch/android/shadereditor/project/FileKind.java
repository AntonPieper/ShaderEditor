package de.markusfisch.android.shadereditor.project;

import java.util.Locale;

/**
 * What a file is, read from its bytes, never its name: a picture by an
 * image signature, text when it is UTF-8, else other. What a file is used
 * as comes from what refers to it. {@link #hint} only chooses an icon.
 */
public enum FileKind {
	PICTURE, TEXT, OTHER;

	// The bytes its files start with tell a format; the endings only hint
	// at it. Supporting another format is adding a row.
	private record Format(String name, int[] signature, String... endings) {
	}

	private static final Format[] FORMATS = {
			new Format("PNG", new int[]{0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a,
					0x1a, 0x0a}, ".png"),
			new Format("JPEG", new int[]{0xff, 0xd8, 0xff}, ".jpg", ".jpeg"),
	};

	/** The ending of a saved state of a shader. */
	public static final String STATE = ".state";

	/** How many of its first bytes tell whether a file is a picture. */
	public static final int HEAD = 8;

	// head is at least the first HEAD bytes, or all there are; null when
	// it is not a picture.
	public static String picture(byte[] head) {
		for (Format format : FORMATS) {
			int[] signature = format.signature();
			boolean starts = head.length >= signature.length;
			for (int i = 0; starts && i < signature.length; ++i) {
				starts = (head[i] & 0xff) == signature[i];
			}
			if (starts) {
				return format.name();
			}
		}
		return null;
	}

	// Whether a text file of this name is, as an input, words to draw and
	// not a pass. The one thing a name says, as .obj does for models.
	public static boolean words(String name) {
		return name.toLowerCase(Locale.ROOT).endsWith(".txt");
	}

	// bytes are all of the file; limits on a text's size are the caller's.
	public static FileKind of(byte[] bytes) {
		return picture(bytes) != null ? PICTURE
				: SourceText.isText(bytes) ? TEXT : OTHER;
	}

	// type is what the storage reports, or null. Only for choosing an
	// icon: the file is what of finds once it is read.
	public static FileKind hint(String name, String type) {
		if (type != null && type.startsWith("image/")) {
			return PICTURE;
		}
		String lower = name.toLowerCase(Locale.ROOT);
		for (Format format : FORMATS) {
			for (String ending : format.endings()) {
				if (lower.endsWith(ending)) {
					return PICTURE;
				}
			}
		}
		return TEXT;
	}
}
