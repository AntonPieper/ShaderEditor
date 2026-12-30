package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * A small file of what the app keeps beside the user's files. Reading
 * one has three outcomes, and they are never mixed up: it is not
 * there, it holds these bytes, or it is there and cannot be read. Who
 * changes what a file holds must not take the third for the first.
 */
final class StateFile {
	// Runs after each change of the storage, for tests: a kill can come at any.
	static volatile Runnable stepped = () -> {
	};

	private StateFile() {
	}

	// Null when there is no such file; throws when it is there and cannot
	// be read.
	static byte[] read(File file) throws IOException {
		if (!file.exists()) {
			return null;
		}
		try (FileInputStream in = new FileInputStream(file)) {
			return read(in, file.length());
		}
	}

	// Returns whether there is none now.
	static boolean remove(File file) {
		boolean gone = file.delete();
		stepped.run();
		return gone || !file.exists();
	}

	// What is left of in, the length of which is about.
	static byte[] read(InputStream in, long length) throws IOException {
		return DirectoryProjectFiles.readBytes(in, length, Long.MAX_VALUE);
	}

	// In one rename; returns whether it holds them.
	static boolean replace(File file, byte[] bytes) {
		return replace(file, bytes, true);
	}

	/** Writes what a file is to hold. */
	interface Content {
		void write(OutputStream out) throws IOException;
	}

	// As above, for what is too large to be made in memory first.
	static boolean replace(File file, Content content) {
		return replace(file, content, true);
	}

	// Unforced, a crash of the device can leave the file empty, cut short
	// or gone: for what is only kept until it is made again.
	static boolean replace(File file, byte[] bytes, boolean forced) {
		return replace(file, out -> out.write(bytes), forced);
	}

	private static boolean replace(File file, Content content,
			boolean forced) {
		File folder = file.getParentFile();
		if (folder == null || (!folder.isDirectory() && !folder.mkdirs())) {
			return false;
		}
		File temp = new File(folder, file.getName() + ".tmp");
		try (FileOutputStream out = new FileOutputStream(temp)) {
			stepped.run();
			content.write(out);
			if (forced) {
				out.getFD().sync();
			}
			stepped.run();
		} catch (IOException e) {
			temp.delete();
			return false;
		}
		if (temp.renameTo(file)) {
			stepped.run();
			return true;
		}
		temp.delete();
		return false;
	}
}
