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

	// A start with the eye closed: the first shader shows its picture, and
	// so does the next, until the eye is pressed.
	@Test
	public void aStartWithTheEyeClosedShowsPicturesUntilItIsPressed() {
		eye.restore("");
		assertTrue(eye.show(MAIN, false));
		assertTrue(eye.show(BLUR, true));
		// Pressed: the code shows from then on.
		assertFalse(eye.show(MAIN, false));
		assertFalse(eye.show(BLUR, false));
	}

	@Test
	public void aStartWithTheEyeClosedShowsAPageAsText() {
		eye.restore("");
		assertFalse(eye.show(README, false));
	}

	@Test
	public void aStartWithTheEyeOpenShowsCode() {
		assertFalse(eye.show(MAIN, false));
		assertFalse(eye.show(BLUR, false));
	}

	// A file with no picture of its own is shown with its code by the
	// screen; what one was looking at then is code, and the next shader
	// opens with it, as after a page's text.
	@Test
	public void aShaderAfterATextShownWithCodeOpensWithCode() {
		eye.restore("");
		assertTrue(eye.show(MAIN, false));
		assertTrue(eye.show("folder/notes.txt", true));
		// The screen showed the text: code is not hidden any more.
		assertFalse(eye.show(BLUR, false));
	}
}
