package de.markusfisch.android.shadereditor.opengl;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceText;

// The picture of a text file that is an input, drawn with the phone's font:
// each line HIGH pixels high, side by side in shelves, and after the lines
// the digits and the minus sign as one more. Red is the distance to the edge
// of a letter, half at the edge and more inside, SPREAD pixels to either
// side. A table in the first pixel rows says where they are: texel 0 has the
// number of lines and the width of a digit's cell, then each entry has two,
// the left end of its text and its bottom, then its length. All numbers are
// two bytes. A line has PAD pixels free on both sides. lib words.glsl reads
// it.
final class TextPicture {
	static final int HIGH = 64;
	static final int PAD = 8;
	static final int SPREAD = 8;
	static final int MAX_WIDE = 2048;
	// What every GLES3 phone takes as the side of a texture.
	static final int MAX_HIGH = 4096;
	private static final int MIN_WIDE = 512;
	private static final float SIZE = 48f;
	private static final String DIGITS = "0123456789-";

	private TextPicture() {
	}

	// Returns null after adding why.
	@Nullable
	static DecodedImages.Image draw(
			@NonNull ProjectPath path,
			@NonNull byte[] bytes,
			@NonNull Map<ProjectPath, String> problems) {
		String text = SourceText.decode(bytes);
		if (text == null) {
			problems.put(path, path + " is not UTF-8 text");
			return null;
		}
		List<String> lines = lines(text);
		// Two bytes of the table count them.
		if (lines.size() > 0xffff) {
			problems.put(path, tooMany(path, lines.size()));
			return null;
		}
		var paint = new Paint(Paint.ANTI_ALIAS_FLAG |
				Paint.SUBPIXEL_TEXT_FLAG);
		paint.setTypeface(Typeface.DEFAULT_BOLD);
		paint.setTextSize(SIZE);
		paint.setColor(0xff000000);

		// The digits stand in cells of one width, so a number needs no
		// entries of its own.
		int digit = 0;
		for (int i = 0; i < DIGITS.length(); ++i) {
			digit = Math.max(digit, (int) Math.ceil(
					paint.measureText(DIGITS, i, i + 1)));
		}
		int cell = digit + 2 * PAD;

		// How long each entry is, and how much room it takes.
		int count = lines.size() + 1;
		var lengths = new int[count];
		var rooms = new int[count];
		long total = 0;
		int widest = MIN_WIDE;
		for (int i = 0; i < count; ++i) {
			if (i < lines.size()) {
				lengths[i] = (int) Math.ceil(paint.measureText(lines.get(i)));
				rooms[i] = lengths[i] > 0 ? lengths[i] + 2 * PAD : 0;
			} else {
				lengths[i] = digit;
				rooms[i] = DIGITS.length() * cell;
			}
			if (rooms[i] > MAX_WIDE) {
				problems.put(path, "Line " + (i + 1) + " of " + path +
						" is " + lengths[i] + " pixels long, a line can be " +
						(MAX_WIDE - 2 * PAD) + " as an input; split it");
				return null;
			}
			total += rooms[i];
			// Not all of a huge file is measured.
			if (total > (long) MAX_WIDE * (MAX_HIGH / HIGH)) {
				problems.put(path, tooMany(path, lines.size()));
				return null;
			}
			widest = Math.max(widest, rooms[i]);
		}
		// About as high as wide.
		int wide = (int) Math.max(widest,
				Math.min(MAX_WIDE, Math.sqrt((double) total * HIGH)));
		var x = new int[count];
		var shelf = new int[count];
		int shelves = 1;
		for (int i = 0, at = 0; i < count; ++i) {
			if (at + rooms[i] > wide) {
				++shelves;
				at = 0;
			}
			x[i] = at;
			shelf[i] = shelves - 1;
			at += rooms[i];
		}
		int table = (1 + 2 * count + wide - 1) / wide;
		long high = table + (long) shelves * HIGH;
		if (high > MAX_HIGH) {
			problems.put(path, tooMany(path, lines.size()));
			return null;
		}

		var rgba = ByteBuffer.allocateDirect(wide * (int) high * 4)
				.order(ByteOrder.nativeOrder());
		put(rgba, 0, lines.size(), cell);
		var bitmap = Bitmap.createBitmap(widest, HIGH, Bitmap.Config.ALPHA_8);
		try {
			var canvas = new Canvas(bitmap);
			var metrics = paint.getFontMetrics();
			float baseline = (HIGH - metrics.ascent - metrics.descent) / 2f;
			var coverage = new byte[bitmap.getRowBytes() * HIGH];
			for (int i = 0; i < count; ++i) {
				int bottom = table + shelf[i] * HIGH;
				put(rgba, 1 + 2 * i, x[i] + PAD, bottom);
				put(rgba, 2 + 2 * i, lengths[i], 0);
				if (rooms[i] == 0) {
					continue;
				}
				bitmap.eraseColor(0);
				if (i < lines.size()) {
					canvas.drawText(lines.get(i), PAD, baseline, paint);
				} else {
					for (int d = 0; d < DIGITS.length(); ++d) {
						canvas.drawText(DIGITS, d, d + 1, PAD + d * cell,
								baseline, paint);
					}
				}
				bitmap.copyPixelsToBuffer(ByteBuffer.wrap(coverage));
				put(rgba, wide, x[i], bottom, rooms[i], distances(coverage,
						bitmap.getRowBytes(), rooms[i], HIGH));
			}
		} finally {
			bitmap.recycle();
		}
		return new DecodedImages.Image(wide, (int) high, rgba);
	}

	// Two numbers into a texel of the table.
	private static void put(ByteBuffer rgba, int texel, int first,
			int second) {
		int at = texel * 4;
		rgba.put(at, (byte) (first >> 8));
		rgba.put(at + 1, (byte) first);
		rgba.put(at + 2, (byte) (second >> 8));
		rgba.put(at + 3, (byte) second);
	}

	// The distances of one entry, its bottom first as textures have it.
	private static void put(ByteBuffer rgba, int wide, int left, int bottom,
			int room, float[] distances) {
		for (int y = 0; y < HIGH; ++y) {
			for (int x = 0; x < room; ++x) {
				float value = 0.5f - distances[(HIGH - 1 - y) * room + x] /
						(2 * SPREAD);
				int at = ((bottom + y) * wide + left + x) * 4;
				rgba.put(at, (byte) Math.round(255 * Math.max(0,
						Math.min(1, value))));
				rgba.put(at + 3, (byte) 255);
			}
		}
	}

	private static String tooMany(ProjectPath path, int lines) {
		return path + " has " + lines + " lines, which do not fit into a " +
				"picture of " + MAX_WIDE + "x" + MAX_HIGH + "; split the file";
	}

	// As an editor shows them, without the one behind a final line ending:
	// an empty file is one empty line.
	@NonNull
	static List<String> lines(@NonNull String text) {
		var lines = new ArrayList<>(Arrays.asList(
				text.split("\r\n|\r|\n", -1)));
		if (lines.size() > 1 && lines.get(lines.size() - 1).isEmpty()) {
			lines.remove(lines.size() - 1);
		}
		return lines;
	}

	// How far each pixel is from the edge of what coverage says is inked,
	// negative inside. The partly covered pixels say where in them the edge
	// lies. Exact Euclidean distances after Felzenszwalb and Huttenlocher.
	static float[] distances(byte[] coverage, int stride, int wide,
			int high) {
		var outside = new float[wide * high];
		var inside = new float[wide * high];
		for (int y = 0; y < high; ++y) {
			for (int x = 0; x < wide; ++x) {
				float a = (coverage[y * stride + x] & 255) / 255f;
				int i = y * wide + x;
				float off = 0.5f - a;
				outside[i] = a >= 1 ? 0 : a <= 0 ? 1e10f
						: off > 0 ? off * off : 0;
				inside[i] = a <= 0 ? 0 : a >= 1 ? 1e10f
						: off < 0 ? off * off : 0;
			}
		}
		transform(outside, wide, high);
		transform(inside, wide, high);
		for (int i = 0; i < outside.length; ++i) {
			outside[i] = (float) (Math.sqrt(outside[i]) -
					Math.sqrt(inside[i]));
		}
		return outside;
	}

	// Squared distances, columns first, then rows.
	private static void transform(float[] grid, int wide, int high) {
		int most = Math.max(wide, high);
		var f = new float[most];
		var v = new int[most];
		var z = new float[most + 1];
		for (int x = 0; x < wide; ++x) {
			transform(grid, x, wide, high, f, v, z);
		}
		for (int y = 0; y < high; ++y) {
			transform(grid, y * wide, 1, wide, f, v, z);
		}
	}

	// The lower envelope of the parabolas that stand on one line.
	private static void transform(float[] grid, int from, int step, int n,
			float[] f, int[] v, float[] z) {
		for (int q = 0; q < n; ++q) {
			f[q] = grid[from + q * step];
		}
		int k = 0;
		v[0] = 0;
		z[0] = -Float.MAX_VALUE;
		z[1] = Float.MAX_VALUE;
		for (int q = 1; q < n; ++q) {
			float s;
			while ((s = ((f[q] + (float) q * q) - (f[v[k]] +
					(float) v[k] * v[k])) / (2 * (q - v[k]))) <= z[k]) {
				--k;
			}
			v[++k] = q;
			z[k] = s;
			z[k + 1] = Float.MAX_VALUE;
		}
		k = 0;
		for (int q = 0; q < n; ++q) {
			while (z[k + 1] < q) {
				++k;
			}
			float d = q - v[k];
			grid[from + q * step] = d * d + f[v[k]];
		}
	}
}
