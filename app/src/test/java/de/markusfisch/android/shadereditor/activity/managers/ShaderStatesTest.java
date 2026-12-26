package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.robolectric.shadows.ShadowLooper;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The list of the states of a shader that keeps.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShaderStatesTest {
	private static final String KEEPS = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" + StateWorld.PAST;

	@Rule
	public final StateWorld world = new StateWorld();
	private boolean started;

	@Test
	public void onlyAShaderThatKeepsHasTheEntry() throws IOException {
		start(StateWorld.PAST);
		assertEquals(0, count());
		start(KEEPS);
		assertEquals(1, count());
	}

	@Test
	public void newStartsOneAndATapGoesBack() throws IOException {
		start(KEEPS);
		show();
		assertEquals(List.of("Pond"), names());
		press(0);
		assertEquals(2, count());
		show();
		assertEquals(List.of("Pond", "Pond 2"), names());
		assertTrue(tile(1).isSelected());
		tile(0).performClick();
		world.work();
		show();
		assertTrue(tile(0).isSelected());
		sheet().dismiss();
	}

	@Test
	public void duplicateLeavesOneInWhatRuns() throws IOException {
		start(KEEPS);
		show();
		press(1);
		// The sheet comes back with the twin.
		assertEquals(List.of("Pond", "Pond 2"), names());
		assertTrue(tile(0).isSelected());
	}

	@Test
	public void aDeletionIsUndoneAlsoAfterATurn() throws IOException {
		start(KEEPS);
		show();
		press(0);
		show();
		delete(1);
		assertEquals("Pond 2 deleted", message());
		world.turn();
		world.work();
		assertEquals("Pond 2 deleted", message());
		action().performClick();
		world.work();
		show();
		assertEquals(List.of("Pond", "Pond 2"), names());
		assertTrue(tile(1).isSelected());
	}

	@Test
	public void theTitleSaysHowMuchTheyTakeWhenItIsMuch()
			throws IOException {
		start(KEEPS);
		show();
		assertEquals("Saved states", title());
		sheet().dismiss();
		var place = world.activity().getFilesDir().getParentFile();
		// A shader that keeps writes where its states are once there is a
		// second one.
		sheet().dismiss();
		show();
		press(0);
		try (var file = new RandomAccessFile(new File(folder(place), "big"),
				"rw")) {
			file.setLength(100_000_000);
		}
		show();
		assertTrue(title(), title().startsWith("Saved states · 100"));
	}

	// The pictures for the pull request.
	@Test
	public void picturesOfTheSheetWithTheLargestTextInRussian()
			throws IOException {
		RuntimeEnvironment.setQualifiers("+ru-w360dp-h800dp-xhdpi");
		RuntimeEnvironment.setFontScale(2f);
		start(KEEPS);
		world.view.thumbnail = picture(Color.rgb(200, 180, 130));
		show();
		press(0);
		world.view.thumbnail = picture(Color.rgb(90, 120, 90));
		show();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		world.work();
		save(sheet().getWindow().getDecorView(), "states-sheet-ru.png");
		tile(0).performLongClick();
		world.work();
		sheet().dismiss();
	}

	private static File folder(File data) throws IOException {
		var found = new ArrayList<File>();
		find(data, found);
		assertEquals(1, found.size());
		return found.get(0);
	}

	private static void find(File folder, List<File> found) {
		File[] files = folder.listFiles();
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().equals("now")) {
				found.add(folder);
			} else {
				find(file, found);
			}
		}
	}

	private void start(String text) throws IOException {
		world.write("Pond/main.frag", text);
		if (!started) {
			started = true;
			world.start("Pond/main.frag");
		} else {
			world.open("Sea/main.frag");
			world.open("Pond/main.frag");
		}
		look();
	}

	private void look() {
		states().look(() -> {
		});
		settle();
	}

	// The sheet's work is done on a thread of its own, one step after
	// another.
	private void settle() {
		for (int i = 0; i < 3; ++i) {
			world.work();
			ExecutorService disk = StateWorld.field(states(), "disk");
			try {
				disk.submit(() -> {
				}).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new AssertionError(e);
			}
		}
		world.work();
	}

	private ShaderStates states() {
		return StateWorld.field(world.library(), "keptStates");
	}

	private int count() {
		look();
		return states().count();
	}

	private void show() {
		states().show();
		settle();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertTrue("no sheet", ShadowDialog.getLatestDialog().isShowing());
	}

	private BottomSheetDialog sheet() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private RecyclerView list() {
		return sheet().findViewById(R.id.states);
	}

	private View tile(int at) {
		return list().getChildAt(at);
	}

	private String title() {
		return ((TextView) sheet().findViewById(R.id.states_title)).getText()
				.toString();
	}

	private List<String> names() {
		var names = new ArrayList<String>();
		for (int i = 0; i < list().getChildCount(); ++i) {
			names.add(((TextView) tile(i).findViewById(R.id.state_name))
					.getText().toString());
		}
		return names;
	}

	// A button above the states: New, then Duplicate.
	private void press(int button) {
		((ViewGroup) sheet().findViewById(R.id.states_buttons))
				.getChildAt(button).performClick();
		settle();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}

	// Holding offers Delete at the end.
	private void delete(int at) {
		tile(at).performLongClick();
		ShadowLooper.idleMainLooper();
		var menu = list(Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.getLatestPopupWindow().getContentView());
		assertTrue(menu.performItemClick(menu.getChildAt(2), 2, 2));
		settle();
	}

	private static ListView list(View in) {
		if (in instanceof ListView list) {
			return list;
		}
		if (in instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView list = list(group.getChildAt(i));
				if (list != null) {
					return list;
				}
			}
		}
		return null;
	}

	private String message() {
		return ((TextView) world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text)).getText()
				.toString();
	}

	private View action() {
		return world.activity().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	private static byte[] picture(int color) {
		Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(color);
		var out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}

	private static void save(View view, String name) throws IOException {
		var bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(),
				Bitmap.Config.ARGB_8888);
		view.draw(new Canvas(bitmap));
		var folder = new File("build/pictures");
		folder.mkdirs();
		try (var out = new FileOutputStream(new File(folder, name))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}
}
