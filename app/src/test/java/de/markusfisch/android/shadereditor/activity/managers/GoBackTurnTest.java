package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.slider.Slider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Seconds;

// The sheet "go back" over a screen that is made again.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GoBackTurnTest {
	private static final String KEEPS = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" + StateWorld.PAST;
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");

	@Rule
	public final StateWorld world = new StateWorld();

	// What is kept: a second apart the last places, and earlier pictures.
	private final long start = System.currentTimeMillis() - 1_000_000;
	private Seconds seconds;
	private final List<KeptStore.Picture> earlier = new ArrayList<>();
	private byte present;

	@Test
	public void theKnobStandsWhereItDidAfterATurn() throws IOException {
		open(20, 2);
		knob().setValue(7);
		turn();
		assertOpen();
		assertEquals(7, (int) knob().getValue());
		assertShown(7);
		assertTrue(confirm().isEnabled());
		assertAside(true);
	}

	@Test
	public void theChosenPictureStaysAfterATurn() throws IOException {
		open(20, 3);
		tiles().getChildAt(1).performClick();
		turn();
		assertOpen();
		assertTrue(tiles().getChildAt(1).isSelected());
		assertShown(101);
	}

	@Test
	public void nowStaysNow() throws IOException {
		open(20, 1);
		turn();
		assertOpen();
		assertEquals(20, (int) knob().getValue());
		assertFalse(confirm().isEnabled());
	}

	// Set aside, the code loses the focus; Cancel gives it back.
	@Test
	public void theCodeHasItsFocusAgainAfterATurnAndCancel()
			throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start();
		code().requestFocus();
		states().showGoBack();
		settle();
		assertAside(true);
		assertFalse(code().isFocused());
		turn();
		assertOpen();
		sheet().findViewById(R.id.go_back_cancel).performClick();
		settle();
		assertClosed();
		assertTrue(code().isFocused());
	}

	private View code() {
		EditorFragment editor = StateWorld.field(world.library(),
				"editorFragment");
		return editor.requireView().findViewById(R.id.code_view);
	}

	// What else makes the screen again.
	@Test
	public void alsoAfterTheWindowTheNightAndTheLanguageChange()
			throws IOException {
		open(20, 1);
		knob().setValue(4);
		for (String change : new String[]{"+w700dp-h500dp", "+night",
				"+de"}) {
			RuntimeEnvironment.setQualifiers(change);
			turn();
			assertOpen();
			assertEquals(change, 4, (int) knob().getValue());
		}
	}

	// The oldest seconds are dropped as new ones come.
	@Test
	public void aTimeThatIsGoneGivesTheNearestOneKept() throws IOException {
		open(20, 0);
		knob().setValue(2);
		long chosen = seconds.walk().when(2);
		seconds = seconds(5, 20);
		turn();
		assertOpen();
		assertEquals(0, (int) knob().getValue());
		assertTrue(seconds.walk().when(0) > chosen);
	}

	@Test
	public void aPictureThatIsGoneGivesTheNearestOneKept()
			throws IOException {
		open(0, 3);
		tiles().getChildAt(1).performClick();
		earlier.remove(1);
		turn();
		assertOpen();
		// As far from the one after as from the one before: the newer one.
		assertTrue(tiles().getChildAt(0).isSelected());
	}

	@Test
	public void turnedTwiceQuicklyItStandsOnce() throws IOException {
		open(20, 1);
		knob().setValue(7);
		world.turn();
		keep();
		turn();
		assertOpen();
		assertEquals(7, (int) knob().getValue());
	}

	@Test
	public void turnedWhileItIsBuiltItOpens() throws IOException {
		start();
		view().hold = true;
		states().showGoBack();
		var before = view();
		turn();
		assertNotSame(before, view());
		assertOpen();
		// What the screen before was told comes late.
		before.done.run();
		world.work();
		assertOpen();
		assertEquals(20, (int) knob().getValue());
	}

	@Test
	public void turnedAgainWhileItIsBuiltAnewItKeepsTheTime()
			throws IOException {
		open(20, 1);
		knob().setValue(7);
		world.turn();
		keep();
		view().hold = true;
		drawn();
		turn();
		assertOpen();
		assertEquals(7, (int) knob().getValue());
	}

	@Test
	public void withNothingToGoBackToItStaysAsWell() throws IOException {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep();
		states().showGoBack();
		settle();
		assertEmpty();
		turn();
		assertEmpty();
		turn();
		assertEmpty();
	}

	@Test
	public void nothingKeptAnyMoreLeavesTheSheetEmpty() throws IOException {
		open(20, 2);
		knob().setValue(7);
		seconds = null;
		earlier.clear();
		turn();
		assertEmpty();
	}

	private void assertEmpty() {
		assertOpen();
		assertAside(true);
		assertEquals(View.VISIBLE, sheet().findViewById(R.id.go_back_none)
				.getVisibility());
		assertEquals(View.GONE, confirm().getVisibility());
	}

	@Test
	public void anEditedShaderOpensNoSheet() throws IOException {
		open(20, 1);
		knob().setValue(7);
		world.turn();
		keep();
		var document = world.file().getProject().document(POND);
		document.replace(0, 0, de.markusfisch.android.shadereditor.editor.Text
				.of("// new\n"));
		drawn();
		assertClosed();
	}

	@Test
	public void anotherShaderOpenedMeanwhileOpensNoSheet()
			throws IOException {
		open(20, 1);
		knob().setValue(7);
		world.turn();
		world.open("Sea/main.frag");
		drawn();
		assertClosed();
		world.open("Pond/main.frag");
		drawn();
		assertClosed();
	}

	@Test
	public void closedByBackItStaysClosed() throws IOException {
		open(20, 1);
		knob().setValue(7);
		sheet().getOnBackPressedDispatcher().onBackPressed();
		turn();
		assertClosed();
	}

	@Test
	public void afterTheAppWasLeftItStaysClosed() throws IOException {
		open(20, 1);
		world.leave();
		world.comeBack();
		turn();
		assertClosed();
	}

	@Test
	public void leftBeforeTheShaderDrawsItStaysClosed() throws IOException {
		open(20, 1);
		world.turn();
		world.leave();
		world.comeBack();
		keep();
		drawn();
		assertClosed();
	}

	@Test
	public void aProcessThatAndroidEndedComesBackWithoutIt()
			throws IOException {
		open(20, 1);
		knob().setValue(7);
		world.restore();
		keep();
		drawn();
		assertClosed();
	}

	private void start() throws IOException {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		seconds = seconds(0, 20);
		present = 20;
		keep();
	}

	// Opens the sheet over places seconds and pictures earlier pictures.
	private void open(int places, int pictures) throws IOException {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		seconds = places > 0 ? seconds(0, places) : null;
		present = (byte) places;
		for (int i = 0; i < pictures; ++i) {
			earlier.add(new KeptStore.Picture(i,
					start - (i + 1) * 60_000L, 0, false, Map.of("a",
					KeptStore.Value.of(new byte[]{(byte) (100 + i)}))));
		}
		keep();
		states().showGoBack();
		settle();
		assertOpen();
	}

	// The places from first on, each holding its number.
	private Seconds seconds(int first, int places) {
		var all = new Seconds();
		for (int i = first; i <= places; ++i) {
			all.add(Map.of("a", new byte[]{(byte) i}), start + i * 1000L);
		}
		return all;
	}

	// Gives what the shader keeps to the Keep the screen has now.
	private void keep() {
		Object holds = StateWorld.field(world.library(), "holds");
		var project = world.file().getProject();
		Keep keep = ((ProjectHolds) holds).picture(project,
				project.running()).keep();
		var bytes = Map.of(KeptStore.Value.of(new byte[]{present}),
				new byte[]{present});
		var all = new java.util.HashMap<>(bytes);
		for (int i = 0; i < 10; ++i) {
			var one = new byte[]{(byte) (100 + i)};
			all.put(KeptStore.Value.of(one), one);
		}
		ReflectionHelpers.setField(keep, "storage", new Keep.Storage() {
			@NonNull
			@Override
			public KeptStore.Kept read() {
				return new KeptStore.Kept(new java.util.LinkedHashMap<>(
						Map.of("a", KeptStore.Value.of(
								new byte[]{present}))), false);
			}

			@Override
			public byte[] bytes(@NonNull KeptStore.Value value) {
				return all.get(value).clone();
			}

			@Override
			public List<KeptStore.Picture> earlier() {
				return earlier;
			}

			@Override
			public Map<String, KeptStore.Value> write(
					@NonNull Map<String, KeptStore.Value> values,
					@NonNull KeptStore.Bytes of,
					@NonNull KeptStore.Since since) {
				return values;
			}

			@Override
			public void leave(boolean again) {
			}

			@Override
			public void undo() {
			}
		});
		ReflectionHelpers.setField(keep, "values", null);
		ReflectionHelpers.setField(keep, "seconds", seconds);
	}

	// The screen is made again, and its shader draws.
	private void turn() {
		world.turn();
		keep();
		drawn();
	}

	private void drawn() {
		world.library().onFrame();
		settle();
	}

	private void settle() {
		world.work();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		world.work();
	}

	private StateWorld.View view() {
		return world.view;
	}

	private ShaderStates states() {
		return StateWorld.field(world.library(), "keptStates");
	}

	private BottomSheetDialog sheet() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private Slider knob() {
		return sheet().findViewById(R.id.go_back_knob);
	}

	private View confirm() {
		return sheet().findViewById(R.id.go_back_confirm);
	}

	private ViewGroup tiles() {
		return sheet().findViewById(R.id.go_back_pictures);
	}

	private void assertOpen() {
		assertTrue("no sheet", sheet() != null && sheet().isShowing());
		assertEquals(1, ShadowDialog.getShownDialogs().stream()
				.filter(android.app.Dialog::isShowing).count());
	}

	private void assertClosed() {
		assertFalse("a sheet", ShadowDialog.getShownDialogs().stream()
				.anyMatch(android.app.Dialog::isShowing));
		assertAside(false);
	}

	// Whether the code is put aside for the picture.
	private void assertAside(boolean aside) {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		EditorFragment editor = StateWorld.field(world.library(),
				"editorFragment");
		assertEquals(aside, editor.requireView().getVisibility()
				!= View.VISIBLE);
	}

	// The picture asked for holds the number of its time.
	private void assertShown(int number) {
		world.until(() -> view().previewed != null);
		assertArrayEquals(new byte[]{(byte) number},
				view().previewed.get("a"));
	}
}
