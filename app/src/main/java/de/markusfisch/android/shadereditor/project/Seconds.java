package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * The last seconds of the state that runs: of each look that found it changed,
 * the packed difference (XOR) to the look before, in memory, at most
 * MOST_BYTES of them, the oldest going first. One unpacked copy, the newest
 * look, stays beside them. What is shared by all states is not among them.
 * Each step names the contents before and after it, so that steps read from a
 * file are only used where they still lead to what is kept now. Used on one
 * thread.
 */
public final class Seconds {
	/** Packed differences. */
	static final int MOST_BYTES = 4 << 20;
	/** A picture that is larger has none. */
	public static final int LARGEST = 16 << 20;

	private static final int CHUNK = 1 << 14;

	// One output's difference: what it was, what it became.
	private record Change(String before, String after, byte[] packed) {
	}

	private static final class Step {
		final int id;
		// Last seen as it was before, first seen as it became.
		final long from;
		final long to;
		Map<String, Change> changes;
		boolean saved;

		Step(int id, long from, long to, Map<String, Change> changes) {
			this.id = id;
			this.from = from;
			this.to = to;
			this.changes = changes;
		}

		int length() {
			int length = 0;
			for (var change : changes.values()) {
				length += change.packed.length;
			}
			return length;
		}
	}

	private final ArrayDeque<Step> steps = new ArrayDeque<>();
	// The newest look, its contents, and when it was last seen so.
	private Map<String, byte[]> last = new LinkedHashMap<>();
	private Map<String, String> contents = new LinkedHashMap<>();
	private long lastAt;
	private int bytes;
	private int nextId = 1;

	public boolean isEmpty() {
		return steps.isEmpty();
	}

	/** How many places there are to go back to, the present not counted. */
	public int count() {
		return steps.size();
	}

	/** What the packed differences take. */
	public int bytes() {
		return bytes;
	}

	/** Whether the next look has nothing to be compared with. */
	public boolean needsBase() {
		return last.isEmpty();
	}

	/** The picture the next look is compared with, seen at when. */
	public void base(Map<String, byte[]> all, long when) {
		last = new LinkedHashMap<>(all);
		contents = new LinkedHashMap<>();
		for (var one : all.entrySet()) {
			contents.put(one.getKey(), KeptStore.Value.of(one.getValue())
					.content());
		}
		lastAt = when;
	}

	/**
	 * A look at all of some outputs, found at now. Returns what the step it
	 * made takes, 0 where it found all as before. A name or a size that was
	 * not there ends what was before.
	 */
	public int add(Map<String, byte[]> all, long now) {
		return add(all, Map.of(), now);
	}

	/** The same, with what of all is hashed already, by name. */
	public int add(Map<String, byte[]> all,
			Map<String, KeptStore.Value> hashed, long now) {
		if (needsBase()) {
			base(all, now);
			return 0;
		}
		for (var one : all.entrySet()) {
			byte[] old = last.get(one.getKey());
			if (old == null || old.length != one.getValue().length) {
				clear();
				base(all, now);
				return 0;
			}
		}
		Map<String, Change> changes = new LinkedHashMap<>();
		for (var one : all.entrySet()) {
			String name = one.getKey();
			byte[] old = last.get(name);
			byte[] next = one.getValue();
			if (!Arrays.equals(old, next)) {
				var value = hashed.get(name);
				String content = (value != null ? value
						: KeptStore.Value.of(next)).content();
				changes.put(name, new Change(contents.get(name), content,
						pack(old, next)));
				contents.put(name, content);
			}
			last.put(name, next);
		}
		if (changes.isEmpty()) {
			lastAt = now;
			return 0;
		}
		var step = new Step(nextId++, lastAt, now, changes);
		steps.addLast(step);
		lastAt = now;
		int length = step.length();
		bytes += length;
		trim();
		return length;
	}

	private void trim() {
		while (bytes > MOST_BYTES && !steps.isEmpty()) {
			bytes -= steps.removeFirst().length();
		}
	}

	public void clear() {
		steps.clear();
		last.clear();
		contents.clear();
		bytes = 0;
	}

	/** What a file of a shader is called now: all is written again. */
	public void renamed(ProjectPath from, ProjectPath to) {
		last = KeptStore.renamed(last, from, to);
		contents = KeptStore.renamed(contents, from, to);
		for (var step : steps) {
			step.changes = KeptStore.renamed(step.changes, from, to);
			step.saved = false;
		}
	}

	/**
	 * One unpacked copy that goes back and forth over the steps, as long as
	 * nothing is added: place 0 is the oldest, count() the present.
	 */
	public final class Walk {
		private final List<Step> all = new ArrayList<>(steps);
		private final long presentAt = lastAt;
		private final Map<String, byte[]> picture = new LinkedHashMap<>();
		private int at = all.size();

		private Walk() {
			for (var one : last.entrySet()) {
				picture.put(one.getKey(), one.getValue().clone());
			}
		}

		public int count() {
			return all.size();
		}

		public int at() {
			return at;
		}

		/** When the picture was last seen as at place. */
		public long when(int place) {
			return place < all.size() ? all.get(place).from : presentAt;
		}

		/**
		 * The picture at place. It is this one's own: not to be kept, and who
		 * reads it while another may move it holds this one.
		 */
		public synchronized Map<String, byte[]> to(int place) {
			while (at > place) {
				apply(all.get(--at));
			}
			while (at < place) {
				apply(all.get(at++));
			}
			return picture;
		}

		private void apply(Step step) {
			for (var change : step.changes.entrySet()) {
				byte[] bytes = picture.get(change.getKey());
				if (bytes != null) {
					xor(bytes, change.getValue().packed);
				}
			}
		}
	}

	public Walk walk() {
		return new Walk();
	}

	/**
	 * The steps after place are gone, as the picture goes back there: walked,
	 * at place, is the newest now.
	 */
	public void cut(Walk walked, long now) {
		var picture = walked.to(walked.at());
		while (steps.size() > walked.at()) {
			bytes -= steps.removeLast().length();
		}
		Map<String, byte[]> copy = new LinkedHashMap<>();
		for (var one : picture.entrySet()) {
			copy.put(one.getKey(), one.getValue().clone());
		}
		base(copy, now);
	}

	/** The ids of the steps there are, for a file to keep only those. */
	public List<Integer> ids() {
		List<Integer> ids = new ArrayList<>();
		for (var step : steps) {
			ids.add(step.id);
		}
		return ids;
	}

	/** By id, the steps that no file holds yet. */
	public Map<Integer, byte[]> unsaved() throws IOException {
		Map<Integer, byte[]> unsaved = new LinkedHashMap<>();
		for (var step : steps) {
			if (!step.saved) {
				unsaved.put(step.id, serialize(step));
			}
		}
		return unsaved;
	}

	public void saved() {
		for (var step : steps) {
			step.saved = true;
		}
	}

	/**
	 * The steps of files, the oldest first, that lead to what is kept now:
	 * current names the contents of the newest picture. A step that does not
	 * fit ends it, with all before.
	 */
	public static Seconds read(List<byte[]> files,
			Map<String, KeptStore.Value> current) {
		var seconds = new Seconds();
		List<Step> read = new ArrayList<>();
		for (byte[] file : files) {
			var step = parse(file);
			if (step != null) {
				read.add(step);
			}
		}
		Map<String, String> expected = new HashMap<>();
		for (var one : current.entrySet()) {
			expected.put(one.getKey(), one.getValue().content());
		}
		for (int i = read.size() - 1; i >= 0; --i) {
			var step = read.get(i);
			if (!leadsTo(step, expected)) {
				break;
			}
			for (var change : step.changes.entrySet()) {
				expected.put(change.getKey(), change.getValue().before);
			}
			seconds.steps.addFirst(step);
			seconds.bytes += step.length();
		}
		if (!read.isEmpty()) {
			seconds.nextId = read.get(read.size() - 1).id + 1;
		}
		seconds.trim();
		return seconds;
	}

	private static boolean leadsTo(Step step, Map<String, String> expected) {
		for (var change : step.changes.entrySet()) {
			if (!change.getValue().after.equals(expected.get(change.getKey()))) {
				return false;
			}
		}
		return true;
	}

	private static byte[] serialize(Step step) throws IOException {
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		data.writeInt(step.id);
		data.writeLong(step.from);
		data.writeLong(step.to);
		data.writeInt(step.changes.size());
		for (var one : step.changes.entrySet()) {
			data.writeUTF(one.getKey());
			data.writeUTF(one.getValue().before);
			data.writeUTF(one.getValue().after);
			data.writeInt(one.getValue().packed.length);
			data.write(one.getValue().packed);
		}
		return KeptStore.sealed(body);
	}

	private static Step parse(byte[] file) {
		try (DataInputStream data = KeptStore.opened(file)) {
			int id = data.readInt();
			long from = data.readLong();
			long to = data.readLong();
			Map<String, Change> changes = new LinkedHashMap<>();
			for (int i = data.readInt(); i > 0; --i) {
				String name = data.readUTF();
				String before = data.readUTF();
				String after = data.readUTF();
				byte[] packed = new byte[data.readInt()];
				data.readFully(packed);
				changes.put(name, new Change(before, after, packed));
			}
			var step = new Step(id, from, to, changes);
			step.saved = true;
			return step;
		} catch (IOException e) {
			return null;
		}
	}

	// The XOR of two pictures of one size, deflated as it is made.
	static byte[] pack(byte[] old, byte[] next) {
		var deflater = new Deflater(Deflater.BEST_SPEED, true);
		try {
			var out = new ByteArrayOutputStream();
			byte[] chunk = new byte[CHUNK];
			byte[] packed = new byte[CHUNK];
			for (int from = 0; from < old.length; from += CHUNK) {
				int length = Math.min(CHUNK, old.length - from);
				for (int i = 0; i < length; ++i) {
					chunk[i] = (byte) (old[from + i] ^ next[from + i]);
				}
				deflater.setInput(chunk, 0, length);
				while (!deflater.needsInput()) {
					out.write(packed, 0, deflater.deflate(packed));
				}
			}
			deflater.finish();
			while (!deflater.finished()) {
				out.write(packed, 0, deflater.deflate(packed));
			}
			return out.toByteArray();
		} finally {
			deflater.end();
		}
	}

	// picture becomes the other side of the difference, in place.
	static void xor(byte[] picture, byte[] packed) {
		var inflater = new Inflater(true);
		try {
			inflater.setInput(packed);
			byte[] chunk = new byte[CHUNK];
			int at = 0;
			while (!inflater.finished() && at < picture.length) {
				int length = inflater.inflate(chunk);
				if (length == 0 && inflater.needsInput()) {
					break;
				}
				for (int i = 0; i < length; ++i) {
					picture[at++] ^= chunk[i];
				}
			}
		} catch (DataFormatException e) {
			// Ours, made a moment ago or sealed in its file.
			throw new IllegalStateException(e);
		} finally {
			inflater.end();
		}
	}
}
