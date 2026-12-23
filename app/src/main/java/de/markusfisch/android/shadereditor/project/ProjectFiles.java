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
	interface Read {
	}

	/** revision is opaque and changes whenever the bytes do. */
	record Content(byte[] bytes, String revision) implements Read {
	}

	/** reason tells the user why, such as lost permission. */
	record Failed(String reason) implements Read {
	}

	/** Why a file was not read: it is larger than the limit asked. */
	String TOO_LARGE = "it is too large";

	/**
	 * What the root is to the search for a file's project folder
	 * (SPEC 1): a folder that may be one; the app's own storage, where
	 * projects lie and which is none; or one document opened alone.
	 */
	enum Top {
		PROJECT, HOLDS_PROJECTS, ONE_FILE
	}

	// Every store that wraps another hands this on.
	default Top top() {
		return Top.PROJECT;
	}

	// null when there is no file at path.
	Read read(ProjectPath path);

	// Whether a file is at path, whether or not it can be read; a store
	// that reads a stream reads no more than a buffer of it.
	default boolean exists(ProjectPath path) {
		return read(path, 0) != null;
	}

	// As exists, where a build depends on the answer.
	default boolean look(ProjectPath path) {
		return exists(path);
	}

	// Fails with TOO_LARGE past limit bytes; a store that reads a stream
	// stops after limit bytes and a buffer.
	default Read read(ProjectPath path, long limit) {
		Read read = read(path);
		return read instanceof Content content &&
				content.bytes().length > limit
				? new Failed(TOO_LARGE)
				: read;
	}

	/**
	 * Return at most the first count bytes of the file at path, or null
	 * when there is no such file or it cannot be read. A store that reads
	 * a stream stops after them; one that cannot answers only for a file
	 * of no more than count bytes, so nothing larger is read whole.
	 */
	default byte[] head(ProjectPath path, int count) {
		return read(path, count) instanceof Content content
				? content.bytes()
				: null;
	}

	// Every Java platform has it.
	static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	static String revision(byte[] bytes) {
		MessageDigest digest = sha256();
		digest.update(bytes);
		return revision(digest);
	}

	// Of the bytes a SHA-256 digest was updated with.
	static String revision(MessageDigest digest) {
		StringBuilder sb = new StringBuilder("sha256:");
		for (byte b : digest.digest()) {
			sb.append(Character.forDigit((b >> 4) & 15, 16))
					.append(Character.forDigit(b & 15, 16));
		}
		return sb.toString();
	}
}
