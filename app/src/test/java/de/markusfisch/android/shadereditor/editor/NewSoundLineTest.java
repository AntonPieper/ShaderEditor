package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class NewSoundLineTest {
	private static final ProjectPath MAIN = ProjectPath.of("Sun/main.frag");

	@Test
	public void theLineOfASoundIsFoundOnlyWhereItHolds() {
		assertEquals(ProjectPath.of("Sun/a b.frag"), NewSound.in(
				"  #  pragma se sound \"a b.frag\" // mine\n", MAIN).paths().get(0));
		assertNull(NewSound.in("// #pragma se sound \"a.frag\"\n" +
				"/*\n#pragma se sound \"b.frag\"\n*/\n" +
				"#pragma se input \"c.frag\"\n", MAIN));
	}

	@Test
	public void aBrokenPathIsALineAndASampleCountMakesASound() {
		assertTrue(NewSound.in("#pragma se sound a.frag\n", MAIN)
				.paths().isEmpty());
		var unclosed = NewSound.in("\n#pragma se sound \"a.frag\n", MAIN);
		assertTrue(unclosed.paths().isEmpty());
		// New sound goes there.
		assertEquals(2, unclosed.diagnostics().get(0).line());
		assertNull(NewSound.in("#pragma se soundless \"a.frag\"\n", MAIN));
		assertTrue(NewSound.isSound("uniform highp int soundPosition;\n"));
		assertFalse(NewSound.isSound("// uniform int soundPosition;\n" +
				"uniform int soundRate;\n"));
	}

	@Test
	public void aSongsNameHasOneEndingAndFitsIntoTheLine() {
		assertEquals("a_b c.MP3", NewSound.songName(" a\"b\nc.MP3", ".mp3"));
		assertEquals("song.mp3", NewSound.songName(null, ".mp3"));
		assertEquals("a.wma", NewSound.songName("a.WMA", ".wma"));
		// No name of a shader or a picture for a sound.
		assertEquals("a.mp3", NewSound.songName("a.frag", ".mp3"));
		assertEquals("a.audio", NewSound.songName("a", ""));
		assertEquals("a.b", NewSound.title("a.b.mp3"));
	}

	@Test
	public void aSongIsNamedInTheLineThereIs() {
		assertEquals("// é\n#pragma se sound \"b.mp3\" // x\nvoid",
				named("// é\n#pragma se sound \"a.frag\" // x\nvoid"));
		assertEquals("#pragma se sound \"b.mp3\"",
				named("#pragma se sound a.frag"));
		assertEquals("#version 300 es\n#pragma se sound \"b.mp3\"\nvoid",
				named("#version 300 es\n#pragma se sound \"a.mp3\nvoid"));
		assertEquals("// \"c\"\n#pragma se sound \"b.mp3\"\n",
				named("// \"c\"\n#pragma se sound\n"));
		assertTrue(named("void main() {}\n").contains(
				"#pragma se sound \"b.mp3\"\n"));
	}

	@Test
	public void itsLineIsTakenOutWithItsLineBreak() {
		assertEquals("a\nb", removed("a\n#pragma se sound \"b.mp3\" // x\nb"));
		assertEquals("a\n", removed("a\n#pragma se sound \"b.mp3\""));
		assertNull(NewSound.remove("a\n", MAIN));
	}

	private static String removed(String text) {
		NewSound.Edit edit = NewSound.remove(text, MAIN);
		return text.substring(0, edit.start()) + text.substring(edit.end());
	}

	private static String named(String text) {
		NewSound.Edit edit = NewSound.name(text, MAIN, "b.mp3");
		return text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
	}

	@Test
	public void onlyALineOfASoundFileIsASongs() {
		assertTrue(NewSound.isSong(NewSound.in(
				"#pragma se sound \"a.mp3\"\n", MAIN)));
		assertFalse(NewSound.isSong(NewSound.in(
				"#pragma se sound \"a.frag\"\n", MAIN)));
		assertFalse(NewSound.isSong(NewSound.in(
				"#pragma se sound a.mp3\n", MAIN)));
		assertFalse(NewSound.isSong(null));
	}

	@Test
	public void theNameIsTheShadersAndFree() {
		var folder = new Naming(List.of("Meins sound.frag"));
		assertEquals("Meins sound 2.frag", NewSound.name(folder,
				"Meins.frag"));
		assertEquals("a_b sound.frag", NewSound.name(folder, "a\"b.glsl"));
		assertEquals("Ünicode 🌊 sound.frag", NewSound.name(folder,
				"Ünicode 🌊"));
	}
}
