package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A rename or deletion touches the pictures it concerns and no other
 * (FILES 5.1a, M7), counted as the JVM reports its reads and writes.
 */
public class PreviewsFollowTest {
	// Large enough that reading a whole picture shows in the bytes read.
	private static final byte[] PNG = new byte[9000];

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void aFileOfAThousandIsTheOnlyOneReadAndWritten()
			throws Exception {
		Previews previews = previews();
		for (int i = 0; i < 1000; ++i) {
			assertTrue(previews.put(path("s" + i + ".frag"), "r", PNG));
		}

		Seen seen = follow(previews, "s7.frag", "new.frag");
		assertEquals(1, seen.read.size());
		assertEquals(1, seen.written.size());
		assertArrayEquals(PNG, previews.get(path("new.frag")).png());
		assertNull(previews.get(path("s7.frag")));

		seen = follow(previews, "new.frag", null);
		assertEquals(1, seen.read.size());
		assertEquals(0, seen.written.size());
		assertNull(previews.get(path("new.frag")));
	}

	// Which pictures are a folder's is in them only: the others are read
	// as far as their path.
	@Test
	public void aFolderOf500HasItsOwnReadWholeAndWritten() throws Exception {
		Previews previews = previews();
		for (int i = 0; i < 500; ++i) {
			assertTrue(previews.put(path("a/s" + i + ".frag"), "r", PNG));
			assertTrue(previews.put(path("o/s" + i + ".frag"), "r", PNG));
		}

		Seen seen = follow(previews, "a", "b");
		assertEquals(500, seen.whole());
		assertEquals(500, seen.written.size());
		assertArrayEquals(PNG, previews.get(path("b/s499.frag")).png());

		seen = follow(previews, "b", null);
		assertEquals(0, seen.whole());
		assertEquals(0, seen.written.size());
		assertEquals(500, new File(temp.getRoot(), "previews").list().length);
	}

	// A crash between keeping the new one and removing the old leaves
	// both; the note is followed again.
	@Test
	public void aMoveCutShortIsFinishedByFollowingItAgain()
			throws IOException {
		Previews previews = previews();
		previews.put(path("a/one.frag"), "r1", Pictures.png(1));
		previews.put(path("b/one.frag"), "r1", Pictures.png(1));
		previews.put(path("a/two.frag"), "r2", Pictures.png(2));
		assertTrue(previews.follow(move("a", "b")));
		assertNull(previews.get(path("a/one.frag")));
		assertNull(previews.get(path("a/two.frag")));
		assertArrayEquals(Pictures.png(2),
				previews.get(path("b/two.frag")).png());
		assertEquals(2, new File(temp.getRoot(), "previews").list().length);

		// The same for one file, and once all of it was done.
		previews.put(path("Old.frag"), "r", Pictures.png(3));
		previews.put(path("New.frag"), "r", Pictures.png(3));
		assertTrue(previews.follow(move("Old.frag", "New.frag")));
		assertTrue(previews.follow(move("Old.frag", "New.frag")));
		assertNull(previews.get(path("Old.frag")));
		assertArrayEquals(Pictures.png(3),
				previews.get(path("New.frag")).png());
	}

	// What a power loss can leave of one not forced to disk: cut anywhere
	// it shows as none, so that it is made again, and follows as any.
	@Test
	public void aPictureCutShortIsNone() throws IOException {
		Previews previews = previews();
		for (int length : new int[]{0, 3, 12, 6000, -1}) {
			assertTrue(previews.put(path("a.frag"), "r", PNG));
			File file = new File(temp.getRoot(), "previews").listFiles()[0];
			try (RandomAccessFile cut = new RandomAccessFile(file, "rw")) {
				cut.setLength(length < 0 ? cut.length() - 1 : length);
			}
			assertNull(previews.get(path("a.frag")));
			assertTrue(previews.follow(move("a.frag", "b.frag")));
			assertNull(previews.get(path("b.frag")));
		}
		assertTrue(previews.put(path("b.frag"), "r", PNG));
		assertArrayEquals(PNG, previews.get(path("b.frag")).png());
	}

	// Kept by a version that wrote no length.
	@Test
	public void aPictureOfAnEarlierVersionIsShownAndFollows()
			throws IOException {
		Previews previews = previews();
		previews.put(path("a.frag"), "r", PNG);
		File file = new File(temp.getRoot(), "previews").listFiles()[0];
		try (DataOutputStream out = new DataOutputStream(
				new FileOutputStream(file))) {
			out.writeInt(0x53455032);
			out.writeUTF("a.frag");
			out.writeUTF("r");
			out.write(Pictures.png(4));
		}
		assertArrayEquals(Pictures.png(4),
				previews.get(path("a.frag")).png());
		assertTrue(previews.follow(move("a.frag", "b.frag")));
		assertArrayEquals(Pictures.png(4),
				previews.get(path("b.frag")).png());
	}

	// A file that went without the app knowing left its picture, and a
	// folder of its name came.
	@Test
	public void aFolderNamedAsAFileThatWentKeepsItsPictures() {
		Previews previews = previews();
		previews.put(path("a"), "r0", Pictures.png(1));
		previews.put(path("a/one.frag"), "r1", Pictures.png(2));
		assertTrue(previews.follow(move("a", "b")));
		assertArrayEquals(Pictures.png(2),
				previews.get(path("b/one.frag")).png());
		assertNull(previews.get(path("a")));
		assertNull(previews.get(path("b")));
	}

	// The bytes read of each file, and the files written.
	private static final class Seen {
		private final Map<String, Long> read = new HashMap<>();
		private final Map<String, Long> written = new HashMap<>();

		private long whole() {
			return read.values().stream().filter(n -> n >= PNG.length).count();
		}
	}

	// The JDK's flight recorder, by name: the Android compile has no
	// jdk.jfr, the JVM that runs the test has.
	private Seen follow(Previews previews, String from, String to)
			throws Exception {
		Path dump = temp.newFile().toPath();
		Class<?> type = Class.forName("jdk.jfr.Recording");
		Method enable = type.getMethod("enable", String.class);
		try (AutoCloseable recording =
				(AutoCloseable) type.getConstructor().newInstance()) {
			for (String event : new String[]{"jdk.FileRead",
					"jdk.FileWrite"}) {
				Object settings = enable.invoke(recording, event);
				settings.getClass()
						.getMethod("withThreshold", Duration.class)
						.invoke(settings, Duration.ZERO);
			}
			type.getMethod("start").invoke(recording);
			assertTrue(previews.follow(move(from, to)));
			type.getMethod("stop").invoke(recording);
			type.getMethod("dump", Path.class).invoke(recording, dump);
		}
		Class<?> event = Class.forName("jdk.jfr.consumer.RecordedEvent");
		Method string = event.getMethod("getString", String.class);
		Method number = event.getMethod("getLong", String.class);
		Method kind = event.getMethod("getEventType");
		Method name = Class.forName("jdk.jfr.EventType").getMethod("getName");
		Seen seen = new Seen();
		for (Object one : (List<?>) Class
				.forName("jdk.jfr.consumer.RecordingFile")
				.getMethod("readAllEvents", Path.class).invoke(null, dump)) {
			String file = (String) string.invoke(one, "path");
			if (file == null ||
					!file.startsWith(temp.getRoot() + "/previews/")) {
				continue;
			}
			boolean read = "jdk.FileRead".equals(
					name.invoke(kind.invoke(one)));
			long bytes = (Long) number.invoke(one,
					read ? "bytesRead" : "bytesWritten");
			(read ? seen.read : seen.written)
					.merge(file, Math.max(0, bytes), Long::sum);
		}
		return seen;
	}

	private Previews previews() {
		return new Previews(new File(temp.getRoot(), "previews"));
	}

	private static Journal.Move move(String from, String to) {
		return new Journal.Move(path(from), to != null ? path(to) : null);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
