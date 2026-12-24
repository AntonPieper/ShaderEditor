package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.Build;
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
import java.util.function.BooleanSupplier;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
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
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("controls.frag");
		until(this::offersAdjust);
	}

	@Test
	public void theButtonOfAShaderIsFullScreenWithOneTap() {
		assertButton(R.string.full_screen);
		assertTrue(editor().isCodeVisible());
		button().performClick();
		assertTrue(fullScreen().isActive());
		// The same place brings the code back.
		assertButton(R.string.full_screen_end);
		button().performClick();
		assertFalse(fullScreen().isActive());
		assertTrue(editor().isCodeVisible());
		assertButton(R.string.full_screen);
	}

	@Test
	public void aMarkdownFileHasItsPageInTheStateAndNoPicture() {
		open("notes.md");
		MaterialButton state = view(R.id.shader_bar).findViewById(
				R.id.bar_state);
		assertEquals(View.VISIBLE, state.getVisibility());
		assertEquals(screen.get().getString(R.string.markdown_show_rendered),
				state.getText().toString());
		state.performClick();
		assertEquals(screen.get().getString(R.string.markdown_show_text),
				state.getText().toString());
		assertFalse(fullScreen().isActive());
		assertFalse(editor().isCodeVisible());
		open("plain.frag");
		assertEquals(View.GONE, state.getVisibility());
		assertButton(R.string.full_screen);
		assertTrue(editor().isCodeVisible());
	}

	@Test
	public void withoutAPictureThereIsNothingToTap() {
		ShaderViewManager pictures = field(screen.get(), "shaderViewManager");
		pictures.showNothing();
		assertFalse(button().isEnabled());
		pictures.setShader("void main() {}", 1f);
		assertButton(R.string.full_screen);
	}

	@Test
	public void adjustIsThereOnlyForAShaderWithControls() {
		button().performClick();
		work();
		assertTrue(view(R.id.full_screen_foot_adjust).isShown());
		button().performClick();
		open("plain.frag");
		until(() -> !offersAdjust());
		button().performClick();
		work();
		assertFalse(view(R.id.full_screen_foot_adjust).isShown());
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
			view(R.id.full_screen_foot_adjust).performClick();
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
		view(R.id.full_screen_foot_adjust).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(20));
		assertTrue(view(R.id.control_panel).isShown());
	}

	@Test
	public void leavingFullScreenClosesTheControls() {
		button().performClick();
		view(R.id.full_screen_foot_adjust).performClick();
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
		view(R.id.full_screen_foot_adjust).performClick();
		work();
		fullScreen().end();
		work();
		assertTrue(code.isFocused());
	}

	@Test
	public void afterATouchBesideTheControlsEscapeFocusesNoHiddenButton() {
		keysInUse();
		button().performClick();
		view(R.id.full_screen_foot_adjust).performClick();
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
		assertFalse(view(R.id.full_screen_foot_adjust).isFocused());
	}

	// Android's bars come with an error, and by a stroke, and on Android 6
	// the panel need not hear of it: it keeps out of where they are also
	// while they are hidden.
	@Test
	public void doneStaysClearOfAndroidsBarsThatCome() {
		button().performClick();
		view(R.id.full_screen_adjust).performClick();
		fullScreen().setErrors(1);
		work();
		assertTrue(isBarShown());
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
	public void aTurnKeepsFullScreenAndClosesTheControls() {
		button().performClick();
		view(R.id.full_screen_foot_adjust).performClick();
		screen.recreate();
		work();
		assertTrue(fullScreen().isActive());
		assertEquals(View.GONE, view(R.id.control_panel).getVisibility());
		assertTrue(isBarShown());
		fullScreen().end();
		assertTrue(editor().isCodeVisible());
		assertButton(R.string.full_screen);
	}

	private void assertButton(int name) {
		assertTrue(button().isShown());
		assertTrue(button().isEnabled());
		assertEquals(screen.get().getString(name),
				String.valueOf(button().getContentDescription()));
	}

	private boolean offersAdjust() {
		return view(R.id.full_screen_foot_adjust).getVisibility() ==
				View.VISIBLE;
	}

	private boolean isBarShown() {
		return button().isShown();
	}

	private View button() {
		return view(R.id.bar_picture);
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
		until(() -> path.equals(files.file().getPath()));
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

	private static void until(BooleanSupplier done) {
		for (int i = 0; i < ROUNDS && !done.getAsBoolean(); ++i) {
			round();
		}
		assertTrue(done.getAsBoolean());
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
