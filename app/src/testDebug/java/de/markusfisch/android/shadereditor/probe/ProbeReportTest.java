package de.markusfisch.android.shadereditor.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public class ProbeReportTest {
	@Test
	public void aVersion300OrLaterAsksForAnEs3Context() {
		assertEquals(3, ProbeReport.contextVersion("#version 300 es\n"));
		assertEquals(3, ProbeReport.contextVersion(
				"\n  # version 310 es\nvoid main() {}"));
	}

	@Test
	public void version100OrNoVersionAsksForAnEs2Context() {
		assertEquals(2, ProbeReport.contextVersion("#version 100\n"));
		assertEquals(2, ProbeReport.contextVersion("void main() {}\n"));
		assertEquals(2, ProbeReport.contextVersion(
				"void main() {}\n#version 300 es\n"));
	}

	@Test
	public void eachProbeAsksForTheContextItsNameSays() throws IOException {
		File[] files = new File("src/debug/assets/driver-probes").listFiles();
		assertNotNull(files);
		Arrays.sort(files);
		assertEquals(23, files.length);
		for (File file : files) {
			String name = file.getName();
			String source = new String(Files.readAllBytes(file.toPath()),
					StandardCharsets.UTF_8);
			assertEquals(name, name.endsWith("-100.frag") ? 2 : 3,
					ProbeReport.contextVersion(source));
		}
	}

	@Test
	public void aLineIsOneJsonObjectOnOneLine() {
		assertEquals("{\"kind\":\"probe\",\"name\":\"p01\",\"es\":3," +
						"\"compiled\":false,\"log\":\"ERROR: 0:4: \\\"a\\\\\\n" +
						"\\t\\u0001\",\"soc\":null}",
				ProbeReport.line("probe", "name", "p01", "es", 3,
						"compiled", false, "log", "ERROR: 0:4: \"a\\\n\t\u0001",
						"soc", null));
	}

	@Test
	public void pairsMustComeInTwos() {
		assertThrows(IllegalArgumentException.class,
				() -> ProbeReport.line("device", "model"));
	}
}
