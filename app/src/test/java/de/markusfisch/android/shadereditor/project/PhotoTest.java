package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaDataSource;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.OpenableColumns;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboCursor;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.util.DataSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.graphics.BitmapEditor;
import de.markusfisch.android.shadereditor.opengl.ImageOrientation;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class PhotoTest {
	// Off a phone a bitmap may hold blue first: where its bytes are read,
	// the colours have as much red as blue.
	private static final int GPU = 8192;
	private static final int[] COLORS = {Color.RED, Color.GREEN, Color.BLUE,
			Color.YELLOW, Color.CYAN, Color.MAGENTA};

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private final CancellationSignal cancel = new CancellationSignal();

	private Photo open(String name, byte[] bytes) throws IOException {
		Uri uri = Uri.parse("content://photos/" + name);
		ShadowContentResolver resolver = Shadows.shadowOf(
				app.getContentResolver());
		resolver.registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(bytes));
		RoboCursor told = new RoboCursor();
		told.setColumnNames(List.of(OpenableColumns.DISPLAY_NAME));
		told.setResults(new Object[][]{{name}});
		resolver.setCursor(uri, told);
		return Photo.open(app, uri, cancel);
	}

	private ProjectPath add(Photo photo, Photo.Plan plan) throws IOException {
		return photo.place(photo.make(plan, cancel), store(), cancel);
	}

	private ProjectStore store() {
		return new DirectoryProjectFiles(folder.getRoot());
	}

	// 3 by 2 blocks of 16 pixels, each of one colour, as stored.
	private static Bitmap blocks() {
		Bitmap bitmap = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888);
		for (int y = 0; y < 32; ++y) {
			for (int x = 0; x < 48; ++x) {
				bitmap.setPixel(x, y, COLORS[y / 16 * 3 + x / 16]);
			}
		}
		return bitmap;
	}

	private static byte[] file(Bitmap bitmap, Bitmap.CompressFormat format) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(format, 100, out));
		return out.toByteArray();
	}

	// With an Exif segment that says orientation, behind the first marker.
	private static byte[] turned(byte[] jpeg, int orientation) {
		byte[] exif = {(byte) 0xff, (byte) 0xe1, 0, 34, 'E', 'x', 'i', 'f', 0, 0,
				'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0,
				(byte) orientation, 0, 0, 0, 0, 0, 0};
		byte[] out = new byte[jpeg.length + exif.length];
		System.arraycopy(jpeg, 0, out, 0, 2);
		System.arraycopy(exif, 0, out, 2, exif.length);
		System.arraycopy(jpeg, 2, out, 2 + exif.length, jpeg.length - 2);
		return out;
	}

	private static Photo.Parts cutFrom(Bitmap all) {
		return (part, how) -> {
			Bitmap cut = Bitmap.createBitmap(part.width(), part.height(),
					Bitmap.Config.ARGB_8888);
			int[] pixels = new int[part.width() * part.height()];
			all.getPixels(pixels, 0, part.width(), part.left, part.top,
					part.width(), part.height());
			cut.setPixels(pixels, 0, part.width(), 0, 0, part.width(),
					part.height());
			return cut;
		};
	}

	@Test
	public void whatFitsAndSaysNothingPrivateIsCopiedAsItIsAndOnce() throws Exception {
		byte[] jpeg = turned(file(blocks(), Bitmap.CompressFormat.JPEG), 6);
		try (Photo photo = open("Beach.JPG", jpeg)) {
			Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, GPU);
			assertEquals(new Photo.Plan(6, new Rect(0, 0, 32, 48), false, 32,
					48, false, true), plan);
			ProjectPath path = add(photo, plan);
			assertEquals(path, add(photo, plan));
			assertArrayEquals(jpeg, ((ProjectFiles.Content) store()
					.read(path)).bytes());
			assertEquals(1, new File(folder.getRoot(), "textures")
					.list().length);
		}
	}

	private static byte[] join(byte[]... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			out.write(part, 0, part.length);
		}
		return out.toByteArray();
	}

	private static byte[] segment(int marker, String data) {
		byte[] bytes = data.getBytes(StandardCharsets.ISO_8859_1);
		return join(new byte[]{(byte) 0xff, (byte) marker,
				(byte) (bytes.length + 2 >> 8), (byte) (bytes.length + 2)},
				bytes);
	}

	private static byte[] chunk(String type, byte[] data) {
		byte[] body = join(type.getBytes(StandardCharsets.ISO_8859_1), data);
		CRC32 crc = new CRC32();
		crc.update(body);
		return join(ByteBuffer.allocate(4).putInt(data.length).array(), body,
				ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
	}

	// What add writes for bytes, as Latin 1.
	private String added(String name, byte[] bytes, boolean copied)
			throws IOException {
		try (Photo photo = open(name, bytes)) {
			Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, GPU);
			assertEquals(copied, plan.copied());
			ProjectPath path = add(photo, plan);
			assertEquals(path, add(photo, plan));
			return latin(((ProjectFiles.Content) store().read(path)).bytes());
		}
	}

	private static String latin(byte[] bytes) {
		return new String(bytes, StandardCharsets.ISO_8859_1);
	}

	private static void assertSamePixels(byte[] expected, String actual) {
		byte[] bytes = actual.getBytes(StandardCharsets.ISO_8859_1);
		assertTrue(BitmapFactory.decodeByteArray(expected, 0,
				expected.length).sameAs(BitmapFactory.decodeByteArray(bytes, 0,
				bytes.length)));
	}

	@Test
	public void aCopiedJpegLosesItsPrivateData() throws Exception {
		byte[] plain = file(blocks(), Bitmap.CompressFormat.JPEG);
		byte[] rest = Arrays.copyOfRange(plain, 2, plain.length);
		byte[] start = {(byte) 0xff, (byte) 0xd8};
		// The turn, then a place and a thumbnail in the same segment.
		String turn = latin(turned(plain, 6)).substring(6, 38);
		byte[] exif = segment(0xe1, turn + "GPS 52.5 13.4" +
				latin(plain));
		byte[] profile = segment(0xe2, "ICC_PROFILE\0\1\1secret of colour");
		byte[] shot = join(start, exif,
				segment(0xe1, "http://ns.adobe.com/xap/1.0/\0XMP"),
				profile, segment(0xe2, "MPF\0index"),
				segment(0xed, "Photoshop 3.0\0IPTC"),
				segment(0xfe, "a comment"), rest,
				"ftypmp42 the film".getBytes(StandardCharsets.ISO_8859_1));
		String made = added("Beach.jpg", shot, true);
		// Nothing but the turn and the profile are left beside it.
		assertEquals(latin(join(start, segment(0xe1, turn), profile, rest)),
				made);
		assertEquals(6, ImageOrientation.of(made.getBytes(
				StandardCharsets.ISO_8859_1)));
		assertSamePixels(plain, made);
	}

	@Test
	public void aJpegOfSeveralScansIsKeptToItsEnd() throws Exception {
		// Pixels with a stuffed 0xff and a restart in them, then a table
		// and another scan.
		String scan = "\377\332\0\2ab\377\0c\377\320d";
		String start = "\377\330";
		String whole = start + scan + "\377\304\0\3x" + scan +
				"\377\331";
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		CleanPicture.of((start + latin(segment(0xf5, "unknown")) +
				whole.substring(2) + "film").getBytes(
				StandardCharsets.ISO_8859_1)).writeTo(out,
				ImageOrientation.NORMAL);
		assertEquals(whole, latin(out.toByteArray()));
	}

	@Test
	public void aCopiedPngLosesItsPrivateData() throws Exception {
		byte[] plain = file(blocks(), Bitmap.CompressFormat.PNG);
		byte[] head = Arrays.copyOf(plain, 33);
		byte[] rest = Arrays.copyOfRange(plain, 33, plain.length);
		byte[] text = "Place 52.5 13.4".getBytes(StandardCharsets.ISO_8859_1);
		byte[] turn = turned(file(blocks(), Bitmap.CompressFormat.JPEG), 6);
		byte[] tiff = Arrays.copyOfRange(turn, 12, 38);
		byte[] gamma = chunk("gAMA", new byte[]{0, 0, (byte) 0xb1, (byte) 0x8f});
		String made = added("Beach.png", join(head,
				chunk("eXIf", join(tiff, text)), chunk("tEXt", text),
				chunk("iTXt", text), chunk("zTXt", text),
				chunk("tIME", new byte[7]), gamma, rest, text), true);
		assertEquals(latin(join(head, chunk("eXIf", tiff), gamma, rest)),
				made);
	}

	@Test
	public void aDamagedPictureIsWrittenAnew() throws Exception {
		byte[] jpeg = turned(file(blocks(), Bitmap.CompressFormat.JPEG), 6);
		byte[] cut = Arrays.copyOf(jpeg, jpeg.length - 6);
		assertFalse(added("Beach.jpg", join(Arrays.copyOf(cut, 2),
				segment(0xe1, "GPS 52.5"), Arrays.copyOfRange(cut, 2,
				cut.length)), false).contains("GPS"));
		byte[] png = file(blocks(), Bitmap.CompressFormat.PNG);
		assertNull(CleanPicture.of(Arrays.copyOf(png, png.length - 1)));
		for (int length = 0; length < jpeg.length; ++length) {
			assertNull(CleanPicture.of(Arrays.copyOf(jpeg, length)));
		}
	}

	@Test
	public void everyTurnIsCutAsItIsSeen() throws Exception {
		// The corner block at the upper left, as it is seen.
		int[] seen = {Color.RED, Color.BLUE, Color.MAGENTA, Color.YELLOW,
				Color.RED, Color.YELLOW, Color.MAGENTA, Color.BLUE};
		Bitmap stored = blocks();
		byte[] jpeg = file(stored, Bitmap.CompressFormat.JPEG);
		for (int turn = 1; turn <= 8; ++turn) {
			try (Photo photo = open("a.jpg", turned(jpeg, turn))) {
				assertEquals(turn < 5 ? 48 : 32, photo.width);
				Photo.Plan plan = photo.plan(new Photo.Wish(new RectF(0, 0,
						16f / photo.width, 16f / photo.height), false, 0), GPU);
				assertFalse(plan.copied());
				int[] pixels = new int[256];
				int[] all = new int[256];
				Arrays.fill(all, seen[turn - 1]);
				photo.draw(plan, cutFrom(stored), 1, true, cancel).getPixels(pixels, 0,
						16, 0, 0, 16, 16);
				assertArrayEquals("turn " + turn, all, pixels);
			}
		}
	}

	// On top of each turn and mirroring of its Exif, of all and of a part.
	@Test
	public void itIsTurnedClockwiseFromWhatIsSeen() throws Exception {
		Bitmap stored = blocks();
		byte[] jpeg = file(stored, Bitmap.CompressFormat.JPEG);
		for (int exif = 1; exif <= 8; ++exif) {
			try (Photo photo = open("a.jpg", turned(jpeg, exif))) {
				Bitmap seen = drawn(photo, stored, 0, null);
				for (int turn = 90; turn < 360; turn += 90) {
					seen = quarter(seen);
					String at = "exif " + exif + ", turn " + turn;
					assertSame(at, seen, 0, 0,
							drawn(photo, stored, turn, null));
					float width = seen.getWidth();
					float height = seen.getHeight();
					Bitmap part = drawn(photo, stored, turn, new RectF(
							8 / width, 4 / height, 28 / width, 30 / height));
					assertEquals(at, 20, part.getWidth());
					assertEquals(at, 26, part.getHeight());
					assertSame(at, seen, 8, 4, part);
				}
			}
		}
	}

	private Bitmap drawn(Photo photo, Bitmap stored, int turn, RectF cut)
			throws IOException {
		return photo.draw(photo.plan(new Photo.Wish(turn, cut, false, 0),
				GPU), cutFrom(stored), 1, true, cancel);
	}

	private static Bitmap quarter(Bitmap from) {
		Bitmap to = Bitmap.createBitmap(from.getHeight(), from.getWidth(),
				Bitmap.Config.ARGB_8888);
		for (int y = 0; y < to.getHeight(); ++y) {
			for (int x = 0; x < to.getWidth(); ++x) {
				to.setPixel(x, y, from.getPixel(y, from.getHeight() - 1 - x));
			}
		}
		return to;
	}

	private static void assertSame(String at, Bitmap all, int left, int top,
			Bitmap part) {
		for (int y = 0; y < part.getHeight(); ++y) {
			for (int x = 0; x < part.getWidth(); ++x) {
				assertEquals(at + " at " + x + ", " + y,
						all.getPixel(left + x, top + y), part.getPixel(x, y));
			}
		}
	}

	// Whole, its bytes stay and its Exif says the turn, or goes.
	@Test
	public void aTurnedPhotoIsCopiedWithAnotherExif() throws Exception {
		byte[] jpeg = file(blocks(), Bitmap.CompressFormat.JPEG);
		int[][] turns = {{1, 90, 6}, {6, 90, 3}, {5, 270, 4}, {8, 90, 1}};
		for (int[] turn : turns) {
			try (Photo photo = open("a.jpg", turned(jpeg, turn[0]))) {
				Photo.Plan plan = photo.plan(new Photo.Wish(turn[1], null,
						false, 0), GPU);
				assertTrue(plan.copied());
				byte[] made = ((ProjectFiles.Content) store().read(
						add(photo, plan))).bytes();
				assertArrayEquals("exif " + turn[0], turn[2] == 1 ? jpeg
						: turned(jpeg, turn[2]), made);
				assertFalse(photo.plan(new Photo.Wish(turn[1], null, false,
						20), GPU).copied());
			}
		}
	}

	@Test
	public void aHugePhotoIsDecodedInSmallPartsOnly() throws Exception {
		Bitmap wide = Bitmap.createBitmap(12000, 900, Bitmap.Config.RGB_565);
		wide.eraseColor(Color.RED);
		try (Photo photo = open("a.png",
				file(wide, Bitmap.CompressFormat.PNG))) {
			Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, 4096);
			assertTrue(plan.shrinks());
			assertEquals(4096, plan.width());
			assertEquals(307, plan.height());
			int[] asked = {0, 0};
			Bitmap made = photo.draw(plan, (part, how) -> {
				++asked[0];
				asked[1] = Math.max(asked[1], part.width() * part.height());
				Bitmap red = Bitmap.createBitmap(part.width(), part.height(),
						Bitmap.Config.ARGB_8888);
				red.eraseColor(Color.RED);
				return red;
			}, 1, true, cancel);
			assertTrue(asked[0] > 1);
			assertTrue(asked[1] < 2300000);
			for (int y = 0; y < made.getHeight(); ++y) {
				assertEquals(Color.RED, made.getPixel(2000, y));
			}
		}
	}

	// Columns tell the longitude, the upper and lower quarter the poles.
	@Test
	public void aPanoramaBecomesTheSixFaces() throws Exception {
		Bitmap sky = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888);
		for (int y = 0; y < 128; ++y) {
			for (int x = 0; x < 256; ++x) {
				sky.setPixel(x, y, y < 16 ? Color.WHITE : y >= 112 ? Color.BLACK
						: COLORS[(x + 32) / 64 % 4]);
			}
		}
		try (Photo photo = open("sky.png",
				file(sky, Bitmap.CompressFormat.PNG))) {
			Photo.Plan plan = photo.plan(new Photo.Wish(null, true, 0), GPU);
			assertEquals(6 * 64, plan.width());
			assertEquals(64, plan.height());
			assertFalse(plan.shrinks());
			Bitmap strip = photo.draw(plan, cutFrom(sky), 1, true, cancel);
			// The middle, -Z, is column 128: blue; +X is to its right.
			int[] middles = {COLORS[3], COLORS[1], Color.WHITE, Color.BLACK,
					COLORS[0], COLORS[2]};
			for (int face = 0; face < 6; ++face) {
				assertEquals("face " + face, middles[face],
						strip.getPixel(face * 64 + 32, 32));
			}
			for (int x = 0; x < strip.getWidth(); ++x) {
				assertEquals(255, Color.alpha(strip.getPixel(x, x % 64)));
			}
		}
	}

	// What is worked out once, and the cores that share it, change no bit of
	// the plain way: every place from its own direction, one after another.
	@Test
	public void allAroundIsBitForBitThePlainWay() throws Exception {
		int width = 512;
		int height = 256;
		int[] noise = new java.util.Random(1).ints(width * height)
				.map(color -> color | 0xff000000).toArray();
		Bitmap sky = Bitmap.createBitmap(noise, width, height,
				Bitmap.Config.ARGB_8888);
		try (Photo photo = open("sky.png",
				file(sky, Bitmap.CompressFormat.PNG))) {
			for (int turn : new int[]{0, 180}) {
				Photo.Plan plan = photo.plan(
						new Photo.Wish(turn, null, true, 64), GPU);
				Bitmap strip = photo.draw(plan, cutFrom(sky), 1, true, cancel);
				int[] drawn = new int[6 * 64 * 64];
				strip.getPixels(drawn, 0, 6 * 64, 0, 0, 6 * 64, 64);
				int[] stored = BitmapEditor.storedPixels(sky);
				assertArrayEquals(plain(stored, width, height, 64, 2, turn),
						colors(drawn));
			}
		}
	}

	// As the stored pixels are, red lowest.
	private static int[] colors(int[] argb) {
		for (int i = 0; i < argb.length; ++i) {
			int c = argb[i];
			argb[i] = c & 0xff00ff00 | (c & 0xff) << 16 | c >> 16 & 0xff;
		}
		return argb;
	}

	private static int[] plain(int[] stored, int width, int height, int side,
			int n, int turn) {
		int[] to = new int[6 * side * side];
		for (int row = 0; row < side; ++row) {
			for (int column = 0; column < 6 * side; ++column) {
				double[] sum = new double[4];
				for (int k = 0; k < n * n; ++k) {
					double across = column + (k % n + .5) / n;
					double down = row + (k / n + .5) / n;
					int face = (int) across / side;
					double a = 2 * (across - face * side) / side - 1;
					double b = 1 - 2 * down / side;
					double dx = face == 0 ? 1 : face == 1 ? -1
							: face == 5 ? -a : a;
					double dy = face == 2 ? 1 : face == 3 ? -1 : b;
					double dz = face == 0 ? -a : face == 1 ? a
							: face == 2 ? -b : face == 3 ? b
							: face == 4 ? 1 : -1;
					double slope = dy / Math.sqrt(dx * dx + dz * dz + 1e-12);
					double x = (.5 + Math.atan2(dx, -dz) / (2 * Math.PI) *
							(1 - 1e-9)) * width;
					double y = (.5 - Math.atan(slope) / Math.PI) * height;
					if (turn == 180) {
						x = width - x;
						y = height - y;
					}
					x = Math.max(0, Math.min(width - 1,
							x * width / width - .5));
					y = Math.max(0, Math.min(height - 1,
							y * height / height - .5));
					int left = (int) x;
					int top = (int) y;
					int right = Math.min(width - 1, left + 1);
					int bottom = Math.min(height - 1, top + 1);
					x -= left;
					y -= top;
					int[] four = {stored[top * width + left],
							stored[top * width + right],
							stored[bottom * width + left],
							stored[bottom * width + right]};
					double[] weights = {(1 - x) * (1 - y), x * (1 - y),
							(1 - x) * y, x * y};
					for (int i = 0; i < 4; ++i) {
						for (int c = 0; c < 4; ++c) {
							sum[c] += (four[i] >>> c * 8 & 0xff) * weights[i];
						}
					}
				}
				int pixel = 0;
				for (int c = 0; c < 4; ++c) {
					pixel |= (int) (sum[c] / (n * n) + .5) << c * 8;
				}
				to[row * 6 * side + column] = pixel;
			}
		}
		return to;
	}

	@Test
	public void aCancelWhileTheCoresWorkIsHeard() throws Exception {
		Bitmap sky = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888);
		try (Photo photo = open("sky.png",
				file(sky, Bitmap.CompressFormat.PNG))) {
			Photo.Plan plan = photo.plan(new Photo.Wish(null, true, 64), GPU);
			Photo.Parts parts = cutFrom(sky);
			assertThrows(OperationCanceledException.class,
					() -> photo.draw(plan, (part, how) -> {
						cancel.cancel();
						return parts.decode(part, how);
					}, 1, true, cancel));
		}
	}

	@Test
	public void theLargestPanoramaFitsTheLimit() throws Exception {
		Bitmap wide = Bitmap.createBitmap(8192, 4096, Bitmap.Config.ALPHA_8);
		byte[] png = file(wide.copy(Bitmap.Config.RGB_565, false),
				Bitmap.CompressFormat.PNG);
		try (Photo photo = open("a.png", png)) {
			Photo.Plan around = photo.plan(new Photo.Wish(null, true, 0), GPU);
			assertEquals(1672, around.height());
			assertTrue(around.shrinks());
			Photo.Plan flat = photo.plan(Photo.Wish.WHOLE, GPU);
			assertEquals(5792, flat.width());
			assertEquals(2896, flat.height());
		}
	}

	@Test
	public void onePixelStays() throws Exception {
		Bitmap one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
		try (Photo photo = open("a.webp",
				file(one, Bitmap.CompressFormat.WEBP_LOSSLESS))) {
			Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, GPU);
			// A shader reads no WebP (SPEC 4).
			assertFalse(plan.copied());
			ProjectPath path = add(photo, plan);
			assertEquals("textures/a.png", path.toString());
		}
	}

	@Test
	public void hiddenColoursOfAPngStay() throws Exception {
		Bitmap clear = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		clear.setPremultiplied(false);
		clear.eraseColor(0);
		int[] pixels = new int[64];
		Arrays.fill(pixels, 0x00204020);
		clear.setPixels(pixels, 0, 8, 0, 0, 8, 8);
		try (Photo photo = open("a.png",
				file(clear, Bitmap.CompressFormat.PNG))) {
			Bitmap made = photo.draw(photo.plan(new Photo.Wish(null, false, 4),
					GPU), null, 1, true, cancel);
			made.getPixels(pixels, 0, 4, 0, 0, 4, 4);
			assertEquals(0x00204020, pixels[5]);
		}
	}

	@Test
	public void whatCannotBeReadSaysWhyAndLeavesNothing() throws Exception {
		for (byte[] bytes : new byte[][]{{}, {(byte) 0xff, (byte) 0xd8,
				(byte) 0xff, 0}}) {
			IOException e = assertThrows(IOException.class,
					() -> open("broken.jpg", bytes));
			assertEquals(Said.Kind.NOT_AN_IMAGE, StoreProblem.said(e).kind());
		}
		Uri gone = Uri.parse("content://photos/gone");
		Shadows.shadowOf(app.getContentResolver()).registerInputStreamSupplier(
				gone, () -> {
					throw new SecurityException("Permission Denial");
				});
		IOException e = assertThrows(IOException.class,
				() -> Photo.open(app, gone, cancel));
		assertEquals(Said.Kind.NO_ACCESS, StoreProblem.said(e).kind());
		assertEquals(0, new File(app.getCacheDir(), Photo.CACHE).list().length);
	}

	@Test
	public void cancelledItWritesNothing() throws Exception {
		try (Photo photo = open("a.png",
				file(blocks(), Bitmap.CompressFormat.PNG))) {
			cancel.cancel();
			for (int longest : new int[]{0, 8}) {
				assertThrows(OperationCanceledException.class, () -> add(photo,
						photo.plan(new Photo.Wish(null, false, longest),
								GPU)));
			}
		}
		assertEquals(0, folder.getRoot().list().length);
		assertEquals(0, new File(app.getCacheDir(), Photo.CACHE).list().length);
	}

	@Test
	public void aNameThatSaysNothingIsPhoto() throws Exception {
		for (String name : new String[]{"IMG_20261231_101112.jpg",
				"IMG-20261231-WA0003.jpg", "1000023456", "PXL_2026.MP.jpg",
				"DSC01234.JPG", "image:42", "", null}) {
			assertEquals(name, "photo", Photo.stem(name));
		}
		assertEquals("Beach 2", Photo.stem("Beach 2.HEIC"));
		assertEquals("Море", Photo.stem("Море.jpg"));
		assertEquals("a_b.v2", Photo.stem("a/b.v2.png"));
	}

	@Test
	public void takenNamesAreNumbered() throws Exception {
		folder.newFolder("textures");
		for (String name : new String[]{"PHOTO.PNG", "Beach.png"}) {
			folder.newFile("textures/" + name);
		}
		byte[] png = file(blocks(), Bitmap.CompressFormat.PNG);
		for (String[] names : new String[][]{{"1000023456", "photo2.png"},
				{"beach.png", "beach 2.png"}}) {
			try (Photo photo = open(names[0], png)) {
				assertEquals("textures/" + names[1], add(photo, photo.plan(
						Photo.Wish.WHOLE, GPU)).toString());
			}
		}
	}

	// As a slow provider takes them; what was there already stays.
	@Test
	public void cancelledWhileTheFolderTakesTheBytesItLeavesNone()
			throws Exception {
		byte[] png = file(blocks(), Bitmap.CompressFormat.PNG);
		CancellationSignal late = new CancellationSignal();
		ProjectStore slow = (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> {
					if (method.getName().equals("write")) {
						late.cancel();
					}
					return method.invoke(store(), arguments);
				});
		try (Photo photo = open("a.png", png)) {
			byte[] made = photo.make(photo.plan(Photo.Wish.WHOLE, GPU),
					cancel);
			assertThrows(OperationCanceledException.class,
					() -> photo.place(made, slow, late));
			assertTrue(late.isCanceled());
			assertEquals(0, new File(folder.getRoot(), "textures")
					.list().length);
		}
	}

	@Test
	public void theLinesOfAStripReadACubemap() {
		assertEquals("#pragma se input \"../textures/sky.png\"\n" +
						"uniform samplerCube sky2;",
				InsertTexture.ofCube("float sky;", "a/b.frag",
						"textures/sky.png").statement());
	}

	@Test
	public void theTurnOfAWebpIsReadToo() throws Exception {
		byte[] webp = file(blocks(), Bitmap.CompressFormat.WEBP_LOSSLESS);
		byte[] tiff = Arrays.copyOfRange(turned(new byte[2], 6), 12, 38);
		assertEquals("VP8X", latin(Arrays.copyOfRange(webp, 12, 16)));
		// Its flag for an Exif.
		webp[20] |= 8;
		ByteBuffer out = ByteBuffer.allocate(webp.length + 8 + tiff.length)
				.order(ByteOrder.LITTLE_ENDIAN);
		out.put(webp).put("EXIF".getBytes()).putInt(tiff.length).put(tiff)
				.putInt(4, out.capacity() - 8);
		try (Photo photo = open("a.webp", out.array())) {
			assertEquals(32, photo.width);
			assertEquals(48, photo.height);
			Bitmap seen = photo.preview(photo.plan(Photo.Wish.WHOLE, GPU),
					cancel);
			assertEquals(Color.GREEN, seen.getPixel(24, 24));
			assertEquals(Color.MAGENTA, seen.getPixel(8, 40));
		}
	}

	@Test
	public void thePreviewOfASoftPictureCanBeDrawn() throws Exception {
		Bitmap soft = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
		soft.eraseColor(0x80c0c0c0);
		try (Photo photo = open("a.png",
				file(soft, Bitmap.CompressFormat.PNG))) {
			Bitmap made = photo.preview(photo.plan(new Photo.Wish(null, false,
					16), GPU), cancel);
			Bitmap screen = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
			screen.eraseColor(Color.BLACK);
			new Canvas(screen).drawBitmap(made, 0, 0, null);
			assertEquals(0x60, Color.red(screen.getPixel(8, 8)), 1);
		}
	}

	@Test
	public void aPreviewWithoutMemorySaysSo() throws Exception {
		try (Photo photo = open("a.png",
				file(blocks(), Bitmap.CompressFormat.PNG))) {
			Photo.Plan huge = new Photo.Plan(1, new Rect(0, 0, 48, 32), false,
					40000, 40000, false, false);
			IOException e = assertThrows(IOException.class,
					() -> photo.preview(huge, cancel));
			assertEquals(Said.Kind.DECODE_NO_MEMORY, StoreProblem.said(e).kind());
		}
	}

	@Test
	public void aPreviewThatCannotBeDecodedSaysSo() throws Exception {
		byte[] png = file(blocks(), Bitmap.CompressFormat.PNG);
		try (Photo photo = open("a.png", png)) {
			File read = new File(app.getCacheDir(), Photo.CACHE).listFiles()[0];
			Files.write(read.toPath(), Arrays.copyOf(png, 33));
			IOException e = assertThrows(IOException.class, () -> photo.preview(
					photo.plan(Photo.Wish.WHOLE, GPU), cancel));
			assertEquals(Said.Kind.DECODE_FAILED, StoreProblem.said(e).kind());
		}
	}

	@Test
	public void aTurnThatCannotBeReadIsNone() throws Exception {
		File heic = folder.newFile();
		Files.write(heic.toPath(), ByteBuffer.allocate(64).putInt(24)
				.put("ftypheic".getBytes()).putInt(0)
				.put("mif1heic".getBytes()).array());
		ShadowMediaMetadataRetriever.addException(DataSource.toDataSource(
				(MediaDataSource) null), new RuntimeException("status"));
		assertEquals(ImageOrientation.NORMAL, Photo.turn(heic));
	}

	private static Bitmap colored(ColorSpace.Named space, int width,
			int height) {
		ColorSpace named = ColorSpace.get(space);
		Bitmap wide = Bitmap.createBitmap(width, height,
				Bitmap.Config.ARGB_8888, true, named);
		wide.eraseColor(Color.pack(.2f, .8f, .2f, 1f, named));
		return wide;
	}

	private static void assertGreen(int red, int green, int blue, int pixel) {
		String was = Integer.toHexString(pixel);
		assertEquals(was, red, Color.red(pixel), 3);
		assertEquals(was, green, Color.green(pixel), 3);
		assertEquals(was, blue, Color.blue(pixel), 3);
	}

	// As phones take them: P3 .2 .8 .2 is beyond the green of sRGB.
	@Test
	public void coloursOfAnotherSpaceBecomeThoseOfSrgb() throws Exception {
		for (Bitmap.CompressFormat format : new Bitmap.CompressFormat[]{
				Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG}) {
			byte[] file = file(colored(ColorSpace.Named.DISPLAY_P3, 128, 64),
					format);
			try (Photo photo = open("a", file)) {
				for (Photo.Wish wish : new Photo.Wish[]{Photo.Wish.WHOLE,
						new Photo.Wish(null, false, 32),
						new Photo.Wish(90, null, false, 0),
						new Photo.Wish(new RectF(0, 0, .5f, .5f), false, 0),
						new Photo.Wish(null, true, 0)}) {
					Photo.Plan plan = photo.plan(wish, GPU);
					assertFalse(plan.copied());
					assertGreen(0, 0xd0, 0, photo.preview(plan, cancel)
							.getPixel(3, 3));
					assertGreen(0, 0xd0, 0, photo.draw(plan, null, 1, true,
							cancel).getPixel(3, 3));
				}
				assertWrittenGreen(photo);
			}
		}
	}

	// What stands in the file is what the engine takes, by its numbers.
	private void assertWrittenGreen(Photo photo) throws IOException {
		Photo.Plan whole = photo.plan(Photo.Wish.WHOLE, GPU);
		Bitmap made = photo.draw(whole, null, 1, true, cancel);
		assertTrue(made.getColorSpace().isSrgb());
		BitmapFactory.Options how = new BitmapFactory.Options();
		how.inPremultiplied = false;
		byte[] png = file(made, Bitmap.CompressFormat.PNG);
		int stored = BitmapEditor.storedPixels(BitmapFactory.decodeByteArray(
				png, 0, png.length, how))[0];
		assertGreen(0, 0xd0, 0, stored);
	}

	@Test
	public void whatIsSrgbOrNoColourIsCopied() throws Exception {
		byte[] srgb = file(colored(ColorSpace.Named.SRGB, 32, 32),
				Bitmap.CompressFormat.PNG);
		byte[] wide = file(colored(ColorSpace.Named.DISPLAY_P3, 32, 32),
				Bitmap.CompressFormat.PNG);
		// The heights of a landscape with the profile of a photo.
		byte[] gray = png(8, 0, chunkOf(wide, "iCCP"));
		byte[] deep = png(16, 2, chunkOf(wide, "iCCP"));
		for (byte[] file : new byte[][]{srgb, gray, deep}) {
			try (Photo photo = open("a.png", file)) {
				Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, GPU);
				assertTrue(plan.copied());
				assertArrayEquals(file, photo.make(plan, cancel));
			}
		}
		try (Photo photo = open("a.png", png(8, 2, chunkOf(wide, "iCCP")))) {
			assertFalse(photo.plan(Photo.Wish.WHOLE, GPU).copied());
		}
	}

	// gAMA, and cHRM with the primaries of sRGB, as tools tag their maps.
	@Test
	public void aPngWithAGammaKeepsItsNumbers() throws Exception {
		byte[] primaries = chunk("cHRM", ints(31270, 32900, 64000, 33000,
				30000, 60000, 15000, 6000));
		for (int gamma : new int[]{45455, 100000}) {
			byte[] tag = chunk("gAMA", ints(gamma));
			for (byte[] tags : new byte[][]{tag, join(tag, primaries)}) {
				byte[] file = png(8, 2, tags);
				try (Photo photo = open("a.png", file)) {
					Photo.Plan plan = photo.plan(Photo.Wish.WHOLE, GPU);
					assertTrue("gamma " + gamma, plan.copied());
					assertArrayEquals(file, photo.make(plan, cancel));
				}
			}
		}
		try (Photo photo = open("a.png", file(colored(
				ColorSpace.Named.LINEAR_SRGB, 32, 32),
				Bitmap.CompressFormat.PNG))) {
			assertTrue(photo.plan(Photo.Wish.WHOLE, GPU).copied());
			assertGreen(0x33, 0xcc, 0x33, photo.draw(photo.plan(new Photo.Wish(
					null, false, 16), GPU), null, 1, true, cancel)
					.getPixel(3, 3));
		}
	}

	private static byte[] ints(int... values) {
		ByteBuffer bytes = ByteBuffer.allocate(values.length * 4);
		bytes.asIntBuffer().put(values);
		return bytes.array();
	}

	private static byte[] chunkOf(byte[] png, String type) {
		int at = latin(png).indexOf(type) - 4;
		return Arrays.copyOfRange(png, at, at + 12 +
				ByteBuffer.wrap(png).getInt(at));
	}

	// Two by two pixels of depth bits, kind 0 with one channel, 2 with three.
	private static byte[] png(int depth, int kind, byte[] profile)
			throws IOException {
		int row = 1 + 2 * depth / 8 * (kind == 0 ? 1 : 3);
		ByteArrayOutputStream packed = new ByteArrayOutputStream();
		try (DeflaterOutputStream out = new DeflaterOutputStream(packed)) {
			out.write(new byte[2 * row]);
		}
		return join(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10},
				chunk("IHDR", new byte[]{0, 0, 0, 2, 0, 0, 0, 2,
						(byte) depth, (byte) kind, 0, 0, 0}), profile,
				chunk("IDAT", packed.toByteArray()),
				chunk("IEND", new byte[0]));
	}

	@Test
	public void aThinPictureIsAveragedAlongItsLength() throws Exception {
		Bitmap thin = Bitmap.createBitmap(1, 4000, Bitmap.Config.ARGB_8888);
		for (int y = 0; y < 4000; ++y) {
			thin.setPixel(0, y, y % 40 < 20 ? Color.WHITE : Color.BLACK);
		}
		try (Photo photo = open("a.png",
				file(thin, Bitmap.CompressFormat.PNG))) {
			Bitmap made = photo.draw(photo.plan(new Photo.Wish(null, false, 100),
					GPU), null, 1, true, cancel);
			assertEquals(127.5, Color.red(made.getPixel(0, 50)), 8);
		}
	}

	// The region decoder is a stub here and gives nothing but clear pixels:
	// what is seen came from the one decoding.
	@Test
	public void aPreviewIsDecodedInOneGo() throws Exception {
		Bitmap large = Bitmap.createBitmap(4000, 3000, Bitmap.Config.RGB_565);
		large.eraseColor(Color.GREEN);
		for (Bitmap.CompressFormat format : new Bitmap.CompressFormat[]{
				Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG}) {
			try (Photo photo = open("a", file(large, format))) {
				Bitmap made = photo.preview(photo.plan(new Photo.Wish(null,
						false, 1080), GPU), cancel);
				assertEquals(1080, made.getWidth());
				assertEquals(255, Color.green(made.getPixel(900, 700)), 2);
			}
		}
	}
}
