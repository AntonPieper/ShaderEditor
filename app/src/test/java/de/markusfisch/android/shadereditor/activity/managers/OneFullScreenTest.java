package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
import de.markusfisch.android.shadereditor.widget.Message;

// The picture in the bar: Full screen and back; the page of a Markdown file;
// and the controls of a shader over the whole picture.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class OneFullScreenTest {
	private static final int ROUNDS = 100;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write(new File(folder, "plain.frag"), "void main() {}\n");
		write(new File(folder, "notes.md"), "# Notes\n");
		write(new File(folder, "controls.frag"), """
				#pragma se control min=0 max=1
				const float SIZE = 0.5;
				void main() {
					gl_FragColor = vec4(SIZE);
				}
				""");
		write(new File(folder, "more.frag"), """
				#pragma se control min=0 max=1
				const float MORE = 0.5;
				void main() {
					gl_FragColor = vec4(MORE);
				}
				""");
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("controls.frag");
		until("Adjust offered", this::offersAdjust);
	}

	@Test
	public void theButtonOfAShaderIsFullScreenWithOneTap() {
		assertButton(true);
		assertTrue(editor().isCodeVisible());
		button().performClick();
		assertTrue(fullScreen().isActive());
		// The same place brings the code back.
		assertButton(false);
		button().performClick();
		assertFalse(fullScreen().isActive());
		assertTrue(editor().isCodeVisible());
		assertButton(true);
	}

	@Test
	public void aMarkdownFileHasItsPageInTheStateAndNoPicture() {
		open("notes.md");
		MaterialButton state = view(R.id.shader_bar).findViewById(
				R.id.bar_state);
		assertEquals(View.VISIBLE, state.getVisibility());
		assertEquals(screen.get().getString(R.string.markdown_show_rendered),
				String.valueOf(state.getContentDescription()));
		state.performClick();
		assertEquals(screen.get().getString(R.string.markdown_show_text),
				String.valueOf(state.getContentDescription()));
		assertFalse(fullScreen().isActive());
		assertFalse(editor().isCodeVisible());
		open("plain.frag");
		assertEquals(View.GONE, state.getVisibility());
		assertButton(true);
		assertTrue(editor().isCodeVisible());
	}

	@Test
	public void withoutAPictureThereIsNothingToTap() {
		ShaderViewManager pictures = field(screen.get(), "shaderViewManager");
		pictures.showNothing();
		assertFalse(button().isEnabled());
		pictures.setShader("void main() {}", 1f);
		assertButton(true);
	}

	@Test
	public void adjustIsOneTapFromTheCodeAndDoneLeadsBackToIt() {
		assertTrue(view(R.id.bar_adjust).isShown());
		view(R.id.bar_adjust).performClick();
		work();
		assertTrue(view(R.id.control_panel).isShown());
		assertFalse(isBarShown());
		assertFalse(editor().isCodeVisible());
		view(R.id.control_done).performClick();
		work();
		assertFalse(fullScreen().isActive());
		assertTrue(editor().isCodeVisible());
		assertTrue(view(R.id.bar_adjust).isShown());
	}

	@Test
	public void adjustIsAnActionOfThePictureOnlyWhileItIsAlone() {
		String adjust = screen.get().getString(R.string.adjust);
		assertFalse(actions(view(R.id.preview)).contains(adjust));
		button().performClick();
		work();
		assertTrue(actions(view(R.id.preview)).contains(adjust));
		fullScreen().end();
		work();
		assertFalse(actions(view(R.id.preview)).contains(adjust));
	}

	private static java.util.List<String> actions(View view) {
		var info = android.view.accessibility.AccessibilityNodeInfo.obtain();
		view.onInitializeAccessibilityNodeInfo(info);
		var node = androidx.core.view.accessibility
				.AccessibilityNodeInfoCompat.wrap(info);
		var delegate = androidx.core.view.ViewCompat
				.getAccessibilityDelegate(view);
		if (delegate != null) {
			delegate.onInitializeAccessibilityNodeInfo(view, node);
		}
		java.util.List<String> labels = new java.util.ArrayList<>();
		for (var action : node.getActionList()) {
			labels.add(String.valueOf(action.getLabel()));
		}
		return labels;
	}

	@Test
	public void adjustIsThereOnlyForAShaderWithControls() {
		button().performClick();
		work();
		assertTrue(view(R.id.bar_adjust).isShown());
		button().performClick();
		open("plain.frag");
		until("Adjust gone", () -> !offersAdjust());
		button().performClick();
		work();
		assertFalse(view(R.id.bar_adjust).isShown());
	}

	// Another run of the same files, asked for while the first build is on
	// its way to the engine, finds it there and hands nothing over: what the
	// first one offers to adjust has to be told all the same.
	@Test
	public void aSecondRunOnTheWayKeepsAdjust() {
		open("plain.frag");
		until("Adjust gone", () -> !offersAdjust());
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.of("controls.frag");
		Object before = files.build();
		files.open(files.key(), path, false);
		// One message at a time: the second run goes in right after the
		// first build is known, before anything further has come of it.
		Screens.untilJust("the first build", () -> files.build() != before &&
				path.equals(files.file().getPath()));
		files.run();
		until("Adjust offered", this::offersAdjust);
	}

	@Test
	public void theControlsOpenOverThePictureAndBackClosesThem() {
		View panel = view(R.id.control_panel);
		ViewGroup home = (ViewGroup) panel.getParent();
		Runnable[] ways = {
				() -> screen.get().getOnBackPressedDispatcher()
						.onBackPressed(),
				() -> screen.get().dispatchKeyEvent(new KeyEvent(
						KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)),
				() -> view(R.id.control_done).performClick()};
		for (Runnable close : ways) {
			button().performClick();
			if (!isBarShown()) {
				fullScreen().back(false);
			}
			assertTrue(isBarShown());
			view(R.id.bar_adjust).performClick();
			work();
			assertTrue(panel.isShown());
			assertNotSame(home, panel.getParent());
			assertFalse(isBarShown());
			assertEquals(View.VISIBLE, view(R.id.preview).getVisibility());

			close.run();
			work();
			assertEquals(View.GONE, panel.getVisibility());
			assertSame(home, panel.getParent());
			assertTrue(fullScreen().isActive());
			assertTrue(isBarShown());

			screen.get().getOnBackPressedDispatcher().onBackPressed();
			assertFalse(fullScreen().isActive());
			assertTrue(editor().isCodeVisible());
		}
	}

	// A message that goes meanwhile leaves the layout the panel came from.
	@Test
	public void aMessageMayGoWhileTheControlsAreOverThePicture() {
		Message.show(screen.get(), "Saved");
		work();
		button().performClick();
		view(R.id.bar_adjust).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(20));
		assertTrue(view(R.id.control_panel).isShown());
	}

	@Test
	public void leavingFullScreenClosesTheControls() {
		button().performClick();
		view(R.id.bar_adjust).performClick();
		fullScreen().end();
		work();
		assertFalse(fullScreen().isActive());
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		assertTrue(editor().isCodeVisible());
	}

	// Keys in use: what closes the panel must not leave the focus on the
	// bar's button, which is gone with Full screen.
	@Test
	public void leavingWithTheControlsOpenGivesTheCodeItsFocus() {
		keysInUse();
		View code = editor().findableCode();
		assertTrue(code.requestFocus());
		button().performClick();
		view(R.id.bar_adjust).performClick();
		work();
		fullScreen().end();
		work();
		assertTrue(code.isFocused());
	}

	@Test
	public void afterATouchBesideTheControlsEscapeFocusesNoHiddenButton() {
		keysInUse();
		button().performClick();
		view(R.id.bar_adjust).performClick();
		work();
		View picture = view(R.id.preview);
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			var event = MotionEvent.obtain(0, 0, action,
					picture.getWidth() / 2f, picture.getHeight() / 3f, 0);
			picture.dispatchTouchEvent(event);
			event.recycle();
		}
		screen.get().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_ESCAPE));
		work();
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		assertFalse(isBarShown());
		assertFalse(view(R.id.bar_adjust).isFocused());
	}

	// Android's bars come with an error, and by a stroke, and on Android 6
	// the panel need not hear of it: it keeps out of where they are also
	// while they are hidden.
	@Test
	public void doneStaysClearOfAndroidsBarsThatCome() {
		button().performClick();
		view(R.id.bar_adjust).performClick();
		fullScreen().setErrors(1);
		work();
		assertEquals(View.VISIBLE,
				view(R.id.full_screen_bars_ground).getVisibility());
		assertTrue(view(R.id.control_panel).isShown());
		// The last the panel hears, though the bars are there by now.
		view(R.id.control_panel).dispatchApplyWindowInsets(hiddenBars(63));
		// Laid out here: a frame would send the window's own insets, which
		// are empty.
		View decor = screen.get().getWindow().getDecorView();
		decor.measure(View.MeasureSpec.makeMeasureSpec(decor.getWidth(),
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(decor.getHeight(),
						View.MeasureSpec.EXACTLY));
		decor.layout(0, 0, decor.getWidth(), decor.getHeight());
		for (int id : new int[]{R.id.control_done, R.id.control_reset}) {
			View button = view(id);
			Rect at = new Rect(0, 0, button.getWidth(), button.getHeight());
			((ViewGroup) decor).offsetDescendantRectToMyCoords(button, at);
			assertFalse(at.isEmpty());
			assertTrue(at.bottom <= decor.getHeight() - 63);
			assertTrue(at.right <= decor.getWidth() - 63);
		}
	}

	// A navigation bar of size, below and at the side, that is hidden.
	private static WindowInsets hiddenBars(int size) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			// As Android 6 sends them: nothing taken, the stable ones kept.
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					ClassParameter.from(Rect.class, new Rect()),
					ClassParameter.from(Rect.class, null),
					ClassParameter.from(Rect.class,
							new Rect(0, 0, size, size)),
					ClassParameter.from(boolean.class, false));
		}
		return new WindowInsets.Builder()
				.setInsetsIgnoringVisibility(
						WindowInsets.Type.navigationBars(),
						android.graphics.Insets.of(0, 0, size, size))
				.setVisible(WindowInsets.Type.navigationBars(), false)
				.build();
	}

	private static void keysInUse() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void aTurnKeepsFullScreenAndTheControls() {
		button().performClick();
		view(R.id.bar_adjust).performClick();
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			work();
			assertTrue(fullScreen().isActive());
			assertTrue(view(R.id.control_panel).isShown());
			assertFalse(isBarShown());
		}
		view(R.id.control_done).performClick();
		assertTrue(isBarShown());
		screen.recreate();
		work();
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		fullScreen().end();
		assertTrue(editor().isCodeVisible());
		assertButton(true);
	}

	// Two turns at once, too: the second comes before the first build.
	@Test
	public void aTurnKeepsTheControlsWithWhatWasMoved() {
		adjust();
		Adjusting before = adjusting();
		Control control = before.controls().get(0);
		before.move(control, Control.Value.of(.75));
		screen.recreate();
		screen.recreate();
		until("the controls again", () ->
				view(R.id.control_panel).isShown());
		assertEquals(.75, adjusting().value(control).number(), 0);
		assertFalse(editor().isCodeVisible());
		view(R.id.control_done).performClick();
		assertTrue(editor().isCodeVisible());
	}

	@Test
	public void anotherFileAfterTheTurnHasNoControlsOpen() {
		adjust();
		screen.recreate();
		open("plain.frag");
		open("controls.frag");
		until("Adjust offered", this::offersAdjust);
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		assertTrue(editor().isCodeVisible());
	}

	// The turn's own panel waits for a build: another file's build is not it.
	@Test
	public void theControlsOfAnotherFileDoNotOpenForThoseOfATurn() {
		screen.recreate();
		Screens.awaitFirstFile(screen);
		ReflectionHelpers.setField(field(screen.get(), "screen"), "adjusts",
				true);
		open("more.frag");
		until("Adjust offered", this::offersAdjust);
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
	}

	// As under a question of the system's: paused, and not stopped.
	@Test
	public void aTurnWhilePausedKeepsTheControls() {
		adjust();
		screen.pause();
		screen.recreate();
		screen.resume();
		until("the controls again", () ->
				view(R.id.control_panel).isShown());
		assertFalse(editor().isCodeVisible());
	}

	// A new model, as after the end of the process.
	@Test
	public void theEndOfTheProcessClosesTheControls() {
		adjust();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		Screens.awaitFirstFile(screen);
		until("Adjust offered", this::offersAdjust);
		work();
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		assertTrue(editor().isCodeVisible());
	}

	private void adjust() {
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"openAdjust");
		work();
		assertTrue(view(R.id.control_panel).isShown());
	}

	private Adjusting adjusting() {
		return field(field(screen.get(), "screen"), "adjusting");
	}

	private void assertButton(boolean code) {
		assertTrue(button().isShown());
		assertTrue(button().isEnabled());
		assertEquals(code, ((CodeSwitch) button()).isChecked());
	}

	private boolean offersAdjust() {
		return view(R.id.bar_adjust).getVisibility() ==
				View.VISIBLE;
	}

	private boolean isBarShown() {
		return button().isShown();
	}

	private View button() {
		return view(R.id.bar_code);
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private FullScreen fullScreen() {
		Frame ui = field(screen.get(), "frame");
		return ui.fullScreen();
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private void open(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		files.open(files.key(), path, false);
		until("the file opened", () -> path.equals(files.file().getPath()));
		work();
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private static void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
	}

	private static void round() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
