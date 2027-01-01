package de.markusfisch.android.shadereditor.project;

import java.util.Arrays;
import java.util.Locale;

/**
 * What a file is, read from its bytes, never its name: a picture by an
 * image signature, text when it is UTF-8, else other. What a file is used
 * as comes from what refers to it. {@link #hint} only chooses an icon.
 */
public enum FileKind {
	PICTURE, TEXT, OTHER;

	/** What {@link #picture} calls a file of exact numbers. */
	public static final String EXR = "OpenEXR";

	// The bytes its files start with tell a format; the endings only hint
	// at it. Supporting another format is adding a row.
	private record Format(String name, int[] signature, String... endings) {
	}

	private static final Format[] FORMATS = {
			new Format("PNG", new int[]{0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a,
					0x1a, 0x0a}, ".png"),
			new Format("JPEG", new int[]{0xff, 0xd8, 0xff}, ".jpg", ".jpeg"),
			new Format(EXR, new int[]{0x76, 0x2f, 0x31, 0x01}, ".exr"),
	};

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

	// bytes are all of the file; limits on a text's size are the caller's.
	public static FileKind of(byte[] bytes) {
		return picture(bytes) != null ? PICTURE
				: SourceText.isText(bytes) ? TEXT : OTHER;
	}

	/** The most of its first bytes that are asked for a sound file. */
	static final int SOUND_HEAD = 1 << 16;
	/** The most bytes a sound file may have: no more are ever read. */
	public static final int SOUND_MOST = 15 << 20;

	/** The first bytes of a large OpenEXR file that a build holds. */
	static final int EXR_HEAD = 1 << 20;
	/**
	 * The most bytes one may have: a texture of 64 MB (SPEC 4) without
	 * compression, and its head.
	 */
	public static final int EXR_MOST = (64 << 20) + EXR_HEAD;

	// Whether Android is asked to play it: it is neither a picture nor text.
	// head is the first SOUND_HEAD bytes, or all there are.
	static boolean isSound(byte[] head) {
		int end = head.length;
		if (end == SOUND_HEAD) {
			// A text may be cut within a character.
			while (end > 0 && (head[end - 1] & 0xc0) == 0x80) {
				--end;
			}
			if (end > 0 && head[end - 1] < 0) {
				--end;
			}
		}
		return picture(head) == null &&
				!SourceText.isText(Arrays.copyOf(head, end));
	}

	/** Why the file at path was not read: read is no content. */
	public static Said unread(ProjectPath path, ProjectFiles.Read read) {
		return CapturedFiles.said(path, read);
	}

	/** Why the sound file at path was not read whole: read is no content. */
	public static Said unreadSound(ProjectPath path, ProjectFiles.Read read) {
		return read instanceof ProjectFiles.Failed failed &&
				ProjectFiles.TOO_LARGE.equals(failed.said())
				? Said.of(Said.Kind.SONG_LARGE, path.toString(),
						"" + (SOUND_MOST >> 20))
				: CapturedFiles.said(path, read);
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
