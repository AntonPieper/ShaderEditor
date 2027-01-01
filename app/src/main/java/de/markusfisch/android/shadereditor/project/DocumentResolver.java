package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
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

	/**
	 * All of them, for whoever must not miss one: waits where the provider
	 * says that it is still loading them, which {@link #children} refuses.
	 */
	default List<Document> loadedChildren(String folderId)
			throws IOException {
		return children(folderId);
	}

	default byte[] read(String id) throws IOException {
		return read(id, Long.MAX_VALUE);
	}

	byte[] read(String id, long limit) throws IOException;

	/** The {@link ProjectFiles#revision} of what it holds, of any size. */
	default String revision(String id) throws IOException {
		return ProjectFiles.revision(read(id));
	}

	/** All of it to out, of any size. */
	default void copy(String id, OutputStream out) throws IOException {
		out.write(read(id));
	}

	default byte[] head(String id, int count) throws IOException {
		byte[] bytes = read(id);
		return java.util.Arrays.copyOf(bytes,
				Math.min(count, bytes.length));
	}

	void write(String id, byte[] bytes) throws IOException;

	// A resolver that cannot stream collects the bytes first.
	default void write(String id, ProjectStore.Source source)
			throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		source.writeTo(out);
		write(id, out.toByteArray());
	}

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
