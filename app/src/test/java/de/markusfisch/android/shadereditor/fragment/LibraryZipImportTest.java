package de.markusfisch.android.shadereditor.fragment;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.net.Uri;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.Zips;

// A ZIP with nothing of the app's in it is not taken into the library.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LibraryZipImportTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void photosAreRefusedBeforeTheyAreUnpacked() throws IOException {
		byte[] photos = new Zips().add("a.jpg", "sea").end();
		// Not even its first entry can be read.
		photos[0] = 'P';
		photos[2] = 0;
		File zip = temp.newFile("photos.zip");
		Files.write(zip.toPath(), photos);
		FragmentActivity activity = Robolectric
				.buildActivity(FragmentActivity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);

		LibraryBackup.importFile(activity, Uri.fromFile(zip));
		until("what is told", () -> ShadowDialog.getLatestDialog() != null);

		TextView told = ((AlertDialog) ShadowDialog.getLatestDialog())
				.findViewById(android.R.id.message);
		assertEquals("photos.zip was not unpacked: there is no shader in it",
				told.getText().toString());
	}

	// A provider that gives a stream only is told after the reading.
	@Test
	public void photosReadFromAStreamAreNotAdded() throws IOException {
		Library library = library();

		assertEquals("there is no shader in it", take(library,
				new Zips().add("a.jpg", "sea").end()).problem());
		assertEquals(0, new File(temp.getRoot(), "user-files").list().length);
	}

	@Test
	public void anExportWithoutAShaderStillComesIn() throws IOException {
		Library library = library();

		assertNull(take(library, new Zips()
				.add(".shadereditor/library.txt", "format\t1\n")
				.add("a.jpg", "sea").end()).problem());
		assertEquals(1, new File(temp.getRoot(), "user-files").list().length);
	}

	// It comes after a long work: a line at the bottom is gone before one
	// looks.
	@Test
	public void theResultOfAnImportStaysUntilItIsAnswered()
			throws IOException {
		File zip = temp.newFile("one.zip");
		Files.write(zip.toPath(),
				new Zips().add("a.frag", "void main() {}\n").end());
		FragmentActivity activity = Robolectric
				.buildActivity(FragmentActivity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);

		LibraryBackup.importFile(activity, Uri.fromFile(zip));
		until("what is told", () -> ShadowDialog.getLatestDialog() != null);

		TextView told = ((AlertDialog) ShadowDialog.getLatestDialog())
				.findViewById(android.R.id.message);
		assertEquals(activity.getString(R.string.library_imported, 1, 0, 0),
				told.getText().toString());
	}

	private Library.Imported take(Library library, byte[] zip)
			throws IOException {
		return library.take(new ByteArrayInputStream(zip),
				new File(temp.getRoot(), "staging"));
	}

	private Library library() {
		File userFiles = new File(temp.getRoot(), "user-files");
		File files = new File(temp.getRoot(), "files");
		userFiles.mkdirs();
		files.mkdirs();
		return new Library(userFiles, files);
	}
}
