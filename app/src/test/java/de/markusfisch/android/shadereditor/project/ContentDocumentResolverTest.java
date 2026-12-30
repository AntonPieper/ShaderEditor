package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;

// A provider that lists what it knows and says that it is still loading.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ContentDocumentResolverTest {
	private static final Uri TREE = Uri.parse("content://loading/tree/root");

	@Test
	public void whoMustNotMissAFileWaitsUntilAllAreLoaded()
			throws IOException {
		Loading provider = Robolectric.buildContentProvider(Loading.class)
				.create("loading").get();
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertThrows(IOException.class, () -> resolver.children("root"));
		provider.asked = 0;
		assertEquals("a.frag", resolver.loadedChildren("root").get(0)
				.name());
		assertEquals(3, provider.asked);
	}

	@Test
	public void itIsAskedOnceMoreWhenTheTimeIsOver() throws IOException {
		Loading provider = Robolectric.buildContentProvider(Loading.class)
				.create("loading").get();
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		provider.silent = true;
		assertEquals(1, resolver.loadedChildren("root", 0).size());

		// One that gives notice and is never done.
		provider.silent = false;
		provider.asked = Integer.MIN_VALUE;
		assertThrows(IOException.class, () ->
				resolver.loadedChildren("root", 0));
		assertEquals(Integer.MIN_VALUE + 3, provider.asked);
	}

	public static final class Loading extends ContentProvider {
		private int asked;
		private boolean silent;

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection,
				String[] arguments, String order) {
			++asked;
			MatrixCursor cursor = new MatrixCursor(projection);
			cursor.setNotificationUri(getContext().getContentResolver(),
					TREE);
			if (asked > 2) {
				cursor.addRow(new Object[]{"a", "a.frag", "text/plain", 0, 1,
						1});
				return cursor;
			}
			Bundle loading = new Bundle();
			loading.putBoolean(DocumentsContract.EXTRA_LOADING, true);
			cursor.setExtras(loading);
			if (!silent && (asked == 2 || asked < 0)) {
				getContext().getContentResolver().notifyChange(TREE, null);
			}
			return cursor;
		}

		// A change that is answered with no document; a rename fails.
		@Override
		public Bundle call(String method, String argument, Bundle extras) {
			if (method.endsWith("renameDocument")) {
				throw new IllegalStateException();
			}
			return new Bundle();
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] arguments) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection,
				String[] arguments) {
			return 0;
		}
	}
}
