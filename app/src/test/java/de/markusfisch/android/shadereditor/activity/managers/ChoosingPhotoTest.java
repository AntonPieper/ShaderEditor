package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.widget.TextView;

import androidx.core.util.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.PhotoModel;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// A photo of one's own from Adjust (SPEC 3.3 rule 8), on the real screen.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h780dp-port-420dpi")
public class ChoosingPhotoTest {
	private static final String MAIN = """
			#pragma se control "Outside"
			#pragma se input "city.frag"
			uniform sampler2D city;
			void main() { gl_FragColor = texture2D(city, vec2(0.5)); }
			""";
	private static final String CITY =
			"void main() { gl_FragColor = vec4(1.0); }\n";
	private static final Uri PICKED = Uri.parse("content://photos/1");

	@Rule
	public final StateWorld world = new StateWorld();

	private Supplier<int[]> limits;

	@Before
	public void start() throws IOException {
		limits = PhotoModel.limits;
		PhotoModel.limits = () -> new int[]{4096, 4096};
		world.write("Rain/city.frag", CITY);
		world.write("Rain/main.frag", MAIN);
		world.start("Rain/main.frag");
		world.until(() -> !adjusting().controls().isEmpty());
	}

	@After
	public void end() {
		PhotoModel.limits = limits;
	}

	private Adjusting adjusting() {
		return StateWorld.field(world.library(), "adjusting");
	}

	private Control.Value value() {
		return adjusting().value(adjusting().controls().get(0));
	}

	private View view(int id) {
		return world.activity().findViewById(id);
	}

	private TextView button(String words) {
		var found = new ArrayList<View>();
		view(R.id.control_panel).findViewsWithText(found, words,
				View.FIND_VIEWS_WITH_TEXT);
		return found.isEmpty() ? null : (TextView) found.get(0);
	}

	private static byte[] jpeg(int width, int height) {
		Bitmap bitmap = Bitmap.createBitmap(width, height,
				Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(Color.RED);
		var out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out));
		return out.toByteArray();
	}

	// With a comment such as an app writes of where it was taken.
	private static byte[] placed(byte[] jpeg) {
		byte[] says = "\0\nGPS 52.5"
				.getBytes(StandardCharsets.ISO_8859_1);
		byte[] out = new byte[jpeg.length + 2 + says.length];
		System.arraycopy(jpeg, 0, out, 0, 2);
		out[2] = (byte) 0xff;
		out[3] = (byte) 0xfe;
		System.arraycopy(says, 0, out, 4, says.length);
		out[5] = (byte) says.length;
		System.arraycopy(jpeg, 2, out, 4 + says.length, jpeg.length - 2);
		return out;
	}

	private void offers(byte[] bytes) {
		Shadows.shadowOf(world.activity().getContentResolver())
				.registerInputStreamSupplier(PICKED,
						() -> new ByteArrayInputStream(bytes));
	}

	// A tap on the row; what Android is asked then.
	private ShadowActivity.IntentForResult ask() {
		if (!view(R.id.control_panel).isShown()) {
			view(R.id.bar_adjust).performClick();
			ShadowLooper.idleMainLooper();
		}
		TextView button = button("photo…");
		assertNotNull(button);
		button.performClick();
		var asked = Shadows.shadowOf(world.activity())
				.getNextStartedActivityForResult();
		assertEquals(Intent.ACTION_GET_CONTENT, asked.intent.getAction());
		assertEquals("image/*", asked.intent.getType());
		return asked;
	}

	// As Android hands it to the screen that is there by then.
	private void answer(ShadowActivity.IntentForResult asked, Uri picked) {
		ReflectionHelpers.callInstanceMethod(Activity.class,
				world.activity(), "onActivityResult",
				ClassParameter.from(int.class, asked.requestCode),
				ClassParameter.from(int.class, picked != null
						? Activity.RESULT_OK : Activity.RESULT_CANCELED),
				ClassParameter.from(Intent.class,
						new Intent().setData(picked)));
	}

	private void choose(byte[] bytes) {
		var asked = ask();
		offers(bytes);
		answer(asked, PICKED);
		world.until(() -> value().photo() != null);
		world.work();
	}

	private File photos() {
		return value().photo().getParentFile();
	}

	@Test
	public void itShowsIsKeptAndSaysNothingOfWhereItWasTaken()
			throws IOException {
		choose(placed(jpeg(60, 40)));

		assertTrue(view(R.id.control_panel).isShown());
		assertNotNull(button("Another photo…"));
		assertEquals("Outside, Another photo…", button("Another photo…")
				.getContentDescription().toString());
		byte[] kept = Files.readAllBytes(value().photo().toPath());
		assertFalse(new String(kept, StandardCharsets.ISO_8859_1)
				.contains("GPS"));
		Bitmap shown = BitmapFactory.decodeByteArray(kept, 0, kept.length);
		assertEquals(60, shown.getWidth());
		assertEquals(MAIN, new String(Files.readAllBytes(new File(
				world.library, "Rain/main.frag").toPath()),
				StandardCharsets.UTF_8));

		// It is the app's own by now, also in the next process.
		world.restore();
		world.until(() -> !adjusting().controls().isEmpty() &&
				value().photo() != null);
	}

	@Test
	public void itIsNoLargerThanAScreenCanShow() throws IOException {
		choose(jpeg(4000, 400));
		Bitmap kept = BitmapFactory.decodeFile(value().photo().getPath());
		int longest = Math.max(world.activity().getResources()
				.getDisplayMetrics().heightPixels, world.activity()
				.getResources().getDisplayMetrics().widthPixels) * 4 / 3;
		assertEquals(longest, kept.getWidth());
		assertEquals(longest / 10, kept.getHeight(), 1);
	}

	// The phone lay on its side: seen upright, as Exif says.
	@Test
	public void aTurnedOneIsSeenUprightAndStaysOnceTheGalleryLostIt() {
		byte[] jpeg = jpeg(60, 40);
		byte[] exif = {(byte) 0xff, (byte) 0xe1, 0, 34, 'E', 'x', 'i', 'f',
				0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3,
				0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0};
		byte[] turned = new byte[jpeg.length + exif.length];
		System.arraycopy(jpeg, 0, turned, 0, 2);
		System.arraycopy(exif, 0, turned, 2, exif.length);
		System.arraycopy(jpeg, 2, turned, 2 + exif.length, jpeg.length - 2);
		choose(turned);
		Shadows.shadowOf(world.activity().getContentResolver())
				.registerInputStreamSupplier(PICKED, () -> {
			throw new IllegalStateException("gone from the gallery");
		});

		world.restore();
		world.until(() -> !adjusting().controls().isEmpty() &&
				value().photo() != null);
		ChoosingPhoto choosing = StateWorld.field(world.library(),
				"choosingPhoto");
		var seen = new ArrayList<Bitmap>();
		choosing.picture(adjusting().shader(), value(), 40, seen::add);
		world.until(() -> !seen.isEmpty());
		assertTrue(seen.get(0).getHeight() > seen.get(0).getWidth());
	}

	@Test
	public void whatIsTransparentStaysSo() {
		Bitmap bitmap = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0x40ff0000);
		var png = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
		choose(png.toByteArray());
		assertTrue(value().photo().getName().endsWith(".png"));
		assertEquals(0x40, Color.alpha(BitmapFactory.decodeFile(
				value().photo().getPath()).getPixel(5, 5)));
	}

	@Test
	public void resetBringsTheAuthorsAndUndoThePhoto() {
		choose(jpeg(60, 40));
		Control.Value photo = value();
		view(R.id.control_reset).performClick();
		world.work();
		assertNull(value().photo());
		assertNotNull(button("Your photo…"));
		view(R.id.control_reset).performClick();
		world.work();
		assertEquals(photo, value());
		assertTrue(photo.photo().isFile());
	}

	@Test
	public void theProcessEndsWhileOneIsChosen() {
		var asked = ask();
		world.leave();
		world.comeBack();
		world.restore();
		offers(jpeg(60, 40));
		answer(asked, PICKED);
		world.until(() -> !adjusting().controls().isEmpty() &&
				value().photo() != null);
		assertTrue(view(R.id.control_panel).isShown());
	}

	@Test
	public void forAShaderThatWasLeftItIsNotShown() {
		var asked = ask();
		world.open("Pond/main.frag");
		offers(jpeg(60, 40));
		answer(asked, PICKED);
		ChoosingPhoto choosing = StateWorld.field(world.library(),
				"choosingPhoto");
		Object state = StateWorld.field(choosing, "state");
		androidx.lifecycle.LiveData<?> job = StateWorld.field(state, "job");
		world.until(() -> job.getValue() == null);
		world.open("Rain/main.frag");
		world.until(() -> !adjusting().controls().isEmpty());
		assertNull(value().photo());
	}

	@Test
	public void whatIsNoPictureOrCannotBeKeptSaysSoAndChangesNothing()
			throws IOException {
		var asked = ask();
		offers("no picture".getBytes(StandardCharsets.UTF_8));
		answer(asked, PICKED);
		says("Cannot decode");
		assertNull(value().photo());

		// Nobody chose one.
		answer(ask(), null);
		world.work();
		assertNull(value().photo());

		choose(jpeg(60, 40));
		Control.Value first = value();
		// As on a full disk: nothing new can be written there.
		File folder = photos();
		File[] there = folder.listFiles();
		for (File each : there) {
			assertTrue(each.delete());
		}
		assertTrue(folder.delete());
		Files.write(folder.toPath(), new byte[1]);
		asked = ask();
		offers(jpeg(30, 40));
		answer(asked, PICKED);
		says("cannot be kept");
		assertEquals(first, value());
	}

	private void says(String words) {
		world.until(() -> {
			var found = new ArrayList<View>();
			world.activity().getWindow().getDecorView().findViewsWithText(
					found, words, View.FIND_VIEWS_WITH_TEXT);
			return !found.isEmpty();
		});
	}
}
