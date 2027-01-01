package de.markusfisch.android.shadereditor.project;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.DocumentsContract;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Asks a documents provider through a ContentResolver, by the document
 * ids of a tree grant, or for the one document of a document grant.
 */
public final class ContentDocumentResolver implements DocumentResolver {
	private static final String[] COLUMNS = {
			DocumentsContract.Document.COLUMN_DOCUMENT_ID,
			DocumentsContract.Document.COLUMN_DISPLAY_NAME,
			DocumentsContract.Document.COLUMN_MIME_TYPE,
			DocumentsContract.Document.COLUMN_FLAGS,
			DocumentsContract.Document.COLUMN_SIZE,
			DocumentsContract.Document.COLUMN_LAST_MODIFIED,
	};

	private static final int LOADING_SECONDS = 30;

	private final ContentResolver resolver;
	private final Uri tree;
	private final Uri document;

	private ContentDocumentResolver(ContentResolver resolver, Uri tree,
			Uri document) {
		this.resolver = resolver;
		this.tree = tree;
		this.document = document;
	}

	public static ContentDocumentResolver forTree(ContentResolver resolver,
			Uri tree) {
		return new ContentDocumentResolver(resolver, tree, null);
	}

	// From ACTION_OPEN_DOCUMENT or an intent: every id names that document.
	public static ContentDocumentResolver forDocument(
			ContentResolver resolver, Uri document) {
		return new ContentDocumentResolver(resolver, null, document);
	}

	@Override
	public Document document(String id) throws IOException {
		try (Cursor cursor = query(uri(id))) {
			if (!cursor.moveToFirst()) {
				throw new FileNotFoundException(id);
			}
			return document(cursor);
		}
	}

	@Override
	public List<Document> children(String folderId) throws IOException {
		if (tree == null) {
			throw new FileNotFoundException("a document has no children");
		}
		try (Cursor cursor = query(DocumentsContract
				.buildChildDocumentsUriUsingTree(tree, folderId))) {
			if (isLoading(cursor)) {
				throw stillLoading();
			}
			return documents(cursor);
		}
	}

	@Override
	public List<Document> loadedChildren(String folderId)
			throws IOException {
		return loadedChildren(folderId, TimeUnit.SECONDS.toNanos(
				LOADING_SECONDS));
	}

	// Asked once more when nanos are over, as not every provider gives
	// notice.
	List<Document> loadedChildren(String folderId, long nanos)
			throws IOException {
		if (tree == null) {
			return children(folderId);
		}
		Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree,
				folderId);
		long until = System.nanoTime() + nanos;
		for (boolean last = false; ; ) {
			CountDownLatch changed = new CountDownLatch(1);
			try (Cursor cursor = query(uri)) {
				if (!isLoading(cursor)) {
					return documents(cursor);
				} else if (last) {
					throw stillLoading();
				}
				// How a provider says that there is more.
				cursor.registerContentObserver(new ContentObserver(null) {
					@Override
					public void onChange(boolean self) {
						changed.countDown();
					}
				});
				// It may have said so before anybody listened.
				try (Cursor again = query(uri)) {
					if (!isLoading(again)) {
						return documents(again);
					}
				}
				last = !changed.await(until - System.nanoTime(),
						TimeUnit.NANOSECONDS) || System.nanoTime() >= until;
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw stillLoading();
			}
		}
	}

	private static IOException stillLoading() {
		return new IOException("the folder is still loading, try again");
	}

	private static boolean isLoading(Cursor cursor) {
		Bundle extras = cursor.getExtras();
		return extras != null &&
				extras.getBoolean(DocumentsContract.EXTRA_LOADING);
	}

	private static List<Document> documents(Cursor cursor) {
		List<Document> documents = new ArrayList<>();
		while (cursor.moveToNext()) {
			documents.add(document(cursor));
		}
		return documents;
	}

	@Override
	public byte[] read(String id, long limit) throws IOException {
		return read(resolver, uri(id), limit, null);
	}

	/** The bytes of uri, null when they are more than limit. */
	public static byte[] read(ContentResolver resolver, Uri uri, long limit,
			CancellationSignal cancel) throws IOException {
		// As openInputStream opens it, with the length the provider tells, so a
		// file is read into one array of its size.
		try (AssetFileDescriptor file = resolver.openAssetFileDescriptor(
				uri, "r", cancel);
				InputStream in = file != null
						? file.createInputStream()
						: null) {
			if (in == null) {
				throw new FileNotFoundException(uri.toString());
			}
			// Without a length of the provider's own it is what the system
			// says of the file.
			if (file.getDeclaredLength() ==
					AssetFileDescriptor.UNKNOWN_LENGTH &&
					file.getLength() > limit) {
				return null;
			}
			return DirectoryProjectFiles.readBytes(in, file.getLength(),
					limit);
		}
	}

	@Override
	public String revision(String id) throws IOException {
		try (InputStream in = resolver.openInputStream(uri(id))) {
			if (in == null) {
				throw new FileNotFoundException(id);
			}
			return DirectoryProjectFiles.revision(in);
		}
	}

	@Override
	public void copy(String id, OutputStream out) throws IOException {
		try (InputStream in = resolver.openInputStream(uri(id))) {
			if (in == null) {
				throw new FileNotFoundException(id);
			}
			DirectoryProjectFiles.copy(in, out);
		}
	}

	@Override
	public byte[] head(String id, int count) throws IOException {
		try (InputStream in = resolver.openInputStream(uri(id))) {
			if (in == null) {
				throw new FileNotFoundException(id);
			}
			return DirectoryProjectFiles.head(in, count);
		}
	}

	@Override
	public void write(String id, byte[] bytes) throws IOException {
		write(id, out -> out.write(bytes));
	}

	@Override
	public void write(String id, ProjectStore.Source source)
			throws IOException {
		try (OutputStream out = resolver.openOutputStream(uri(id), "wt")) {
			if (out == null) {
				throw new FileNotFoundException(id);
			}
			source.writeTo(out);
		}
	}

	@Override
	public String create(String folderId, String name, boolean folder)
			throws IOException {
		// A file type would make some providers append its extension.
		return id(DocumentsContract.createDocument(resolver, uri(folderId),
				folder
						? DocumentsContract.Document.MIME_TYPE_DIR
						: "application/octet-stream",
				name), Said.of(Said.Kind.STORAGE_CANNOT_CREATE, name));
	}

	@Override
	public String rename(String id, String name) throws IOException {
		return id(DocumentsContract.renameDocument(resolver, uri(id), name),
				Said.of(Said.Kind.STORAGE_DID_NOT_RENAME, name));
	}

	@Override
	public String move(String id, String fromFolderId, String toFolderId)
			throws IOException {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			throw new IOException("moving needs Android 7");
		}
		return id(DocumentsContract.moveDocument(resolver, uri(id),
				uri(fromFolderId), uri(toFolderId)),
				Said.of(Said.Kind.STORAGE_DID_NOT_MOVE));
	}

	@Override
	public void delete(String id) throws IOException {
		if (!DocumentsContract.deleteDocument(resolver, uri(id))) {
			throw new IOException("the storage refused");
		}
	}

	private Uri uri(String id) {
		return tree != null
				? DocumentsContract.buildDocumentUriUsingTree(tree, id)
				: document;
	}

	private Cursor query(Uri uri) throws IOException {
		Cursor cursor = resolver.query(uri, COLUMNS, null, null, null);
		if (cursor == null) {
			throw new IOException("the storage did not answer");
		}
		return cursor;
	}

	private static Document document(Cursor cursor) {
		String name = cursor.getString(1);
		return new Document(cursor.getString(0), name != null ? name : "",
				DocumentsContract.Document.MIME_TYPE_DIR.equals(
						cursor.getString(2)),
				cursor.getInt(3), known(cursor, 4), known(cursor, 5));
	}

	private static long known(Cursor cursor, int column) {
		return cursor.isNull(column)
				? ProjectStore.UNKNOWN
				: cursor.getLong(column);
	}

	private static String id(Uri uri, Said failure) throws IOException {
		if (uri == null) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED, failure);
		}
		return DocumentsContract.getDocumentId(uri);
	}
}
