package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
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
			made.show(new NewSheet(screen, NewSheet.Kind.FOLDER,
							silent(NewSheet.Listener.class)),
					Level.folder(projects.libraryKey(), "Locked"));
			View sheet = ShadowDialog.getLatestDialog().getWindow()
					.getDecorView();
			until("the refusal", () -> said(sheet).contains("Locked"
					+ " lässt sich nicht auflisten"));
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
