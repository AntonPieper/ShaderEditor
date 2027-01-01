package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.zip.ZipInputStream;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// The numbers of OpenEXR files: those the app writes, those of OpenEXR's own
// library (exr/library.zip, made by exr/make.py), and broken ones.
public class ExrFileTest {
	private static final int WIDTH = 21;
	private static final int HEIGHT = 37;
	// What a file may take that is refused: its names, a list or two.
	private static final long LITTLE = 128 << 10;

	@Test
	public void whatTheAppWritesComesBackBitForBit() throws Exception {
		int formats = 0;
		for (var format : Format.values()) {
			if (format.bits == 8) {
				continue;
			}
			++formats;
			for (int[] size : new int[][]{{1, 1}, {3, 5}, {7, 1}, {1, 9},
					{40, 33}}) {
				byte[] texels = texels(format, size[0], size[1]);
				var file = ExrFile.of(written(texels, size[0], size[1],
						format));
				assertEquals(size[0], file.width);
				assertEquals(size[1], file.height);
				byte[] back = bytes(file.texels());
				// Two numbers are written as red, green and no blue.
				if (format.channels == 2) {
					back = twoOf(back, format.bits / 8);
				} else {
					assertEquals(format, file.format);
				}
				assertArrayEquals(format.name(), texels, back);
			}
		}
		assertEquals(9, formats);
	}

	@Test
	public void filesOfTheLibraryAreReadInEachCompressionAndChannels()
			throws Exception {
		int read = 0;
		for (var one : library().entrySet()) {
			String name = one.getKey();
			if (name.startsWith("no-")) {
				continue;
			}
			++read;
			String[] parts = name.split("-");
			var file = ExrFile.of(one.getValue());
			assertEquals(name, WIDTH, file.width);
			assertEquals(name, HEIGHT, file.height);
			assertEquals(name, parts[1].equals("uint"), file.format.whole);
			assertEquals(name, parts[1].equals("half") ? 16 : 32,
					file.format.bits);
			int given = parts[2].length();
			int channels = given == 3 ? 4 : given;
			assertEquals(name, channels, file.format.channels);
			var in = file.texels();
			assertEquals(name, file.size(), in.remaining());
			// The lowest row first.
			for (int y = HEIGHT; y-- > 0; ) {
				for (int x = 0; x < WIDTH; ++x) {
					for (int c = 0; c < channels; ++c) {
						int whole = x / 4 + y * 3 + c * 100;
						float value = c < given ? whole * .25f : 1;
						assertEquals(name, switch (parts[1]) {
							case "uint" -> c < given ? whole : 1;
							case "half" -> ShaderState.half(
									Float.floatToRawIntBits(value)) & 0xffff;
							default -> Float.floatToRawIntBits(value);
						}, file.format.bits == 16 ? in.getShort() & 0xffff
								: in.getInt());
					}
				}
			}
		}
		assertEquals(4 * 3 * 5 + 2, read);
	}

	@Test
	public void whatIsNotReadSaysWhatTheFileHas() throws Exception {
		var said = new TreeMap<String, String>();
		for (var one : library().entrySet()) {
			if (one.getKey().startsWith("no-")) {
				said.put(one.getKey().substring(3), refusal(one.getValue()));
			}
		}
		String kind = "a.exr is an OpenEXR file of a kind that is not read " +
				"(%s); save it as one part in scan lines, with ZIP or no " +
				"compression";
		for (var one : List.of("B44", "B44A", "DWAA", "DWAB", "HTJ2K256",
				"HTJ2K32", "PIZ", "PXR24", "deep", "multi-part", "tiled")) {
			assertEquals(String.format(kind, one), said.remove(one));
		}
		// Newer than what the app has names for.
		assertEquals(String.format(kind, "compression 12"),
				said.remove("LJ2K"));
		assertEquals(String.format(kind, "compression 13"),
				said.remove("ZSTD"));
		for (var one : Map.of("mixed", "G float, R half",
				"layer", "sun.G half, sun.R half", "XY", "X half, Y half",
				"subsampled", "BY half, RY half, Y half (subsampled)")
				.entrySet()) {
			assertEquals("a.exr has the channels " + one.getValue() + "; " +
							"save it with R, RG, RGB, RGBA or a single one, " +
							"all of one type and of full size",
					said.remove(one.getKey()));
		}
		assertEquals(Map.of(), said);
	}

	@Test
	public void aCutFileIsRefusedAndTakesNoMemory() throws Exception {
		var random = new Random(3);
		var files = packed();
		for (int i = 0; i < 100; ++i) {
			byte[] file = files.get(i % files.size());
			int length = 4 + random.nextInt(file.length - 4);
			long before = taken();
			assertBroken("cut at " + length, Arrays.copyOf(file, length));
			assertTrue(taken() - before < LITTLE + 8L * file.length);
		}
	}

	// One bit of its blocks or of their places: the numbers are what they
	// were, or the file is refused.
	@Test
	public void aDamagedFileIsRefused() throws Exception {
		var random = new Random(4);
		var files = packed();
		int refused = 0;
		for (int i = 0; i < 100; ++i) {
			byte[] file = files.get(i % files.size()).clone();
			byte[] was = bytes(ExrFile.of(file).texels());
			int start = table(file);
			file[start + random.nextInt(file.length - start)] ^=
					(byte) (1 << random.nextInt(8));
			try {
				assertArrayEquals(was, bytes(ExrFile.of(file).texels()));
			} catch (ExrFile.Refused e) {
				++refused;
			}
		}
		assertTrue("refused " + refused, refused >= 95);
	}

	// Of any file, each byte of its head in turn: refused or read, never
	// another exception, and no more memory than the file can hold.
	@Test
	public void noByteOfTheHeadCrashes() throws Exception {
		long most = 0;
		for (var name : List.of("zip-half-RGBA", "none-uint-R",
				"rle-float-RG")) {
			byte[] file = library().get(name);
			for (int at = 4; at < 400; ++at) {
				for (int value : new int[]{0, 1, 0x7f, 0x80, 0xff}) {
					byte[] other = file.clone();
					other[at] = (byte) value;
					long before = taken();
					try {
						ExrFile.of(other).texels();
					} catch (ExrFile.Refused e) {
						most = Math.max(most, taken() - before);
					}
				}
			}
		}
		assertTrue("took " + most, most < LITTLE);
	}

	@Test
	public void aSmallFileCannotAskForMuch() throws Exception {
		byte[] file = library().get("zip-half-RGBA");
		int window = new String(file, java.nio.charset.StandardCharsets
				.ISO_8859_1).indexOf("dataWindow\0box2i\0") + 17 + 4;
		for (int[] size : new int[][]{{4096, HEIGHT}, {1 << 24, HEIGHT},
				{WIDTH, 1 << 24}, {1 << 24, 1 << 24},
				{Integer.MAX_VALUE, HEIGHT}, {0, HEIGHT}, {WIDTH, -5}}) {
			byte[] other = file.clone();
			ByteBuffer.wrap(other).order(ByteOrder.LITTLE_ENDIAN)
					.putInt(window + 8, size[0] - 1)
					.putInt(window + 12, size[1] - 1);
			long before = taken();
			refusal(other);
			assertTrue(size[0] + "x" + size[1], taken() - before < LITTLE);
		}
	}

	@Test
	public void theLimitIsOfBytes() throws Exception {
		// One row more than 64 MB, and only its head is there.
		byte[] file = library().get("none-float-RGBA");
		int window = new String(file, java.nio.charset.StandardCharsets
				.ISO_8859_1).indexOf("dataWindow\0box2i\0") + 17 + 4;
		ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
				.putInt(window + 8, 2047).putInt(window + 12, 2048);
		assertEquals("a.exr takes 65 MB as a texture, more than the limit " +
				"of 64 MB", refusal(file));
	}

	@Test
	public void theLargestIsReadInTime() throws Exception {
		byte[] texels = texels(Format.RGBA32F, 2048, 2048);
		byte[] file = written(texels, 2048, 2048, Format.RGBA32F);
		long before = taken();
		long start = System.nanoTime();
		var read = ExrFile.of(file).texels();
		System.out.println("exr 2048x2048 rgba32f, " + file.length / 1024 +
				" KB: " + (System.nanoTime() - start) / 1000000 + " ms, " +
				(taken() - before) / 1024 + " KB beside its texels");
		assertArrayEquals(texels, bytes(read));
	}

	// Where the places of its blocks start: the first says where they end.
	private static int table(byte[] file) {
		var in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
		for (int at = 0; ; ++at) {
			long beyond = in.getLong(at) - at;
			if (beyond == 8 * HEIGHT || beyond == 8 * ((HEIGHT + 15) / 16)) {
				return at;
			}
		}
	}

	// Files whose every block has a checksum.
	private static List<byte[]> packed() throws IOException {
		var files = new ArrayList<byte[]>();
		for (var one : library().entrySet()) {
			if (one.getKey().startsWith("zip")) {
				files.add(one.getValue());
			}
		}
		return files;
	}

	private static void assertBroken(String what, byte[] file) {
		assertEquals(what, "a.exr is not a whole OpenEXR file: it is cut " +
				"off or damaged", refusal(file));
	}

	private static String refusal(byte[] file) {
		return assertThrows(ExrFile.Refused.class,
				() -> ExrFile.of(file).texels()).said("a.exr").toString();
	}

	public static Map<String, byte[]> library() throws IOException {
		var files = new TreeMap<String, byte[]>();
		try (var zip = new ZipInputStream(ExrFileTest.class.getClassLoader()
				.getResourceAsStream("exr/library.zip"))) {
			for (java.util.zip.ZipEntry one;
					(one = zip.getNextEntry()) != null; ) {
				files.put(one.getName().replace(".exr", ""),
						zip.readAllBytes());
			}
		}
		return files;
	}

	static byte[] written(byte[] texels, int width, int height,
			Format format) throws IOException {
		var out = new ByteArrayOutputStream();
		Exr.write(out, texels, width, height, format);
		return out.toByteArray();
	}

	static byte[] texels(Format format, int width, int height) {
		var texels = new byte[width * height * format.channels *
				format.bits / 8];
		new Random(7).nextBytes(texels);
		return texels;
	}

	static byte[] bytes(ByteBuffer buffer) {
		var bytes = new byte[buffer.remaining()];
		buffer.duplicate().get(bytes);
		return bytes;
	}

	// Without the third number, 0, and the fourth, 1.
	private static byte[] twoOf(byte[] four, int bytes) {
		var two = new byte[four.length / 2];
		for (int i = 0; i < two.length; ++i) {
			int pixel = i / (2 * bytes);
			two[i] = four[pixel * 4 * bytes + i % (2 * bytes)];
		}
		return two;
	}

	// The bytes this thread has asked for on the heap so far.
	private static long taken() throws Exception {
		var bean = Class.forName("java.lang.management.ManagementFactory")
				.getMethod("getThreadMXBean").invoke(null);
		return (long) Class.forName("com.sun.management.ThreadMXBean")
				.getMethod("getThreadAllocatedBytes", long.class)
				.invoke(bean, Thread.currentThread().getId());
	}
}
