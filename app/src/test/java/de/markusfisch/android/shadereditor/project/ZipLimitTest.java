package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

// How many files a ZIP that is opened may hold.
public class ZipLimitTest {
	@Test
	public void aZipHolds512Files() throws Exception {
		assertEquals(512, ZipProjectFiles.of(zip(512)).paths().size());
	}

	@Test
	public void oneMoreIsRefused() {
		try {
			ZipProjectFiles.of(zip(513));
			fail("opened");
		} catch (ZipProjectFiles.Unusable e) {
			assertTrue(e.tooLarge());
			assertEquals("it holds more than 512 files", e.getMessage());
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
