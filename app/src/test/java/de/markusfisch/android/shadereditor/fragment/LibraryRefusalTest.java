package de.markusfisch.android.shadereditor.fragment;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.net.Uri;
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
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Zips;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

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
		String told = told(new Zips().add("a.frag", "void main() {}\n")
				.cut(), null);
		assertTrue(told, told.contains("das ist keine ZIP-Datei") ||
				told.contains("abgeschnitten oder beschädigt") ||
				told.contains("als ZIP-Datei lesen"));
	}

	@Test
	public void aNameThatDiffersByCaseIsSaidInGerman() throws IOException {
		String told = told(new Zips().add("ink/b.frag", "void main() {}\n")
				.end(), "Ink/a.frag");
		assertTrue(told, told.contains("in der Bibliothek gibt es ink schon " +
				"mit anderer Groß- und Kleinschreibung"));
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
		until("what is told", () -> ShadowDialog.getLatestDialog() != null);
		return ((TextView) ((AlertDialog) ShadowDialog.getLatestDialog())
				.findViewById(android.R.id.message)).getText().toString();
	}
}
