package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertFalse;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import leakcanary.LeakCanary;

@RunWith(RobolectricTestRunner.class)
@Config(application = ShaderEditorApp.class)
public class DebugToolsTest {
	// With notifications on, it asks for them whenever it first wants one.
	@Test
	public void theLeakFinderDoesNotAskToNotify() {
		assertFalse(LeakCanary.getConfig().getShowNotifications());
	}
}
