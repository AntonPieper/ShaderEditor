package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

// The numbers of the struct a rule file writes and where each stands in
// the uvec4s that hold them, as the driver names them: it alone knows what
// #if, constants and macros make of the struct. Written and read by the
// text made here only, so they stand in an order of our own, which is the
// same for the same struct on every device: the widest first, then by
// name, and none crosses from one uvec4 into the next.
record Values(@NonNull List<Item> items, int vectors) {
	private enum Kind {FLOAT, INT, UINT, BOOL}

	// One number or vector: path is what follows the struct's name, at its
	// first component.
	private record Item(@NonNull String path, @NonNull Kind kind, int size,
			int at) {
	}

	private static final String AXES = "xyzw";

	// Of the active uniforms that are the members of a block named name.
	// Throws for a type that is no number.
	@NonNull
	static Values of(@NonNull Collection<GlUniform> members,
			@NonNull String name) {
		var found = new ArrayList<Item>();
		for (var member : members) {
			String path = member.name().substring(name.length());
			boolean array = path.endsWith("[0]");
			if (array) {
				path = path.substring(0, path.length() - 3);
			}
			for (int i = 0; i < member.size(); ++i) {
				add(found, array ? path + "[" + i + "]" : path,
						member.type());
			}
		}
		Collections.sort(found, (a, b) -> a.size != b.size
				? b.size - a.size : a.path.compareTo(b.path));
		var items = new ArrayList<Item>();
		int at = 0;
		for (var item : found) {
			if (at % 4 + item.size > 4) {
				at += 4 - at % 4;
			}
			items.add(new Item(item.path, item.kind, item.size, at));
			at += item.size;
		}
		return new Values(items, (at + 3) / 4);
	}

	private static void add(@NonNull List<Item> items, @NonNull String path,
			int type) {
		int columns = switch (type) {
			case GLES20.GL_FLOAT_MAT2 -> 2;
			case GLES20.GL_FLOAT_MAT3 -> 3;
			case GLES20.GL_FLOAT_MAT4 -> 4;
			default -> 0;
		};
		for (int i = 0; i < columns; ++i) {
			items.add(new Item(path + "[" + i + "]", Kind.FLOAT, columns, 0));
		}
		if (columns > 0) {
			return;
		}
		items.add(switch (type) {
			case GLES20.GL_FLOAT -> new Item(path, Kind.FLOAT, 1, 0);
			case GLES20.GL_FLOAT_VEC2 -> new Item(path, Kind.FLOAT, 2, 0);
			case GLES20.GL_FLOAT_VEC3 -> new Item(path, Kind.FLOAT, 3, 0);
			case GLES20.GL_FLOAT_VEC4 -> new Item(path, Kind.FLOAT, 4, 0);
			case GLES20.GL_INT -> new Item(path, Kind.INT, 1, 0);
			case GLES20.GL_INT_VEC2 -> new Item(path, Kind.INT, 2, 0);
			case GLES20.GL_INT_VEC3 -> new Item(path, Kind.INT, 3, 0);
			case GLES20.GL_INT_VEC4 -> new Item(path, Kind.INT, 4, 0);
			case GLES20.GL_UNSIGNED_INT -> new Item(path, Kind.UINT, 1, 0);
			case GLES30.GL_UNSIGNED_INT_VEC2 ->
					new Item(path, Kind.UINT, 2, 0);
			case GLES30.GL_UNSIGNED_INT_VEC3 ->
					new Item(path, Kind.UINT, 3, 0);
			case GLES30.GL_UNSIGNED_INT_VEC4 ->
					new Item(path, Kind.UINT, 4, 0);
			case GLES20.GL_BOOL -> new Item(path, Kind.BOOL, 1, 0);
			case GLES20.GL_BOOL_VEC2 -> new Item(path, Kind.BOOL, 2, 0);
			case GLES20.GL_BOOL_VEC3 -> new Item(path, Kind.BOOL, 3, 0);
			case GLES20.GL_BOOL_VEC4 -> new Item(path, Kind.BOOL, 4, 0);
			default -> throw new IllegalArgumentException(
					path.replaceFirst("^\\.", ""));
		});
	}

	// What each number is kept under: the file, its name and its type, so
	// that one that moves in the struct, or stands beside others, is found
	// again, and one of another type is another.
	@NonNull
	private static String key(@NonNull String file, @NonNull Item item) {
		return file + "\n" + item.path + " " + item.kind + item.size;
	}

	// Of the uvec4s words, as the device orders their bytes.
	void save(@NonNull String file, @NonNull byte[] words,
			@NonNull Map<String, byte[]> into) {
		for (var item : items) {
			into.put(key(file, item), Arrays.copyOfRange(words, item.at * 4,
					(item.at + item.size) * 4));
		}
	}

	// The uvec4s again, zeros for what was not kept; null for nothing.
	@Nullable
	byte[] load(@NonNull String file, @NonNull Map<String, byte[]> kept) {
		byte[] words = null;
		for (var item : items) {
			var bytes = kept.get(key(file, item));
			if (bytes != null && bytes.length == item.size * 4) {
				words = words != null ? words : new byte[vectors * 16];
				System.arraycopy(bytes, 0, words, item.at * 4, bytes.length);
			}
		}
		return words;
	}

	// Statements that fill the variable name from the uvec4s of the array
	// words.
	@NonNull
	List<String> unpack(@NonNull String name, @NonNull String words) {
		var lines = new ArrayList<String>();
		for (var item : items) {
			String bits = words + "[" + item.at / 4 + "]." + AXES.substring(
					item.at % 4, item.at % 4 + item.size);
			lines.add(name + item.path + " = " + switch (item.kind) {
				case FLOAT -> "uintBitsToFloat(" + bits + ")";
				case INT -> (item.size > 1 ? "ivec" + item.size : "int") +
						"(" + bits + ")";
				case UINT -> bits;
				case BOOL -> item.size > 1 ? "notEqual(" + bits + ", uvec" +
						item.size + "(0u))" : bits + " != 0u";
			} + ";");
		}
		return lines;
	}

	// Statements that set the variable name to zeros: what a rule leaves
	// out would be another number on every GPU.
	@NonNull
	List<String> clear(@NonNull String name) {
		var lines = new ArrayList<String>();
		for (var item : items) {
			String type = switch (item.kind) {
				case FLOAT -> item.size > 1 ? "vec" : "float";
				case INT -> item.size > 1 ? "ivec" : "int";
				case UINT -> item.size > 1 ? "uvec" : "uint";
				case BOOL -> item.size > 1 ? "bvec" : "bool";
			} + (item.size > 1 ? item.size : "");
			lines.add(name + item.path + " = " + type + "(0);");
		}
		return lines;
	}

	// The uvec4 at index, of the variable name.
	@NonNull
	String pack(@NonNull String name, int index) {
		var parts = new ArrayList<String>();
		int filled = 0;
		for (var item : items) {
			if (item.at / 4 != index) {
				continue;
			}
			filled += item.size;
			String value = name + item.path;
			parts.add(switch (item.kind) {
				case FLOAT -> "floatBitsToUint(" + value + ")";
				case UINT -> value;
				case INT, BOOL -> (item.size > 1 ? "uvec" + item.size
						: "uint") + "(" + value + ")";
			});
		}
		for (; filled < 4; ++filled) {
			parts.add("0u");
		}
		return "uvec4(" + String.join(", ", parts) + ")";
	}
}
