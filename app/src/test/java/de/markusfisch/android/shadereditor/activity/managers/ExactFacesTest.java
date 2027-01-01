package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import de.markusfisch.android.shadereditor.graphics.ProjectPicture;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;
import de.markusfisch.android.shadereditor.opengl.ExrFileTest;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The small pictures of OpenEXR files. In those of the library, pixel x, y
// from the top holds (x / 4 + y * 3 + 100 * channel), as floats a quarter.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ExactFacesTest {
	@Test
	public void theSheetShowsItClampedAndOpaque() throws Exception {
		for (String type : new String[]{"half", "float"}) {
			var large = large(ExrFileTest.library().get("zip-" + type +
					"-RGBA"));
			assertNotNull(large);
			assertEquals("OpenEXR", large.format());
			assertEquals(21, large.width());
			assertEquals(37, large.height());
			assertFalse(large.whole());
			// Green and blue are far above 1.
			assertEquals(Color.rgb(0, 255, 255), large.bitmap()
					.getPixel(0, 0));
			assertEquals(Color.rgb(64, 255, 255), large.bitmap()
					.getPixel(4, 0));
			assertEquals(Color.rgb(191, 255, 255), large.bitmap()
					.getPixel(0, 1));
			assertEquals(Color.WHITE, large.bitmap().getPixel(20, 36));
		}
	}

	@Test
	public void wholeNumbersShowTheirLowestBitsAndOneChannelRed()
			throws Exception {
		var large = large(ExrFileTest.library().get("rle-uint-RGB"));
		assertTrue(large.whole());
		assertEquals(Color.rgb(3 * 36 + 5, (3 * 36 + 105) & 255,
				(3 * 36 + 205) & 255), large.bitmap().getPixel(20, 36));
		var one = large(ExrFileTest.library().get("none-float-Z"));
		assertEquals(Color.rgb(64, 0, 0), one.bitmap().getPixel(4, 0));
	}

	@Test
	public void theMiddleOfAStripIsCut() throws Exception {
		byte[] file = ExrFileTest.library().get("zips-uint-R");
		var bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		assertNull(ProjectPicture.decode(Arrays.copyOf(file, 400), bounds));
		assertEquals(21, bounds.outWidth);
		for (int sample : new int[]{1, 2}) {
			Bitmap cut = ReflectionHelpers.callStaticMethod(ImageFaces.class,
					"decode", ClassParameter.from(byte[].class, file),
					ClassParameter.from(ImageDecode.Plan.class,
							new ImageDecode.Plan(0, 8, 21, 28, sample)),
					ClassParameter.from(BitmapFactory.Options.class, bounds));
			assertEquals(21 / sample, cut.getWidth());
			assertEquals(20 / sample, cut.getHeight());
			assertEquals(Color.rgb(8 * 3 + 2, 0, 0), cut.getPixel(8 / sample,
					0));
		}
	}

	@Test
	public void whatIsNotReadHasNoPicture() throws Exception {
		byte[] good = ExrFileTest.library().get("zip-half-RGB");
		assertNull(large(ExrFileTest.library().get("no-PIZ")));
		assertNull(large(Arrays.copyOf(good, good.length - 9)));
		assertNull(large(Arrays.copyOf(good, 40)));
	}

	@Test
	public void ofOneTooLargeToReadTheSheetSaysWhatItsHeadTells()
			throws Exception {
		byte[] head = Arrays.copyOf(ExrFileTest.library().get("zip-uint-R"),
				400);
		var large = large(new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				return new Failed(TOO_LARGE);
			}

			@Override
			public byte[] head(ProjectPath path, int count) {
				return head;
			}
		});
		assertNull(large.bitmap());
		assertEquals("OpenEXR", large.format());
		assertEquals(21, large.width());
		assertEquals(37, large.height());
		assertTrue(large.whole());
		// Of no picture nothing is said.
		assertNull(large(path -> new ProjectFiles.Failed(
				ProjectFiles.TOO_LARGE)));
	}

	// Each block before the size is of 64 KB at most, and there may be many.
	@Test
	public void aLargePhotoSaysItsSizeBehindLongPreviews() throws Exception {
		var made = new ByteArrayOutputStream();
		Bitmap.createBitmap(21, 37, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.JPEG, 90, made);
		byte[] photo = made.toByteArray();
		for (int blocks : new int[]{0, 1, 40}) {
			var file = new ByteArrayOutputStream();
			file.write(photo, 0, 2);
			for (int i = 0; i < blocks; ++i) {
				file.write(new byte[]{(byte) 0xff, (byte) 0xe2, (byte) 0xff,
						(byte) 0xff});
				file.write(new byte[0xfffd]);
			}
			file.write(photo, 2, photo.length - 2);
			var large = large(new ProjectFiles() {
				@Override
				public Read read(ProjectPath path) {
					return new Failed(TOO_LARGE);
				}

				@Override
				public byte[] head(ProjectPath path, int count) {
					return Arrays.copyOf(file.toByteArray(),
							Math.min(count, file.size()));
				}
			});
			assertEquals(blocks + " blocks", "JPEG 21 x 37", large == null
					? null
					: large.format() + " " + large.width() + " x " +
							large.height());
		}
	}

	private static ImageFaces.Large large(byte[] file) {
		return large(path -> new ProjectFiles.Content(file, "1"));
	}

	private static ImageFaces.Large large(ProjectFiles files) {
		return ReflectionHelpers.callStaticMethod(ImageFaces.class, "large",
				ClassParameter.from(ProjectFiles.class, files),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("a.exr")),
				ClassParameter.from(int.class, 1000),
				ClassParameter.from(long.class, 1000000L),
				ClassParameter.from(ImageReader.Cancel.class,
						new ImageReader.Cancel()));
	}
}
