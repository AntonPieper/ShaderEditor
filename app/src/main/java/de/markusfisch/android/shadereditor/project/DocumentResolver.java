package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.util.List;

/**
 * The calls a documents provider answers for one grant, by document id.
 * Every call asks the provider again. A document that does not exist
 * throws a {@link java.io.FileNotFoundException}, lost permission a
 * {@link SecurityException}.
 */
public interface DocumentResolver {
	// flags are DocumentsContract.Document's; modified is milliseconds
	// since the epoch; ProjectStore.UNKNOWN where the provider does not tell.
	record Document(String id, String name, boolean folder, int flags,
			long size, long modified) {
		public Document(String id, String name, boolean folder, int flags) {
			this(id, name, folder, flags, ProjectStore.UNKNOWN,
					ProjectStore.UNKNOWN);
		}
	}

	Document document(String id) throws IOException;

	List<Document> children(String folderId) throws IOException;

	default byte[] read(String id) throws IOException {
		return read(id, Long.MAX_VALUE);
	}

	// Null when the provider offers none.
	default android.graphics.Bitmap thumbnail(String id, int size,
			android.os.CancellationSignal cancel) {
		return null;
	}

	byte[] read(String id, long limit) throws IOException;

	default byte[] head(String id, int count) throws IOException {
		byte[] bytes = read(id);
		return java.util.Arrays.copyOf(bytes,
				Math.min(count, bytes.length));
	}

	void write(String id, byte[] bytes) throws IOException;

	// The provider may store it under another name.
	String create(String folderId, String name, boolean folder)
			throws IOException;

	// Returns its id afterwards.
	String rename(String id, String name) throws IOException;

	// Returns its id afterwards.
	String move(String id, String fromFolderId, String toFolderId)
			throws IOException;

	// A folder with everything in it.
	void delete(String id) throws IOException;
}
