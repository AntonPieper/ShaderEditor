package de.markusfisch.android.shadereditor.fragment;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Looper;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Zips;

// A ZIP with nothing of the app's in it is not taken into the library.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LibraryZipImportTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Before
	public void freshLibrary() {
		ReflectionHelpers.setStaticField(LibraryBackup.class, "projects",
				null);
	}

	@After
	public void answered() {
		// Else the next test's screen is told: it is the process's.
		ReflectionHelpers.setStaticField(LibraryBackup.class, "untold", null);
	}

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
				new Zips().add("a.jpg", "sea").end()).problem().english());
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
		assertEquals(activity.getString(R.string.library_imported_named, "a.frag"),
				told.getText().toString());
	}

	@Test
	public void theOneShaderIsNamedAndOpensOnTheScreenThatCan()
			throws IOException {
		FragmentActivity activity = screen().get();
		List<ProjectPath> opened = new ArrayList<>();
		LibraryBackup.setOnImported(activity, () -> {
		}, opened::add);
		LibraryBackup.importFile(activity,
				Uri.fromFile(zip("one.zip", "void main() {}\n")));
		until("what is told", () -> ShadowDialog.getLatestDialog() != null);
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();

		assertEquals(activity.getString(R.string.library_imported_named,
				"a.frag"), ((TextView) dialog.findViewById(
				android.R.id.message)).getText().toString());
		dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		assertEquals(List.of(ProjectPath.of("a.frag")), opened);
	}

	// What came under another name stays for a dialog.
	@Test
	public void withoutAScreenTheNoticeIsTheFirstSentence()
			throws IOException {
		LibraryBackup.importFile(screen().get(),
				Uri.fromFile(zip("one.zip", "void main() {}\n")));
		until("the result", () -> ShadowDialog.getLatestDialog() != null);
		ShadowDialog.getLatestDialog().dismiss();

		FragmentActivity gone = screen().get();
		LibraryBackup.importFile(gone,
				Uri.fromFile(zip("two.zip", "void main() { }\n")));
		gone.finish();
		until("the notice", () -> ShadowToast.getTextOfLatestToast() != null);

		assertEquals(gone.getString(R.string.library_imported_named,
				"a 2.frag"), ShadowToast.getTextOfLatestToast());
	}

	// A turn of the phone during a long import makes the screen anew.
	@Test
	public void noDialogIsShownOnADestroyedScreen() throws IOException {
		ActivityController<FragmentActivity> controller = screen();
		LibraryBackup.importFile(controller.get(),
				Uri.fromFile(zip("one.zip", "void main() {}\n")));
		controller.pause().stop().destroy();
		ShadowDialog.reset();
		until("the result", () -> ShadowDialog.getLatestDialog() != null ||
				ShadowToast.getTextOfLatestToast() != null);

		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void theNextScreenShowsWhatWasNotAnswered() throws IOException {
		ActivityController<FragmentActivity> old = screen();
		LibraryBackup.importFile(old.get(),
				Uri.fromFile(zip("one.zip", "void main() {}\n")));
		until("the result", () -> ShadowDialog.getLatestDialog() != null);
		old.pause().stop().destroy();
		ShadowDialog.reset();

		FragmentActivity next = screen().get();
		LibraryBackup.setOnImported(next, () -> {
		});
		until("told again", () -> ShadowDialog.getLatestDialog() != null);
		assertEquals(next.getString(R.string.library_imported_named, "a.frag"),
				((TextView) ShadowDialog.getLatestDialog()
						.findViewById(android.R.id.message))
						.getText().toString());

		// Answered, it is not told again.
		ShadowDialog.getLatestDialog().dismiss();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		ShadowDialog.reset();
		LibraryBackup.setOnImported(screen().get(), () -> {
		});
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertNull(ShadowDialog.getLatestDialog());
	}

	private File zip(String name, String text) throws IOException {
		File zip = temp.newFile(name);
		Files.write(zip.toPath(), new Zips().add("a.frag", text).end());
		return zip;
	}

	private static ActivityController<FragmentActivity> screen() {
		ActivityController<FragmentActivity> controller =
				Robolectric.buildActivity(FragmentActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		return controller.setup();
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
