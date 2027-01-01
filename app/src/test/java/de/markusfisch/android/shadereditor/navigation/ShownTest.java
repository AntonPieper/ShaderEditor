package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.Copies.On;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Where Wallpaper sets a file without a question.
public class ShownTest {
	private static final ProjectPath AURORA = ProjectPath.of("Aurora.frag");
	private static final ProjectPath CLOCK = ProjectPath.of("Clock.frag");
	private static final ProjectPath THIRD = ProjectPath.of("Third.frag");

	@Test
	public void oneForBothIsNeverAsked() {
		Shown one = new Shown(AURORA, AURORA, false);
		assertEquals(On.BOTH, one.on(AURORA));
		assertEquals(On.BOTH, one.on(THIRD));
		assertEquals(On.BOTH, one.on(null));
		assertNull(one.onlyLocked());
		assertEquals(On.BOTH, new Shown(null, null, false).on(THIRD));
	}

	@Test
	public void withTwoOnlyAThirdIsAsked() {
		Shown two = new Shown(AURORA, CLOCK, true);
		assertEquals(On.HOME, two.on(AURORA));
		assertEquals(On.LOCK, two.on(CLOCK));
		assertNull(two.on(THIRD));
		// Of no file of the library.
		assertNull(two.on(null));
		assertEquals(CLOCK, two.onlyLocked());
	}

	@Test
	public void ofGoneFilesTheThirdIsAsked() {
		Shown gone = new Shown(null, null, true);
		assertNull(gone.on(null));
		assertNull(gone.on(THIRD));
		assertNull(gone.onlyLocked());
	}
}
