package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Insets;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewStub;
import android.view.WindowInsets;

import androidx.preference.PreferenceManager;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FindBar;

// The key strip gives the code room while an on-screen keyboard leaves it
// too little, with the insets of a phone (1080 x 2424, 420 dpi).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = KeysStepAsideTest.Keyboard.class)
public class KeysStepAsideTest {
	@Rule
	public final Screens screens = new Screens();

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private static final String PORTRAIT = "w411dp-h923dp-port-420dpi";
	private static final String LANDSCAPE = "w923dp-h411dp-land-420dpi";

	private ActivityController<MainActivity> screen;
	private CodeView code;
	// Every height the code was laid out with.
	private final List<Integer> heights = new ArrayList<>();

	@After
	public void end() {
		Keyboard.open = false;
	}

	@Test
	@Config(qualifiers = LANDSCAPE)
	public void theKeysStepAsideForTheCodeUnderFind() throws Exception {
		start();
		find();
		code.requestFocus();
		frame();
		int keys = keys().getHeight();
		assertTrue(keys > 0);
		heights.clear();

		keyboard(662);
		assertEquals(0, keys().getHeight());
		assertTrue(code.getHeight() > 0);
		assertTrue(code.isFocused());
		// Resized once: no height in between, none of them 0.
		assertEquals(List.of(code.getHeight()), heights);

		// Laying out again, as on every key typed, changes nothing.
		code.requestLayout();
		frame();
		assertEquals(0, keys().getHeight());
		assertEquals(1, heights.size());

		keyboard(0);
		assertEquals(keys, keys().getHeight());
		assertTrue(code.isFocused());
	}

	@Test
	@Config(qualifiers = LANDSCAPE)
	public void theToolsGiveWayBeforeTheKeysUnderAFileRow()
			throws Exception {
		start();
		// As a folder of several files has one.
		View row = screen.get().findViewById(R.id.file_row);
		row.setMinimumHeight(115);
		row.setVisibility(View.VISIBLE);
		code.requestFocus();
		frame();
		int height = screen.get().getResources().getDisplayMetrics()
				.heightPixels;
		// Room for three lines over the tools, if the row were not.
		int tools = Math.round(48 * screen.get().getResources()
				.getDisplayMetrics().density);
		keyboard(height - screen.get().findViewById(R.id.statusbar)
				.getHeight() - tools - keys().getHeight() -
				3 * code.getLineHeight() - 10);
		// Without files the screen put the row away again.
		row.setVisibility(View.VISIBLE);
		frame();
		assertEquals(View.GONE, screen.get()
				.findViewById(R.id.bar_tools).getVisibility());
		assertTrue(keys().getHeight() > 0);
	}

	@Test
	@Config(qualifiers = PORTRAIT)
	public void portraitKeepsTheKeys() throws Exception {
		start();
		find();
		code.requestFocus();
		keyboard(883);
		assertTrue(keys().getHeight() > 0);
	}

	@Test
	@Config(qualifiers = LANDSCAPE)
	public void withoutFindTheKeysStayAtEveryTextSize() throws Exception {
		start();
		for (int sp : new int[]{12, 16, 22}) {
			theToolbarAloneGivesWay(sp);
		}
	}

	@Test
	@Config(qualifiers = LANDSCAPE)
	public void withoutFindTheKeysStayAtTwiceTheFontSize() throws Exception {
		RuntimeEnvironment.setFontScale(2f);
		start();
		theToolbarAloneGivesWay(12);
	}

	private void theToolbarAloneGivesWay(int sp) {
		code.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		code.requestFocus();
		keyboard(0);
		keyboard(662);
		assertEquals(View.GONE, screen.get()
				.findViewById(R.id.top_bars).getVisibility());
		assertTrue(sp + " sp", keys().getHeight() > 0);
		assertTrue(sp + " sp", code.getHeight() >= code.getLineHeight());
		assertTrue(sp + " sp", code.isFocused());
	}

	private void start() throws Exception {
		Keyboard.open = false;
		// The keys stay also without a keyboard, so that their coming back
		// is seen here; Robolectric reports no keyboard to them.
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_HIDE_EXTRA_KEYS, false).commit();
		ShaderEditorApp.preferences.update(app);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		code = shownCode(screen.get());
		keyboard(0);
		code.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (bottom - top != oldBottom - oldTop) {
				heights.add(bottom - top);
			}
		});
	}

	// The code, shown without a file: how much room it gets does not hang
	// on its text. Nothing here waits for the storage, so whether the
	// start already found nothing to open is undone as well.
	static CodeView shownCode(MainActivity activity) throws Exception {
		Field field = MainActivity.class.getDeclaredField("editorFragment");
		field.setAccessible(true);
		var editor = (EditorFragment) field.get(activity);
		editor.setCovered(false);
		Field keysField = MainActivity.class
				.getDeclaredField("extraKeysManager");
		keysField.setAccessible(true);
		var keys = (ExtraKeysManager) keysField.get(activity);
		keys.setCovered(false);
		keys.setHasText(true);
		if (!editor.isCodeVisible()) {
			editor.toggleCode();
		}
		assertTrue(editor.isCodeShown());
		return editor.findableCode();
	}

	private void find() throws Exception {
		ViewStub stub = screen.get().findViewById(R.id.find_bar_stub);
		assertNotNull(stub);
		Method bar = MainActivity.class.getDeclaredMethod("findBar");
		bar.setAccessible(true);
		((FindBar) bar.invoke(screen.get())).open(code,
				screen.get().findViewById(R.id.statusbar));
		keyboard(0);
	}

	private void keyboard(int height) {
		boolean land = screen.get().getResources().getDisplayMetrics()
				.widthPixels > screen.get().getResources()
				.getDisplayMetrics().heightPixels;
		Insets status = Insets.of(0, land ? 137 : 142, 0, 0);
		Insets navigation = Insets.of(0, 0, 0, 63);
		Keyboard.open = height > 0;
		screen.get().getWindow().getDecorView().dispatchApplyWindowInsets(
				new WindowInsets.Builder()
						.setInsets(WindowInsets.Type.statusBars(), status)
						.setInsetsIgnoringVisibility(
								WindowInsets.Type.statusBars(), status)
						.setInsets(WindowInsets.Type.navigationBars(),
								navigation)
						.setInsetsIgnoringVisibility(
								WindowInsets.Type.navigationBars(), navigation)
						.setInsets(WindowInsets.Type.ime(),
								Insets.of(0, 0, 0, height))
						.setVisible(WindowInsets.Type.ime(), height > 0)
						.build());
		frame();
	}

	private void frame() {
		View root = screen.get().getWindow().getDecorView();
		var metrics = root.getResources().getDisplayMetrics();
		root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
						View.MeasureSpec.EXACTLY));
		root.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
	}

	private View keys() {
		return screen.get().findViewById(R.id.extra_keys);
	}
}
