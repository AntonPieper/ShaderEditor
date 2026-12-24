package de.markusfisch.android.shadereditor.view;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SoftKeyboardTest {
	// With a hardware keyboard Gboard's window stays, of no height or as a
	// low bar; a floating keyboard has no height either.
	@Test
	public void aWindowOfNoHeightIsNoKeyboardBesideAHardwareOne() {
		assertOpen(true, false, 800, true);
		assertOpen(true, false, 0, true);
		assertOpen(false, false, 0, false);
		assertOpen(true, true, 800, true);
		assertOpen(true, true, 120, true);
		assertOpen(true, true, 0, false);
		assertOpen(false, true, 0, false);
	}

	private static void assertOpen(boolean visible, boolean hardware,
			int height, boolean open) {
		Context context = RuntimeEnvironment.getApplication();
		Configuration config = context.getResources().getConfiguration();
		config.keyboard = hardware
				? Configuration.KEYBOARD_QWERTY
				: Configuration.KEYBOARD_NOKEYS;
		config.hardKeyboardHidden = hardware
				? Configuration.HARDKEYBOARDHIDDEN_NO
				: Configuration.HARDKEYBOARDHIDDEN_YES;
		View view = new View(context) {
			@Override
			public WindowInsets getRootWindowInsets() {
				return new WindowInsets.Builder()
						.setInsets(WindowInsets.Type.ime(),
								Insets.of(0, 0, 0, height))
						.setVisible(WindowInsets.Type.ime(), visible)
						.build();
			}
		};
		assertEquals(visible + " " + hardware + " " + height, open,
				SoftKeyboard.isOpen(view));
	}
}
