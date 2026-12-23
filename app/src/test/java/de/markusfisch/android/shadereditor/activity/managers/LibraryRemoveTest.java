package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;

// Remove on the sheet of a library the shader has.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LibraryRemoveTest {
	private final List<String> told = new ArrayList<>();
	private Runnable undo;
	private AppCompatActivity activity;
	private Projects projects;

	// The library and what is open are of the process, in the storage of
	// whoever asked first: each test has its own.
	@Before
	@After
	public void forget() throws ReflectiveOperationException {
		for (String name : new String[]{"live", "libraryId"}) {
			Field field = Projects.class.getDeclaredField(name);
			field.setAccessible(true);
			field.set(null, null);
		}
	}

	// Runs what the queue of the projects posts until done.
	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	private <T> T queued(java.util.function.Function<ProjectStore, T> task) {
		List<T> made = new ArrayList<>();
		projects.change(projects.libraryKey(), store -> {
			made.add(task.apply(store));
			return new ProjectStore.Done(null);
		}, done -> {
		});
		until(() -> !made.isEmpty());
		return made.get(0);
	}

	private void write(String path, String text) {
		queued(store -> store.write(ProjectPath.of(path),
				text.getBytes(StandardCharsets.UTF_8), null));
	}

	@Nullable
	private String read(String path) {
		String[] text = {null};
		queued(store -> {
			if (store.read(ProjectPath.of(path))
					instanceof ProjectFiles.Content content) {
				text[0] = new String(content.bytes(), StandardCharsets.UTF_8);
			}
			return true;
		});
		return text[0];
	}

	@Test
	public void itAsksNamingWhoIncludesItAndUndoBringsBackWhatWasChanged() {
		var controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		ProjectHolds holds = new ProjectHolds(
				new ProjectHolds.Shared(projects, 0));
		projects.openLibrary(library -> {
			OpenProject opened = library.project();
			holds.hold(opened);
			holds.release(opened);
		});
		until(() -> projects.libraryKey() != null);
		String main = "#include <noise/noise.glsl>\nvoid main() {}\n";
		write("Sun/main.frag", main);
		write("Sun/lib/noise/noise.glsl", "float changed;\n");
		write("Sun/lib/noise/.notes", "mine\n");
		write("Sun/lib/noise/deep/more.glsl", "float more;\n");
		write("Sun/lib/glow/glow.glsl", "#include <noise/noise.glsl>\n");
		OpenProject[] editor = {null};
		holds.open(projects.libraryKey(), it -> editor[0] = it.project());
		until(() -> editor[0] != null);

		FolderActions actions = new FolderActions(activity, holds,
				new FolderActions.Host() {
					@Override
					public void open(@NonNull String key,
							@NonNull ProjectPath path) {
					}

					@Override
					public void showNew(@NonNull String key,
							@NonNull ProjectPath folder) {
					}

					@Override
					public void changed(@NonNull String key,
							@NonNull ProjectPath path) {
					}

					@Override
					public void show(@NonNull String key,
							@NonNull ProjectPath path) {
					}

					@Override
					public void chooseFolder(@NonNull Level from,
							@NonNull String file,
							@NonNull FolderActions.Chosen chosen) {
					}

					@Override
					public void tell(@NonNull String message,
							@Nullable Runnable taken,
							@Nullable Runnable gone) {
						told.add(message);
						undo = taken;
					}
				});
		int[] changes = {0};
		actions.remove(projects.libraryKey(), editor[0],
				ProjectPath.of("Sun/lib/noise"), () -> ++changes[0]);
		until(() -> ShadowDialog.getLatestDialog() != null);
		AlertDialog question = (AlertDialog) ShadowDialog.getLatestDialog();
		TextView message = question.findViewById(android.R.id.message);
		String asked = message.getText().toString();
		assertTrue(asked, asked.contains("line 1 of main.frag") &&
				asked.contains("line 1 of glow.glsl"));
		question.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until(() -> undo != null);
		assertEquals(List.of("noise deleted"), told);
		assertNull(read("Sun/lib/noise/noise.glsl"));
		assertEquals(main, read("Sun/main.frag"));

		undo.run();
		until(() -> changes[0] == 2);
		assertEquals("float changed;\n", read("Sun/lib/noise/noise.glsl"));
		assertEquals("mine\n", read("Sun/lib/noise/.notes"));
		assertEquals("float more;\n",
				read("Sun/lib/noise/deep/more.glsl"));
		// Put back once: what is there again stays.
		undo.run();
		until(() -> told.size() > 1);
		assertTrue(told.get(1), told.get(1).contains("there again"));
	}

	@Test
	public void aSecondTapOnTheSheetDoesNothing() {
		var controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		LibraryAdding.Look look = new LibraryAdding.Look(null,
				List.of(new LibraryAdding.Include("noise.glsl", List.of())),
				"noise.glsl", List.of(), null, null,
				ProjectPath.of("lib/noise"));
		for (int id : new int[]{R.id.library_remove, R.id.library_add}) {
			int[] asked = {0};
			BottomSheetDialog dialog = LibrarySheet.show(activity, "noise",
					"", "main.frag", look, files -> ++asked[0],
					() -> ++asked[0]);
			View button = dialog.findViewById(id);
			button.performClick();
			button.performClick();
			assertEquals(1, asked[0]);
		}
	}
}
