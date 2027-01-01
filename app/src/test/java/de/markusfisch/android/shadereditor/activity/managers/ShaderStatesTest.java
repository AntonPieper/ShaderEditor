package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ListView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import android.widget.ImageView;
import com.google.android.material.snackbar.Snackbar;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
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
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The list of the states of a shader that keeps.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShaderStatesTest {
	private static final String KEEPS = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" + StateWorld.PAST;

	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");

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

	// What one looks at going back is the picture: no code and no dim over it,
	// and all as before once the sheet is closed.
	@Test
	public void thePictureIsSeenWhileGoingBack() throws IOException {
		start(KEEPS);
		// The fade is setAside()'s own, and here no frame carries it on.
		Settings.Global.putFloat(world.activity().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
		EditorFragment editor = StateWorld.field(world.library(),
				"editorFragment");
		// What is put aside is all the fragment shows, and the Code key hides
		// the code in it.
		View all = editor.requireView();
		View code = StateWorld.<View>field(
				StateWorld.field(editor, "editor"), "view");
		for (boolean hidden : new boolean[]{false, true}) {
			if (hidden) {
				editor.toggleCode();
			}
			states().showGoBack();
			settle();
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
			assertEquals(0, sheet().getWindow().getAttributes().flags &
					WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			assertTrue(all.getVisibility() != View.VISIBLE);
			sheet().dismiss();
			settle();
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
			assertEquals(hidden ? View.GONE : View.VISIBLE,
					code.getVisibility());
			assertEquals(View.VISIBLE, all.getVisibility());
			assertEquals(1f, all.getAlpha(), 0f);
		}
	}

	// From Full screen it stays: nothing but the picture is to be seen.
	@Test
	public void goingBackLeavesFullScreenAsItIs() throws IOException {
		start(KEEPS);
		BarFrame frame = StateWorld.field(world.activity(), "frame");
		frame.fullScreen().start();
		world.work();
		assertTrue(frame.fullScreen().isActive());
		Object sheet = StateWorld.field(frame, "sheet");
		Object content = StateWorld.field(sheet, "content");
		OpenShader subject = StateWorld.field(content, "subject");
		List<Act> acts = ReflectionHelpers.callInstanceMethod(subject,
				"thePicture");
		String goBack = world.activity().getString(R.string.go_back);
		for (Act act : acts) {
			if (goBack.contentEquals(act.title())) {
				act.run().run();
			}
		}
		settle();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertTrue(sheet().isShowing());
		assertTrue(frame.fullScreen().isActive());
		sheet().dismiss();
		settle();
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

	@Test
	public void restartUndoStands() throws Exception {
		start(KEEPS);
		world.undo().restarted(true);
		world.work();
		show();
		sheet().dismiss();
		settle();
		assertTrue(undoStands());
	}

	// Acts that change no state leave the Undo of a Restart.
	@Test
	public void restartUndoStandsAfterDuplicate() throws Exception {
		start(KEEPS);
		world.undo().restarted(true);
		world.work();
		show();
		press(1);
		assertTrue(undoStands());
	}

	@Test
	public void restartUndoStandsAfterATapOnTheOneThatRuns()
			throws Exception {
		start(KEEPS);
		world.undo().restarted(true);
		world.work();
		show();
		tile(0).performClick();
		settle();
		assertTrue(undoStands());
	}

	private boolean undoStands() {
		Snackbar said = StateWorld.field(world.undo(), "said");
		return said != null && said.isShownOrQueued();
	}

	// The picture cannot be read back once.
	@Test
	public void undoThatFailsOnceCanBeAskedAgain() throws Exception {
		start(KEEPS);
		show();
		press(0);
		show();
		delete(1);
		view().fail = true;
		action().performClick();
		settle();
		view().fail = false;
		assertNotNull(StateWorld.field(StateWorld.field(states(), "model"),
				"gone"));
	}

	// Turned between the tap on Delete and its end.
	@Test
	public void aDeletionThatEndsAfterATurnCanBeUndone() throws Exception {
		start(KEEPS);
		show();
		press(0);
		show();
		view().hold = true;
		delete(1);
		var held = view();
		world.turn();
		held.done.run();
		settle();
		assertEquals("Pond 2 deleted", message());
	}

	// Turned right after Rename.
	@Test
	public void renameEndsAfterTheScreenWent() throws Exception {
		start(KEEPS);
		ShaderStates before = states();
		world.turn();
		// What rename() posts once the name is written.
		before.show();
		world.work();
	}

	// The picture comes a frame after the sheet, as from the GPU.
	@Test
	public void theTileOfTheOneThatRunsHasItsPicture() throws Exception {
		start(KEEPS);
		view().late = true;
		show();
		view().callback.onThumbnail(picture(Color.RED));
		settle();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		// The sheet reads it on a thread of its own.
		world.until(() -> ((ImageView) tile(0).findViewById(
				R.id.state_picture)).getDrawable() != null);
	}

	// What is drawn while an hour is tried in Adjust is no state's picture.
	@Test
	public void noTileTakesAPictureOfWhatIsTried() throws Exception {
		start(KEEPS);
		view().late = true;
		ReflectionHelpers.setField(ShaderViewManager.class, view(), "tries",
				true);
		show();
		assertNull(view().callback);
		ReflectionHelpers.setField(ShaderViewManager.class, view(), "tries",
				false);
		show();
		assertNotNull(view().callback);
	}

	private StateWorld.View view() {
		return world.view;
	}

	// Another shader was opened from outside under the sheet.
	@Test
	public void newRestartsNoOtherShader() throws Exception {
		start(KEEPS);
		show();
		press(0);
		show();
		world.open("Sea/main.frag");
		org.junit.Assert.assertFalse((boolean) StateWorld.field(
				world.undo(), "restarting"));
		press(0);
		assertEquals("Sea/main.frag", world.shown());
		org.junit.Assert.assertFalse("Sea was restarted",
				(boolean) StateWorld.field(world.undo(), "restarting"));
	}

	// On a low screen the sheet shows more than its title.
	@Test
	public void inLandscapeTheButtonsAndTheTilesAreSeenAtOnce()
			throws IOException {
		RuntimeEnvironment.setQualifiers("+w800dp-h360dp-land-xhdpi");
		start(KEEPS);
		show();
		View window = sheet().getWindow().getDecorView();
		for (View view : List.of(
				sheet().findViewById(R.id.states_buttons), tile(0))) {
			int[] at = new int[2];
			view.getLocationInWindow(at);
			assertTrue(at[1] + " + " + view.getHeight() + " in " +
					window.getHeight(), view.getHeight() > 0 &&
					at[1] + view.getHeight() <= window.getHeight());
		}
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

	@Test
	public void theUndoOfABegunStateLeavesTheScreenWithIt() throws Exception {
		start(KEEPS);
		world.undo().restarted(true);
		world.work();
		assertTrue(offers());
		show();
		press(0);
		assertFalse(offers());
	}

	private boolean offers() {
		Snackbar said = StateWorld.field(world.undo(), "said");
		return said != null && said.isShownOrQueued();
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

	// The title and the buttons come first.
	private View tile(int at) {
		return list().getChildAt(at + 1);
	}

	private String title() {
		return ((TextView) sheet().findViewById(R.id.states_title)).getText()
				.toString();
	}

	private List<String> names() {
		var names = new ArrayList<String>();
		for (int i = 0; i < list().getChildCount() - 1; ++i) {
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
		int last = menu.getAdapter().getCount() - 1;
		assertTrue(menu.performItemClick(menu.getChildAt(last), last, last));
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
