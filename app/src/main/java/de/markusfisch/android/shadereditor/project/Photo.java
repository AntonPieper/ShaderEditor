package de.markusfisch.android.shadereditor.project;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.graphics.BitmapEditor;
import de.markusfisch.android.shadereditor.opengl.ImageOrientation;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refusal;

/**
 * A picture of the phone on its way into textures/ of a folder: what it
 * becomes is told by {@link #plan} before any of it is decoded, and
 * {@link #add} writes it. It is read from its app once, into the cache,
 * where it stays until {@link #close}. A JPEG or PNG that fits is copied
 * without its private data ({@link CleanPicture}), its Exif turn with
 * it, as a shader's texture is turned by that; one that is damaged, and
 * any other, gets its pixels written anew, a JPEG's as a JPEG, since
 * it has lost what a PNG of several times its size would keep, any
 * other's as a PNG. One in another colour space than sRGB, as phones take
 * them, is written anew in sRGB, from Android 8. Everything here reads
 * files: use it off the main thread. What fails is an IOException that
 * {@link StoreProblem#said(IOException)} words.
 */
public final class Photo implements Closeable {
	/**
	 * @param turn    clockwise, 0, 90, 180 or 270 degrees more than the
	 *                picture is turned by itself
	 * @param cut     the part to take, 0 to 1 of the picture so turned,
	 *                null for all of it
	 * @param around  a panorama twice as wide as high becomes the strip of a
	 *                cubemap (SPEC 4)
	 * @param longest the most pixels of the longer side, or of a face's
	 *                side; 0 for as many as fit
	 */
	public record Wish(int turn, @Nullable RectF cut, boolean around,
			int longest) {
		public static final Wish WHOLE = new Wish(null, false, 0);

		public Wish(@Nullable RectF cut, boolean around, int longest) {
			this(0, cut, around, longest);
		}
	}

	/**
	 * What a wish comes to.
	 *
	 * @param orientation how the stored picture is turned, as Exif says it
	 * @param cut     the pixels taken, of the picture so turned
	 * @param width   of the file written
	 * @param height  of the file written
	 * @param shrinks the limits allow no more than a smaller one
	 * @param copied  the pixels are the picture's own bytes
	 */
	public record Plan(int orientation, @NonNull Rect cut, boolean around,
			int width, int height, boolean shrinks, boolean copied) {
	}

	/** Decodes a part of the stored picture, null when it cannot. */
	interface Parts {
		@Nullable
		Bitmap decode(@NonNull Rect part, @NonNull BitmapFactory.Options how);
	}

	/** Its folder in the cache, which {@link Leftovers} sweeps. */
	static final String CACHE = "photo";

	private static final int FACES = 6;
	// Decoded at a time: two copies of it, 16 MB, are held for a moment.
	private static final int PART = 1 << 21;
	private static final int QUALITY = 95;
	private static final Pattern ENDING = Pattern.compile(
			"(?i)\\.(jpe?g|png|webp|hei[cf]|avif|gif|bmp)$");
	// What a camera or a picker calls a picture.
	private static final Pattern SAYS_NOTHING = Pattern.compile("(?i)[^\\p{L}]*" +
			"((img|image|pxl|dsc|dscn|dscf|mg|mvimg|pano|photo)" +
			"([^\\p{L}]+(wa|mp|pano|edit|edited|hdr|cover))*[^\\p{L}]*)?");

	private final File file;
	private final int storedWidth;
	private final int storedHeight;
	private final int orientation;
	private final boolean jpeg;
	private final boolean kept;
	// Whether its colours become sRGB's.
	private final boolean converted;

	/** The size as it is seen. */
	public final int width;
	public final int height;
	/** What the file is called without its ending. */
	public final String stem;
	/** As Android names what it reads, like image/heic. */
	public final String mime;

	/** Reads the picture at uri. */
	@NonNull
	public static Photo open(@NonNull Context context, @NonNull Uri uri,
			@NonNull CancellationSignal cancel) throws IOException {
		File folder = new File(context.getCacheDir(), CACHE);
		folder.mkdirs();
		File file = temporary(folder);
		boolean opened = false;
		try (InputStream in = context.getContentResolver()
				.openInputStream(uri)) {
			if (in == null) {
				throw failed(Said.of(Said.Kind.NOT_OPENED_FILE));
			}
			try (OutputStream out = new FileOutputStream(file)) {
				byte[] buffer = new byte[1 << 16];
				for (int n; (n = in.read(buffer)) > -1; ) {
					cancel.throwIfCanceled();
					out.write(buffer, 0, n);
				}
			}
			Photo photo = new Photo(file, Projects.displayName(
					context.getContentResolver(), uri));
			opened = true;
			return photo;
		} catch (SecurityException e) {
			throw failed(Said.caught(e));
		} catch (OutOfMemoryError e) {
			throw failed(Said.of(Said.Kind.DECODE_NO_MEMORY, uri.toString()));
		} finally {
			if (!opened) {
				file.delete();
			}
		}
	}

	private Photo(File file, @Nullable String name) throws IOException {
		this.file = file;
		stem = stem(name);
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(file.getPath(), bounds);
		storedWidth = bounds.outWidth;
		storedHeight = bounds.outHeight;
		mime = bounds.outMimeType;
		if (storedWidth < 1 || storedHeight < 1) {
			throw failed(Said.of(Said.Kind.NOT_AN_IMAGE,
					name != null ? name : stem));
		}
		byte[] bytes = bytes(file);
		String format = FileKind.picture(bytes);
		jpeg = "JPEG".equals(format);
		orientation = format != null ? ImageOrientation.of(bytes)
				: turn(file);
		CleanPicture clean = CleanPicture.of(bytes);
		kept = clean != null;
		// One channel is no colour, but a height or a mask.
		converted = hasOtherColors(bounds) &&
				(clean == null || !clean.gray);
		if (kept) {
			try (OutputStream out = new FileOutputStream(file)) {
				clean.writeTo(out, orientation);
			}
		}
		boolean swap = ImageOrientation.swapsAxes(orientation);
		width = swap ? storedHeight : storedWidth;
		height = swap ? storedWidth : storedHeight;
	}

	/**
	 * What wish comes to on a GPU whose textures have at most maxTexture
	 * pixels a side. The engine tells that number only once it has drawn:
	 * wait for it, else a picture too large for the GPU passes.
	 */
	@NonNull
	public Plan plan(@NonNull Wish wish, int maxTexture) {
		int turned = ImageOrientation.turned(orientation, wish.turn());
		boolean across = wish.turn() % 180 != 0;
		Rect cut = cut(wish.cut(), across ? height : width,
				across ? width : height);
		int w = cut.width();
		int h = cut.height();
		int longest = wish.longest() > 0 ? wish.longest() : Integer.MAX_VALUE;
		double pixels = ProjectLimits.DEFAULT.imagePixels();
		if (wish.around()) {
			if (!isPanorama(w, h)) {
				throw new IllegalArgumentException(w + "x" + h);
			}
			// The GPU has the faces, never the strip.
			int most = Math.min(maxTexture, (int) Math.sqrt(pixels / FACES));
			int side = Math.max(1, Math.min(w / 4, Math.min(most, longest)));
			// A JPEG's blocks of 16 must not reach into the next face.
			side = jpeg && side > 16 ? side & ~15 : side;
			return new Plan(turned, cut, true, side * FACES, side,
					w / 4 > most, false);
		}
		double fits = Math.min(Math.sqrt(pixels / w / h),
				(double) maxTexture / Math.max(w, h));
		double scale = Math.min(1, Math.min(fits,
				(double) longest / Math.max(w, h)));
		int toWidth = Math.max(1, (int) (w * scale + 1e-6));
		int toHeight = Math.max(1, (int) (h * scale + 1e-6));
		return new Plan(turned, cut, false, toWidth, toHeight, fits < 1,
				kept && !converted &&
						(long) toWidth * toHeight == (long) width * height);
	}

	/** The file plan says; takes seconds for a large photo. */
	@NonNull
	public byte[] make(@NonNull Plan plan, @NonNull CancellationSignal cancel)
			throws IOException {
		// Turned, its bytes stay and only its Exif is another.
		boolean asIs = plan.copied() && plan.orientation() == orientation;
		File made = asIs
				? file
				: temporary(file.getParentFile());
		try {
			if (plan.copied() && !asIs) {
				try (OutputStream out = new FileOutputStream(made)) {
					CleanPicture.of(bytes(file)).writeTo(out,
							plan.orientation());
				}
			} else if (!asIs) {
				Bitmap bitmap = draw(plan, false, cancel);
				try (OutputStream out = new FileOutputStream(made)) {
					if (!bitmap.compress(jpeg ? Bitmap.CompressFormat.JPEG
							: Bitmap.CompressFormat.PNG, QUALITY, out)) {
						throw failed(Said.of(Said.Kind.IO_ERROR));
					}
				} finally {
					bitmap.recycle();
				}
			}
			return bytes(made);
		} catch (OutOfMemoryError e) {
			throw failed(Said.of(Said.Kind.DECODE_NO_MEMORY, stem));
		} finally {
			if (!asIs) {
				made.delete();
			}
		}
	}

	/**
	 * Write what {@link #make} made into textures/ of target, as the picture
	 * is called there, or numbered; where the same bytes are there already
	 * they are used (UX 4). Cancelled or failed, it leaves no file. Works
	 * also once it is closed.
	 */
	@NonNull
	public ProjectPath place(@NonNull byte[] made,
			@NonNull ProjectStore target, @NonNull CancellationSignal cancel)
			throws IOException {
		cancel.throwIfCanceled();
		AppTextures.Placed placed = AppTextures.place(target,
				AppTextures.FOLDER.toString(),
				stem + (jpeg ? ".jpg" : ".png"),
				stem.equals("photo") ? "" : " ", made);
		if (placed.path() == null) {
			throw failed(placed.problem());
		}
		if (cancel.isCanceled() && placed.revision() != null) {
			target.delete(placed.path(), placed.revision());
		}
		cancel.throwIfCanceled();
		return placed.path();
	}

	/**
	 * About what plan, one with a small {@link Wish#longest}, would write,
	 * for a Canvas to draw: decoded in one go, pixels skipped, where that
	 * is small enough.
	 */
	@NonNull
	public Bitmap preview(@NonNull Plan plan,
			@NonNull CancellationSignal cancel) throws IOException {
		return draw(plan, true, cancel);
	}

	// In parts, so that nothing but the result is held whole.
	private Bitmap draw(Plan plan, boolean quick, CancellationSignal cancel)
			throws IOException {
		BitmapRegionDecoder decoder = null;
		int sample = sample(plan);
		// Before Android 8 compress() to PNG takes any bitmap for
		// premultiplied. Colours under an alpha of 0 are lost there.
		boolean straight = !quick &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
		try {
			if (quick && (long) storedWidth * storedHeight / sample / sample <=
					2 * PART) {
				return draw(plan, null, sample, straight, cancel);
			}
			try {
				decoder = BitmapRegionDecoder.newInstance(file.getPath(),
						false);
			} catch (IOException e) {
				// Not of its formats, as a GIF: decoded whole.
			}
			// Only a JPEG is averaged when it is sampled, others skip pixels.
			return draw(plan, decoder != null ? decoder::decodeRegion : null,
					jpeg ? sample : 1, straight, cancel);
		} catch (OutOfMemoryError e) {
			throw failed(Said.of(Said.Kind.DECODE_NO_MEMORY, stem));
		} finally {
			if (decoder != null) {
				decoder.recycle();
			}
		}
	}

	@VisibleForTesting
	Bitmap draw(Plan plan, @Nullable Parts parts, int sample,
			boolean straight, CancellationSignal cancel) throws IOException {
		Mapping mapping = new Mapping(plan);
		Rect from = parts != null
				? mapping.stored()
				: new Rect(0, 0, storedWidth, storedHeight);
		// Of a side that is one pixel at last, more than of the other.
		double step = Math.max(step(plan), plan.around() ? 0
				: (double) plan.cut().height() / plan.height());
		BitmapFactory.Options how = new BitmapFactory.Options();
		how.inPreferredConfig = Bitmap.Config.ARGB_8888;
		how.inPremultiplied = false;
		how.inSampleSize = sample;
		if (converted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			how.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
		}
		int margin = ((int) step / sample + 3) * sample;
		int rows = parts == null ? storedHeight : (int) Math.max(1, Math.min(
				from.height(), (long) PART * sample / from.width())) * sample;
		Bitmap to = Bitmap.createBitmap(plan.width(), plan.height(),
				Bitmap.Config.ARGB_8888);
		to.setPremultiplied(!straight);
		boolean alpha = false;
		for (int top = from.top; top < from.bottom; top += rows) {
			int bottom = Math.min(from.bottom, top + rows);
			Rect region = new Rect(from.left, Math.max(from.top, top - margin),
					from.right, Math.min(from.bottom, bottom + margin));
			Bitmap part = parts != null ? parts.decode(region, how)
					: BitmapFactory.decodeFile(file.getPath(), how);
			if (part == null) {
				throw failed(Said.of(Said.Kind.DECODE_FAILED, stem));
			}
			alpha |= part.hasAlpha();
			int[] stored = BitmapEditor.storedPixels(part);
			if (stored == null) {
				throw failed(Said.of(Said.Kind.DECODE_NOT_RGBA8, stem));
			}
			Pixels pixels = new Pixels(stored, part.getWidth(),
					part.getHeight(), region);
			part.recycle();
			mapping.fill(to, pixels, top, bottom,
					(int) Math.ceil(step / sample / 2), cancel);
		}
		to.setHasAlpha(alpha);
		return to;
	}

	// Stored pixels for one of the result's width; for a face, in its middle.
	private static double step(Plan plan) {
		return plan.cut().width() / (plan.around()
				? Math.PI * plan.height()
				: plan.width());
	}

	// How far decoding alone may shrink it.
	@VisibleForTesting
	static int sample(Plan plan) {
		return Integer.highestOneBit(Math.max(1, (int) Math.min(step(plan),
				plan.cut().height() / (double) plan.height())));
	}

	/** From places in the result to those in the stored picture. */
	private final class Mapping {
		private final Plan plan;
		private final Rect cut;
		private final int orientation;
		private final boolean swap;
		// The stored place last asked for.
		private double x;
		private double y;

		Mapping(Plan plan) {
			this.plan = plan;
			cut = plan.cut();
			orientation = plan.orientation();
			swap = ImageOrientation.swapsAxes(orientation);
		}

		// The part that is cut out, as it is stored.
		Rect stored() {
			Rect part = new Rect();
			store(cut.left, cut.top);
			part.left = (int) x;
			part.top = (int) y;
			store(cut.right, cut.bottom);
			part.right = (int) x;
			part.bottom = (int) y;
			part.sort();
			return part;
		}

		private void store(double seenX, double seenY) {
			x = swap ? seenY : seenX;
			y = swap ? seenX : seenY;
			x = ImageOrientation.mirrorsX(orientation) ? storedWidth - x : x;
			y = ImageOrientation.mirrorsY(orientation) ? storedHeight - y : y;
		}

		// Sets the pixels of to whose middle is stored in the rows top to
		// bottom, each the mean of n by n places in it: a line at a time,
		// taken by one of the phone's cores.
		void fill(Bitmap to, Pixels pixels, int top, int bottom, int n,
				CancellationSignal cancel) {
			Faces faces = plan.around() ? new Faces(plan.height(), n) : null;
			// All of a line of a flat result is in the same stored row.
			int lines = swap && faces == null ? plan.width() : plan.height();
			AtomicInteger next = new AtomicInteger();
			AtomicReference<Throwable> failed = new AtomicReference<>();
			Runnable work = () -> {
				try {
					Mapping own = new Mapping(plan);
					Pixels read = new Pixels(pixels);
					for (int i; (i = next.getAndIncrement()) < lines; ) {
						cancel.throwIfCanceled();
						own.line(i, to, read, faces, top, bottom, n);
					}
				} catch (RuntimeException | Error e) {
					failed.compareAndSet(null, e);
					next.set(lines);
				}
			};
			Thread[] others = new Thread[Math.max(0, Math.min(lines,
					Runtime.getRuntime().availableProcessors()) - 1)];
			for (int i = 0; i < others.length; ++i) {
				others[i] = new Thread(work, "photo");
				others[i].start();
			}
			work.run();
			// None may be left writing into to.
			boolean interrupted = false;
			for (int i = 0; i < others.length; ) {
				try {
					others[i].join();
					++i;
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
			Throwable thrown = failed.get();
			if (thrown instanceof Error error) {
				throw error;
			} else if (thrown != null) {
				throw (RuntimeException) thrown;
			}
		}

		private void line(int i, Bitmap to, Pixels pixels,
				@Nullable Faces faces, int top, int bottom, int n) {
			boolean around = faces != null;
			boolean columns = swap && !around;
			flat(i + .5, i + .5);
			if (!around && (y < top || y >= bottom)) {
				return;
			}
			// What of an unturned panorama is surely not in these rows.
			boolean turned = orientation != ImageOrientation.NORMAL;
			double low = !around || turned ? -1e9 : slope(bottom + 1);
			double high = !around || turned ? 1e9 : slope(top - 1);
			int[] line = new int[columns ? plan.height() : plan.width()];
			int left = columns ? i : 0;
			int first = columns ? 0 : i;
			int across = columns ? 1 : line.length;
			int down = columns ? line.length : 1;
			synchronized (to) {
				to.getPixels(line, 0, across, left, first, across, down);
			}
			for (int j = 0; j < line.length; ++j) {
				int column = columns ? i : j;
				int row = columns ? j : i;
				if (around && (!around(column + .5, row + .5, low, high) ||
						y < top || y >= bottom)) {
					continue;
				}
				// Above and below, a column is at another place in every row.
				int face = around ? column / plan.height() : 0;
				boolean upright = around && face != 2 && face != 3;
				pixels.clear();
				for (int k = 0; k < n * n; ++k) {
					double u = column + (k % n + .5) / n;
					double v = row + (k / n + .5) / n;
					if (upright) {
						int at = column * n + k % n;
						found(faces.turn[at], (1 - 2 * v / plan.height()) /
								faces.far[at]);
					} else if (around) {
						around(u, v, -1e9, 1e9);
					} else {
						flat(u, v);
					}
					pixels.add(x, y);
				}
				line[j] = pixels.mean(n * n);
			}
			synchronized (to) {
				to.setPixels(line, 0, across, left, first, across, down);
			}
		}

		private double slope(int row) {
			double v = (double) (row - cut.top) / cut.height();
			return Math.tan(Math.PI * (.5 - Math.max(1e-9,
					Math.min(1 - 1e-9, v))));
		}

		private void flat(double column, double row) {
			store(cut.left + column * cut.width() / plan.width(),
					cut.top + row * cut.height() / plan.height());
		}

		// False, and nothing found, where it is steeper than low to high.
		private boolean around(double column, double row, double low,
				double high) {
			int side = plan.height();
			int face = Math.min(FACES - 1, (int) column / side);
			double a = 2 * (column - face * side) / side - 1;
			double b = 1 - 2 * row / side;
			// As GL has the faces, seen from inside; the middle of the
			// panorama is at -Z.
			double dx = face == 0 ? 1 : face == 1 ? -1 : face == 5 ? -a : a;
			double dy = face == 2 ? 1 : face == 3 ? -1 : b;
			double dz = face == 0 ? -a : face == 1 ? a : face == 2 ? -b
					: face == 3 ? b : face == 4 ? 1 : -1;
			double slope = dy / far(dx, dz);
			if (slope < low || slope > high) {
				return false;
			}
			found(longitude(dx, dz), slope);
			return true;
		}

		private void found(double turn, double slope) {
			double v = .5 - Math.atan(slope) / Math.PI;
			store(cut.left + turn * cut.width(), cut.top + v * cut.height());
		}
	}

	// How far from the upright axis the way (dx, ?, dz) goes.
	private static double far(double dx, double dz) {
		return Math.sqrt(dx * dx + dz * dz + 1e-12);
	}

	// Where in the panorama it is, 0 to 1 across.
	private static double longitude(double dx, double dz) {
		// Never quite the far edge, which is in no row or column.
		return .5 + Math.atan2(dx, -dz) / (2 * Math.PI) * (1 - 1e-9);
	}

	/**
	 * Of the four faces round the horizon, what a place across the strip
	 * has in every row, worked out once. The places of above and below are
	 * left empty.
	 */
	private static final class Faces {
		private final double[] turn;
		private final double[] far;

		Faces(int side, int n) {
			turn = new double[side * FACES * n];
			far = new double[turn.length];
			for (int at = 0; at < turn.length; ++at) {
				int column = at / n;
				int face = column / side;
				if (face == 2 || face == 3) {
					continue;
				}
				double a = 2 * (column + (at % n + .5) / n - face * side) /
						side - 1;
				double dx = face == 0 ? 1 : face == 1 ? -1 : face == 5 ? -a : a;
				double dz = face == 0 ? -a : face == 1 ? a
						: face == 4 ? 1 : -1;
				turn[at] = longitude(dx, dz);
				far[at] = far(dx, dz);
			}
		}
	}

	/** The pixels of a part, read between them, each channel alone. */
	private static final class Pixels {
		// As BitmapEditor.storedPixels() has them.
		private final int[] stored;
		private final int width;
		private final int height;
		private final Rect region;
		private double a;
		private double r;
		private double g;
		private double b;

		Pixels(Pixels other) {
			this(other.stored, other.width, other.height, other.region);
		}

		Pixels(int[] stored, int width, int height, Rect region) {
			this.stored = stored;
			this.width = width;
			this.height = height;
			this.region = region;
		}

		void clear() {
			a = r = g = b = 0;
		}

		void add(double x, double y) {
			x = Math.max(0, Math.min(width - 1, (x - region.left) *
					width / region.width() - .5));
			y = Math.max(0, Math.min(height - 1, (y - region.top) *
					height / region.height() - .5));
			int left = (int) x;
			int top = (int) y;
			int right = Math.min(width - 1, left + 1);
			int bottom = Math.min(height - 1, top + 1);
			x -= left;
			y -= top;
			add(stored[top * width + left], (1 - x) * (1 - y));
			add(stored[top * width + right], x * (1 - y));
			add(stored[bottom * width + left], (1 - x) * y);
			add(stored[bottom * width + right], x * y);
		}

		// Every Android is little-endian: red is lowest.
		private void add(int pixel, double weight) {
			a += (pixel >>> 24) * weight;
			b += (pixel >> 16 & 0xff) * weight;
			g += (pixel >> 8 & 0xff) * weight;
			r += (pixel & 0xff) * weight;
		}

		int mean(int count) {
			return (int) (a / count + .5) << 24 |
					(int) (r / count + .5) << 16 |
					(int) (g / count + .5) << 8 | (int) (b / count + .5);
		}
	}

	/** Forget what was read; no other call may be running. */
	@Override
	public void close() {
		file.delete();
	}

	private static Rect cut(@Nullable RectF part, int width, int height) {
		if (part == null) {
			return new Rect(0, 0, width, height);
		}
		int left = Math.max(0, Math.min(width - 1,
				Math.round(part.left * width)));
		int top = Math.max(0, Math.min(height - 1,
				Math.round(part.top * height)));
		return new Rect(left, top,
				Math.max(left + 1, Math.min(width,
						Math.round(part.right * width))),
				Math.max(top + 1, Math.min(height,
						Math.round(part.bottom * height))));
	}

	// Whether its colours are of a space Android has a name for, other than
	// sRGB: what it has no name for may be sRGB written otherwise. A PNG
	// of 16 bits decodes to another config, and is numbers, as is one said
	// to be linear: a map of normals or heights.
	private static boolean hasOtherColors(BitmapFactory.Options bounds) {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
				bounds.outConfig == Bitmap.Config.ARGB_8888 &&
				bounds.outColorSpace != null &&
				bounds.outColorSpace.getId() != ColorSpace.MIN_ID &&
				bounds.outColorSpace.getId() !=
						ColorSpace.Named.LINEAR_SRGB.ordinal() &&
				!bounds.outColorSpace.isSrgb();
	}

	private static boolean isPanorama(int width, int height) {
		return width == 2L * height;
	}

	/** What the file is called without its ending. */
	@NonNull
	static String stem(@Nullable String name) {
		String stem = Naming.stem(name == null
				? null
				: ENDING.matcher(name.trim()).replaceFirst(""), "photo");
		return SAYS_NOTHING.matcher(stem).matches() ? "photo" : stem;
	}

	// Of what is neither JPEG nor PNG, as a HEIC, which Android decodes as it
	// is stored.
	@VisibleForTesting
	static int turn(File file) {
		try {
			int turn = new ExifInterface(file.getPath()).getAttributeInt(
					ExifInterface.TAG_ORIENTATION, ImageOrientation.NORMAL);
			return turn > 0 && turn < 9 ? turn : ImageOrientation.NORMAL;
		} catch (IOException | RuntimeException e) {
			return ImageOrientation.NORMAL;
		}
	}

	private static File temporary(File folder) throws IOException {
		return File.createTempFile(Process.myPid() + "-photo", null, folder);
	}

	private static byte[] bytes(File file) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			return DirectoryProjectFiles.readBytes(in, file.length(),
					Integer.MAX_VALUE);
		}
	}

	private static StoreProblem failed(Said said) {
		return new StoreProblem(Refusal.FAILED, said);
	}
}
