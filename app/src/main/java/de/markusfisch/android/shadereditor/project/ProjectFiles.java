package de.markusfisch.android.shadereditor.project;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The files of one opened project root, keyed by logical path, as a
 * build reads them. Nothing throws: every outcome, also bad input and
 * I/O trouble, is a value. What lists and changes files is
 * {@link ProjectStore}.
 */
public interface ProjectFiles {
	/**
	 * What reading a file found: {@link Content} or {@link Failed}.
	 */
	interface Read {
	}

	/**
	 * The bytes of a file and an opaque revision that changes whenever
	 * the bytes change.
	 */
	record Content(byte[] bytes, String revision) implements Read {
	}

	/**
	 * A file that could not be read, for example because permission was
	 * lost; reason tells the user why.
	 */
	record Failed(String reason) implements Read {
	}

	/** Why a file was not read: it is larger than the limit asked. */
	String TOO_LARGE = "it is too large";

	/**
	 * Read a file: its content, why it could not be read, or null when
	 * there is no file at path.
	 */
	Read read(ProjectPath path);

	/**
	 * Read a file as {@link #read(ProjectPath)} does, unless it has more
	 * than limit bytes: then fail with {@link #TOO_LARGE}. A store that
	 * reads a stream stops after limit bytes and a buffer.
	 */
	default Read read(ProjectPath path, long limit) {
		Read read = read(path);
		return read instanceof Content content &&
				content.bytes().length > limit
				? new Failed(TOO_LARGE)
				: read;
	}

	/**
	 * Return at most the first count bytes of the file at path, to tell
	 * what it is without reading it whole, or null when they are not
	 * known: there is no such file, or it cannot be read. A store that
	 * reads a stream stops after them. One that cannot answers only for
	 * a file of no more than count bytes, so that nothing larger is
	 * read to look at its beginning.
	 */
	default byte[] head(ProjectPath path, int count) {
		return read(path, count) instanceof Content content
				? content.bytes()
				: null;
	}

	/**
	 * Return a revision of these bytes that changes whenever they do, or
	 * null when SHA-256 is not available.
	 */
	static String revision(byte[] bytes) {
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			return null;
		}
		digest.update(bytes);
		return revision(digest);
	}

	/**
	 * Return the revision of the bytes digest, a SHA-256 digest, was
	 * updated with, as {@link #revision(byte[])} returns it.
	 */
	static String revision(MessageDigest digest) {
		StringBuilder sb = new StringBuilder("sha256:");
		for (byte b : digest.digest()) {
			sb.append(Character.forDigit((b >> 4) & 15, 16))
					.append(Character.forDigit(b & 15, 16));
		}
		return sb.toString();
	}
}
