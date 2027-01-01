package de.markusfisch.android.shadereditor.opengl;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.graphics.BitmapEditor;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceText;

// The images of a plan, decoded off the GL thread from the bytes its
// preparation captured: RGBA8 with straight alpha and, for 8-bit files,
// the channel values the file stores, without colour conversion, turned by
// their orientation so the first row is the bottom one.
final class DecodedImages implements TextureHandOver.Recyclable {
	// whole is 0 for RGBA8 rows from the bottom; else the image is a text,
	// a whole number of that many bytes a character, a row a line from the
	// first, and data is empty where it is past maxPixels. format is that
	// of exact numbers, rows from the bottom, else null.
	record Image(int width, int height, @NonNull ByteBuffer data, int whole,
			@Nullable Format format) {
		Image(int width, int height, @NonNull ByteBuffer rgba) {
			this(width, height, rgba, 0, null);
		}

		// The bytes of a pixel.
		int texel() {
			return format != null ? format.channels * format.bits / 8
					: whole > 0 ? whole : 4;
		}
	}

	interface Waiting {
		// Whether somebody still takes the images.
		boolean still();
	}

	// Held while a large file is read and unpacked, so that of several
	// builds, as while somebody types, only one has its file in memory.
	private static final Object LARGE = new Object();

	@NonNull
	final Map<ProjectPath, Image> images;
	// Why an image could not be decoded, by path.
	@NonNull
	final Map<ProjectPath, Said> problems;

	private DecodedImages(
			@NonNull Map<ProjectPath, Image> images,
			@NonNull Map<ProjectPath, Said> problems) {
		this.images = images;
		this.problems = problems;
	}

	// Never throws: what fails is a problem of its image. Where nobody waits
	// any more, a large file is left out.
	@NonNull
	static DecodedImages decode(
			@NonNull Map<ProjectPath, ProjectFiles.Content> files,
			int maxPixels, @NonNull Waiting waiting) {
		var images = new HashMap<ProjectPath, Image>();
		var problems = new HashMap<ProjectPath, Said>();
		for (var file : files.entrySet()) {
			var path = file.getKey();
			try {
				// Any other file an input names is one of text.
				byte[] bytes = file.getValue().bytes();
				var kind = FileKind.picture(bytes);
				var image = kind == null
						? text(bytes, maxPixels)
						: kind.equals(FileKind.EXR) ? exact(path,
						file.getValue(), problems, waiting)
						: decode(path, bytes, maxPixels, problems);
				if (image != null) {
					images.put(path, image);
				}
			} catch (OutOfMemoryError e) {
				problems.put(path, Said.of(Said.Kind.DECODE_NO_MEMORY,
						path.toString()));
			} catch (ExrFile.Refused e) {
				problems.put(path, e.said(path.toString()));
			} catch (RuntimeException e) {
				problems.put(path, Said.of(Said.Kind.DECODE_FAILED_SAYS,
						path.toString(), e.toString()));
			}
		}
		return new DecodedImages(images, problems);
	}

	@NonNull
	Map<ProjectPath, RenderPlan.Size> sizes() {
		var sizes = new HashMap<ProjectPath, RenderPlan.Size>();
		for (var image : images.entrySet()) {
			sizes.put(image.getKey(), new RenderPlan.Size(
					image.getValue().width(), image.getValue().height()));
		}
		return sizes;
	}

	// A text as whole numbers: row y is line y, pixel x the Unicode number
	// of its character x, 0 behind the end. Measured before a place is
	// taken for it. A text of no lines is one empty row.
	@NonNull
	private static Image text(@NonNull byte[] bytes, int maxPixels) {
		String text = SourceText.decode(bytes);
		int width = 0;
		int height = 0;
		int length = 0;
		int largest = 0;
		for (int i = 0; i < text.length(); ) {
			int c = text.codePointAt(i);
			i += Character.charCount(c);
			if (c == '\n') {
				++height;
				length = 0;
				continue;
			}
			height += i == text.length() ? 1 : 0;
			width = Math.max(width, ++length);
			largest = Math.max(largest, c);
		}
		width = Math.max(width, 1);
		height = Math.max(height, 1);
		int whole = largest < 1 << 8 ? 1 : largest < 1 << 16 ? 2 : 4;
		if ((long) width * height > maxPixels) {
			return new Image(width, height, ByteBuffer.allocateDirect(0),
					whole, null);
		}
		var data = ByteBuffer.allocateDirect(width * height * whole)
				.order(ByteOrder.nativeOrder());
		int row = 0;
		int column = 0;
		for (int i = 0; i < text.length(); ) {
			int c = text.codePointAt(i);
			i += Character.charCount(c);
			if (c == '\n') {
				++row;
				column = 0;
				continue;
			}
			int at = (row * width + column++) * whole;
			if (whole == 1) {
				data.put(at, (byte) c);
			} else if (whole == 2) {
				data.putShort(at, (short) c);
			} else {
				data.putInt(at, c);
			}
		}
		return new Image(width, height, data, whole, null);
	}

	// Returns null after adding why, or where nobody waits for a large file,
	// of which only the texels stay.
	@Nullable
	private static Image exact(@NonNull ProjectPath path,
			@NonNull ProjectFiles.Content content,
			@NonNull Map<ProjectPath, Said> problems,
			@NonNull Waiting waiting) throws ExrFile.Refused {
		var head = ExrFile.of(content.bytes());
		head.checkSize();
		// A small file may unpack to much.
		if (content.whole() == null && head.size() <= Document.MAX_BYTES) {
			return exact(head);
		}
		synchronized (LARGE) {
			if (!waiting.still()) {
				return null;
			}
			var read = content.all();
			if (read instanceof ProjectFiles.Content all) {
				return exact(ExrFile.of(all.bytes()));
			}
			problems.put(path, FileKind.unread(path, read));
			return null;
		}
	}

	@NonNull
	private static Image exact(@NonNull ExrFile file)
			throws ExrFile.Refused {
		return new Image(file.width, file.height, file.texels(), 0,
				file.format);
	}

	// The buffers are plain memory that the collector frees.
	@Override
	public void recycle() {
	}

	// Returns null after adding why.
	@Nullable
	private static Image decode(
			@NonNull ProjectPath path,
			@NonNull byte[] bytes,
			int maxPixels,
			@NonNull Map<ProjectPath, Said> problems) {
		var options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
		long pixels = (long) options.outWidth * options.outHeight;
		if (options.outWidth < 1 || options.outHeight < 1) {
			problems.put(path, Said.of(Said.Kind.NOT_AN_IMAGE,
					path.toString()));
			return null;
		} else if (pixels > maxPixels) {
			problems.put(path, Said.of(Said.Kind.TOO_MANY_PIXELS,
					path.toString(), pixels, maxPixels));
			return null;
		}
		options = new BitmapFactory.Options();
		options.inPreferredConfig = Bitmap.Config.ARGB_8888;
		options.inPremultiplied = false;
		options.inScaled = false;
		Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
				options);
		if (bitmap == null) {
			problems.put(path, Said.of(Said.Kind.DECODE_FAILED,
					path.toString()));
			return null;
		}
		int width = bitmap.getWidth();
		int height = bitmap.getHeight();
		int[] stored;
		try {
			stored = BitmapEditor.storedPixels(bitmap);
		} finally {
			bitmap.recycle();
		}
		if (stored == null) {
			problems.put(path, Said.of(Said.Kind.DECODE_NOT_RGBA8,
					path.toString()));
			return null;
		}
		int orientation = ImageOrientation.of(bytes);
		var rgba = ByteBuffer.allocateDirect(stored.length * 4)
				.order(ByteOrder.nativeOrder());
		ImageOrientation.turn(stored, width, height, orientation,
				rgba.asIntBuffer());
		return ImageOrientation.swapsAxes(orientation)
				? new Image(height, width, rgba)
				: new Image(width, height, rgba);
	}
}
