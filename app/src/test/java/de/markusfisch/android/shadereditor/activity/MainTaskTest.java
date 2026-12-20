package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MainTaskTest {
	private static final String MAIN = "pkg.MainActivity";

	private static boolean is(int id, String component, boolean launcher,
			int activities) {
		return MainTask.is(new MainTask.Task(id, component, launcher,
				activities), 9, MAIN);
	}

	@Test
	public void theTaskOfTheMainScreenIsOne() {
		assertEquals(true, is(7, MAIN, false, 2));
		assertEquals(false, is(3, "pkg.PreviewActivity", false, 1));
	}

	// The version before the icons were aliases left a task whose base
	// intent is the launcher entry.
	@Test
	public void aTaskStartedByALauncherEntryIsOneToo() {
		assertEquals(true, is(4, "pkg.activity.SplashActivity", true, 1));
	}

	@Test
	public void theTaskOfTheStartScreenItselfIsNot() {
		assertEquals(false, is(9, "pkg.activity.IconFold", true, 1));
	}

	// Left by Back, it only stays in Recents: bringing it forward would
	// start the file it was opened with again.
	@Test
	public void aTaskWithoutAnActivityIsNot() {
		assertEquals(false, is(7, MAIN, false, 0));
	}
}
