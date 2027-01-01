package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import de.markusfisch.android.shadereditor.project.LibraryArchive.Facts;
import de.markusfisch.android.shadereditor.project.LibraryArchive.Limits;
import de.markusfisch.android.shadereditor.project.LibraryArchive.Refused;

/**
 * Reads an archive of the library, see {@link LibraryArchive}, from
 * anywhere, without touching the library: the whole of it is checked,
 * and its files are written to numbered files of a staging folder,
 * never under a name the archive gives. It is read once as a stream;
 * sizes are counted as the bytes come, and nothing the archive says
 * of itself is believed. One entry that cannot be a file of a library
 * refuses the archive.
 */
final class LibraryImport {
	/**
	 * A file of the archive: where it goes, and where its bytes are.
	 * modified is -1 where the archive says no time, and 0 where the
	 * file had none, as what a clone wrote.
	 */
	record Staged(ProjectPath path, File file, long modified) {
		void writeTo(OutputStream out) throws IOException {
			DirectoryProjectFiles.copy(file, out);
		}
	}

	/**
	 * A checked archive: its files in their order, the folders it has
	 * that hold nothing, what its text file says, how many entries
	 * with a dot name were skipped, the state it carries, or null, and
	 * what it says it was made from, or null.
	 */
	record Archive(List<Staged> files, List<ProjectPath> folders,
			Facts facts, int hidden, SharedState state, ZipOrigin from) {
	}

	// Where the bytes of each file go, as the entries come.
	private interface Place {
		OutputStream open(ProjectPath path, long modified)
				throws IOException;
	}

	// What an archive has beside its files.
	private record Rest(List<ProjectPath> folders, Facts facts, int hidden,
			ZipOrigin from) {
	}

	// The end record of a zip without its comment, and with the longest.
	private static final int END = 22;
	private static final int END_SPAN = END + 0xffff;

	private final Place place;
	private final Limits limits;
	private final byte[] buffer = new byte[8192];
	private long left;
	// Takes the parts of a state, null where none is looked for.
	private SharedState.Parts state;

	private LibraryImport(Place place, Limits limits) {
		this.place = place;
		this.limits = limits;
		left = limits.bytes();
	}

	/**
	 * Read the archive in, which is not closed, into staging, a folder
	 * of its own that the caller removes.
	 *
	 * @throws Refused when it is not an archive a library can take;
	 *                 what is in staging then is of no use
	 */
	static Archive read(InputStream in, File staging, Limits limits)
			throws Refused {
		if (!staging.isDirectory() && !staging.mkdirs()) {
			throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		}
		List<Staged> files = new ArrayList<>();
		LibraryImport reading = new LibraryImport((path, modified) -> {
			File file = new File(staging, String.valueOf(files.size()));
			files.add(new Staged(path, file, modified));
			return new FileOutputStream(file);
		}, limits);
		SharedState.Parts parts = new SharedState.Parts(staging);
		reading.state = parts;
		Rest rest = reading.read(in);
		Set<ProjectPath> paths = new HashSet<>();
		for (Staged staged : files) {
			paths.add(staged.path());
		}
		return new Archive(files, rest.folders(), rest.facts(),
				rest.hidden(), parts.state(paths), rest.from());
	}

	/**
	 * As {@link #read(InputStream, File, Limits)}, with the limits every
	 * archive has and at most half of the room there is, as its files are
	 * there twice until they are where they go.
	 */
	static Archive read(InputStream in, File staging) throws Refused {
		if (!staging.isDirectory() && !staging.mkdirs()) {
			throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		}
		Limits most = Limits.DEFAULT;
		long room = staging.getUsableSpace() / 2;
		try {
			return read(in, staging, new Limits(most.entries(),
					Math.min(most.bytes(), room)));
		} catch (LibraryArchive.TooLarge e) {
			throw room < most.bytes()
					? new Refused(
							Said.of(Said.Kind.NO_ROOM_FOR_MORE, e.said()))
					: e;
		}
	}

	/**
	 * Read the archive in, which is not closed, into memory, by the same
	 * checks: what each of its files holds.
	 */
	static Map<ProjectPath, byte[]> contents(InputStream in, Limits limits)
			throws Refused {
		Map<ProjectPath, byte[]> contents = new LinkedHashMap<>();
		new LibraryImport((path, modified) -> new ByteArrayOutputStream() {
			@Override
			public void close() {
				contents.put(path, toByteArray());
			}
		}, limits).read(in);
		return contents;
	}

	private Rest read(InputStream in) throws Refused {
		LibraryArchive.Names names = new LibraryArchive.Names();
		int files = 0;
		Facts facts = Facts.NONE;
		int entries = 0;
		int hidden = 0;
		ZipOrigin from = null;
		Tail tail = new Tail(in);
		try {
			ZipInputStream zip = new ZipInputStream(tail);
			for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
				if (++entries > limits.entries()) {
					throw new LibraryArchive.TooMany(limits);
				}
				String name = entry.getName();
				if (entry.isDirectory()) {
					names.folder(name);
					copy(zip, null);
					continue;
				}
				ProjectPath path = names.file(name);
				if (name.equals(LibraryArchive.FACTS)) {
					byte[] text = text(zip);
					if (text == null) {
						throw new Refused(Said.of(Said.Kind.PART_TOO_LARGE,
								LibraryArchive.FACTS));
					}
					facts = LibraryArchive.facts(text);
				} else if (path == null) {
					++hidden;
					if (ZipOrigin.isFile(name)) {
						byte[] text = text(zip);
						ZipOrigin one = text == null ? null
								: ZipOrigin.of(name, text);
						// That of the outermost folder.
						from = one == null || from != null && from.top()
								.length() < one.top().length() ? from : one;
					} else if (state == null || !state.take(name, zip, this::copy)) {
						copy(zip, null);
					}
				} else {
					++files;
					stage(zip, path, entry.getTime());
				}
			}
			// What follows the entries is the zip's list of them.
			copy(tail, null);
		} catch (IOException | IllegalArgumentException e) {
			// A name that is not UTF-8 is an illegal argument. Android
			// 14 and later refuse a name with ".." or a leading slash
			// here themselves, before the names are checked.
			throw new Refused(Said.of(Said.Kind.NOT_ZIP_SAYS,
					e.getMessage() != null
							? Said.of(Said.Kind.IN_BRACKETS, Said.words(e))
							: ""));
		}
		if (entries == 0) {
			throw new Refused(Said.of(Said.Kind.NOT_A_ZIP));
		} else if (tail.entries() != entries) {
			throw new Refused(Said.of(Said.Kind.CUT_OFF,
					String.valueOf(entries)));
		}
		List<ProjectPath> folders = names.empty();
		if (files == 0 && folders.isEmpty()) {
			throw new Refused(Said.of(Said.Kind.HOLDS_NO_FILES));
		}
		return new Rest(folders, facts, hidden, from);
	}

	private void stage(InputStream in, ProjectPath path, long modified)
			throws IOException, Refused {
		OutputStream out;
		try {
			out = place.open(path, modified);
		} catch (IOException e) {
			throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		}
		try (out) {
			copy(in, new OutputStream() {
				@Override
				public void write(int b) throws IOException {
					write(new byte[]{(byte) b}, 0, 1);
				}

				// Not an error of the archive.
				@Override
				public void write(byte[] bytes, int offset, int count)
						throws IOException {
					try {
						out.write(bytes, offset, count);
					} catch (IOException e) {
						throw new Full();
					}
				}
			});
		} catch (Full e) {
			throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		}
	}

	// Read in to its end, into out when there is one; every byte counts.
	private void copy(InputStream in, OutputStream out)
			throws IOException, Refused {
		for (int n; (n = in.read(buffer)) > -1; ) {
			if ((left -= n) < 0) {
				throw new LibraryArchive.TooLarge(limits.bytes());
			}
			if (out != null) {
				out.write(buffer, 0, n);
			}
		}
	}

	// A text file of the app's, or null: it is small or not the app's.
	private byte[] text(InputStream in) throws IOException, Refused {
		ByteArrayOutputStream text = new ByteArrayOutputStream();
		byte[] bytes = new byte[8192];
		for (int n; (n = in.read(bytes)) > -1; ) {
			text.write(bytes, 0, n);
			if (text.size() > LibraryArchive.FACTS_BYTES) {
				copy(in, null);
				return null;
			}
		}
		return text.toByteArray();
	}

	private static final class Full extends IOException {
	}

	// Remembers the last bytes that were read, where the end record of
	// a zip is, whoever reads them.
	private static final class Tail extends FilterInputStream {
		private final byte[] last = new byte[END_SPAN];
		private long count;

		private Tail(InputStream in) {
			super(in);
		}

		@Override
		public int read() throws IOException {
			byte[] one = new byte[1];
			return read(one, 0, 1) < 1 ? -1 : one[0] & 0xff;
		}

		@Override
		public int read(byte[] bytes, int offset, int length)
				throws IOException {
			int n = in.read(bytes, offset, length);
			for (int i = Math.max(0, n - last.length); i < n; ++i) {
				last[(int) ((count + i) % last.length)] = bytes[offset + i];
			}
			count += Math.max(0, n);
			return n;
		}

		@Override
		public long skip(long n) throws IOException {
			byte[] skipped = new byte[(int) Math.min(n, 8192)];
			return Math.max(0, read(skipped, 0, skipped.length));
		}

		@Override
		public boolean markSupported() {
			return false;
		}

		// How many entries the end record lists, -1 without one: the
		// last one that ends where the bytes end.
		private int entries() {
			int length = (int) Math.min(count, last.length);
			for (int i = length - END; i >= 0; --i) {
				if (at(length, i) == 0x50 && at(length, i + 1) == 0x4b &&
						at(length, i + 2) == 5 && at(length, i + 3) == 6 &&
						i + END + (at(length, i + 20) |
								at(length, i + 21) << 8) == length) {
					return at(length, i + 10) | at(length, i + 11) << 8;
				}
			}
			return -1;
		}

		// The byte at index of the last length bytes.
		private int at(int length, int index) {
			return last[(int) ((count - length + index) % last.length)] &
					0xff;
		}
	}
}
