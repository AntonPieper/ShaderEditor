package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.InsertTexture;

public class MicrophoneNotesTest {
	private static final String LINES = "#pragma se input \"MicrophoneNotes.frag\"\n"
			+ "uniform sampler2D notes;";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private static String asset(String name) throws IOException {
		File file = new File("src/main/assets/microphone/" + name);
		if (!file.isFile()) {
			file = new File("app/src/main/assets/microphone/" + name);
		}
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	private AppTextures.Brought bring(String edited) throws IOException {
		return bring(edited, "MicrophoneNotes.frag");
	}

	private AppTextures.Brought bring(String edited, String pass)
			throws IOException {
		return MicrophoneNotes.bring(new DirectoryProjectFiles(
						temp.getRoot()), ProjectPath.parse(edited).value(),
				pass, asset(pass), asset("spectrum.glsl"));
	}

	private void put(String path, String text) throws IOException {
		File file = new File(temp.getRoot(), path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String text(String path) throws IOException {
		return new String(Files.readAllBytes(
				new File(temp.getRoot(), path).toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void theTwoFilesAreWrittenBesideTheShader() throws IOException {
		var brought = bring("a/main.frag");
		assertEquals(LINES, brought.text());
		assertEquals(asset("spectrum.glsl"), text("a/lib/spectrum.glsl"));
		assertEquals(asset("MicrophoneNotes.frag"),
				text("a/MicrophoneNotes.frag"));
	}

	@Test
	public void filesWithTheSameTextAreUsedAsTheyAre() throws IOException {
		bring("main.frag");
		File pass = new File(temp.getRoot(), "MicrophoneNotes.frag");
		long stamp = pass.lastModified() - 5000;
		assertTrue(pass.setLastModified(stamp));
		assertEquals(LINES, bring("main.frag").text());
		assertEquals(stamp, pass.lastModified());
		assertEquals(2, temp.getRoot().list().length);
		assertEquals(1, new File(temp.getRoot(), "lib").list().length);
	}

	@Test
	public void anotherFileOfThatNameIsNeverWrittenOver() throws IOException {
		put("MicrophoneNotes.frag", "mine");
		put("lib/spectrum.glsl", "mine too");
		var brought = bring("main.frag");
		assertEquals("mine", text("MicrophoneNotes.frag"));
		assertEquals("mine too", text("lib/spectrum.glsl"));
		assertEquals(LINES.replace("MicrophoneNotes.frag",
				"MicrophoneNotes 2.frag"), brought.text());
		assertEquals(asset("spectrum.glsl"), text("lib/spectrum 2.glsl"));
		assertEquals(asset("MicrophoneNotes.frag").replace("lib/spectrum.glsl",
				"lib/spectrum 2.glsl"), text("MicrophoneNotes 2.frag"));
		// Asked again, those two are used.
		assertEquals(brought.text(), bring("main.frag").text());
	}

	@Test
	public void whereNothingCanBeWrittenNothingIsPlaced() throws IOException {
		assertTrue(temp.getRoot().setWritable(false));
		try {
			var brought = bring("main.frag");
			assertNull(brought.text());
			assertNotNull(brought.problem());
		} finally {
			temp.getRoot().setWritable(true);
		}
	}

	@Test
	public void theNotesPassRunsByItselfAndForBothVersions()
			throws IOException {
		bring("main.frag");
		for (String version : new String[]{"", "#version 300 es\n"}) {
			String output = version.isEmpty()
					? "gl_FragColor = vec4(texture2D(notes, uv).g);"
					: "o = vec4(texture(notes, uv).g);";
			put("main.frag", version + "precision highp float;\n"
					+ (version.isEmpty() ? "" : "out vec4 o;\n")
					+ "uniform vec2 resolution;\n" + LINES + "\n"
					+ "void main() {\nvec2 uv = gl_FragCoord.xy / resolution;\n"
					+ output + "\n}\n");
			for (String entry : new String[]{"MicrophoneNotes.frag",
					"main.frag"}) {
				var preparation = Preparation.prepare(
						new DirectoryProjectFiles(temp.getRoot()),
						ProjectPath.parse(entry).value(), ProjectLimits.DEFAULT,
						BuiltinNames.ALL);
				assertEquals(entry + " " + version, List.of(),
						preparation.diagnostics());
				assertNotNull(preparation.plan());
			}
		}
	}

	@Test
	public void theSamplerIsNamedFromWhatTheTextUses() {
		assertEquals("uniform sampler2D microphoneNotes;",
				InsertTexture.named(LINES, "").statement().split("\n")[1]);
		assertEquals("uniform highp sampler2D samples2;",
				InsertTexture.named(MicrophoneNotes.samples("microphone"),
						"uniform float samples;").statement().split("\n")[1]);
		assertEquals(MicrophoneNotes.samples("microphone"), InsertTexture.named(
				MicrophoneNotes.samples("microphone"), "").statement());
	}

	@Test
	public void theNotesOfTheSoundShareTheLibrary() throws IOException {
		bring("main.frag");
		var brought = bring("main.frag", "SoundNotes.frag");
		assertEquals(MicrophoneNotes.notes("sound"), brought.text());
		assertEquals("SoundNotes.frag",
				MicrophoneNotes.asked(MicrophoneNotes.notes("sound")));
		assertNull(MicrophoneNotes.asked(MicrophoneNotes.samples("sound")));
		assertEquals(1, new File(temp.getRoot(), "lib").list().length);
		// The two passes differ in the source only.
		assertEquals(asset("MicrophoneNotes.frag").replace("microphone",
				"sound"), asset("SoundNotes.frag"));
		put("Song.frag", "void main() {}\n");
		put("main.frag", "#pragma se sound \"Song.frag\"\n" +
				brought.text() + "\nvoid main() {}\n");
		var preparation = Preparation.prepare(
				new DirectoryProjectFiles(temp.getRoot()),
				ProjectPath.parse("main.frag").value(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), preparation.diagnostics());
		assertNotNull(preparation.plan());
	}
}
