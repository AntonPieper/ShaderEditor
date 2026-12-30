package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Files in memory that do what {@link Disk#REAL} does with files of the
 * device: a rename gives the name in place of the file that had it, a
 * listing comes in no order one could rely on, deleting what is not
 * there succeeds, a sync makes a missing file, and a folder goes only
 * empty. There are no links, so a path is its own canonical path once
 * absolute; each write is later than the one before.
 */
final class MemoryDisk implements Disk {
	private final Map<File, byte[]> files = new HashMap<>();
	private final Map<File, Long> written = new HashMap<>();
	private final Set<File> dirs = new HashSet<>();
	// The names in each folder, of files and folders.
	private final Map<File, Set<String>> children = new HashMap<>();
	// Each path asked for, absolute and normalized: the same paths
	// come again and again, and normalizing one costs more than what
	// is done with it.
	private final Map<String, File> paths = new HashMap<>();
	private long clock;
	private int temps;

	// All files, for restore: no array of them is ever written into.
	Map<File, byte[]> all() {
		return new HashMap<>(files);
	}

	void restore(Map<File, byte[]> all) {
		files.clear();
		written.clear();
		dirs.clear();
		children.clear();
		all.forEach((file, bytes) -> {
			for (File d = file.getParentFile(); d != null && dirs.add(d);
					d = d.getParentFile()) {
				added(d);
			}
			put(file, bytes);
		});
	}

	private File at(File file) {
		File at = paths.get(file.getPath());
		if (at == null) {
			at = file.getAbsoluteFile().toPath().normalize().toFile();
			paths.put(file.getPath(), at);
		}
		return at;
	}

	@Override
	public byte[] read(File file, long max) throws IOException {
		byte[] bytes = files.get(at(file));
		if (bytes == null) {
			throw new FileNotFoundException(file.getPath());
		}
		return Arrays.copyOf(bytes, (int) Math.min(bytes.length, max));
	}

	@Override
	public File[] list(File dir) {
		String[] names = names(dir);
		if (names == null) {
			return null;
		}
		File[] list = new File[names.length];
		for (int i = 0; i < names.length; ++i) {
			list[i] = new File(dir, names[i]);
		}
		return list;
	}

	@Override
	public File temp(File dir, String prefix, String suffix)
			throws IOException {
		for (File d = at(dir); d != null && !dirs.contains(d);
				d = d.getParentFile()) {
			if (files.containsKey(d)) {
				throw new IOException("no folder");
			}
			dirs.add(d);
			added(d);
		}
		File temp = new File(dir, prefix + ++temps + suffix);
		put(at(temp), new byte[0]);
		return temp;
	}

	@Override
	public void write(File file, ProjectStore.Source source, boolean append)
			throws IOException {
		File at = at(file);
		if (!dirs.contains(at.getParentFile()) || dirs.contains(at)) {
			throw new FileNotFoundException(file.getPath());
		}
		// Opened, it is made or emptied; what is written follows.
		if (!append || !files.containsKey(at)) {
			put(at, new byte[0]);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(files.get(at));
		source.writeTo(out);
		put(at, out.toByteArray());
	}

	@Override
	public void sync(File file) throws IOException {
		File at = at(file);
		if (!dirs.contains(at.getParentFile()) || dirs.contains(at)) {
			throw new FileNotFoundException(file.getPath());
		} else if (!files.containsKey(at)) {
			put(at, new byte[0]);
		}
	}

	@Override
	public boolean rename(File from, File to) {
		File source = at(from);
		File target = at(to);
		byte[] bytes = files.get(source);
		if (bytes == null || !dirs.contains(target.getParentFile()) ||
				dirs.contains(target)) {
			return false;
		}
		files.remove(source);
		removed(source);
		files.put(target, bytes);
		added(target);
		written.put(target, written.remove(source));
		return true;
	}

	@Override
	public boolean delete(File file) {
		File at = at(file);
		if (dirs.contains(at)) {
			if (names(at).length > 0) {
				return false;
			}
			dirs.remove(at);
			removed(at);
			return true;
		}
		files.remove(at);
		removed(at);
		written.remove(at);
		return true;
	}

	@Override
	public boolean exists(File file) {
		return dirs.contains(at(file)) || files.containsKey(at(file));
	}

	@Override
	public boolean isFile(File file) {
		return files.containsKey(at(file));
	}

	@Override
	public long length(File file) {
		byte[] bytes = files.get(at(file));
		return bytes != null ? bytes.length : 0;
	}

	@Override
	public long lastModified(File file) {
		Long time = written.get(at(file));
		return time != null ? time : 0;
	}

	@Override
	public String[] names(File dir) {
		File at = at(dir);
		if (!dirs.contains(at)) {
			return null;
		}
		Set<String> names = children.get(at);
		return names != null ? names.toArray(new String[0]) : new String[0];
	}

	@Override
	public InputStream open(File file) throws IOException {
		return new ByteArrayInputStream(read(file, Long.MAX_VALUE));
	}

	@Override
	public String canonical(File file) {
		return at(file).getPath();
	}

	private void put(File at, byte[] bytes) {
		files.put(at, bytes);
		written.put(at, ++clock);
		added(at);
	}

	private void added(File at) {
		Set<String> names = children.get(at.getParentFile());
		if (names == null) {
			names = new HashSet<>();
			children.put(at.getParentFile(), names);
		}
		names.add(at.getName());
	}

	private void removed(File at) {
		Set<String> names = children.get(at.getParentFile());
		if (names != null) {
			names.remove(at.getName());
		}
	}
}
