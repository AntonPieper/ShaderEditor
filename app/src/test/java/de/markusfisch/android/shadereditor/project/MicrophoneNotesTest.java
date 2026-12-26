package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.editor.InsertTexture;

public class MicrophoneNotesTest {
	private static String library(String name) throws IOException {
		File file = new File("src/debug/assets/libraries/spectrum/" + name);
		if (!file.isFile()) {
			file = new File("app/" + file.getPath());
		}
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void theStatementAsksForAPassOfTheLibrary() {
		assertEquals("notes.frag", MicrophoneNotes.asked(
				MicrophoneNotes.notes("microphone")));
		assertEquals("notes-sound.frag",
				MicrophoneNotes.asked(MicrophoneNotes.notes("sound")));
		assertNull(MicrophoneNotes.asked(MicrophoneNotes.samples("sound")));
		// Named for its pass, as the text allows.
		assertEquals("uniform sampler2D notes;", InsertTexture.named(
				MicrophoneNotes.notes("microphone"), "")
				.statement().split("\n")[1]);
		assertEquals(MicrophoneNotes.samples("microphone"), InsertTexture.named(
				MicrophoneNotes.samples("microphone"), "").statement());
	}

	@Test
	public void thePassesOfTheSoundDifferInTheSourceOnly() throws IOException {
		assertEquals(code("fft.frag").replace("input microphone", "input sound"),
				code("fft-sound.frag"));
		assertEquals(code("notes.frag").replace("\"fft.frag\"",
				"\"fft-sound.frag\""), code("notes-sound.frag"));
	}

	private static String code(String name) throws IOException {
		return library(name).replaceAll("(?m)^///.*\n", "");
	}
}
