package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.service.chooser.ChooserAction;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Include more files, the button in Android's own sheet.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ShareButtonTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> controller;

	private static ShareButtonTest last;
	{ last = this; }
	private static void dump(android.view.View v, StringBuilder sb) {
		if (v instanceof TextView t && t.isShown() && t.length() > 0) sb.append("[").append(t.getText()).append("]");
		if (v instanceof android.view.ViewGroup g) for (int i = 0; i < g.getChildCount(); ++i) dump(g.getChildAt(i), sb);
	}
	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + 15_000_000_000L;
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(100);
			if (System.nanoTime() > end) {
				Dialog d = ShadowDialog.getLatestDialog();
				StringBuilder sb = new StringBuilder("STUCK dialog=" + d + " ");
				dump(last.controller.get().getWindow().getDecorView(), sb);
				if (d != null) dump(d.getWindow().getDecorView(), sb);
				throw new AssertionError(sb);
			}
		}
	}

	private void start(Intent intent) {
		controller = screens.build(MainActivity.class, intent);
		controller.setup();
		until(() -> of("open") instanceof de.markusfisch.android.shadereditor.activity.managers.ProjectFile);
	}

	private Object of(String field) {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				controller.get(), "screen"), field);
	}

	private Projects projects() {
		return ((ProjectHolds) of("holds")).projects();
	}

	private void write(String path) {
		boolean[] done = {false};
		projects().change(projects().libraryKey(), store -> store.write(
				ProjectPath.of(path), "\n".getBytes(StandardCharsets.UTF_8),
				null), change -> done[0] = true);
		until(() -> done[0]);
	}

	// What Android's sheet is started with.
	private Intent shared(String key, String entry) {
		ReflectionHelpers.callInstanceMethod(of("share"), "share",
				ClassParameter.from(Projects.Whole.class, new Projects.Whole(
						key, null, ProjectPath.of(entry), "Ink", null)));
		return chooser();
	}

	private Intent chooser() {
		Intent[] chooser = {null};
		until(() -> (chooser[0] = Shadows.shadowOf(controller.get())
				.getNextStartedActivity()) != null);
		return chooser[0];
	}

	private Intent button(Intent chooser) {
		ChooserAction[] actions = chooser.getParcelableArrayExtra(
				Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS, ChooserAction.class);
		assertEquals(1, actions.length);
		assertEquals(controller.get().getString(R.string.share_more_files),
				actions[0].getLabel().toString());
		return Shadows.shadowOf(actions[0].getAction()).getSavedIntent();
	}

	private static Dialog sheet() {
		until(() -> ShadowDialog.getLatestDialog() != null &&
				ShadowDialog.getLatestDialog().isShowing() &&
				ShadowDialog.getLatestDialog().findViewById(
						R.id.share_list) != null);
		return ShadowDialog.getLatestDialog();
	}

	private static CheckBox row(Dialog sheet, String text) {
		RecyclerView list = sheet.findViewById(R.id.share_list);
		for (int i = 0; i < list.getChildCount(); ++i) {
			TextView row = (TextView) list.getChildAt(i);
			if (row.getText().toString().startsWith(text)) {
				return (CheckBox) row;
			}
		}
		throw new AssertionError("no row " + text);
	}

	@Test
	public void itLeadsToTheListAlsoAfterTheAppWasEnded() {
		start(null);
		write("Ink/main.frag");
		write("Ink/notes.txt");
		String key = projects().libraryKey();
		controller.newIntent(button(shared(key, "Ink/main.frag")));
		Dialog sheet = sheet();
		assertFalse(row(sheet, "notes.txt").isChecked());

		// Android's sheet comes again, and its button keeps what is ticked.
		row(sheet, "notes.txt").performClick();
		sheet.findViewById(R.id.share_send).performClick();
		Intent again = button(chooser());
		assertFalse(sheet.isShowing());

		controller.pause().stop().destroy();
		Screens.forgetProjects();
		start(again);
		Dialog after = sheet();
		assertTrue(row(after, "main.frag").isChecked());
		assertTrue(row(after, "notes.txt").isChecked());
		// Taken: a start of the same screen does not ask again.
		assertNull(controller.getIntent().getAction());
	}

	@Test
	public void anExampleLeadsToItsFolder() throws Exception {
		start(null);
		String[] key = {null};
		projects().examples("Examples", id -> key[0] = id);
		until(() -> key[0] != null);
		String example = null;
		for (String name : controller.get().getAssets().list(
				Projects.EXAMPLES)) {
			String[] files = controller.get().getAssets().list(
					Projects.EXAMPLES + "/" + name);
			if (java.util.Arrays.asList(files).contains("main.frag")) {
				example = name;
				break;
			}
		}
		controller.newIntent(button(shared(key[0], example + "/main.frag")));
		assertTrue(row(sheet(), "main.frag").isChecked());
	}

	// The top of the library is no folder to choose from.
	@Test
	public void aShaderAtTheTopHasNoButton() {
		start(null);
		write("loose.frag");
		assertNull(shared(projects().libraryKey(), "loose.frag")
				.getParcelableArrayExtra(Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS,
						ChooserAction.class));
	}
}
