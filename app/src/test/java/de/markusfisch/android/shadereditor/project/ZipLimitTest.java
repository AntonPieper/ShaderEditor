package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

// How many files a ZIP that is opened may hold.
public class ZipLimitTest {
	@Test
	public void aZipHolds640Files() throws Exception {
		assertEquals(640, ZipProjectFiles.of(zip(640)).paths().size());
	}

	@Test
	public void oneMoreIsRefused() {
		try {
			ZipProjectFiles.of(zip(641));
			fail("opened");
		} catch (ZipProjectFiles.Unusable e) {
			assertTrue(e.tooLarge());
			assertEquals("it holds more than 640 files", e.getMessage());
		}
	}

	private static byte[] zip(int files) {
		Zips zip = new Zips().add("main.frag", "");
		for (int i = 1; i < files; ++i) {
			zip.add("f" + i + ".txt", "");
		}
		return zip.end();
	}
}
