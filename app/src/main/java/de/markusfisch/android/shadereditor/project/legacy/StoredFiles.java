package de.markusfisch.android.shadereditor.project.legacy;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.database.DataRecords.TextureInfo;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;

/**
 * What the view over database shaders and library textures decides
 * without Android.
 */
public final class StoredFiles {
	/**
	 * A library texture as the conversion saw it: its row, its stored
	 * size, and whether it is a cubemap atlas. The image served for it
	 * must have this size.
	 */
	public record Stored(Long id, String name, int width, int height,
			boolean atlas) {
		public LibraryTexture texture() {
			return new LibraryTexture(atlas, width, height);
		}
	}

	/** Why a library texture could not be served. */
	public enum Problem {
		UNREADABLE,
		REMOVED,
		NOT_A_CUBEMAP,
		NOT_ENCODED,
		NO_MEMORY,
		DATABASE
	}

	private StoredFiles() {
	}

	/**
	 * Return the library texture of every name: the row with the lowest
	 * id, which the old renderer read, an atlas when that row is one.
	 */
	public static Map<String, Stored> library(List<TextureInfo> squares,
			List<TextureInfo> atlases) {
		Map<String, TextureInfo> rows = new HashMap<>();
		add(rows, squares);
		add(rows, atlases);
		Map<String, Stored> library = new HashMap<>();
		for (TextureInfo info : rows.values()) {
			library.put(info.name(), new Stored(info.id(), info.name(),
					info.width(), info.height(), atlases.contains(info)));
		}
		return library;
	}

	/**
	 * Return whether data is a PNG whose header gives the stored size:
	 * then it is the image the conversion used, as it is stored.
	 */
	public static boolean png(Stored stored, byte[] data) {
		return data.length >= 24 &&
				"PNG".equals(FileKind.picture(data)) &&
				new String(data, 12, 4, StandardCharsets.US_ASCII)
						.equals("IHDR") &&
				bigEndian(data, 16) == stored.width() &&
				bigEndian(data, 20) == stored.height();
	}

	private static int bigEndian(byte[] data, int at) {
		return (data[at] & 0xff) << 24 | (data[at + 1] & 0xff) << 16 |
				(data[at + 2] & 0xff) << 8 | data[at + 3] & 0xff;
	}

	/**
	 * Return why an image of this size is not the one the conversion
	 * used, or null when it is.
	 */
	public static Said changed(Stored stored, int width, int height) {
		return width < 1 || height < 1 // No image at all.
				? reason(Problem.UNREADABLE, stored.name())
				: width != stored.width() || height != stored.height()
				? Said.of(Said.Kind.TEXTURE_CHANGED, stored.name(),
						stored.width(), stored.height(), width, height)
				: null;
	}

	/**
	 * Return why an image of this size cannot be served within a limit
	 * of decoded pixels, as a cubemap strip if cubemap is set, or null
	 * when it can. Called before the image is decoded.
	 */
	public static Said check(String name, int width, int height,
			boolean cubemap, int limit) {
		if (width < 1 || height < 1) {
			return Said.of(Said.Kind.TEXTURE_EMPTY, name);
		}
		limit = Math.max(limit, 0);
		if (cubemap && CubemapAtlas.faceSize(width, height) < 1) {
			return reason(Problem.NOT_A_CUBEMAP, name);
		}
		long pixels = (long) width * height;
		return pixels > limit
				? Said.of(Said.Kind.TEXTURE_TOO_BIG, name, pixels, limit)
				: null;
	}

	/** Return the reason for a problem with a library texture. */
	public static Said reason(Problem problem, String name) {
		return Said.of(switch (problem) {
			case UNREADABLE -> Said.Kind.TEXTURE_UNREADABLE;
			case REMOVED -> Said.Kind.TEXTURE_REMOVED;
			case NOT_A_CUBEMAP -> Said.Kind.TEXTURE_NOT_CUBEMAP;
			case NOT_ENCODED -> Said.Kind.TEXTURE_NOT_ENCODED;
			case NO_MEMORY -> Said.Kind.TEXTURE_NO_MEMORY;
			case DATABASE -> Said.Kind.TEXTURE_DATABASE;
		}, name);
	}

	private static void add(Map<String, TextureInfo> rows,
			List<TextureInfo> textures) {
		for (TextureInfo info : textures) {
			TextureInfo known = rows.get(info.name());
			if (known == null || info.id() < known.id()) {
				rows.put(info.name(), info);
			}
		}
	}
}
