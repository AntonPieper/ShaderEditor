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

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceText;

// The picture of a text file that is an input, drawn with the phone's font:
// a row of HIGH pixels for each line, from the bottom, then one with the
// digits and the minus sign. Red is the distance to the edge of a letter,
// half at the edge and more inside, SPREAD pixels to either side; green and
// blue are how long the row's line is, in pixels. A line starts PAD pixels
// from the left. lib/words reads it, and knows these numbers.
final class TextPicture {
	static final int HIGH = 64;
	static final int PAD = 8;
	static final int SPREAD = 8;
	// What every GLES3 phone takes as the side of a texture, and half of
	// what it takes as the height of one.
	static final int MAX_LINES = 4096 / HIGH - 1;
	static final int MAX_WIDE = 2048;
	private static final float SIZE = 48f;
	private static final String DIGITS = "0123456789-";

	private TextPicture() {
	}

	// Returns null after adding why.
	@Nullable
	static DecodedImages.Image draw(
			@NonNull ProjectPath path,
			@NonNull byte[] bytes,
			@NonNull java.util.Map<ProjectPath, String> problems) {
		String text = SourceText.decode(bytes);
		if (text == null) {
			problems.put(path, path + " is not UTF-8 text");
			return null;
		}
		List<String> lines = lines(text);
		if (lines.size() > MAX_LINES) {
			problems.put(path, path + " has " + lines.size() + " lines, a " +
					"text can have " + MAX_LINES + " as an input");
			return null;
		}
		var paint = new Paint(Paint.ANTI_ALIAS_FLAG |
				Paint.SUBPIXEL_TEXT_FLAG);
		paint.setTypeface(Typeface.DEFAULT_BOLD);
		paint.setTextSize(SIZE);
		paint.setColor(0xff000000);

		var lengths = new int[lines.size() + 1];
		int wide = 0;
		for (int i = 0; i < lines.size(); ++i) {
			lengths[i] = (int) Math.ceil(paint.measureText(lines.get(i)));
			if (lengths[i] + 2 * PAD > MAX_WIDE) {
				problems.put(path, "Line " + (i + 1) + " of " + path +
						" is " + lengths[i] + " pixels long, a line can be " +
						(MAX_WIDE - 2 * PAD) + " as an input; split it");
				return null;
			}
			wide = Math.max(wide, lengths[i] + 2 * PAD);
		}
		// The digits stand in cells of one width, so a number needs no
		// lengths of its own.
		int digit = 0;
		for (int i = 0; i < DIGITS.length(); ++i) {
			digit = Math.max(digit, (int) Math.ceil(
					paint.measureText(DIGITS, i, i + 1)));
		}
		lengths[lines.size()] = digit;
		wide = Math.max(wide, DIGITS.length() * (digit + 2 * PAD));

		var rgba = ByteBuffer.allocateDirect(wide * HIGH * lengths.length * 4)
				.order(ByteOrder.nativeOrder());
		var bitmap = Bitmap.createBitmap(wide, HIGH, Bitmap.Config.ALPHA_8);
		try {
			var canvas = new Canvas(bitmap);
			var metrics = paint.getFontMetrics();
			float baseline = (HIGH - metrics.ascent - metrics.descent) / 2f;
			var coverage = new byte[bitmap.getRowBytes() * HIGH];
			for (int row = 0; row < lengths.length; ++row) {
				bitmap.eraseColor(0);
				if (row < lines.size()) {
					canvas.drawText(lines.get(row), PAD, baseline, paint);
				} else {
					for (int i = 0; i < DIGITS.length(); ++i) {
						canvas.drawText(DIGITS, i, i + 1,
								PAD + i * (digit + 2 * PAD), baseline, paint);
					}
				}
				bitmap.copyPixelsToBuffer(ByteBuffer.wrap(coverage));
				put(rgba, coverage, bitmap.getRowBytes(), wide, lengths[row]);
			}
		} finally {
			bitmap.recycle();
		}
		rgba.flip();
		return new DecodedImages.Image(wide, HIGH * lengths.length, rgba);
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

	// One row, its bottom first as textures have it.
	private static void put(ByteBuffer rgba, byte[] coverage, int stride,
			int wide, int length) {
		float[] distances = distances(coverage, stride, wide, HIGH);
		for (int y = HIGH - 1; y >= 0; --y) {
			for (int x = 0; x < wide; ++x) {
				float value = 0.5f - distances[y * wide + x] / (2 * SPREAD);
				rgba.put((byte) Math.round(255 * Math.max(0,
						Math.min(1, value))));
				rgba.put((byte) (length >> 8));
				rgba.put((byte) length);
				rgba.put((byte) 255);
			}
		}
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
