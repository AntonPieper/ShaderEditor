package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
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
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// The list of what is shared of a folder, at the largest text of a small
// screen.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		fontScale = 2f)
public class ShareSheetTest {
	private static final ProjectPath INK = ProjectPath.of("Ink");

	private AppCompatActivity activity;
	private Projects projects;
	private ProjectHolds holds;
	private LibraryShare share;

	@Rule
	public final Screens screens = new Screens();

	@Before
	public void forget() throws ReflectiveOperationException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
	}

	private void write(String path, String text) {
		boolean[] done = {false};
		projects.change(projects.libraryKey(), store -> store.write(
				ProjectPath.of(path), text.getBytes(StandardCharsets.UTF_8),
				null), change -> {
			assertTrue(change instanceof ProjectStore.Done);
			done[0] = true;
		});
		until("the files", () -> done[0]);
	}

	private void open() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		holds = new ProjectHolds(new ProjectHolds.Shared(projects, 0));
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

	private static BottomSheetDialog sheet() {
		until("the sheet shown", () -> ShadowDialog.getLatestDialog() != null &&
				ShadowDialog.getLatestDialog().isShowing());
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private static TextView row(BottomSheetDialog sheet, String text) {
		RecyclerView list = sheet.findViewById(R.id.share_list);
		for (int i = 0; i < list.getAdapter().getItemCount(); ++i) {
			list.scrollToPosition(i);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			list.measure(View.MeasureSpec.makeMeasureSpec(720,
					View.MeasureSpec.EXACTLY), View.MeasureSpec
					.makeMeasureSpec(5000, View.MeasureSpec.EXACTLY));
			list.layout(0, 0, 720, 5000);
			TextView row = (TextView) list.findViewHolderForAdapterPosition(i)
					.itemView;
			if (row.getText().toString().startsWith(text)) {
				return row;
			}
		}
		throw new AssertionError("no row " + text);
	}

	private static String total(BottomSheetDialog sheet) {
		return ((TextView) sheet.findViewById(R.id.share_total)).getText()
				.toString();
	}

	private Intent sent() {
		Intent[] started = {null};
		until("what was started", () -> (started[0] = Shadows.shadowOf(activity)
				.getNextStartedActivity()) != null);
		return started[0].getParcelableExtra(Intent.EXTRA_INTENT);
	}

	@Test
	public void whatIsNeededStaysAndWhatIsTickedCounts() {
		open();
		write("Ink/main.frag", "#include \"gone.glsl\"\n");
		write("Ink/notes.txt", "12345");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();

		CheckBox main = (CheckBox) row(sheet, "main.frag");
		assertTrue(main.isChecked());
		assertFalse(main.isEnabled());
		CheckBox gone = (CheckBox) row(sheet, "gone.glsl");
		assertFalse(gone.isChecked());
		assertTrue(gone.getText().toString().contains(
				activity.getString(R.string.share_not_there)));
		CheckBox notes = (CheckBox) row(sheet, "notes.txt");
		assertFalse(notes.isChecked());
		assertEquals("1 file, 21 B", total(sheet));
		notes.performClick();
		assertEquals("2 files, 26 B", total(sheet));

		TextView send = sheet.findViewById(R.id.share_send);
		assertEquals(activity.getString(R.string.share_anyway),
				send.getText().toString());
		send.performClick();
		Intent intent = sent();
		assertEquals("application/zip", intent.getType());
		Uri zip = intent.getParcelableExtra(Intent.EXTRA_STREAM);
		assertEquals("Ink.zip", zip.getLastPathSegment());
		assertFalse(sheet.isShowing());
	}

	@Test
	public void aFolderAllOfWhichIsNeededIsSharedAtOnce() {
		open();
		write("Ink/main.frag", "void main() {}\n");
		share.choose(projects.libraryKey(), INK);
		assertEquals("void main() {}\n",
				sent().getStringExtra(Intent.EXTRA_TEXT));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void unsavedTextIsCountedAsItStands() {
		open();
		write("Ink/main.frag", "");
		write("Ink/notes.txt", "12345");
		OpenProject[] project = {null};
		holds.look(projects.libraryKey(), it -> project[0] = it.project());
		until("the project opened", () -> project[0] != null);
		ProjectPath notes = ProjectPath.of("Ink/notes.txt");
		boolean[] loaded = {false};
		project[0].load(notes, 5, problem -> loaded[0] = true);
		until("the file loaded", () -> loaded[0]);
		project[0].document(notes).replace(0, 0, Text.of("123"));
		share.choose(projects.libraryKey(), INK);
		assertTrue(row(sheet(), "notes.txt").getText().toString()
				.endsWith("8 B"));
	}

	@Test
	public void theTicksComeBackOnTheScreenMadeAgain() {
		open();
		write("Ink/main.frag", "");
		write("Ink/a.txt", "1");
		write("Ink/b.txt", "1");
		share.choose(projects.libraryKey(), INK);
		row(sheet(), "b.txt").performClick();
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		LibraryShare again = new LibraryShare(activity, holds,
				new NavigationManager(activity), () -> null,
				callback -> callback.onThumbnail(null));
		again.restore(state, true);
		BottomSheetDialog sheet = sheet();
		assertFalse(((CheckBox) row(sheet, "a.txt")).isChecked());
		assertTrue(((CheckBox) row(sheet, "b.txt")).isChecked());
		assertEquals("2 files, 1 B", total(sheet));

		// Put away, nothing is chosen from any more.
		sheet.dismiss();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		Bundle after = new Bundle();
		again.save(after);
		assertTrue(after.isEmpty());
	}

	@Test
	public void whyNothingWasSentIsSaidInTheList() {
		open();
		write("Ink/main.frag", "");
		write("Ink/a.txt", "1");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		row(sheet, "a.txt").performClick();
		boolean[] gone = {false};
		projects.change(projects.libraryKey(), store -> store.delete(
				ProjectPath.of("Ink/a.txt")), done -> gone[0] = true);
		until("the file gone", () -> gone[0]);
		View send = sheet.findViewById(R.id.share_send);
		send.performClick();
		TextView note = sheet.findViewById(R.id.share_note);
		until("the note shown", () -> note.getVisibility() == View.VISIBLE);
		assertTrue(note.getText().toString().contains("Ink/a.txt"));
		assertTrue(send.isEnabled());
	}

	// The list gives way, never the button or the total.
	@Test
	public void theButtonIsInSightUnderManyFiles() {
		open();
		write("Ink/main.frag", "");
		for (int i = 0; i < 40; ++i) {
			write("Ink/" + i + ".txt", "1");
		}
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		View send = sheet.findViewById(R.id.share_send);
		int[] at = new int[2];
		send.getLocationInWindow(at);
		assertTrue(send.getHeight() > 0);
		assertTrue(at[1] + send.getHeight() <= activity.getResources()
				.getDisplayMetrics().heightPixels);
		assertNotNull(sheet.findViewById(R.id.share_list));
	}

	@Test
	public void nothingChangesWhileItIsPacked() {
		open();
		write("Ink/main.frag", "");
		write("Ink/a.txt", "1");
		write("Ink/b.txt", "1");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		row(sheet, "a.txt").performClick();
		// The library is asked to pack only after this.
		CountDownLatch packing = new CountDownLatch(1);
		holdQueue(packing);
		View send = sheet.findViewById(R.id.share_send);
		try {
			send.performClick();
			assertFalse(send.isEnabled());
			assertFalse(row(sheet, "a.txt").isEnabled());
			assertFalse(row(sheet, "b.txt").isEnabled());
		} finally {
			packing.countDown();
		}
		sent();
	}

	@Test
	public void puttingTheListAwayWhilePackingLeavesNoArchive() {
		open();
		write("Ink/main.frag", "");
		write("Ink/a.txt", "1");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		row(sheet, "a.txt").performClick();
		CountDownLatch packing = new CountDownLatch(1);
		holdQueue(packing);
		sheet.findViewById(R.id.share_send).performClick();
		sheet.dismiss();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		packing.countDown();
		boolean[] done = {false};
		projects.onLibrary(files -> true, problem -> false,
				it -> done[0] = true);
		until("the answer", () -> done[0]);
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
		String[] left = new File(activity.getCacheDir(), "share").list();
		assertEquals(0, left != null ? left.length : 0);
	}

	private void holdQueue(CountDownLatch until) {
		projects.onLibrary(files -> {
			try {
				until.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return true;
		}, problem -> false, it -> {
		});
	}

	@Test
	public void aFileThatIsThereButNotTickedIsNotCalledMissing() {
		open();
		write("Ink/main.frag", "");
		write("Ink/part.glsl", "");
		write("Ink/old.frag", "#include \"part.glsl\"\nvoid main() {}\n");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		row(sheet, "old.frag").performClick();
		sheet.findViewById(R.id.share_send).performClick();
		until("the sheet replaced", () -> ShadowDialog.getLatestDialog() != sheet);
		assertEquals(activity.getString(R.string.share_unticked_message,
				"Ink/part.glsl"), ((TextView) ShadowDialog.getLatestDialog()
				.findViewById(android.R.id.message)).getText().toString());
		// The list can be changed again.
		assertTrue(row(sheet, "part.glsl").isEnabled());
		assertTrue(sheet.findViewById(R.id.share_send).isEnabled());
	}

	@Test
	public void nothingChangesWhileItIsPackedAfterShareAnyway() {
		open();
		write("Ink/main.frag", "");
		write("Ink/b.txt", "1");
		write("Ink/part.glsl", "");
		write("Ink/old.frag", "#include \"part.glsl\"\nvoid main() {}\n");
		share.choose(projects.libraryKey(), INK);
		BottomSheetDialog sheet = sheet();
		row(sheet, "old.frag").performClick();
		View send = sheet.findViewById(R.id.share_send);
		send.performClick();
		until("the sheet replaced", () -> ShadowDialog.getLatestDialog() != sheet);
		CountDownLatch packing = new CountDownLatch(1);
		holdQueue(packing);
		try {
			((AlertDialog) ShadowDialog.getLatestDialog()).getButton(
					AlertDialog.BUTTON_POSITIVE).performClick();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertFalse(send.isEnabled());
			assertFalse(row(sheet, "b.txt").isEnabled());
		} finally {
			packing.countDown();
		}
		sent();
	}
}
