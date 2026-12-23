package de.markusfisch.android.shadereditor.provider;

import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.database.Cursor;
import android.provider.DocumentsContract.Document;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.project.ProviderDocuments;

import java.io.File;
import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class UserFilesProviderTest {
	// As what a clone wrote: other apps are told no time, not 1970.
	@Test
	public void aFileWithoutATimeSaysNone() throws IOException {
		Context context = RuntimeEnvironment.getApplication();
		File folder = UserFilesProvider.getUserFilesDir(context);
		assertTrue(folder.mkdirs() || folder.isDirectory());
		File file = new File(folder, "a.frag");
		assertTrue(file.createNewFile());
		assertTrue(file.setLastModified(0));
		UserFilesProvider provider = Robolectric.buildContentProvider(
				UserFilesProvider.class).create().get();
		try (Cursor found = provider.queryChildDocuments(
				ProviderDocuments.ROOT, null, (String) null)) {
			assertTrue(found.moveToFirst());
			assertTrue(found.isNull(found.getColumnIndexOrThrow(
					Document.COLUMN_LAST_MODIFIED)));
		}
	}
}
