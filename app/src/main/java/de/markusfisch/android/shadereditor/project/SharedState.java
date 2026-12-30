package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.LibraryArchive.Refused;

/**
 * One state of a shader that travels in its ZIP, in .shadereditor/state/:
 * "entry", the file that runs; "list", as KeptStore keeps it, its names with
 * the paths of the ZIP; each picture under the name of its content; "name"
 * and "shot", the tile. An app that does not know it sees hidden files and
 * takes the shader alone. A ZIP can come from anybody: every part has a
 * size it may not pass, counted as it comes, and every picture must be what
 * the list says, else the state is refused.
 *
 * @param values   by name, the paths those of the ZIP
 * @param pictures where the bytes of each are, as they were taken out
 * @param name     or null
 * @param shot     or null
 */
public record SharedState(ProjectPath entry,
		Map<String, KeptStore.Value> values,
		Map<KeptStore.Value, File> pictures, String name, byte[] shot) {
	static final String FOLDER = ".shadereditor/state/";
	static final String ENTRY = FOLDER + "entry";
	static final String LIST = FOLDER + "list";
	static final String NAME = FOLDER + "name";
	static final String SHOT = FOLDER + "shot";
	private static final String PICTURE = FOLDER + "p-";

	// The most one pass keeps, all its outputs and levels (SPEC 5).
	static final int MOST_PASS = 1 << 24;
	// And all passes of a state together: it is packed again when taken in.
	private static final long MOST_STATE = 8L * MOST_PASS;
	private static final int MOST_PICTURES = 256;
	// The pages of a world, and how many: one takes some kilobytes.
	static final long MOST_WORLD = 1 << 26;
	private static final int MOST_PAGES = 1 << 14;
	private static final int MOST_LIST = 1 << 17;
	private static final int MOST_SHOT = 1 << 20;
	private static final int MOST_NAME = 1024;
	private static final int LONGEST_NAME = 80;

	/**
	 * What is to be sent: the values with the paths of the project, each
	 * picture packed in folder under the name of its content.
	 */
	public record Outgoing(Map<String, KeptStore.Value> values, File folder,
			String name, byte[] shot) {
		// Null where the picture is not what its name says.
		byte[] picture(KeptStore.Value value) throws IOException {
			return KeptStore.unpack(new File(folder, value.content()), value);
		}

		/** Remove what was put aside for it. */
		public void discard() {
			Library.remove(folder);
		}
	}

	/** A value as it is in the list, by the name it has in the store. */
	public byte[] bytes(KeptStore.Value value) {
		File file = pictures.get(value);
		if (file == null) {
			return null;
		}
		try (InputStream in = new FileInputStream(file)) {
			byte[] bytes = StateFile.read(in, value.length());
			return value.equals(KeptStore.Value.of(bytes)) ? bytes : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static Refused damaged() {
		return new Refused(Said.of(Said.Kind.STATE_DAMAGED));
	}

	/** Takes the parts out of a ZIP as they come. */
	static final class Parts {
		private final File folder;
		private final Map<String, File> parts = new HashMap<>();
		// The content each picture has, by the name it came under.
		private final Map<String, KeptStore.Value> pictures = new HashMap<>();
		private long all;

		Parts(File folder) {
			this.folder = folder;
		}

		/** Whether it is one, which is then taken out of in. */
		boolean take(String name, InputStream in, Copy copy)
				throws IOException, Refused {
			boolean picture = name.startsWith(PICTURE);
			int most;
			switch (name) {
				case ENTRY, NAME -> most = MOST_NAME * 4;
				case LIST -> most = MOST_LIST;
				case SHOT -> most = MOST_SHOT;
				default -> {
					if (!picture) {
						return false;
					}
					most = MOST_PASS;
				}
			}
			if (parts.containsKey(name) || picture &&
					pictures.size() >= MOST_PICTURES + MOST_PAGES) {
				throw damaged();
			}
			File file = new File(folder, "state-" + parts.size());
			parts.put(name, file);
			MessageDigest digest = sha256();
			int[] length = {0};
			try (OutputStream out = opened(file)) {
				copy.to(in, new OutputStream() {
					@Override
					public void write(int b) throws IOException {
						write(new byte[]{(byte) b}, 0, 1);
					}

					@Override
					public void write(byte[] bytes, int offset, int count)
							throws IOException {
						if (count > most - length[0]) {
							throw new TooLong();
						}
						length[0] += count;
						digest.update(bytes, offset, count);
						try {
							out.write(bytes, offset, count);
						} catch (IOException e) {
							throw new Full();
						}
					}
				});
			} catch (TooLong e) {
				throw damaged();
			} catch (Full e) {
				throw noRoom();
			}
			if (picture) {
				if ((all += length[0]) > MOST_STATE) {
					throw damaged();
				}
				StringBuilder content = new StringBuilder("p-");
				for (byte b : digest.digest()) {
					content.append(Character.forDigit((b >> 4) & 15, 16))
							.append(Character.forDigit(b & 15, 16));
				}
				if (!(FOLDER + content).equals(name)) {
					throw damaged();
				}
				pictures.put(content.toString(),
						new KeptStore.Value(content.toString(), length[0]));
			}
			return true;
		}

		private static OutputStream opened(File file) throws Refused {
			try {
				return new FileOutputStream(file);
			} catch (IOException e) {
				throw noRoom();
			}
		}

		private static Refused noRoom() {
			return new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		}

		/**
		 * The state of a ZIP with files, or null where it has none.
		 *
		 * @throws Refused where it has one that is not whole
		 */
		SharedState state(Set<ProjectPath> files) throws Refused {
			if (parts.isEmpty()) {
				return null;
			}
			ProjectPath entry = path(text(ENTRY), files);
			byte[] list = read(LIST);
			KeptStore.Kept kept;
			try {
				kept = list != null ? KeptStore.parse(list) : null;
			} catch (IOException e) {
				throw damaged();
			}
			// What all states share is nobody's to bring.
			if (kept != null) {
				kept = new KeptStore.Kept(
						KeptStore.part(kept.values(), false), kept.damaged());
			}
			if (kept == null || kept.damaged() || kept.values().isEmpty()) {
				throw damaged();
			}
			Map<KeptStore.Value, File> taken = new HashMap<>();
			Map<String, Long> passes = new HashMap<>();
			for (Map.Entry<String, KeptStore.Value> one :
					kept.values().entrySet()) {
				int end = one.getKey().indexOf('\n');
				KeptStore.Value value = one.getValue();
				if (end < 0 || !value.equals(pictures.get(value.content()))) {
					throw damaged();
				}
				String pass = path(one.getKey().substring(0, end), files)
						.toString();
				Long before = passes.get(pass);
				long all = (before != null ? before : 0) + value.length();
				if (all > MOST_PASS) {
					throw damaged();
				}
				passes.put(pass, all);
				taken.put(value, parts.get(FOLDER + value.content()));
				if (KeptWorld.isWorld(one.getKey())) {
					var world = KeptWorld.parse(read(FOLDER + value.content()));
					if (world == null || world.pages().size() > MOST_PAGES) {
						throw damaged();
					}
					long pages = 0;
					for (KeptStore.Value page : world.pages().values()) {
						pages += page.length();
						if (pages > MOST_WORLD || !page.equals(
								pictures.get(page.content()))) {
							throw damaged();
						}
						taken.put(page, parts.get(FOLDER + page.content()));
					}
				}
			}
			return new SharedState(entry,
					new LinkedHashMap<>(kept.values()), taken,
					called(text(NAME)), read(SHOT));
		}

		private static ProjectPath path(String text, Set<ProjectPath> files)
				throws Refused {
			var path = text != null ? ProjectPath.parse(text) : null;
			if (path == null || !path.isSuccess() ||
					!files.contains(path.value())) {
				throw damaged();
			}
			return path.value();
		}

		private byte[] read(String part) throws Refused {
			File file = parts.get(part);
			if (file == null) {
				return null;
			}
			try {
				return StateFile.read(file);
			} catch (IOException e) {
				throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
			}
		}

		private String text(String part) throws Refused {
			byte[] bytes = read(part);
			return bytes != null
					? new String(bytes, StandardCharsets.UTF_8) : null;
		}

	}

	// Somebody's words for a state, on one line and not endless.
	static String called(String name) {
		if (name == null) {
			return null;
		}
		// Not all of Cf: emojis and some scripts are joined by it.
		String line = name.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\u061C" +
				"\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
		if (line.length() > LONGEST_NAME) {
			int end = Character.isHighSurrogate(line.charAt(LONGEST_NAME - 1))
					? LONGEST_NAME - 1 : LONGEST_NAME;
			line = line.substring(0, end);
		}
		return line.isEmpty() ? null : line;
	}

	/** Reads in to its end into out, counting what an archive may hold. */
	interface Copy {
		void to(InputStream in, OutputStream out) throws IOException, Refused;
	}

	private static final class TooLong extends IOException {
	}

	private static final class Full extends IOException {
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
