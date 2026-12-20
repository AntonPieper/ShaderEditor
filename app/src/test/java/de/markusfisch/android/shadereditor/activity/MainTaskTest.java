package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class MainTaskTest {
	private static final String MAIN = "pkg.MainActivity";

	@Test
	public void theTaskOfTheMainScreenIsFound() {
		assertEquals(7, MainTask.find(List.of(
				new MainTask.Task(3, "pkg.PreviewActivity", false),
				new MainTask.Task(7, MAIN, false)), 9, MAIN));
	}

	// The version before the icons were aliases left a task whose base
	// intent is the launcher entry.
	@Test
	public void aTaskStartedByALauncherEntryIsTheMainScreenToo() {
		assertEquals(4, MainTask.find(List.of(
				new MainTask.Task(4, "pkg.activity.SplashActivity", true)),
				9, MAIN));
	}

	@Test
	public void theTaskOfTheStartScreenItselfIsNotTheOne() {
		assertEquals(-1, MainTask.find(List.of(
				new MainTask.Task(9, "pkg.activity.IconFold", true)),
				9, MAIN));
	}

	@Test
	public void aScreenInItsOwnTaskIsNotTheMainScreen() {
		assertEquals(-1, MainTask.find(List.of(
				new MainTask.Task(3, "pkg.PreviewActivity", false)),
				9, MAIN));
	}
}
