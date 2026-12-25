package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.chip.Chip;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.List;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.NewSheet;


// Why a folder was not listed is said in the reader's language.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class StoreListingRefusalTest extends DrawerOnScreen {
	@Test
	public void aFolderThatCannotBeListedIsSaidInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Locked/main.frag", "void main() { }\n", 1);
		File folder = new File(library, "Locked");
		assertTrue(folder.setReadable(false));
		try {
			assumeTrue(folder.list() == null);
			enter("Locked");
			TextView reason = screen.findViewById(
					R.id.navigation_notice_reason);
			assertEquals("Locked lässt sich nicht auflisten",
					String.valueOf(reason.getText()));
		} finally {
			assertTrue(folder.setReadable(true));
		}
	}

	// The sheet for a new file, in the same folder.
	@Test
	public void theSheetForANewOneSaysItInGerman() throws IOException {
		File folder = locked();
		assertTrue(folder.setReadable(false));
		try {
			assumeTrue(folder.list() == null);
			standsInNew("Locked lässt sich nicht auflisten");
		} finally {
			assertTrue(folder.setReadable(true));
		}
	}

	// As in a folder that is listed and takes nothing new.
	@Test
	public void theSheetForANewOneSaysAReadOnlyFolderInGerman()
			throws IOException {
		File folder = locked();
		assertTrue(folder.setWritable(false));
		try {
			assumeTrue(!folder.canWrite());
			standsInNew("In diesem Ordner lässt sich nichts erstellen");
		} finally {
			assertTrue(folder.setWritable(true));
		}
	}

	private File locked() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Locked/main.frag", "void main() { }\n", 1);
		return new File(library, "Locked");
	}

	private void standsInNew(String refusal) {
		Projects projects = new Projects(screen);
		NewFile made = new NewFile(screen, new ProjectHolds(
				new ProjectHolds.Shared(projects, 0)), Runnable::run,
				new Handler(Looper.getMainLooper()),
				silent(NewFile.Created.class));
		NewSheet asking = new NewSheet(screen, NewSheet.Kind.SHADER,
				silent(NewSheet.Listener.class));
		made.show(asking, Level.folder(projects.libraryKey(), "Locked"));
		View sheet = ShadowDialog.getLatestDialog().getWindow()
				.getDecorView();
		until("the refusal", () -> said(sheet).contains(refusal));
		// It stands whatever is chosen or typed there.
		for (int kind : new int[]{R.id.new_folder, R.id.new_empty,
				R.id.new_library, R.id.new_shader}) {
			sheet.<Chip>findViewById(kind).performClick();
			assertTrue(said(sheet), said(sheet).contains(refusal));
		}
		sheet.<EditText>findViewById(R.id.new_name).setText("Reeds");
		assertTrue(said(sheet), said(sheet).contains(refusal));
		assertFalse(sheet.findViewById(R.id.new_create).isEnabled());
		// Another folder is chosen: that one is not locked.
		made.show(asking, Level.root(projects.libraryKey()));
		until("its names", () -> sheet.findViewById(R.id.new_create)
				.isEnabled());
		assertFalse(said(sheet), said(sheet).contains(refusal));
	}

	// Delete names the folder that keeps it from deleting.
	@Test
	public void aDeleteInAReadOnlyFolderNamesItInGerman() throws IOException {
		assertEquals("main.frag lässt sich nicht löschen: " +
						"der Ordner Locked ist schreibgeschützt",
				deletedInLocked("main.frag", false));
	}

	@Test
	public void aFolderDeletedInPartNamesTheReadOnlyOneInGerman()
			throws IOException {
		assertEquals("In lässt sich nicht löschen: ein Teil davon ist " +
						"schon weg, der Ordner Locked ist schreibgeschützt",
				deletedInLocked("In", true));
	}

	// What is told when name, in the read-only folder Locked, is deleted.
	private String deletedInLocked(String name, boolean isFolder)
			throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Locked/main.frag", "void main() { }\n", 1);
		file("Locked/In/a.frag", "void main() { }\n", 1);
		File folder = new File(library, "Locked");
		assertTrue(folder.setWritable(false));
		try {
			assumeTrue(!folder.canWrite());
			enter("Locked");
			FolderSource source = browser.folder();
			ReflectionHelpers.<FolderActions>getField(drawer, "folderActions")
					.delete(source.key(), source.project(),
							List.of(ProjectPath.of("Locked/" + name)), name,
							isFolder);
			work();
			AlertDialog asked =
					(AlertDialog) ShadowDialog.getLatestDialog();
			Button delete = asked.getButton(DialogInterface.BUTTON_POSITIVE);
			until("the question", delete::isEnabled);
			delete.performClick();
			String[] told = new String[1];
			until("the refusal", () -> {
				work();
				TextView message = screen.findViewById(
						com.google.android.material.R.id.snackbar_text);
				told[0] = message != null
						? message.getText().toString()
						: null;
				return told[0] != null;
			});
			return told[0];
		} finally {
			assertTrue(folder.setWritable(true));
		}
	}

	private <T> T silent(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> null));
	}

	private static String said(View view) {
		StringBuilder all = new StringBuilder();
		if (view instanceof TextView text) {
			all.append(text.getText()).append('\n').append(text.getError());
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				all.append(said(group.getChildAt(i))).append('\n');
			}
		}
		return all.toString();
	}
}
