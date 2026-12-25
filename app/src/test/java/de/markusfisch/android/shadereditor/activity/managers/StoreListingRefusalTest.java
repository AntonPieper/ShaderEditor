package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.chip.Chip;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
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
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Locked/main.frag", "void main() { }\n", 1);
		File folder = new File(library, "Locked");
		assertTrue(folder.setReadable(false));
		try {
			assumeTrue(folder.list() == null);
			Projects projects = new Projects(screen);
			NewFile made = new NewFile(screen, new ProjectHolds(
					new ProjectHolds.Shared(projects, 0)), Runnable::run,
					new Handler(Looper.getMainLooper()),
					silent(NewFile.Created.class));
			NewSheet asking = new NewSheet(screen, NewSheet.Kind.SHADER,
					silent(NewSheet.Listener.class));
			made.show(asking,
					Level.folder(projects.libraryKey(), "Locked"));
			View sheet = ShadowDialog.getLatestDialog().getWindow()
					.getDecorView();
			String refusal = "Locked lässt sich nicht auflisten";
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
		} finally {
			assertTrue(folder.setReadable(true));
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
