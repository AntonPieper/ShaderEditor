package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.project.KeptStore.Value;

/**
 * What is kept of a world (world=, SPEC 5) at one moment: where its window
 * was, and all of it that is known, the window too, as square pages by their
 * places, of which each is a piece of its own in the KeptStore. A list names
 * these bytes under one name, so it changes in one rename for all pages, and
 * lists share the pages that are alike. All is counted in steps.
 */
public record KeptWorld(int x, int y, int width, int height, int side,
		Map<Long, Value> pages) {
	// No out variable begins with a dot. A newer kind gets another number:
	// what this app does not know waits, as all that no text names.
	private static final String MARK = "\n.world 1 ";

	/** The name for the file that says world=, and said, its size. */
	public static String name(String file, String said) {
		return file + MARK + said;
	}

	public static boolean isWorld(String name) {
		return name.contains(MARK);
	}

	/**
	 * Whether two names are of one world: the same outputs of the same files,
	 * in whatever order a page has them.
	 */
	public static boolean isSame(String name, String other) {
		return name.equals(other) || isWorld(name) && isWorld(other) &&
				parts(name).equals(parts(other));
	}

	// The file and size, and of each output its file and what it is, sorted.
	// Two may be alike, once a pass has the name of a deleted one.
	private static List<String> parts(String name) {
		String[] lines = name.split("\n", -1);
		List<String> parts = new ArrayList<>();
		for (int i = 0; i + 1 < lines.length; i += 2) {
			parts.add(lines[i] + "\n" + lines[i + 1]);
		}
		Collections.sort(parts);
		return parts;
	}

	/** The one of names that is of the same world as name, else name. */
	public static String among(Iterable<String> names, String name) {
		if (isWorld(name)) {
			for (String other : names) {
				if (isSame(other, name)) {
					return other;
				}
			}
		}
		return name;
	}

	public static boolean isIn(Iterable<String> names) {
		for (String name : names) {
			if (isWorld(name)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether the window is as large as name says and the pages are of pixels
	 * a side, so that it shows no more of them than fit.
	 */
	public boolean isOf(String name, int pixels) {
		String said = name.substring(name.indexOf(MARK) + MARK.length())
				.split("\n", 2)[0];
		try {
			int step = Integer.parseInt(said.substring(
					said.lastIndexOf(' ') + 1));
			return step > 0 && side == Math.max(1, pixels / step) &&
					said.startsWith((long) width * step + "x" +
							(long) height * step + " of ");
		} catch (NumberFormatException e) {
			return false;
		}
	}

	/** The place of a page, from its lower left corner. */
	public static long at(int x, int y) {
		return (long) y << 32 | x;
	}

	/** The pages the window shows something of. */
	public List<Value> shown() {
		return new ArrayList<>(window().pages.values());
	}

	/** Whether the window shows something of the page at at. */
	public boolean shows(long at) {
		long left = (int) at;
		long bottom = at >> 32;
		return left < (long) x + width && left + side > x &&
				bottom < (long) y + height && bottom + side > y;
	}

	/** Only what the window shows, for who does not travel. */
	KeptWorld window() {
		Map<Long, Value> shown = new TreeMap<>();
		for (Map.Entry<Long, Value> page : pages.entrySet()) {
			if (shows(page.getKey())) {
				shown.put(page.getKey(), page.getValue());
			}
		}
		return new KeptWorld(x, y, width, height, side, shown);
	}

	/** The same for the same world. */
	public byte[] bytes() {
		var bytes = new ByteArrayOutputStream();
		try (var data = new DataOutputStream(bytes)) {
			for (int number : new int[]{x, y, width, height, side,
					pages.size()}) {
				data.writeInt(number);
			}
			for (Map.Entry<Long, Value> page : new TreeMap<>(pages)
					.entrySet()) {
				data.writeLong(page.getKey());
				data.writeUTF(page.getValue().content());
				data.writeInt(page.getValue().length());
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return bytes.toByteArray();
	}

	/** Null where bytes are none, which can come from anybody. */
	public static KeptWorld parse(byte[] bytes) {
		if (bytes == null) {
			return null;
		}
		try (var data = new DataInputStream(new ByteArrayInputStream(bytes))) {
			int[] said = new int[6];
			for (int i = 0; i < said.length; ++i) {
				said[i] = data.readInt();
				if (said[i] < 0) {
					return null;
				}
			}
			int side = said[4];
			if (side == 0) {
				return null;
			}
			Map<Long, Value> pages = new TreeMap<>();
			for (int i = 0; i < said[5]; ++i) {
				long at = data.readLong();
				var value = new Value(data.readUTF(), data.readInt());
				if (at < 0 || (int) at < 0 || (int) at % side != 0 ||
						(at >> 32) % side != 0 || value.length() < 0 ||
						!KeptStore.isContent(value.content())) {
					return null;
				}
				pages.put(at, value);
			}
			return new KeptWorld(said[0], said[1], said[2], said[3], side,
					pages);
		} catch (IOException e) {
			return null;
		}
	}
}
