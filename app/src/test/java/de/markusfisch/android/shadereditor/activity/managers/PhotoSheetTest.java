package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AutoCompleteTextView;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.DialogFragment;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.textfield.TextInputLayout;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboCursor;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.fragment.PhotoModel;
import de.markusfisch.android.shadereditor.fragment.PhotoSheet;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.PhotoFrameView;

// A photo of the phone, from the button of Add to shader to the lines in the
// shader, as Android hands it over.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
public class PhotoSheetTest extends DrawerOnScreen {
	private static final String SHADER = "void main() {\n}\n";
	private static final int TEXTURES = 2;
	private static final int CUBES = 3;

	private final androidx.core.util.Supplier<int[]> asked = PhotoModel.limits;
	private ShadowActivity.IntentForResult request;
	private ActivityController<AddUniformActivity> page;

	@After
	public void askTheGpuAgain() {
		PhotoModel.limits = asked;
	}

	@Test
	public void oneTapAddsTheWholePhoto() throws Exception {
		byte[] photo = photo(400, 300, Bitmap.CompressFormat.JPEG);
		open(SHADER, 4096);
		pick(TEXTURES, "Coast.jpg", photo);
		shows(R.id.photo_info, "400 × 300 · JPG");
		shows(R.id.photo_name, "coast");
		shows(R.id.photo_size, "400 × 300");
		assertEquals(View.GONE, find(R.id.photo_kind).getVisibility());
		assertEquals(View.GONE, find(R.id.photo_note).getVisibility());
		draw("whole");
		add();
		assertEquals("#pragma se input \"textures/Coast.jpg\"\n" +
				"uniform sampler2D coast;\n" + SHADER, text());
		assertTrue(said().contains("Added in line 1: sampler2D coast"));
		Bitmap written = BitmapFactory.decodeFile(
				new File(library, "textures/Coast.jpg").getPath());
		assertEquals(400, written.getWidth());
		assertNothingCached();
	}

	@Test
	public void exactNumbersComeInWithoutACropOrASize() throws Exception {
		byte[] file = de.markusfisch.android.shadereditor.opengl.ExrFileTest
				.library().get("zip-uint-R");
		open(SHADER, 4096);
		pick(TEXTURES, "ids.exr", file);
		shows(R.id.photo_info, "21 × 37 · OpenEXR");
		shows(R.id.photo_name, "ids");
		for (int id : new int[]{R.id.photo_crop, R.id.photo_kind,
				R.id.photo_size_layout, R.id.photo_note}) {
			assertEquals(View.GONE, find(id).getVisibility());
		}
		draw("exact");
		addExact();
		assertEquals("#pragma se input \"textures/ids.exr\"\n" +
				"uniform highp usampler2D ids;\n" + SHADER, text());
		org.junit.Assert.assertArrayEquals(file, java.nio.file.Files
				.readAllBytes(new File(library, "textures/ids.exr").toPath()));
		assertNothingCached();
	}

	// Android cannot choose such a file among the pictures.
	@Test
	public void theChooserOpensAllFilesForOpenExrButNotForACubemap()
			throws Exception {
		open(SHADER, 4096);
		page = screens.build(AddUniformActivity.class, request.intent)
				.setup();
		for (boolean around : new boolean[]{false, true}) {
			page.get().startPickPhoto(around);
			Intent chooser = Shadows.shadowOf(page.get())
					.getNextStartedActivityForResult().intent;
			assertEquals("image/*", chooser.<Intent>getParcelableExtra(
					Intent.EXTRA_INTENT).getType());
			var more = chooser.getParcelableArrayExtra(
					Intent.EXTRA_INITIAL_INTENTS);
			if (around) {
				assertNull(more);
				continue;
			}
			assertEquals(1, more.length);
			var exact = (android.content.pm.LabeledIntent) more[0];
			assertEquals(Intent.ACTION_OPEN_DOCUMENT, exact.getAction());
			assertEquals("*/*", exact.getType());
			assertEquals("OpenEXR", screen.getString(
					exact.getLabelResource()));
			// None here that could be named: the chooser looks itself.
			assertNull(exact.getComponent());
		}
	}

	// Else the chooser of Android 6 leaves the entry out.
	@Test
	public void theEntryForOpenExrNamesTheAppThatOpensIt() throws Exception {
		open(SHADER, 4096);
		page = screens.build(AddUniformActivity.class, request.intent)
				.setup();
		var files = new android.content.ComponentName("files", "files.Open");
		var packages = Shadows.shadowOf(page.get().getPackageManager());
		packages.addActivityIfNotPresent(files);
		var filter = new android.content.IntentFilter(
				Intent.ACTION_OPEN_DOCUMENT);
		filter.addCategory(Intent.CATEGORY_DEFAULT);
		filter.addCategory(Intent.CATEGORY_OPENABLE);
		filter.addDataType("*/*");
		packages.addIntentFilterForActivity(files, filter);
		page.get().startPickPhoto(false);
		var exact = (Intent) Shadows.shadowOf(page.get())
				.getNextStartedActivityForResult().intent
				.getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS)[0];
		assertEquals(files, exact.getComponent());
		assertEquals("*/*", exact.getType());
	}

	// Without highp GLSL may round what it reads.
	@Test
	public void floatsAreDeclaredHighp() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "lut.exr", exact("zip-float-R"));
		addExact();
		assertEquals("#pragma se input \"textures/lut.exr\"\n" +
				"uniform highp sampler2D lut;\n" + SHADER, text());
	}

	@Test
	public void inPlaceOfAPngTheLineFitsTheExactFile() throws Exception {
		assertInPlace("", "zip-uint-R", "", "usampler2D");
		assertInPlace(" filter=linear", "zip-uint-R", "", "usampler2D");
	}

	@Test
	public void inPlaceOfASoftPngTheFilterGoes() throws Exception {
		assertInPlace(" filter=linear", "zip-float-R", "", "sampler2D");
		assertInPlace(" mipmap=linear", "zip-float-R", "", "sampler2D");
	}

	@Test
	public void inPlaceOfAPngItsEdgesStay() throws Exception {
		assertInPlace(" wrap=repeat", "zip-half-R", " wrap=repeat",
				"sampler2D");
	}

	@Test
	public void inPlaceOfAPngHalfFloatsAreReadSoftWhereChosen()
			throws Exception {
		start("");
		pick(0, "lut.exr", exact("zip-half-R"));
		find(R.id.photo_sampling).performClick();
		View sampling = child("sampling");
		for (int id : new int[]{R.id.sampling_mag, R.id.sampling_min}) {
			((AutoCompleteTextView) sampling.findViewById(id))
					.getOnItemClickListener().onItemClick(null, null, 0, 0);
		}
		sampling.findViewById(R.id.sampling_done).performClick();
		idle();
		addExact();
		assertTrue(text(), text().startsWith("#pragma se input " +
				"\"textures/lut.exr\" filter=linear\n" +
				"uniform highp sampler2D "));
	}

	private void start(String options) throws Exception {
		open("#pragma se input \"a.png\"" + options +
				"\nuniform sampler2D mine;\n" + SHADER, 4096);
		replace("mine");
	}

	private void assertInPlace(String was, String file, String options,
			String type) throws Exception {
		start(was);
		pick(0, "lut.exr", exact(file));
		addExact();
		assertTrue(was + " " + file + ": " + text(), text().matches(
				"(?s)#pragma se input \"textures/lut\\.exr\"" + options +
						"\nuniform highp " + type + " \\w+;\n.*"));
	}

	@Test
	public void whatCannotBeReadCannotBeAdded() throws Exception {
		byte[] good = exact("zip-half-RGBA");
		open(SHADER, 4096);
		pick(TEXTURES, "lut.exr", java.util.Arrays.copyOf(good,
				good.length - 9));
		shows(R.id.photo_note, "lut is not a whole OpenEXR file: it is " +
				"cut off or damaged");
		assertFalse(find(R.id.photo_add).isEnabled());
	}

	@Test
	public void exactNumbersLargerThanTheGpuTakesAreNotAdded()
			throws Exception {
		open(SHADER, 16);
		pick(TEXTURES, "lut.exr", exact("zip-half-RGBA"));
		shows(R.id.photo_note, "lut is 21x37, larger than 16, the largest " +
				"texture this device supports");
		assertFalse(find(R.id.photo_add).isEnabled());
	}

	private static byte[] exact(String name) throws IOException {
		return de.markusfisch.android.shadereditor.opengl.ExrFileTest
				.library().get(name);
	}

	// Once its numbers were read.
	private void addExact() {
		Screens.until("read", () -> find(R.id.photo_add).isEnabled());
		add();
	}

	@Test
	public void aNameThatSaysNothingIsPhotoAndNumbered() throws Exception {
		open("uniform float photo;\n" + SHADER, 4096);
		pick(TEXTURES, "IMG_20261231_141500.jpg",
				photo(40, 30, Bitmap.CompressFormat.JPEG));
		shows(R.id.photo_name, "photo2");
	}

	@Test
	public void aNameThatCannotBeIsSaidAtTheField() throws Exception {
		open("uniform float used;\n" + SHADER, 4096);
		pick(TEXTURES, "a.png", photo(40, 30, Bitmap.CompressFormat.PNG));
		TextInputLayout field = (TextInputLayout) find(R.id.photo_name_layout);
		for (String wrong : new String[]{"", "2x", "a b", "vec3", "gl_x",
				"a__b", "time", "used"}) {
			type(wrong);
			assertTrue(wrong, field.getError() != null);
			assertFalse(wrong, find(R.id.photo_add).isEnabled());
		}
		type("rock");
		assertNull(field.getError());
		add();
		assertTrue(text(), text().contains("uniform sampler2D rock;"));
	}

	@Test
	public void whatIsTooLargeSaysBothSizesAndShrinks() throws Exception {
		open(SHADER, 200);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		shows(R.id.photo_info, "400 × 300 · PNG");
		shows(R.id.photo_size, "200 × 150");
		shows(R.id.photo_note, "400 × 300 is more than this phone takes. " +
				"It goes in smaller.");
		shows(R.id.photo_add, "Shrink and add");
		draw("large");
		add();
		assertEquals(200, BitmapFactory.decodeFile(new File(library,
				"textures/a.png").getPath()).getWidth());
	}

	// No size is named before the GPU's own is known.
	@Test
	public void theSizeWaitsForTheGpu() throws Exception {
		open(SHADER, 200);
		CountDownLatch known = new CountDownLatch(1);
		PhotoModel.limits = () -> {
			await(known);
			return new int[]{200, 200};
		};
		choose(TEXTURES, "a.png", () -> new ByteArrayInputStream(
				photo(400, 300, Bitmap.CompressFormat.PNG)));
		shows(R.id.photo_info, "Loading the picture…");
		assertFalse(find(R.id.photo_choices).isShown());
		assertFalse(find(R.id.photo_add).isShown());
		known.countDown();
		shows(R.id.photo_size, "200 × 150");
	}

	@Test
	public void aSmallerSizeKeepsTheShape() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(1200, 900, Bitmap.CompressFormat.PNG));
		AutoCompleteTextView size =
				(AutoCompleteTextView) find(R.id.photo_size);
		assertEquals("1200 × 900 · Full size", size.getAdapter().getItem(0));
		assertEquals("1024 × 768", size.getAdapter().getItem(1));
		assertEquals("512 × 384", size.getAdapter().getItem(2));
		size.getOnItemClickListener().onItemClick(null, null, 2, 2);
		shows(R.id.photo_size, "512 × 384");
		add();
		assertEquals(384, BitmapFactory.decodeFile(new File(library,
				"textures/a.png").getPath()).getHeight());
	}

	@Test
	public void aWebpSaysItBecomesAPng() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.webp", photo(40, 30, Bitmap.CompressFormat.WEBP));
		shows(R.id.photo_info, "40 × 30 · WebP, becomes PNG");
		add();
		assertTrue(new File(library, "textures/a.png").isFile());
	}

	@Test
	public void aPanoramaGoesAllAround() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "meadow.png",
				photo(512, 256, Bitmap.CompressFormat.PNG));
		assertEquals(View.VISIBLE, find(R.id.photo_kind).getVisibility());
		draw("panorama");
		find(R.id.photo_around).performClick();
		shows(R.id.photo_size, "Cube map, 6 × 128 × 128");
		assertEquals(View.GONE, find(R.id.photo_crop).getVisibility());
		draw("around");
		add();
		assertTrue(text(), text().contains("uniform samplerCube meadow;"));
		assertTrue(said().contains("samplerCube meadow"));
		assertEquals(768, BitmapFactory.decodeFile(new File(library,
				"textures/meadow.png").getPath()).getWidth());
	}

	@Test
	public void whatIsNoPanoramaIsNotStretched() throws Exception {
		open(SHADER, 4096);
		choose(CUBES, "a.png", () -> new ByteArrayInputStream(
				photo(403, 301, Bitmap.CompressFormat.PNG)));
		androidx.appcompat.app.AlertDialog question = question();
		assertTrue(question.<TextView>findViewById(android.R.id.message)
				.getText().toString().contains("403 × 301"));
		assertFalse(sheet().requireDialog().isShowing() && sheet()
				.requireDialog().getWindow().getDecorView().isShown());
		question.getButton(Dialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertNull(sheet());
		assertNothingCached();
	}

	@Test
	public void whatIsNoPanoramaIsCutToOne() throws Exception {
		open(SHADER, 4096);
		choose(CUBES, "a.png", () -> new ByteArrayInputStream(
				photo(403, 301, Bitmap.CompressFormat.PNG)));
		androidx.appcompat.app.AlertDialog question = question();
		assertTrue(question.<TextView>findViewById(android.R.id.message)
				.getText().toString().contains("403 × 301"));
		assertFalse(sheet().requireDialog().isShowing() && sheet()
				.requireDialog().getWindow().getDecorView().isShown());
		question.getButton(Dialog.BUTTON_POSITIVE).performClick();
		View crop = cropPage();
		drawView("crop", crop);
		crop.findViewById(R.id.crop_done).performClick();
		shows(R.id.photo_size, "Cube map, 6 × 100 × 100");
		add();
		assertTrue(text(), text().contains("uniform samplerCube a;"));
	}

	// Whatever ends the crop page of a panorama, something is there again.
	@Test
	public void afterTheCropPageOfAPanoramaTheQuestionComesAgain()
			throws Exception {
		open(SHADER, 4096);
		choose(CUBES, "a.png", () -> new ByteArrayInputStream(
				photo(403, 301, Bitmap.CompressFormat.PNG)));
		question().getButton(Dialog.BUTTON_POSITIVE).performClick();
		cropPage().findViewById(R.id.crop_cancel).performClick();
		idle();
		question().getButton(Dialog.BUTTON_POSITIVE).performClick();
		cropPage();
		((DialogFragment) sheet().getChildFragmentManager()
				.findFragmentByTag("crop")).requireDialog().cancel();
		idle();
		question().getButton(Dialog.BUTTON_POSITIVE).performClick();
		View crop = cropPage();
		crop.findViewById(R.id.crop_square).performClick();
		crop.findViewById(R.id.crop_done).performClick();
		idle();
		assertTrue(question().<TextView>findViewById(android.R.id.message)
				.getText().toString().contains("301 × 301"));
		question().getButton(Dialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertNull(sheet());
		assertNothingCached();
	}

	@Test
	@Config(qualifiers = "en-rUS-w640dp-h360dp-land-xhdpi")
	public void lyingThePictureIsWholeAboveTheButtons() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(400, 400, Bitmap.CompressFormat.PNG));
		ImageView picture = (ImageView) find(R.id.photo_picture);
		Screens.until("the picture", () -> picture.getDrawable() != null);
		draw("lying");
		View scroll = picture;
		while (!(scroll instanceof NestedScrollView)) {
			scroll = (View) scroll.getParent();
		}
		Rect at = new Rect(0, 0, picture.getWidth(), picture.getHeight());
		((ViewGroup) scroll).offsetDescendantRectToMyCoords(picture, at);
		assertTrue(at + " of " + scroll.getHeight(),
				at.bottom <= scroll.getHeight());
		assertTrue(at.toString(), at.height() > 100);
		assertEquals(at.width(), at.height(), 1);
	}

	// The part of a screen that lies stays that when the phone stands, in
	// the crop page and in one opened later.
	@Test
	@Config(qualifiers = "en-rUS-w891dp-h411dp-land-xhdpi")
	public void afterATurnTheFrameIsWhatIsWritten() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		find(R.id.photo_crop).performClick();
		View crop = cropPage();
		crop.findViewById(R.id.crop_screen).performClick();
		idle();
		RectF lying = frame(crop).cut();
		assertEquals(1, lying.width(), .01f);
		assertTrue(lying.height() < .8f);
		RuntimeEnvironment.setQualifiers("w411dp-h891dp-port");
		page.recreate();
		View standing = cropPage();
		assertInFrame(standing, lying.left, lying.top, lying.right,
				lying.bottom);
		drawView("turned-phone", standing);
		assertWritten(standing);
		find(R.id.photo_crop).performClick();
		View again = cropPage();
		assertInFrame(again, lying.left, lying.top, lying.right,
				lying.bottom);
		again.findViewById(R.id.rotate_clockwise).performClick();
		assertWritten(again);
		find(R.id.photo_crop).performClick();
		View zoomed = cropPage();
		zoomed.findViewById(R.id.crop_square).performClick();
		Matrix matrix = new Matrix(frame(zoomed).getImageMatrix());
		matrix.postScale(3, 3, frame(zoomed).getWidth() * .3f,
				frame(zoomed).getHeight() * .6f);
		frame(zoomed).setImageMatrix(matrix);
		assertTrue(frame(zoomed).cut().width() < .5f);
		assertWritten(zoomed);
	}

	// Of this photo the preview's sides are no exact share.
	@Test
	public void afterATurnTwoToOneIsExact() throws Exception {
		assertEquals("2080 × 1040", turnedInTheCropPage(R.id.crop_panorama));
	}

	@Test
	public void afterATurnTheWholePhotoIsWhole() throws Exception {
		assertEquals("4624 × 1040", turnedInTheCropPage(R.id.crop_original));
	}

	// The size of a wide photo, once the phone was turned over that shape.
	private String turnedInTheCropPage(int shape) throws Exception {
		open(SHADER, 8192);
		pick(TEXTURES, "a.png", photo(4624, 1040, Bitmap.CompressFormat.PNG));
		find(R.id.photo_crop).performClick();
		cropPage().findViewById(shape).performClick();
		idle();
		RuntimeEnvironment.setQualifiers("w891dp-h411dp-land");
		page.recreate();
		cropPage().findViewById(R.id.crop_done).performClick();
		idle();
		return ((TextView) find(R.id.photo_size)).getText().toString();
	}

	// Done writes the frame of crop, to the pixel, and none beyond the
	// photo, which is 300 wide and 400 high once it is turned.
	private void assertWritten(View crop) {
		RectF cut = frame(crop).cut();
		assertTrue(cut.toString(), cut.left > -.01f && cut.top > -.01f &&
				cut.right < 1.01f && cut.bottom < 1.01f);
		crop.findViewById(R.id.crop_done).performClick();
		idle();
		Rect taken = ReflectionHelpers.callInstanceMethod(sheet(), "taken");
		boolean turned = ReflectionHelpers.<Integer>getField(sheet(),
				"turn") % 180 != 0;
		int width = turned ? 300 : 400;
		int height = turned ? 400 : 300;
		assertEquals(cut.left * width, taken.left, 1.01);
		assertEquals(cut.top * height, taken.top, 1.01);
		assertEquals(cut.right * width, taken.right, 1.01);
		assertEquals(cut.bottom * height, taken.bottom, 1.01);
	}

	@Test
	public void aSquareIsCutAndReadAsChosen() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		find(R.id.photo_crop).performClick();
		View crop = cropPage();
		assertInFrame(crop, 0, 0, 1, 1);
		crop.findViewById(R.id.crop_square).performClick();
		assertInFrame(crop, .125f, 0, .875f, 1);
		drawView("square", crop);
		crop.findViewById(R.id.crop_done).performClick();
		shows(R.id.photo_size, "300 × 300");
		shows(R.id.photo_cropped, "Square");
		draw("cut");
		find(R.id.photo_crop).performClick();
		View again = child("crop");
		assertInFrame(again, .125f, 0, .875f, 1);
		again.findViewById(R.id.crop_cancel).performClick();
		idle();
		find(R.id.photo_sampling).performClick();
		View sampling = child("sampling");
		drawView("sampling", sampling);
		((AutoCompleteTextView) sampling.findViewById(R.id.sampling_across))
				.getOnItemClickListener().onItemClick(null, null, 1, 1);
		sampling.findViewById(R.id.sampling_done).performClick();
		idle();
		add();
		assertTrue(text(), text().contains(
				"\"textures/a.png\" wrap=repeat,clamp\n"));
	}

	@Test
	public void itIsTurnedAndCut() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		find(R.id.photo_crop).performClick();
		View crop = cropPage();
		crop.findViewById(R.id.rotate_clockwise).performClick();
		drawView("turned", crop);
		page.recreate();
		View again = child("crop");
		assertInFrame(again, 0, 0, 1, 1);
		again.findViewById(R.id.crop_done).performClick();
		shows(R.id.photo_size, "300 × 400");
		shows(R.id.photo_cropped, "Whole picture");
		find(R.id.photo_crop).performClick();
		View third = child("crop");
		third.findViewById(R.id.crop_panorama).performClick();
		third.findViewById(R.id.crop_done).performClick();
		shows(R.id.photo_size, "300 × 150");
		add();
		Bitmap made = BitmapFactory.decodeFile(
				new File(library, "textures/a.png").getPath());
		assertEquals(300, made.getWidth());
		assertEquals(150, made.getHeight());
	}

	@Test
	public void aTurnOfThePhoneKeepsWhatWasChosen() throws Exception {
		open(SHADER, 4096);
		int[] reads = {0};
		byte[] photo = photo(512, 256, Bitmap.CompressFormat.PNG);
		choose(TEXTURES, "a.png", () -> {
			++reads[0];
			return new ByteArrayInputStream(photo);
		});
		shows(R.id.photo_size, "512 × 256");
		find(R.id.photo_around).performClick();
		type("sky");
		page.recreate();
		shows(R.id.photo_name, "sky");
		shows(R.id.photo_size, "Cube map, 6 × 128 × 128");
		assertEquals(1, reads[0]);
		add();
		assertTrue(text(), text().contains("uniform samplerCube sky;"));
	}

	@Test
	public void cancelledItLeavesNothing() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(40, 30, Bitmap.CompressFormat.PNG));
		find(R.id.photo_cancel).performClick();
		idle();
		assertNull(sheet());
		assertFalse(page.get().isFinishing());
		assertFalse(new File(library, "textures").exists());
		assertNothingCached();
	}

	// A photo of a cloud that comes slowly.
	@Test
	public void cancelledWhileItLoadsItLeavesNothing() throws Exception {
		open(SHADER, 4096);
		CountDownLatch comes = new CountDownLatch(1);
		CountDownLatch asked = new CountDownLatch(1);
		byte[] photo = photo(40, 30, Bitmap.CompressFormat.PNG);
		choose(TEXTURES, "a.png", () -> new ByteArrayInputStream(photo) {
			@Override
			public int read(byte[] into, int at, int count) {
				asked.countDown();
				await(comes);
				return super.read(into, at, count);
			}
		});
		Screens.until("the cloud", asked);
		shows(R.id.photo_info, "Loading the picture…");
		assertTrue(find(R.id.photo_progress).isShown());
		draw("loading");
		find(R.id.photo_cancel).performClick();
		idle();
		assertNull(sheet());
		comes.countDown();
		assertNothingCached();
	}

	@Test
	public void whatIsNoPictureSaysSo() throws Exception {
		open(SHADER, 4096);
		choose(TEXTURES, "a.jpg", () -> new ByteArrayInputStream(
				new byte[]{1, 2, 3}));
		Screens.until("why", () -> ((TextView) find(R.id.photo_info))
				.getText().toString().startsWith("Cannot decode a"));
		assertFalse(find(R.id.photo_add).isShown());
		assertNothingCached();
	}

	@Test
	public void whatCannotBeWrittenSaysSoAndCanBeTriedAgain()
			throws Exception {
		open(SHADER, 4096);
		file("textures", "a file", 0);
		pick(TEXTURES, "a.png", photo(40, 30, Bitmap.CompressFormat.PNG));
		find(R.id.photo_add).performClick();
		Screens.until("why", () -> find(R.id.photo_note).isShown());
		assertEquals("a cannot be created: it is not a folder",
				((TextView) find(R.id.photo_note)).getText().toString());
		assertTrue(find(R.id.photo_note).isShown());
		assertTrue(find(R.id.photo_add).isEnabled());
		assertTrue(new File(library, "textures").delete());
		add();
		assertTrue(text(), text().contains("textures/a.png"));
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 2f)
	public void largeText() throws Exception {
		open(SHADER, 200);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		shows(R.id.photo_size, "200 × 150");
		draw("text2");
		TextView add = (TextView) find(R.id.photo_add);
		int room = add.getWidth() - add.getCompoundPaddingLeft() -
				add.getCompoundPaddingRight();
		for (int i = 0; i < add.getLineCount(); ++i) {
			assertTrue(add.getLayout().getLineWidth(i) <= room);
		}
		assertTrue(add.getLayout().getHeight() <= add.getHeight());
		find(R.id.photo_crop).performClick();
		View crop = cropPage();
		drawView("text2-crop", crop);
		assertInFrame(crop, 0, 0, 1, 1);
	}

	@Test
	@Config(qualifiers = "en-rUS-w891dp-h411dp-land-xhdpi")
	public void sideways() throws Exception {
		open(SHADER, 4096);
		pick(TEXTURES, "a.png", photo(400, 300, Bitmap.CompressFormat.PNG));
		shows(R.id.photo_size, "400 × 300");
		draw("land");
	}

	// The sampler that had the name of its picture takes that of the new one.
	@Test
	public void inPlaceOfAnotherTheMessageNamesTheSamplerThereIsNow()
			throws Exception {
		open("#pragma se input \"textures/old.png\"\n// the coast\n" +
				"uniform sampler2D old;\nvoid main() {\n" +
				"\tgl_FragColor = texture2D(old, vec2(.5));\n}\n", 4096);
		replace("old");
		pick(0, "Coast.png", photo(40, 30, Bitmap.CompressFormat.PNG));
		assertEquals(View.GONE, find(R.id.photo_name_layout).getVisibility());
		add();
		assertTrue(text(), text().startsWith("#pragma se input " +
				"\"textures/Coast.png\"\n// the coast\n" +
				"uniform sampler2D coast;\n"));
		assertTrue(said(), said().contains(
				"Added in line 1: sampler2D coast"));
	}

	@Test
	public void inPlaceOfAnotherItIsReadAsChosen() throws Exception {
		open("#pragma se input \"textures/old.png\" filter=nearest // mine\n" +
				"uniform sampler2D mine;\n" + SHADER, 4096);
		replace("mine");
		pick(0, "Coast.png", photo(40, 30, Bitmap.CompressFormat.PNG));
		find(R.id.photo_sampling).performClick();
		View sampling = child("sampling");
		AutoCompleteTextView near = sampling.findViewById(R.id.sampling_mag);
		assertEquals(near.getAdapter().getItem(1),
				near.getText().toString());
		((AutoCompleteTextView) sampling.findViewById(R.id.sampling_across))
				.getOnItemClickListener().onItemClick(null, null, 1, 1);
		sampling.findViewById(R.id.sampling_done).performClick();
		idle();
		page.recreate();
		Screens.until("the photo", () -> sheet().getView() != null &&
				find(R.id.photo_choices).isShown());
		add();
		assertTrue(text(), text().startsWith("#pragma se input " +
				"\"textures/Coast.png\" filter=nearest wrap=repeat,clamp " +
				"// mine\nuniform sampler2D mine;\n"));
	}

	// The release has no folder: the button and the crop page of before.
	@Test
	public void aShaderOfTheDatabaseKeepsItsWay() {
		start();
		request = null;
		page = screens.build(AddUniformActivity.class, new Intent()).setup();
		idle();
		page.get().<ViewPager2>findViewById(R.id.pager)
				.setCurrentItem(1, false);
		idle();
		View button = page.get().findViewById(R.id.add_texture);
		assertEquals(View.VISIBLE, button.getVisibility());
		assertEquals(View.GONE, page.get().findViewById(R.id.from_phone)
				.getVisibility());
		button.performClick();
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		shadow.receiveResult(shadow.getNextStartedActivityForResult().intent,
				Activity.RESULT_OK,
				new Intent().setData(Uri.parse("content://photos/1")));
		assertEquals("de.markusfisch.android.shadereditor.activity" +
				".CropImageActivity", shadow.getNextStartedActivityForResult()
				.intent.getComponent().getClassName());
		assertNull(sheet());
	}

	private void open(String text, int most) throws IOException {
		PhotoModel.limits = () -> new int[]{most, most};
		start();
		file("Meins.frag", text, 0);
		String key = new Projects(screen).libraryKey();
		drawer.openFile(key, ProjectPath.of("Meins.frag"), null);
		Screens.until("open", () -> {
			Object open = ReflectionHelpers.getField(
					library(), "open");
			return open instanceof ProjectFile file &&
					file.getPath().equals(ProjectPath.of("Meins.frag"));
		});
		work();
		((ShaderScreen) library()).addUniform();
		request = Shadows.shadowOf(screen).getNextStartedActivityForResult();
	}

	private void replace(String sampler) {
		request.intent.putExtra(AddUniformActivity.INPUT_FOR, sampler)
				.putExtra(AddUniformActivity.INPUT_TYPE, "sampler2D")
				.putExtra(AddUniformActivity.COPIES, true);
	}

	private Object library() {
		return ReflectionHelpers.getField(screen,
				"screen");
	}

	private String text() {
		return ReflectionHelpers.<de.markusfisch.android
				.shadereditor.fragment.EditorFragment>getField(library(),
				"editorFragment").getText();
	}

	private interface Bytes {
		InputStream open();
	}

	// Taps the button of the page at tab and answers for Android's picker.
	private void choose(int tab, String name, Bytes bytes) {
		page = screens.build(AddUniformActivity.class, request.intent).setup();
		idle();
		page.get().<ViewPager2>findViewById(R.id.pager)
				.setCurrentItem(tab, false);
		idle();
		Uri uri = Uri.parse("content://photos/" + Uri.encode(name));
		var resolver = Shadows.shadowOf(page.get().getContentResolver());
		resolver.registerInputStreamSupplier(uri, bytes::open);
		RoboCursor told = new RoboCursor();
		told.setColumnNames(List.of(OpenableColumns.DISPLAY_NAME));
		told.setResults(new Object[][]{{name}});
		resolver.setCursor(uri, told);
		shown(page.get().findViewById(R.id.pager)).performClick();
		idle();
		if (tab == CUBES) {
			page.get().startPickPhoto(true);
		}
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		shadow.receiveResult(shadow.getNextStartedActivityForResult().intent,
				Activity.RESULT_OK, new Intent().setData(uri));
		Screens.until("the sheet", () -> sheet() != null &&
				sheet().getView() != null);
	}

	private void pick(int tab, String name, byte[] photo) {
		choose(tab, name, () -> new ByteArrayInputStream(photo));
		Screens.until("the photo", () -> find(R.id.photo_choices)
				.getVisibility() == View.VISIBLE);
	}

	// The button of the page in view.
	private static View shown(View view) {
		if (view.getId() == R.id.from_phone) {
			return view.isShown() && view.getGlobalVisibleRect(new Rect())
					? view : null;
		}
		for (int i = 0; view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			View found = shown(group.getChildAt(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private PhotoSheet sheet() {
		return (PhotoSheet) page.get().getSupportFragmentManager()
				.findFragmentByTag(PhotoSheet.TAG);
	}

	private View find(int id) {
		return sheet().requireView().findViewById(id);
	}

	private static androidx.appcompat.app.AlertDialog question() {
		Screens.until("the question", () -> ShadowDialog.getLatestDialog()
				instanceof androidx.appcompat.app.AlertDialog asked &&
				asked.isShowing());
		return (androidx.appcompat.app.AlertDialog) ShadowDialog
				.getLatestDialog();
	}

	private View cropPage() {
		View crop = child("crop");
		Screens.until("the photo", () ->
				crop.findViewById(R.id.crop_done).isEnabled());
		return crop;
	}

	private static PhotoFrameView frame(View crop) {
		return crop.findViewById(R.id.crop_frame);
	}

	private static void assertInFrame(View crop, float left, float top,
			float right, float bottom) {
		RectF cut = frame(crop).cut();
		assertEquals(left, cut.left, .01f);
		assertEquals(top, cut.top, .01f);
		assertEquals(right, cut.right, .01f);
		assertEquals(bottom, cut.bottom, .01f);
	}

	private View child(String tag) {
		Screens.until(tag, () -> sheet().getChildFragmentManager()
				.findFragmentByTag(tag) instanceof DialogFragment child &&
				child.getView() != null && child.getView().getWidth() > 0);
		return sheet().getChildFragmentManager().findFragmentByTag(tag)
				.requireView();
	}

	private void shows(int id, String text) {
		Screens.until(text, () -> sheet() != null &&
				sheet().getView() != null &&
				text.contentEquals(((TextView) find(id)).getText()));
	}

	private void type(String name) {
		((TextView) find(R.id.photo_name)).setText(name);
		idle();
	}

	private void add() {
		find(R.id.photo_add).performClick();
		Screens.until("added", () -> page.get().isFinishing());
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		Shadows.shadowOf(screen).receiveResult(request.intent,
				shadow.getResultCode(), shadow.getResultIntent());
		page.pause().stop().destroy();
		work();
		Screens.until("the line", () -> text().contains("#pragma se input"));
	}

	private void assertNothingCached() {
		File cache = new File(screen.getCacheDir(), "photo");
		Screens.until("an empty cache", () -> {
			String[] left = cache.list();
			return left == null || left.length == 0;
		});
	}

	private String said() {
		StringBuilder said = new StringBuilder();
		say(screen.getWindow().getDecorView(), said);
		return said.toString();
	}

	private static void say(View view, StringBuilder said) {
		if (view instanceof TextView text) {
			said.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				say(group.getChildAt(i), said);
			}
		}
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static byte[] photo(int width, int height,
			Bitmap.CompressFormat format) {
		Bitmap bitmap = Bitmap.createBitmap(width, height,
				Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		Paint paint = new Paint();
		paint.setShader(new LinearGradient(0, 0, width, height,
				new int[]{Color.CYAN, Color.BLUE, Color.RED}, null,
				Shader.TileMode.CLAMP));
		canvas.drawPaint(paint);
		paint.setShader(null);
		paint.setColor(Color.YELLOW);
		canvas.drawCircle(width * .7f, height * .4f, height * .2f, paint);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(format, 95, out));
		return out.toByteArray();
	}

	// The sheet as it stands, for somebody to look at, where asked for.
	private void draw(String name) throws IOException {
		idle();
		drawView(name, sheet().requireDialog().getWindow().getDecorView());
	}

	private static void drawView(String name, View view) throws IOException {
		String folder = System.getenv("PHOTO_PICTURES");
		if (folder == null) {
			return;
		}
		idle();
		View root = view.getRootView();
		Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(),
				Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xff303030);
		root.draw(new Canvas(bitmap));
		try (FileOutputStream out = new FileOutputStream(
				new File(folder, name + ".png"))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}
}
