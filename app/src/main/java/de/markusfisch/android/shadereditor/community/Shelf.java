package de.markusfisch.android.shadereditor.community;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * What of Community is on the phone, and which authors and shaders are
 * hidden.
 *
 * Two places: the cache (the site's files, pictures; at most a given
 * number of bytes, the oldest out first; Android may clear it) and the
 * kept shaders (the ZIPs that were opened, the last {@link #SHADERS}),
 * with the list of hidden authors beside them, and the list of all
 * shaders with what is noted of it (STAYS): no number of pictures takes
 * the place of those. Every file is written whole beside its place and
 * moved there, so a file that is there is a whole one, also after the
 * process died in the middle of writing it.
 * Nothing is keyed by the site: cached files by their whole address, kept
 * ZIPs by their checksum, so a site never reads what another stored, and
 * what is not used goes by itself.
 */
public final class Shelf {
	/** How long a stored file of the site is current without asking. */
	public static final long FRESH_MS = 10 * 60 * 1000L;
	/** How many opened shaders are kept. */
	public static final int SHADERS = 30;

	/** A note: the ids of the shaders somebody was shown, one to a line. */
	static final String SEEN = "seen";

	// The last part of the addresses of what never goes: few, and small.
	private static final Set<String> STAYS = Set.of("index.json",
			"all.json", SEEN);
	private static final Pattern SUM = Pattern.compile("[0-9a-f]{64}");
	private static final String TEMP = ".tmp";

	/** A stored file: its body, the ETag it came with and when it was current. */
	public record Stored(byte[] bytes, String etag, long at) {
	}

	/** The time in ms; the shelf's own, so that a test sets it. */
	public interface Clock {
		long now();
	}

	private final File cache;
	private final File kept;
	private final long maxBytes;
	private final Clock clock;
	private final Set<String> hidden = new TreeSet<>();
	// What the cache holds, counted once and kept up to date, so that a
	// write below the limit asks the disk for nothing but itself.
	private final Object cacheLock = new Object();
	private long cacheBytes;

	/** A file as it was when it was looked at, so that sorting is steady. */
	private record Aged(File file, long time, long size) {
	}

	/**
	 * Opens the store. Reads and writes the disk: call it off the main
	 * thread. The two folders need not exist yet.
	 */
	public Shelf(File cache, File kept, long maxBytes, Clock clock) {
		this.cache = cache;
		this.kept = kept;
		this.maxBytes = maxBytes;
		this.clock = clock;
		cache.mkdirs();
		kept.mkdirs();
		for (File dir : new File[]{cache, kept}) {
			for (File file : listed(dir)) {
				// What a process that died left behind: never a whole file.
				if (file.getName().endsWith(TEMP)) {
					file.delete();
				}
			}
		}
		for (File file : listed(cache)) {
			cacheBytes += file.length();
		}
		String lines = text(new File(kept, "hidden"));
		if (lines != null) {
			for (String line : lines.split("\n")) {
				if (!line.isEmpty()) {
					hidden.add(line);
				}
			}
		}
	}

	public long now() {
		return clock.now();
	}

	/** The stored file for an address of the site, or null. */
	public Stored read(String url) {
		File file = cacheFile(url);
		try {
			byte[] all = bytes(file);
			int end = 0;
			while (end < all.length && all[end] != '\n') {
				++end;
			}
			if (end == all.length) {
				return null;
			}
			return new Stored(Arrays.copyOfRange(all, end + 1, all.length),
					new String(all, 0, end, StandardCharsets.UTF_8),
					file.lastModified());
		} catch (IOException e) {
			return null;
		}
	}

	/** Whether the file was current within the last {@link #FRESH_MS}. */
	public boolean isFresh(Stored stored) {
		long age = now() - stored.at();
		return age >= 0 && age < FRESH_MS;
	}

	/**
	 * Stores a file of the site, with its ETag (null if it came without),
	 * and makes room. Throws when the disk does not take it; what was
	 * stored before stays.
	 */
	public void write(String url, byte[] body, String etag)
			throws IOException {
		File file = cacheFile(url);
		byte[] head = (etag == null ? "" : etag.replace('\n', ' '))
				.concat("\n").getBytes(StandardCharsets.UTF_8);
		byte[] all = Arrays.copyOf(head, head.length + body.length);
		System.arraycopy(body, 0, all, head.length, body.length);
		synchronized (cacheLock) {
			long before = file.length();
			replace(file, all);
			file.setLastModified(now());
			if (file.getParentFile().equals(kept)) {
				return;
			}
			cacheBytes += all.length - before;
			if (cacheBytes > maxBytes) {
				trim();
			}
		}
	}

	/** The stored file is still current as of now (the site said 304). */
	public void touch(String url) {
		cacheFile(url).setLastModified(now());
	}

	/** A kept shader by the sha256 of its ZIP, or null. Counts as opened. */
	public byte[] shader(String sha256) {
		if (!SUM.matcher(sha256).matches()) {
			return null;
		}
		File file = new File(kept, sha256);
		try {
			byte[] zip = bytes(file);
			file.setLastModified(now());
			return zip;
		} catch (IOException e) {
			return null;
		}
	}

	/** Whether the ZIP of a shader is kept; not an opening of it. */
	public boolean hasShader(String sha256) {
		return SUM.matcher(sha256).matches() &&
				new File(kept, sha256).isFile();
	}

	/** How many bytes the kept ZIP has, 0 where none is kept. */
	public long size(String sha256) {
		return SUM.matcher(sha256).matches()
				? new File(kept, sha256).length()
				: 0;
	}

	/** Lets the kept ZIP of a shader go. */
	public void drop(String sha256) {
		if (SUM.matcher(sha256).matches()) {
			new File(kept, sha256).delete();
		}
	}

	/** Keeps the ZIP of a shader that was opened. */
	public void putShader(String sha256, byte[] zip) throws IOException {
		if (!SUM.matcher(sha256).matches()) {
			throw new IOException("not a checksum");
		}
		File file = new File(kept, sha256);
		replace(file, zip);
		file.setLastModified(now());
	}

	/**
	 * Lets the oldest shaders go beyond {@link #SHADERS}, except those in
	 * keep (the one that is shown, one with text not saved).
	 */
	public void letShadersGo(Set<String> keep) {
		List<Aged> shaders = aged(kept, true);
		for (int i = 0; shaders.size() > SHADERS && i < shaders.size(); ++i) {
			File old = shaders.get(i).file();
			if (!keep.contains(old.getName())) {
				old.delete();
				shaders.remove(i--);
			}
		}
	}

	/** The authors and the ids of shaders the person hid, sorted. */
	public synchronized List<String> hidden() {
		return new ArrayList<>(hidden);
	}

	public synchronized boolean isHidden(String author) {
		return hidden.contains(author);
	}

	/**
	 * Returns whether the list changed. Throws when the disk does not take
	 * the list; it is then unchanged.
	 */
	public synchronized boolean hide(String author) throws IOException {
		return change(hidden.add(author));
	}

	public synchronized boolean unhide(String author) throws IOException {
		return change(hidden.remove(author));
	}

	private boolean change(boolean changed) throws IOException {
		if (changed) {
			try {
				replace(new File(kept, "hidden"), String.join("\n", hidden)
						.getBytes(StandardCharsets.UTF_8));
			} catch (IOException e) {
				// The list on disk is the truth: read it back.
				hidden.clear();
				String lines = text(new File(kept, "hidden"));
				if (lines != null) {
					hidden.addAll(Arrays.asList(lines.split("\n")));
					hidden.remove("");
				}
				throw e;
			}
		}
		return changed;
	}

	// Counts again from the disk and removes the oldest down to three
	// quarters of the limit, so that the next writes do not trim again.
	private void trim() {
		List<Aged> files = aged(cache, false);
		long total = 0;
		for (Aged f : files) {
			total += f.size();
		}
		for (int i = 0; total > maxBytes - maxBytes / 4 && i < files.size();
				++i) {
			total -= files.get(i).size();
			files.get(i).file().delete();
		}
		cacheBytes = total;
	}

	// The files of a folder, oldest first; each is asked for its time
	// once, so that a file touched meanwhile cannot unsettle the sort.
	private static List<Aged> aged(File dir, boolean shadersOnly) {
		List<Aged> files = new ArrayList<>();
		for (File file : listed(dir)) {
			String name = file.getName();
			if (shadersOnly ? SUM.matcher(name).matches()
					: !name.endsWith(TEMP)) {
				files.add(new Aged(file, file.lastModified(), file.length()));
			}
		}
		Collections.sort(files, (a, b) -> {
			int byTime = Long.compare(a.time(), b.time());
			return byTime != 0 ? byTime
					: a.file().getName().compareTo(b.file().getName());
		});
		return files;
	}

	private static byte[] bytes(File file) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > -1;) {
				out.write(buffer, 0, n);
			}
			return out.toByteArray();
		}
	}

	private File cacheFile(String url) {
		try {
			byte[] sum = MessageDigest.getInstance("SHA-256")
					.digest(url.getBytes(StandardCharsets.UTF_8));
			StringBuilder name = new StringBuilder();
			for (int i = 0; i < 20; ++i) {
				name.append(String.format("%02x", sum[i]));
			}
			return new File(STAYS.contains(url.substring(
					url.lastIndexOf('/') + 1)) ? kept : cache,
					name.toString());
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	private static File[] listed(File dir) {
		File[] files = dir.listFiles();
		return files == null ? new File[0] : files;
	}

	private static String text(File file) {
		try {
			return new String(bytes(file),
					StandardCharsets.UTF_8);
		} catch (IOException e) {
			return null;
		}
	}

	// Written whole beside its place and then moved there: the place
	// holds either the old file or the new, never half of one.
	private static void replace(File target, byte[] data) throws IOException {
		File temp = File.createTempFile("write", TEMP, target.getParentFile());
		try {
			try (FileOutputStream out = new FileOutputStream(temp)) {
				out.write(data);
				out.getFD().sync();
			}
			// rename(2) replaces the target in one step.
			if (!temp.renameTo(target)) {
				throw new IOException("cannot move " + temp + " to " + target);
			}
		} finally {
			temp.delete();
		}
	}
}
