package de.markusfisch.android.shadereditor.fragment;

import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Zips;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.widget.SaidWords;

// Why a ZIP does not come into the library is said in the reader's language:
// before it is unpacked, while it is read and while it is added.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "de")
public class LibraryRefusalTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Before
	public void freshLibrary() {
		ReflectionHelpers.setStaticField(LibraryBackup.class, "projects",
				null);
	}

	@After
	public void answered() {
		ReflectionHelpers.setStaticField(LibraryBackup.class, "untold", null);
	}

	@Test
	public void aZipWithoutShaderIsSaidInGerman() throws IOException {
		byte[] photos = new Zips().add("a.jpg", "sea").end();
		assertEquals("a.zip wurde nicht entpackt: darin ist kein Shader",
				told(photos, null));
	}

	@Test
	public void aZipThatIsCutOffIsSaidInGerman() throws IOException {
		assertEquals("Nichts importiert: abgeschnitten oder " +
				"beschädigt: Am Ende stehen die 1 gelesenen Einträge " +
				"nicht", told(new Zips().add("a.frag", "void main() {}\n")
				.cut(), null));
	}

	@Test
	public void aNameThatDiffersByCaseIsSaidInGerman() throws IOException {
		String told = told(new Zips().add("ink/b.frag", "void main() {}\n")
				.end(), "Ink/a.frag");
		assertTrue(told, told.contains("in der Bibliothek gibt es ink schon " +
				"mit anderer Groß- und Kleinschreibung"));
	}

	@Test
	public void namesTheZipItselfCannotHoldAreSaidInGerman()
			throws IOException {
		assertEquals("Nichts importiert: \"Ink.frag\" und \"ink.frag\" " +
				"unterscheiden sich nur in Groß- und Kleinschreibung, " +
				"das kann ein Handy nicht auseinanderhalten", told(new Zips()
				.add("Ink.frag", "1").add("ink.frag", "2").end(), null));
	}

	// A provider of documents may say nothing of why it fails.
	@Test
	public void anImportThatFailsWithoutWordsIsSaidInGerman()
			throws IOException {
		byte[] zip = new Zips().add("a.frag", "void main() {}\n").end();
		File file = temp.newFile("a.zip");
		Files.write(file.toPath(), zip);
		Robolectric.buildContentProvider(Silent.class).create("silent");
		// Its first bytes and its list are read, then it is gone.
		Silent.file = file;
		Silent.opens = 2;
		FragmentActivity activity = Robolectric
				.buildActivity(FragmentActivity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		LibraryBackup.importFile(activity,
				Uri.parse("content://silent/a.zip"));
		assertEquals("Nichts importiert: sie lässt sich nicht lesen",
				dialog());
	}

	@Test
	public void anExportThatFailsWithoutWordsIsSaidInGerman()
			throws ReflectiveOperationException {
		Context context = RuntimeEnvironment.getApplication();
		Class<?> output = Class.forName(LibraryBackup.class.getName() +
				"$Output");
		Object silent = Proxy.newProxyInstance(output.getClassLoader(),
				new Class<?>[]{output}, (proxy, method, args) -> {
					throw new FileNotFoundException();
				});
		Object[] told = {null};
		ReflectionHelpers.callStaticMethod(LibraryBackup.class,
				"exportLibrary",
				from(Projects.class, new Projects(context)),
				from(DataSource.class, null),
				from(String.class, "1"),
				from(output, silent),
				from(FileTexts.Callback.class,
						(FileTexts.Callback<Object>) exported ->
								told[0] = exported));
		until("what is told", () -> told[0] != null);
		Library.Exported written =
				ReflectionHelpers.callInstanceMethod(told[0], "written");
		assertEquals("die Datei lässt sich nicht schreiben",
				SaidWords.of(context, written.problem()));
	}

	public static final class Silent extends ContentProvider {
		private static File file;
		private static int opens;

		@Override
		public ParcelFileDescriptor openFile(Uri uri, String mode)
				throws FileNotFoundException {
			if (opens-- <= 0) {
				throw new FileNotFoundException();
			}
			return ParcelFileDescriptor.open(file,
					ParcelFileDescriptor.MODE_READ_ONLY);
		}

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection,
				String[] args, String order) {
			return null;
		}

		@Override
		public String getType(Uri uri) {
			return "application/zip";
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] args) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection,
				String[] args) {
			return 0;
		}
	}

	private String dialog() {
		until("what is told", () -> ShadowDialog.getLatestDialog() != null);
		return ((TextView) ((AlertDialog) ShadowDialog.getLatestDialog())
				.findViewById(android.R.id.message)).getText().toString();
	}

	// What the dialog says of importing zip, where the library has there.
	private String told(byte[] zip, String there) throws IOException {
		FragmentActivity activity = Robolectric
				.buildActivity(FragmentActivity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		if (there != null) {
			File file = new File(UserFilesProvider.getUserFilesDir(activity),
					there);
			assertTrue(file.getParentFile().mkdirs());
			Files.write(file.toPath(), new byte[0]);
		}
		File file = temp.newFile("a.zip");
		Files.write(file.toPath(), zip);
		LibraryBackup.importFile(activity, Uri.fromFile(file));
		return dialog();
	}
}
