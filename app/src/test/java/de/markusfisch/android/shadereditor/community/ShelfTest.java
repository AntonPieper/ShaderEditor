package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public class ShelfTest {
	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000);

	private File cache() {
		return new File(folder.getRoot(), "cache");
	}

	private File kept() {
		return new File(folder.getRoot(), "kept");
	}

	private Shelf shelf(long maxBytes) {
		return new Shelf(cache(), kept(), maxBytes, clock::get);
	}

	private Shelf shelf() {
		return shelf(20 << 20);
	}

	private static String sum(int n) {
		return String.format("%064x", n);
	}

	private void tick() {
		clock.addAndGet(1000);
	}

	@Test
	public void aFileComesBackWithItsEtagAndItsTime() throws IOException {
		Shelf shelf = shelf();
		assertNull(shelf.read("https://a.test/index.json"));
		byte[] body = {1, '\n', 0, (byte) 0xFF, '\n'};
		shelf.write("https://a.test/index.json", body, "\"abc\"");
		shelf.write("https://a.test/other", new byte[0], null);
		Shelf.Stored stored = shelf.read("https://a.test/index.json");
		assertArrayEquals(body, stored.bytes());
		assertEquals("\"abc\"", stored.etag());
		assertEquals(1_000_000, stored.at());
		assertEquals("", shelf.read("https://a.test/other").etag());
		assertEquals(0, shelf.read("https://a.test/other").bytes().length);
		// A new object over the same folders finds it again.
		assertEquals("\"abc\"", shelf().read("https://a.test/index.json").etag());
	}

	@Test
	public void aFileIsCurrentForTenMinutesByTheShelfsClock() throws IOException {
		Shelf shelf = shelf();
		shelf.write("u", new byte[]{1}, null);
		Shelf.Stored stored = shelf.read("u");
		assertTrue(shelf.isFresh(stored));
		clock.addAndGet(Shelf.FRESH_MS - 1);
		assertTrue(shelf.isFresh(stored));
		clock.addAndGet(1);
		assertFalse(shelf.isFresh(stored));
		shelf.touch("u");
		assertTrue(shelf.isFresh(shelf.read("u")));
		// A clock that went back does not make a file current for ever.
		clock.addAndGet(-3 * Shelf.FRESH_MS);
		assertFalse(shelf.isFresh(shelf.read("u")));
	}

	@Test
	public void theOldestFilesGoWhenTheCacheIsFull() throws IOException {
		// Each file is 21 bytes with its head; the limit is 100, and a
		// trim goes down to 75.
		Shelf shelf = shelf(100);
		for (int i = 0; i < 5; ++i) {
			tick();
			shelf.write("u" + i, new byte[20], null);
		}
		assertNull(shelf.read("u0"));
		assertNull(shelf.read("u1"));
		assertNotNull(shelf.read("u2"));
		tick();
		shelf.touch("u2");
		tick();
		shelf.write("u5", new byte[20], null);
		tick();
		shelf.write("u6", new byte[20], null);
		assertNotNull("touched is newer", shelf.read("u2"));
		assertNull(shelf.read("u3"));
		assertNull(shelf.read("u4"));
		assertNotNull(shelf.read("u5"));
		assertNotNull(shelf.read("u6"));
		long size = 0;
		for (File f : cache().listFiles()) {
			size += f.length();
		}
		assertTrue(size <= 100);
		// A new shelf counts what is there and trims when it is over.
		Shelf again = shelf(100);
		tick();
		again.write("u7", new byte[20], null);
		assertNotNull(again.read("u7"));
	}

	// Without the list Explore is empty when there is no connection, and
	// without what was seen everything is new again.
	@Test
	public void noNumberOfPicturesTakesThePlaceOfTheList()
			throws IOException {
		String[] stay = {"https://a.test/index.json",
				"https://a.test/all.json", Shelf.ASKED, Shelf.SEEN};
		Shelf shelf = shelf(100);
		for (String name : stay) {
			// Each alone is more than all pictures may take.
			shelf.write(name, new byte[200], "\"e\"");
		}
		for (int i = 0; i < 50; ++i) {
			tick();
			shelf.write("https://a.test/p/" + i + ".webp", new byte[20],
					null);
		}
		assertNull(shelf.read("https://a.test/p/0.webp"));
		// They take no room from the pictures either.
		assertNotNull(shelf.read("https://a.test/p/47.webp"));
		shelf.letShadersGo(Set.of());
		for (String name : stay) {
			assertEquals(200, shelf(100).read(name).bytes().length);
		}
	}

	@Test
	public void aWriteBelowTheLimitListsNothing() throws IOException {
		int[] listings = {0};
		File counting = new File(cache().getPath()) {
			@Override
			public File[] listFiles() {
				++listings[0];
				return super.listFiles();
			}
		};
		Shelf shelf = new Shelf(counting, kept(), 1 << 20, clock::get);
		listings[0] = 0;
		for (int i = 0; i < 50; ++i) {
			shelf.write("u" + i, new byte[100], null);
			shelf.write("u" + i, new byte[50], null);
		}
		assertEquals(0, listings[0]);
		assertNotNull(shelf.read("u49"));
	}

	@Test
	public void aFileThatIsHalfWrittenIsNeverRead() throws IOException {
		Shelf shelf = shelf();
		shelf.write("u", new byte[]{5, 6}, "\"e\"");
		// What a process that died between writing and moving leaves.
		File stray = new File(cache(), "write123.tmp");
		Files.write(stray.toPath(), new byte[]{1, 2, 3});
		File strayKept = new File(kept(), "write456.tmp");
		Files.write(strayKept.toPath(), new byte[]{1});
		Shelf again = shelf();
		assertFalse(stray.exists());
		assertFalse(strayKept.exists());
		assertArrayEquals(new byte[]{5, 6}, again.read("u").bytes());
		assertNull(again.read("v"));
	}

	@Test
	public void aFailedWriteLeavesWhatWasThere() throws IOException {
		assumeFalse("root writes anywhere", new File("/").canWrite() &&
				System.getProperty("user.name").equals("root"));
		Shelf shelf = shelf();
		shelf.write("u", new byte[]{1}, null);
		assertTrue(cache().setWritable(false));
		try {
			assertThrows(IOException.class,
					() -> shelf.write("u", new byte[]{2}, null));
			assertThrows(IOException.class,
					() -> shelf.write("w", new byte[]{2}, null));
			assertArrayEquals(new byte[]{1}, shelf.read("u").bytes());
			assertNull(shelf.read("w"));
		} finally {
			cache().setWritable(true);
		}
		assertEquals(1, cache().listFiles().length);
	}

	@Test
	public void authorsAreHiddenUntilTheyAreShownAgain() throws IOException {
		Shelf shelf = shelf();
		assertEquals(List.of(), shelf.hidden());
		shelf.hide("anna");
		shelf.hide("bo");
		shelf.hide("anna");
		assertTrue(shelf.isHidden("anna"));
		assertEquals(List.of("anna", "bo"), shelf().hidden());
		shelf.unhide("anna");
		shelf.unhide("nobody");
		assertFalse(shelf.isHidden("anna"));
		assertEquals(List.of("bo"), shelf().hidden());
		shelf.unhide("bo");
		assertEquals(List.of(), shelf().hidden());
	}

	@Test
	public void theLastThirtyOpenedShadersAreKept() throws IOException {
		Shelf shelf = shelf();
		for (int i = 1; i <= Shelf.SHADERS; ++i) {
			tick();
			shelf.putShader(sum(i), new byte[]{(byte) i});
		}
		for (int i = 1; i <= Shelf.SHADERS; ++i) {
			assertNotNull(shelf.shader(sum(i)));
		}
		tick();
		shelf.putShader(sum(99), new byte[]{99});
		shelf.letShadersGo(Set.of());
		assertNull("the first of the 31 is out", shelf.shader(sum(1)));
		assertArrayEquals(new byte[]{99}, shelf.shader(sum(99)));
		assertNotNull(shelf.shader(sum(2)));
	}

	@Test
	public void openingAShaderAgainMakesItNew() throws IOException {
		Shelf shelf = shelf();
		for (int i = 1; i <= Shelf.SHADERS; ++i) {
			tick();
			shelf.putShader(sum(i), new byte[]{(byte) i});
		}
		tick();
		assertNotNull(shelf.shader(sum(1)));
		tick();
		shelf.putShader(sum(99), new byte[]{99});
		shelf.letShadersGo(Set.of());
		assertNotNull(shelf.shader(sum(1)));
		assertNull(shelf.shader(sum(2)));
	}

	@Test
	public void shadersThatAreInUseAreNotLetGo() throws IOException {
		Shelf shelf = shelf();
		for (int i = 1; i <= Shelf.SHADERS; ++i) {
			tick();
			shelf.putShader(sum(i), new byte[]{(byte) i});
		}
		tick();
		shelf.putShader(sum(99), new byte[]{99});
		shelf.letShadersGo(Set.of(sum(1), sum(2)));
		assertNotNull(shelf.shader(sum(1)));
		assertNotNull(shelf.shader(sum(2)));
		assertNull(shelf.shader(sum(3)));
		assertNotNull(shelf.shader(sum(99)));
	}

	@Test
	public void onlyAChecksumNamesAShader() throws IOException {
		Shelf shelf = shelf();
		for (String bad : new String[]{"../hidden", "address", "", "x".repeat(64),
				sum(255).toUpperCase(), sum(1) + "0"}) {
			assertNull(bad, shelf.shader(bad));
			assertThrows(bad, IOException.class,
					() -> shelf.putShader(bad, new byte[]{1}));
		}
		assertEquals(List.of(), shelf.hidden());
	}
}
