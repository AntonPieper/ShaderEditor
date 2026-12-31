package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowViewRootImpl;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.Frame;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.Message;

// A view that asked for a layout and did not get it stops what is asked for
// below it: the screen stands still from then on. Android 6 and 9 hand on the
// insets after measuring as the system bars come or go, so nobody may ask
// there for insets that are the same.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w411dp-h891dp-port-420dpi",
		shadows = {NoViewKeepsAskingTest.Root.class,
				NoViewKeepsAskingTest.Keyboard.class})
public class NoViewKeepsAskingTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	// As Android 6 does for a window laid out under its bars: the insets stay
	// as they are, only the window's flags say whether a bar is there.
	@Implements(className = "android.view.ViewRootImpl",
			isInAndroidSdk = false)
	public static class Root extends ShadowViewRootImpl {
		static final Rect bars = new Rect();
		static final Rect last = new Rect();
		static final List<String> asked = new ArrayList<>();
		static int handedOn;

		@RealObject
		private Object real;

		@Implementation
		protected WindowInsets getWindowInsets(boolean force) {
			Rect stable = new Rect(bars);
			stable.bottom = Math.min(stable.bottom, NAVIGATION);
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					from(Rect.class, new Rect(bars)),
					from(Rect.class, new Rect()),
					from(Rect.class, stable),
					from(boolean.class, false));
		}

		@Implementation
		protected void dispatchApplyInsets(View host) {
			List<View> before = asking(host);
			Shadow.directlyOn(real, "android.view.ViewRootImpl",
					"dispatchApplyInsets", from(View.class, host));
			if (last.equals(bars)) {
				++handedOn;
				for (View view : asking(host)) {
					// Those above only pass it on.
					if (!before.contains(view) && !passesOn(view)) {
						asked.add(name(view));
					}
				}
			}
			last.set(bars);
		}
	}

	private static final int NAVIGATION = 126;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws Exception {
		Root.bars.set(0, 63, 0, NAVIGATION);
		Root.last.setEmpty();
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		Files.write(new File(folder, "plain.frag").toPath(),
				"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		// Full screen begins without its bar, and hides Android's.
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		awaitPicture();
		Root.asked.clear();
		Root.handedOn = 0;
	}

	@After
	public void end() {
		Keyboard.open = false;
	}

	@Test
	public void codeAwayBackAndCode() {
		tap(R.id.bar_code);
		back();
		tap(R.id.bar_code);
		theBarFollows();
		tap(R.id.bar_shaders);
		back();
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	@Test
	public void codeAwayAndBackAtOnce() {
		tap(R.id.bar_code);
		tap(R.id.bar_code);
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	// The insets stay, so the strip behind Android's bar stays as high.
	@Test
	public void nothingIsLeftOnThePictureAtTheFoot() {
		View strip = view(R.id.navbar);
		assertEquals(NAVIGATION, strip.getHeight());
		assertEquals(1, strip.getAlpha(), 0);
		tap(R.id.bar_code);
		assertEquals(0, strip.getAlpha(), 0);
		screen.recreate();
		awaitPicture();
		strip = view(R.id.navbar);
		assertEquals(0, strip.getAlpha(), 0);
		tap(R.id.bar_code);
		assertEquals(NAVIGATION, strip.getHeight());
		assertEquals(1, strip.getAlpha(), 0);
		nobodyAskedForTheSameInsets();
	}

	// The pass may be somebody else's, as the shader's, which stands beside
	// the screen: nothing of the screen is measured in it.
	@Test
	public void theBarsComeWithALayoutOfTheShader() {
		tap(R.id.bar_code);
		view(R.id.preview).requestLayout();
		tap(R.id.bar_code);
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	@Test
	@Config(qualifiers = "w891dp-h411dp-land-420dpi")
	public void sideways() {
		Root.bars.set(0, 63, NAVIGATION, 0);
		handOn();
		Root.asked.clear();
		tap(R.id.bar_code);
		view(R.id.preview).requestLayout();
		tap(R.id.bar_code);
		theBarFollows();
		tap(R.id.bar_names);
		back();
		tap(R.id.bar_shaders);
		back();
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	@Test
	public void theSheetOpenAndClosed() {
		tap(R.id.bar_names);
		tap(R.id.sheet_more);
		back();
		back();
		tap(R.id.bar_code);
		tap(R.id.bar_names);
		back();
		tap(R.id.bar_code);
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	@Test
	public void aTurnInFullScreen() {
		tap(R.id.bar_code);
		screen.recreate();
		awaitPicture();
		// The new screen still reads the library and the folder's names,
		// and tells the bar the open file's after each.
		settle();
		assertTrue(isFull());
		tap(R.id.bar_code);
		assertFalse(isFull());
		theBarFollows();
	}

	@Test
	public void theKeyboard() {
		keyboard(true);
		keyboard(false);
		theBarFollows();
		tap(R.id.bar_code);
		tap(R.id.bar_code);
		theBarFollows();
		nobodyAskedForTheSameInsets();
	}

	@Test
	public void aMessageWithUndo() {
		Snackbar message = Message.make(screen.get(), "gone",
				Snackbar.LENGTH_INDEFINITE).setAction(R.string.undo, v -> {
				});
		message.show();
		rests();
		tap(R.id.bar_code);
		tap(R.id.bar_code);
		message.dismiss();
		rests();
		theBarFollows();
	}

	private void nobodyAskedForTheSameInsets() {
		assertTrue(Root.handedOn > 0);
		assertEquals(List.of(), Root.asked);
	}

	// A name that needs another size is laid out in it.
	private void theBarFollows() {
		TextView name = screen.get().findViewById(R.id.bar_name);
		for (String shown : new String[]{"a", "a-longer.frag"}) {
			ReflectionHelpers.<Frame>getField(screen.get(), "frame")
					.showOpen(shown, null, List.of(), false);
			rests();
			assertEquals(shown, String.valueOf(name.getText()));
			assertFalse(name.isLayoutRequested());
		}
	}

	private void keyboard(boolean open) {
		Keyboard.open = open;
		Root.bars.bottom = open ? 883 : NAVIGATION;
		handOn();
	}

	private void handOn() {
		screen.get().getWindow().getDecorView().requestApplyInsets();
		rests();
	}

	// Without one there is no Full screen, and its switch is off.
	private void awaitPicture() {
		Screens.until("the picture is there",
				() -> view(R.id.bar_code).isEnabled());
		rests();
	}

	// Until no thread of the app has work and nothing is due here.
	private void settle() {
		var main = Shadows.shadowOf(Looper.getMainLooper());
		do {
			main.idle();
			Object queue = ReflectionHelpers.getStaticField(Projects.class,
					"QUEUE");
			Screens.finishThreads(List.of(screen.get(), queue));
		} while (!main.isIdle());
	}

	private boolean isFull() {
		return ReflectionHelpers.<Frame>getField(screen.get(), "frame")
				.fullScreen().isActive();
	}

	private void tap(int id) {
		assertTrue(name(view(id)), view(id).isEnabled());
		view(id).performClick();
		rests();
	}

	private void back() {
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		rests();
	}

	private void rests() {
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
		List<String> left = new ArrayList<>();
		for (View view : asking(screen.get().getWindow().getDecorView())) {
			left.add(name(view));
		}
		assertEquals(List.of(), left);
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private static List<View> asking(View root) {
		List<View> asking = new ArrayList<>();
		collect(root, asking);
		return asking;
	}

	// Who is gone is not laid out and may ask until it comes.
	private static void collect(View view, List<View> asking) {
		if (view.getVisibility() == View.GONE) {
			return;
		}
		if (view.isLayoutRequested()) {
			asking.add(view);
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), asking);
			}
		}
	}

	private static boolean passesOn(View view) {
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				if (group.getChildAt(i).isLayoutRequested()) {
					return true;
				}
			}
		}
		return false;
	}

	private static String name(View view) {
		return view.toString();
	}
}
