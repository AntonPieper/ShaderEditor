package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// Why something cannot be shared is said in the reader's language: a file
// that is not read, a ZIP that is not written, and a line of the list.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "de-w360dp-h640dp")
public class ShareRefusalTest {
	private static final ProjectPath INK = ProjectPath.of("Ink");

	private AppCompatActivity activity;
	private Projects projects;
	private LibraryShare share;

	@Rule
	public final Screens screens = new Screens();

	@Before
	public void open() throws ReflectiveOperationException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		ProjectHolds holds =
				new ProjectHolds(new ProjectHolds.Shared(projects, 0));
		projects.openLibrary(library -> {
			OpenProject opened = library.project();
			holds.hold(opened);
			holds.release(opened);
		});
		until("the library", () -> projects.libraryKey() != null);
		share = new LibraryShare(activity, holds,
				new NavigationManager(activity), () -> null,
				callback -> callback.onThumbnail(null));
	}

	private void write(String path, byte[] bytes) {
		boolean[] done = {false};
		projects.change(projects.libraryKey(), store -> store.write(
				ProjectPath.of(path), bytes, null), change -> {
			assertTrue(change instanceof ProjectStore.Done);
			done[0] = true;
		});
		until("the files", () -> done[0]);
	}

	@Test
	public void aFileThatIsNotReadIsSaidInGerman() {
		write("Ink/main.frag", "void main() {}\n"
				.getBytes(StandardCharsets.UTF_8));
		File file = new File(UserFilesProvider.getUserFilesDir(activity),
				"Ink/main.frag");
		assertTrue(file.setReadable(false));
		try {
			assumeFalse(file.canRead());
			share.choose(projects.libraryKey(), INK);
			View window = activity.getWindow().getDecorView();
			until("the refusal", () -> said(window).contains("Nicht geteilt: " +
					"Ink/main.frag ließ sich nicht lesen: " +
					"Shader Editor darf nicht darauf zugreifen"));
			assertFalse(said(window).contains(file.getParent()));
		} finally {
			assertTrue(file.setReadable(true));
		}
	}

	@Test
	public void aManifestOfTheListThatIsNoTextIsSaidInGerman() {
		write("Ink/main.frag", "void main() {}\n"
				.getBytes(StandardCharsets.UTF_8));
		write("Ink/shader-project.json", new byte[]{(byte) 0xff, 0});
		share.choose(projects.libraryKey(), INK);
		until("the sheet shown", () -> ShadowDialog.getLatestDialog() != null &&
				ShadowDialog.getLatestDialog().isShowing());
		BottomSheetDialog sheet =
				(BottomSheetDialog) ShadowDialog.getLatestDialog();
		RecyclerView list = sheet.findViewById(R.id.share_list);
		until("the line", () -> {
			layout(list);
			return said(list).contains(
					"Ungültig: shader-project.json ist kein UTF-8-Text");
		});
	}

	@Test
	public void aZipThatIsNotWrittenIsSaidInGerman() throws IOException {
		// Too long to be shared as text, and nothing to choose.
		write("Ink/main.frag", ("void main() {}\n//" +
				"x".repeat(200_000)).getBytes(StandardCharsets.UTF_8));
		blockZips();
		share.choose(projects.libraryKey(), INK);
		untilNotWritten(activity.getWindow().getDecorView());
	}

	@Test
	public void aZipWithATickedFileThatIsNotWrittenIsSaidInGerman()
			throws IOException {
		write("Ink/main.frag", "void main() {}\n"
				.getBytes(StandardCharsets.UTF_8));
		write("Ink/more.frag", "void main() {}\n"
				.getBytes(StandardCharsets.UTF_8));
		blockZips();
		share.choose(projects.libraryKey(), INK);
		until("the sheet shown", () -> ShadowDialog.getLatestDialog() != null &&
				ShadowDialog.getLatestDialog().isShowing());
		BottomSheetDialog sheet =
				(BottomSheetDialog) ShadowDialog.getLatestDialog();
		RecyclerView list = sheet.findViewById(R.id.share_list);
		until("the line", () -> {
			layout(list);
			return said(list).contains("more.frag");
		});
		for (int i = 0; i < list.getChildCount(); ++i) {
			View row = list.getChildAt(i);
			if (said(row).contains("more.frag")) {
				row.performClick();
			}
		}
		sheet.findViewById(R.id.share_send).performClick();
		// The sheet stays and says it itself.
		untilNotWritten(sheet.getWindow().getDecorView());
	}

	// Where the ZIP's folders should lie is a file.
	private void blockZips() throws IOException {
		assertTrue(new File(activity.getCacheDir(), "share").createNewFile());
	}

	private static void untilNotWritten(View window) {
		until("the refusal", () -> said(window).contains(
				"Nicht geteilt: die Datei lässt sich nicht schreiben"));
	}

	private static void layout(RecyclerView list) {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		list.measure(View.MeasureSpec.makeMeasureSpec(720,
				View.MeasureSpec.EXACTLY), View.MeasureSpec
				.makeMeasureSpec(5000, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 720, 5000);
	}

	private static String said(View view) {
		StringBuilder all = new StringBuilder();
		if (view instanceof TextView text) {
			all.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				all.append(said(group.getChildAt(i))).append('\n');
			}
		}
		return all.toString();
	}
}
