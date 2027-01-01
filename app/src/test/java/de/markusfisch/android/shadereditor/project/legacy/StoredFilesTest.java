package de.markusfisch.android.shadereditor.project.legacy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.database.DataRecords.TextureInfo;

import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;
import de.markusfisch.android.shadereditor.project.legacy.StoredFiles.Problem;
import de.markusfisch.android.shadereditor.project.legacy.StoredFiles.Stored;

public class StoredFilesTest {
	@Test
	public void imageWithinTheLimitPasses() {
		assertNull(StoredFiles.check("noise", 4096, 4096, false,
				ProjectLimits.DEFAULT.imagePixels()));
		assertNull(StoredFiles.check("sky", 64, 96, true, 64 * 96));
	}

	@Test
	public void oversizedAtlasFailsBeforeItIsDecoded() {
		Said reason = StoredFiles.check("sky", 8192, 12288, true,
				ProjectLimits.DEFAULT.imagePixels());
		assertReason(reason, "sky", "16777216");
	}

	@Test
	public void oversizedImageNamesTheLimitWithoutOverflow() {
		assertReason(StoredFiles.check("noise", Integer.MAX_VALUE,
				Integer.MAX_VALUE, false, Integer.MAX_VALUE), "noise",
				String.valueOf(Integer.MAX_VALUE));
		// The largest atlas of 2 x 3 square faces that an int can size.
		int side = Integer.MAX_VALUE / 3;
		assertReason(StoredFiles.check("sky", 2 * side, 3 * side, true,
				Integer.MAX_VALUE), "sky",
				String.valueOf(Integer.MAX_VALUE));
	}

	@Test
	public void zeroAndNegativeLimitsAdmitNothing() {
		assertReason(StoredFiles.check("noise", 1, 1, false, 0), "noise",
				"limit of 0 ");
		assertReason(StoredFiles.check("noise", 1, 1, false, -5), "noise",
				"limit of 0 ");
	}

	@Test
	public void imagesWithoutPixelsOrFacesFail() {
		assertReason(StoredFiles.check("noise", 0, 4, false, 100), "noise",
				"no pixels");
		assertReason(StoredFiles.check("noise", -1, -1, false, 100),
				"noise", "no pixels");
		assertReason(StoredFiles.check("sky", 1, 1, true, 100), "sky",
				"cubemap");
	}

	@Test
	public void everyProblemHasAReasonNamingTheTexture() {
		for (Problem problem : Problem.values()) {
			String reason = StoredFiles.reason(problem, "noise").english();
			assertTrue(reason, reason.contains("\"noise\""));
		}
		assertTrue(StoredFiles.reason(Problem.NO_MEMORY, "noise").english()
				.contains("memory"));
	}

	@Test
	public void libraryKeepsTheRowTheOldRendererRead() {
		Map<String, Stored> library = StoredFiles.library(
				List.of(info(7, "noise", 8, 8), info(3, "noise", 4, 4),
						info(5, "seed", 8, 8)),
				List.of(info(9, "sky", 64, 96), info(4, "seed", 2, 3)));
		assertEquals(new Stored(3L, "noise", 4, 4, false),
				library.get("noise"));
		assertEquals(new Stored(9L, "sky", 64, 96, true), library.get("sky"));
		assertEquals(new Stored(4L, "seed", 2, 3, true),
				library.get("seed"));
		assertEquals(new LibraryTexture(true, 64, 96),
				library.get("sky").texture());
	}

	@Test
	public void imageReplacedAfterConversionFails() {
		// The preset shader was generated for an 8x4 seed; the row read
		// later holds a 4x4 image.
		Stored seed = new Stored(5L, "seed", 8, 4, false);
		assertReason(StoredFiles.changed(seed, 4, 4), "\"seed\"", "8x4",
				"4x4", "open the shader again");
		assertNull(StoredFiles.changed(seed, 8, 4));
		assertNull(StoredFiles.changed(new Stored(null, "seed", 8, 4,
				false), 8, 4));
	}

	// Android gives no image the size -1x-1.
	@Test
	public void whatIsNoImageHasNotChangedItsSize() {
		Stored seed = new Stored(7L, "seed", 8, 4, false);
		for (int none : new int[]{-1, 0}) {
			assertEquals(StoredFiles.reason(Problem.UNREADABLE, "seed")
					.english(), StoredFiles.changed(seed, none, none)
					.english());
		}
	}

	@Test
	public void removedTextureSaysToOpenTheShaderAgain() {
		assertTrue(StoredFiles.reason(Problem.REMOVED, "seed").english()
				.contains("open the shader again"));
	}

	@Test
	public void storedPngOfTheUsedSizeIsServedWithoutDecoding() {
		// A 2048x2048 photo: its header says so, and nothing has to be
		// decoded to serve the bytes as they are stored.
		Stored photo = new Stored(7L, "photo", 2048, 2048, false);
		assertTrue(StoredFiles.png(photo, png(2048, 2048)));
		// Replaced by another size, it goes the way that says so.
		assertFalse(StoredFiles.png(photo, png(2048, 1024)));
		assertFalse(StoredFiles.png(new Stored(7L, "photo", 1024, 2048,
				false), png(2048, 2048)));
		// Not a PNG, or no header: decoded as before.
		byte[] jpeg = png(2048, 2048);
		jpeg[0] = (byte) 0xff;
		assertFalse(StoredFiles.png(photo, jpeg));
		byte[] noHeader = png(2048, 2048);
		noHeader[12] = 'i';
		assertFalse(StoredFiles.png(photo, noHeader));
		assertFalse(StoredFiles.png(photo, java.util.Arrays.copyOf(
				png(2048, 2048), 23)));
	}

	// The signature and the IHDR chunk of a PNG of this size.
	private static byte[] png(int width, int height) {
		java.nio.ByteBuffer png = java.nio.ByteBuffer.allocate(33);
		png.put(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a,
				'\n'});
		png.putInt(13).put("IHDR".getBytes(StandardCharsets.US_ASCII));
		png.putInt(width).putInt(height).put(new byte[]{8, 6, 0, 0, 0});
		return png.array();
	}

	private static TextureInfo info(long id, String name, int width,
			int height) {
		return new TextureInfo(id, name, width, height, null);
	}

	private static void assertReason(Said reason, String... parts) {
		assertNotNull(reason);
		for (String part : parts) {
			assertTrue(reason.english(), reason.english().contains(part));
		}
	}
}
