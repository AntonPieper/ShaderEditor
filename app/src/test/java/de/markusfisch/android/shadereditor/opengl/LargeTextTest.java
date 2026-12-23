package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Large files on the heap of a small device, see LargeTextRun. */
public class LargeTextTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	// Two bytes a character, as Android 6 takes. An OutOfMemoryError of the
	// JVM's own ends it, one of Room does not.
	private String run(int heap, int kept, String... files)
			throws IOException {
		List<String> command = new ArrayList<>(List.of(
				new File(System.getProperty("java.home"), "bin/java")
						.getPath(), "-Xmx" + heap + "m", "-Xmn1m",
				"-XX:+UseSerialGC", "-XX:-CompactStrings",
				"-XX:+ExitOnOutOfMemoryError", "-cp",
				System.getProperty("java.class.path"),
				LargeTextRun.class.getName(), folder.newFolder().getPath(),
				"" + kept));
		command.addAll(List.of(files));
		Process process = new ProcessBuilder(command)
				.redirectErrorStream(true).start();
		return new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8).trim();
	}

	// Room keeps 16 MiB. With 4 no work runs into the end of the heap either,
	// so 12 are the main thread's at any time.
	@Test
	public void whatDoesNotFitLeavesTheMainThreadItsMemory()
			throws IOException {
		for (String[] files : new String[][]{
				{"comments", "4096", "comments", "4096"},
				{"code", "4096", "code", "4096"},
				{"ifs", "1024", "empty", "512"}}) {
			String said = run(48, 4, files);

			assertTrue(said, said.startsWith("OK "));
		}
	}

	// What was kept of the first is let go: with it, the second one is not
	// built below 34 MiB.
	@Test
	public void oneLargeFileAfterTheOtherIsBuilt() throws IOException {
		assertEquals("OK", run(30, 4, "comments", "1000", "code",
				"1000"));
	}
}
