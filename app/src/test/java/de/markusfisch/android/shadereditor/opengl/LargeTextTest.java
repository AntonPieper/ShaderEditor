package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Large files on the heap of a small device, see LargeTextRun. */
public class LargeTextTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	// 48 MB as Android 6 gives, with two bytes a character as there.
	private String run(String form, int kib) throws IOException {
		Process process = new ProcessBuilder(
				new File(System.getProperty("java.home"), "bin/java")
						.getPath(), "-Xmx48m", "-Xmn1m",
				"-XX:+UseSerialGC", "-XX:-CompactStrings", "-cp",
				System.getProperty("java.class.path"),
				LargeTextRun.class.getName(), form, "" + kib,
				folder.getRoot().getPath())
				.redirectErrorStream(true).start();
		return new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8).trim();
	}

	// It made the app end at every start.
	@Test
	public void fourMebibytesOfCommentsEndNothing() throws IOException {
		String said = run("comments", 4096);

		assertTrue(said, said.startsWith("OK"));
	}

	@Test
	public void twoMebibytesOfCodeEndNothing() throws IOException {
		String said = run("code", 2048);

		assertTrue(said, said.startsWith("OK"));
	}
}
