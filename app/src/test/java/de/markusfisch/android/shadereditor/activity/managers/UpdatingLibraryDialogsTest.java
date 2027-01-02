package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.TextViewCompat;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryCalls;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;

// The dialogs as the screen has them; what they compare is given.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class UpdatingLibraryDialogsTest {
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final List<String> asked = new ArrayList<>();
	private AppCompatActivity activity;
	private UpdatingLibrary updating;
	private UpdatingLibrary.Dialogs dialogs;
	private LibraryUpdate.Compared compared;

	@Before
	public void open() throws Exception {
		activity = screen();
		// Nothing answers: a comparison runs until it is cancelled.
		updating = new UpdatingLibrary(null, (key, looked) -> asked.add(key),
				null, null, null, null, "%s old");
		dialogs = new UpdatingLibrary.Dialogs(activity, null, updating, "key",
				true);
		File at = folder.newFolder();
		var disk = new ProjectOnDisk(at, "Sunset/main.frag",
				"#include <glow/glow.glsl>\nvoid main() { a(); b(); }\n",
				"Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"../glow\"}}\n",
				"Sunset/lib/glow/glow.glsl", "void a() {}\nvoid b() {}\n",
				"glow/glow.glsl", "void a() {}\n");
		File root = new File(at, "project");
		assertTrue(new File(root, "glow/glow.glsl").setLastModified(1000));
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		compared = LibraryUpdate.compare(new DirectoryProjectFiles(root),
				texts[0], COPY, null, 1, "%s old").looked(texts[0], texts[0].files(),
				UniformTable.builtins(), () -> true);
	}

	// The rest is of an update with conflicts.
	private interface OnApply extends LibraryUpdateSheet.Chosen {
		@Override
		default void decide(String file) {
		}

		@Override
		default void choose(HalfUpdate.Clash clash, HalfUpdate.Choice choice) {
		}

		@Override
		default void abort() {
		}
	}

	private AppCompatActivity screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		return controller.setup().get();
	}

	private static Dialog dialog() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return ShadowDialog.getLatestDialog();
	}

	// The screen saves, goes, and is made again.
	private void turn() {
		Dialog shown = dialog();
		Bundle state = new Bundle();
		dialogs.save(state);
		dialogs.close();
		assertTrue(shown == null || !shown.isShowing());
		activity = screen();
		updating = new UpdatingLibrary(null, (key, looked) -> asked.add(key),
				null, null, null, null, "%s old");
		dialogs = UpdatingLibrary.Dialogs.restore(activity, null, updating,
				state);
	}

	@Test
	public void aTurnComparesAgainAndKeepsTheChoice() {
		dialogs.show(compared, "Sunset", (OnApply) (side, keep) -> {
		});
		CompoundButton take = dialog().findViewById(R.id.library_take);
		assertFalse(take.isChecked());
		take.setChecked(true);
		dialog().findViewById(R.id.library_keep).performClick();
		turn();
		assertEquals(List.of("key"), asked);
		assertTrue(dialogs.isHalf());
		// Turned once more before that is done.
		turn();
		List<LibraryUpdate.Side> chosen = new ArrayList<>();
		dialogs.show(compared, "Sunset", (OnApply) (side, keep) -> {
			assertFalse(keep);
			chosen.add(side);
		});
		assertTrue(((CompoundButton) dialog().findViewById(R.id.library_take))
				.isChecked());
		dialog().findViewById(R.id.library_apply).performClick();
		assertEquals(List.of(compared.take()), chosen);
		// Answered, nothing comes back.
		turn();
		assertNull(dialogs);
	}

	@Test
	public void theQuestionWhereItIsComesBackAndLeavesNoWindow() {
		dialogs.whereIs(COPY, "glow");
		assertTrue(dialog().isShowing());
		turn();
		assertEquals(List.of("key"), asked);
	}

	@Test
	public void aLongComparisonShowsAndCancelEndsIt() {
		boolean[] ended = {false};
		dialogs.compares(COPY, null, () -> ended[0] = true);
		assertNull(dialog());
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(1,
				TimeUnit.SECONDS);
		assertTrue(dialog().isShowing());
		dialog().cancel();
		assertFalse(dialog().isShowing());
		assertTrue(ended[0]);
		turn();
		assertNull(dialogs);
	}

	@Test
	public void theWarningIsAmberAndTheTickIsNot() {
		dialogs.show(compared, "Sunset", (OnApply) (side, keep) -> {
		});
		((CompoundButton) dialog().findViewById(R.id.library_take))
				.setChecked(true);
		ViewGroup calls = dialog().findViewById(R.id.library_calls);
		assertEquals(2, calls.getChildCount());
		int amber = activity.getColor(R.color.se_warning);
		assertEquals(amber, tint(calls.getChildAt(0)));
		assertNotEquals(amber, tint(calls.getChildAt(1)));
		assertEquals(View.GONE, dialog().findViewById(R.id.library_cut)
				.getVisibility());
	}

	@Test
	public void anUpdateOfSpectrumSaysWhatItsNamesHear() {
		String news = activity.getString(R.string.library_news_spectrum);
		for (String name : List.of("LISTEN_TO", "spectrum/playback.glsl",
				"notes-playback.frag")) {
			assertTrue(name, news.contains(name));
		}
		for (int had = 3; had <= 5; ++had) {
			LibraryUpdateSheet.show(activity, new LibraryUpdate.Compared(COPY,
					ProjectPath.of("spectrum"), compared.manifest(),
					compared.take(), compared.put(),
					"shadereditor/spectrum@" + had, "shadereditor/spectrum@7",
					Set.of(), null, false, null, false), "Sunset",
					new OnApply() {
				@Override
				public void apply(LibraryUpdate.Side side, boolean keep) {
				}

				@Override
				public void putAway(boolean keep) {
				}
			});
			TextView from = dialog().findViewById(R.id.library_from);
			assertEquals(had < 5, from.getText().toString().contains(news));
			dialog().dismiss();
		}
	}

	// A list of paths is a wall: the first and how many more.
	@Test
	public void manyFilesThatCannotBeCheckedAreToldShortly() {
		LibraryUpdate.Side take = compared.take();
		var calls = new LibraryCalls.Calls(List.of(),
				List.of("a.glsl", "b.glsl", "c.glsl", "d.glsl"));
		dialogs.show(new LibraryUpdate.Compared(COPY,
				ProjectPath.of("glow"), compared.manifest(),
				new LibraryUpdate.Side(take.target(), take.from(), null,
						take.changed(), take.files(), take.lost(),
						take.keep(), take.pattern(), take.needed(),
						take.older(), calls, take.names(), take.written(),
						take.stands(), take.clashes(), take.dropped()),
				compared.put(), compared.was(), null, Set.of(), null, false,
				null, false), "Sunset", (OnApply) (side, keep) -> {
		});
		((CompoundButton) dialog().findViewById(R.id.library_take))
				.setChecked(true);
		ViewGroup rows = dialog().findViewById(R.id.library_calls);
		assertEquals("Could not be checked: a.glsl and 3 more",
				((TextView) rows.getChildAt(0)).getText().toString());
	}

	// Only the copy may change, so there is nothing to choose.
	@Test
	public void ofAPublishedOneOnlyTheCopyTakes() {
		LibraryUpdate.Side take = compared.take();
		dialogs.show(new LibraryUpdate.Compared(COPY,
				ProjectPath.of("mira/glow@3"), compared.manifest(),
				new LibraryUpdate.Side(take.target(), take.from(), null,
						take.changed(), take.files(), Set.of(),
						take.keep(), "", take.needed(), List.of(
								new LibraryAdding.Older("mist", 1, 2)),
						take.calls(), take.names(), take.written(),
						take.stands(),
						List.of(), Set.of("mine.glsl")), new LibraryUpdate.Side(take.target(),
						take.from(), null, take.changed(), Map.of(),
						Set.of(), take.keep(), "", List.of(), List.of(),
						take.calls(), Map.of(), Map.of(), Map.of(),
						List.of(), Set.of()),
				"mira/glow@2", "mira/glow@3", Set.of("glow.glsl"),
				null, false, null, false),
				"Sunset",
				(OnApply) (side, keep) -> asked.add(side.target() + " " + keep));
		Dialog sheet = dialog();
		assertEquals("Update glow", ((TextView) sheet.findViewById(
				R.id.library_name)).getText().toString());
		assertEquals("by mira · version 2 → version 3",
				((TextView) sheet.findViewById(R.id.library_from)).getText()
						.toString());
		assertEquals(View.GONE, sheet.findViewById(R.id.library_sides)
				.getVisibility());
		ViewGroup files = sheet.findViewById(R.id.library_files);
		assertEquals("mine.glsl\nyou changed it since, what you decided goes",
				((TextView) files.getChildAt(0)).getText().toString());
		assertEquals("mist stays in version 1. There is a version 2",
				((TextView) files.getChildAt(files.getChildCount() - 1))
						.getText().toString());
		assertEquals(View.VISIBLE, sheet.findViewById(R.id.library_looks)
				.getVisibility());
		sheet.findViewById(R.id.library_apply).performClick();
		assertEquals(List.of("Sunset/lib/glow true"), asked);
	}

	// Both go: what was decided of it, and what was typed in it since.
	@Test
	public void allThatGoesOfAFileIsNamed() {
		LibraryUpdate.Side take = compared.take();
		dialogs.ended();
		dialogs.show(new LibraryUpdate.Compared(COPY,
				ProjectPath.of("mira/glow@3"), compared.manifest(),
				new LibraryUpdate.Side(take.target(), take.from(), null,
						take.changed(), Map.of("glow.glsl",
						LibraryUpdate.State.CHANGES), Set.of("glow.glsl"),
						take.keep(), "", List.of(), List.of(),
						take.calls(), Map.of(), take.written(), take.stands(),
						List.of(), Set.of("glow.glsl")), compared.put(),
				"mira/glow@2", "mira/glow@3", Set.of("glow.glsl"), null,
				false, null, false), "Sunset", (OnApply) (side, keep) -> {
		});
		ViewGroup files = dialog().findViewById(R.id.library_files);
		assertEquals(2, files.getChildCount());
		assertEquals("glow.glsl\nyou changed it since, what you decided goes",
				((TextView) files.getChildAt(0)).getText().toString());
		assertEquals("glow.glsl\nyou changed it, your changes go",
				((TextView) files.getChildAt(1)).getText().toString());
	}

	// Only the user changed the first, and both the second.
	@Test
	public void whatTheUserChangedIsSaidToStay() throws Exception {
		for (String[] said : new String[][]{{"en", "stays as it is here",
				"changes, what was changed here stays in"}, {"de",
				"bleibt, wie sie hier ist",
				"ändert sich, was hier geändert wurde, bleibt drin"}}) {
			RuntimeEnvironment.setQualifiers(said[0]);
			open();
			LibraryUpdate.Side take = compared.take();
			dialogs.show(new LibraryUpdate.Compared(COPY,
					ProjectPath.of("mira/glow@3"), compared.manifest(),
					new LibraryUpdate.Side(take.target(), take.from(), null,
							take.changed(), new TreeMap<>(Map.of("a.glsl",
							LibraryUpdate.State.KEPT, "b.glsl",
							LibraryUpdate.State.MERGED)), Set.of(),
							take.keep(), "", List.of(), List.of(),
							take.calls(), Map.of(), take.written(),
							take.stands(), List.of(), Set.of()),
					compared.put(), "mira/glow@2", "mira/glow@3",
					Set.of("a.glsl", "b.glsl"), null, false, null, false),
					"Sunset", (OnApply) (side, keep) -> {
			});
			ViewGroup files = dialog().findViewById(R.id.library_files);
			assertEquals("a.glsl\n" + said[1], ((TextView) files.getChildAt(
					0)).getText().toString());
			assertEquals("b.glsl\n" + said[2], ((TextView) files.getChildAt(
					1)).getText().toString());
		}
	}

	// Old files of what the app brings are kept only where the user wrote
	// into one; those of another library always.
	@Test
	public void theOldFilesAreKeptWhereOnlyTheUserMayHaveThem() {
		assertTrue(ticked(published("mira/glow@2", Set.of())));
		assertTrue(((TextView) dialog().findViewById(R.id.library_from))
				.getText().toString().contains(
						"What you changed since version 2"));
		// With what the site kept of it, the copy is known to be untouched.
		LibraryUpdate.Compared known = published("mira/glow@2", Set.of());
		assertFalse(ticked(new LibraryUpdate.Compared(known.copy(),
				known.library(), known.manifest(), known.take(), known.put(),
				known.was(), known.published(), Set.of(), null, false, null,
				false)));
		assertFalse(ticked(published("shadereditor/glow@1", Set.of())));
		assertTrue(ticked(published("shadereditor/glow@1",
				Set.of("glow.glsl"))));
		// One's own.
		assertTrue(ticked(compared));
	}

	@Test
	public void whatThePersonSetsStaysOverATurn() {
		for (Set<String> yours : List.of(Set.<String>of(),
				Set.of("glow.glsl"))) {
			LibraryUpdate.Compared found = published("shadereditor/glow@1",
					yours);
			boolean set = yours.isEmpty();
			// An answered one leaves none after a turn.
			dialogs = new UpdatingLibrary.Dialogs(activity, null, updating,
					"key", true);
			dialogs.show(found, "Sunset", (OnApply) (side, keep) -> {
			});
			dialog().findViewById(R.id.library_keep).performClick();
			turn();
			List<Boolean> kept = new ArrayList<>();
			dialogs.show(found, "Sunset", (OnApply) (side, keep) -> kept.add(keep));
			dialog().findViewById(R.id.library_apply).performClick();
			assertEquals(List.of(set), kept);
		}
	}

	// A file of the copy may change from outside while the screen turns.
	@Test
	public void aTickNobodySetIsWorkedOutAnew() {
		dialogs = new UpdatingLibrary.Dialogs(activity, null, updating, "key",
				true);
		assertFalse(ticked(published("shadereditor/glow@1", Set.of())));
		turn();
		assertTrue(ticked(published("shadereditor/glow@1",
				Set.of("glow.glsl"))));
	}

	private boolean ticked(LibraryUpdate.Compared found) {
		dialogs.ended();
		dialogs.show(found, "Sunset", (OnApply) (side, keep) -> {
		});
		return ((CompoundButton) dialog().findViewById(R.id.library_keep))
				.isChecked();
	}

	private LibraryUpdate.Compared published(String was, Set<String> yours) {
		return new LibraryUpdate.Compared(COPY, ProjectPath.of("mira/glow@3"),
				compared.manifest(), compared.take(), compared.put(), was,
				was.substring(0, was.indexOf('@')) + "@3", yours, null,
				!was.startsWith("shadereditor/"), null, false);
	}

	private static int tint(View row) {
		ColorStateList tint = TextViewCompat.getCompoundDrawableTintList(
				(TextView) row);
		return tint.getDefaultColor();
	}
}
