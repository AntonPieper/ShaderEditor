package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EyeTest {
	private static final String README = "folder/README.md";
	private static final String NOTES = "folder/lib/Notes.markdown";
	private static final String MAIN = "folder/main.frag";
	private static final String BLUR = "folder/blur.glsl";
	private static final String DATABASE = "";

	private final Eye eye = new Eye();

	@Test
	public void onlyMarkdownFilesHaveAPage() {
		assertTrue(Eye.renders(README));
		assertTrue(Eye.renders("folder/README.MD"));
		assertTrue(Eye.renders(NOTES));
		assertTrue(Eye.renders("folder/a.MarkDown"));
		assertFalse(Eye.renders(MAIN));
		assertFalse(Eye.renders("folder.md/main.frag"));
		assertFalse(Eye.renders("folder/notes.txt"));
		assertFalse(Eye.renders("folder/md"));
		assertFalse(Eye.renders(DATABASE));
	}

	@Test
	public void aFileShownAgainKeepsWhatTheEyeSwitchedTo() {
		assertFalse(eye.show(README, false));
		assertTrue(eye.show(README, true));
		assertFalse(eye.show(README, false));
	}

	@Test
	public void anotherFileStartsAsText() {
		eye.show(README, false);
		assertFalse(eye.show(NOTES, true));
		assertFalse(eye.show(MAIN, true));
		assertFalse(eye.show(README, true));
		assertFalse(eye.show(DATABASE, true));
		// The same name in another folder is another file.
		eye.show(README, false);
		assertFalse(eye.show("other/README.md", true));
	}

	@Test
	public void codeHiddenOverThePictureStaysHidden() {
		eye.show(MAIN, false);
		assertTrue(eye.show(BLUR, true));
		assertTrue(eye.show(DATABASE, true));
		assertTrue(eye.show(MAIN, true));
		assertFalse(eye.show(BLUR, false));
	}

	// The screen made again shows its code until the file is back.
	@Test
	public void aRotationKeepsTheMode() {
		eye.restore(README);
		assertTrue(eye.restores());
		assertTrue(eye.show(README, false));
		assertFalse(eye.restores());
		// Once: switched back to text, it stays text.
		assertFalse(eye.show(README, false));
	}

	// A link in a page, or Back to the page it was in.
	@Test
	public void aPageLinkedFromAPageIsAPage() {
		eye.show(README, true);
		eye.follow(NOTES);
		// The page it is in may be shown again before.
		assertTrue(eye.show(README, true));
		assertTrue(eye.show(NOTES, true));
		// Once: switched to text, it stays text.
		assertFalse(eye.show(NOTES, false));

		// A shader has no page: its code shows.
		eye.show(README, true);
		eye.follow(MAIN);
		assertFalse(eye.show(MAIN, true));

		// Opened another way, it starts as text.
		eye.follow(NOTES);
		eye.follow(null);
		assertFalse(eye.show(NOTES, false));
	}

	@Test
	public void aRotationKeepsHiddenCodeHidden() {
		eye.restore(MAIN);
		assertTrue(eye.show(MAIN, false));
	}

	@Test
	public void anotherFileThanTheOneBeforeTheRotationStartsAsText() {
		eye.restore(README);
		assertFalse(eye.show(NOTES, false));
		assertFalse(eye.restores());
	}

	private static final String OWN = "own/main.frag";
	private static final String OWN_TWO = "own/other.frag";
	private static final String EX = "examples/Glow.frag";
	private static final String EX_TWO = "examples/Ink.frag";
	private static final String EX_LIB = "examples/lib/noise.glsl";

	private boolean tapExample(String file, boolean hidden) {
		return eye.show(file, hidden, true, true);
	}

	// What the screen does for a tap that is not told "text" later: from
	// the code shown it hides, and nothing else happens.
	@Test
	public void aTapOnAnExampleShowsItsPictureAtOnce() {
		eye.show(OWN, false);
		assertTrue(tapExample(EX, false));
	}

	@Test
	public void fromPictureToPictureNothingChanges() {
		eye.show(OWN, false);
		tapExample(EX, false);
		// The code is hidden now: the answer is what the screen has, so
		// nothing is toggled and nothing is told.
		assertTrue(tapExample(EX_TWO, true));
	}

	@Test
	public void aTapOnTheNextExampleShowsItsPictureAlsoAfterTheCodeWasLookedAt() {
		eye.show(OWN, false);
		tapExample(EX, false);
		assertTrue(tapExample(EX_TWO, false));
	}

	@Test
	public void ownFilesKeepTheStateTheyHad() {
		eye.show(OWN, false);
		tapExample(EX, false);
		assertFalse(eye.show(OWN_TWO, true, false, true));

		eye.show(OWN, true);
		tapExample(EX, true);
		assertTrue(eye.show(OWN_TWO, false, false, true));
	}

	@Test
	public void anyOtherWayToAFileOfThePlaceShowsItsText() {
		eye.show(OWN, false);
		tapExample(EX, false);
		assertFalse(eye.show(EX_LIB, true, true, false));
	}

	@Test
	public void theSameFileShownAgainKeepsWhatIsOnTheScreen() {
		eye.show(OWN, false);
		tapExample(EX, false);
		assertTrue(eye.show(EX, true, true, false));
		assertFalse(eye.show(EX, false, true, false));
	}

	@Test
	public void aMarkdownFileOfThePlaceIsItsPageNotThePicture() {
		eye.show(OWN, false);
		assertFalse(eye.show("examples/README.md", false, true, true));
	}

	@Test
	public void withoutAPictureTheCodeStaysAsToday() {
		eye.show(OWN, false);
		assertFalse(eye.show(EX, false, false, true));
	}

	@Test
	public void aCopyDoesNotJumpAndTheNextOpenedFileIsOwnAgain() {
		eye.show(OWN, false);
		tapExample(EX, false);
		// Shown, not tapped, with the picture alone on the screen.
		assertTrue(eye.show("own/Glow.frag", true, false, false));
		assertFalse(eye.show(OWN_TWO, true, false, true));
	}

	@Test
	public void aRotationKeepsWhatWasKept() {
		eye.show(OWN, true);
		tapExample(EX, true);
		Eye again = new Eye();
		again.restoreState(eye.file(), eye.away(), eye.ownHidden());
		// What was on the screen is hidden code, the example first.
		assertTrue(again.show(EX, true, true, false));
		assertTrue(again.show(OWN_TWO, false, false, true));
	}

	// A process that died has no listing of places: the project says
	// where it comes from, and the state it saved is all the eye has.
	@Test
	public void anExampleRestoredFirstThenAnOwnFile() {
		Eye again = new Eye();
		again.restoreState(EX, true, false);
		assertTrue(again.show(EX, true, true, false));
		assertFalse(again.show(OWN, true, false, true));
	}
}
