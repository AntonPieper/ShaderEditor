package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.widget.CodeView;

// Where the code is scrolled to after the screen was turned there and back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h640dp-port")
public class ScrollAfterTurnTest {
	private static final String PORTRAIT = "w360dp-h640dp-port";
	private static final String LANDSCAPE = "w640dp-h360dp-land";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws Exception {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		CodeView code = code();
		var document = code.getDocument();
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < 200; ++i) {
			lines.append("// line ").append(i).append('\n');
		}
		document.replace(0, document.text().length(), Text.of(lines.toString()));
		// Low in the portrait screen, below what the landscape one shows.
		int caret = document.text().lineStart(
				code.getHeight() * 3 / 4 / code.getLineHeight());
		document.select(caret, caret);
		code.requestFocus();
		code.scrollTo(0, 0);
		idle();
	}

	@Test
	public void theTopLineStaysWhileNothingWasDone() throws Exception {
		assertEquals(0, code().getScrollY());
		turn(LANDSCAPE);
		// The landscape screen goes to the caret.
		assertNotEquals(0, code().getScrollY());
		turn(PORTRAIT);
		assertEquals(0, code().getScrollY());
	}

	@Test
	public void aScrollInBetweenIsKept() throws Exception {
		turn(LANDSCAPE);
		code().scrollTo(0, 100 * code().getLineHeight());
		turn(PORTRAIT);
		assertTrue(code().getScrollY() > 50 * code().getLineHeight());
	}

	@Test
	public void typingInBetweenKeepsTheCaretSeen() throws Exception {
		turn(LANDSCAPE);
		CodeView code = code();
		var document = code.getDocument();
		int caret = document.text().lineStart(150);
		document.select(caret, caret);
		code.bringCaretIntoView();
		turn(PORTRAIT);
		assertTrue(code().getScrollY() > 50 * code().getLineHeight());
	}

	private CodeView code() throws Exception {
		return KeysStepAsideTest.shownCode(screen.get());
	}

	private void turn(String qualifiers) throws Exception {
		RuntimeEnvironment.setQualifiers("+" + qualifiers);
		screen.recreate();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		idle();
		// As on a phone: what stands round the code comes after its first
		// layout and takes room from it, and it goes to its caret then.
		CodeView code = code();
		code.layout(code.getLeft(), code.getTop(), code.getRight(),
				code.getBottom() - code.getLineHeight());
		idle();
	}

	private static void idle() {
		for (int i = 0; i < 6; ++i) {
			ShadowLooper.idleMainLooper();
		}
	}
}
