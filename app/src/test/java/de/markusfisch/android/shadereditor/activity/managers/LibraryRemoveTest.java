package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;

// Remove on the sheet of a library the shader has.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LibraryRemoveTest {
	private static final String MAIN =
			"#include <noise/noise.glsl>\nvoid main() {}\n";
	private static final ProjectPath NOISE = ProjectPath.of("Sun/lib/noise");

	private final List<String> told = new ArrayList<>();
	private final boolean[] changed = {false};
	private AppCompatActivity activity;
	private Projects projects;
	private OpenProject project;
	private FolderActions actions;

	@Rule
	public final Screens screens = new Screens();

	// The library's id outlives the storage of the test that read it.
	@Before
	public void forget() throws ReflectiveOperationException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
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

	// A shader of the app's library that has noise, open.
	private void open() {
		var controller = screens.build(AppCompatActivity.class);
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
		write("Sun/main.frag", MAIN);
		write("Sun/lib/noise/noise.glsl", "float changed;\n");
		write("Sun/lib/noise/.notes", "mine\n");
		write("Sun/lib/noise/deep/more.glsl", "float more;\n");
		write("Sun/lib/glow/glow.glsl", "#include <noise/noise.glsl>\n");
		holds.look(projects.libraryKey(), it -> project = it.project());
		until(() -> project != null);

		actions = new FolderActions(activity, holds,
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
					public void share(@NonNull String key,
							@NonNull ProjectPath folder) {
					}

					@Override
					public void changed(@NonNull String key,
							@NonNull ProjectPath path) {
						changed[0] = true;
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
					}
				});
		holds.onOffer(actions::sayOffered);
	}

	private AlertDialog asked() {
		actions.remove(projects.libraryKey(), project, NOISE);
		AlertDialog question = (AlertDialog) ShadowDialog.getLatestDialog();
		View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
		until(delete::isEnabled);
		// The wallpaper is asked first.
		until(() -> message(question).contains("main.frag"));
		return question;
	}

	private static String message(AlertDialog question) {
		TextView message = question.findViewById(android.R.id.message);
		return message.getText().toString();
	}

	// The second tap of a double tap on Remove comes down beside it.
	@Test
	public void aTapBesideTheQuestionLeavesItStanding() {
		open();
		AlertDialog question = asked();

		assertFalse(Shadows.shadowOf((Dialog) question)
				.isCancelableOnTouchOutside());
	}

	// So does Delete's, over the sheet of an image or the drawer's row.
	@Test
	public void aTapBesideTheDeleteQuestionLeavesItStanding() {
		open();
		actions.delete(projects.libraryKey(), project, NOISE, "noise", true);
		until(() -> ShadowDialog.getLatestDialog() != null);

		assertFalse(Shadows.shadowOf(ShadowDialog.getLatestDialog())
				.isCancelableOnTouchOutside());
	}

	@Test
	public void itAsksNamingWhoIncludesItAndDeletesItWithUndo() {
		open();
		AlertDialog question = asked();
		String asked = message(question);
		assertFalse(asked, asked.contains("cannot be undone"));
		assertTrue(asked,
				asked.contains("line 1 of main.frag") &&
				asked.contains("line 1 of glow.glsl"));
		question.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until(() -> changed[0]);
		assertEquals(List.of("noise deleted"), told);
		assertNull(read("Sun/lib/noise/noise.glsl"));
		assertNull(read("Sun/lib/noise/.notes"));
		assertNull(read("Sun/lib/noise/deep/more.glsl"));
		assertEquals(MAIN, read("Sun/main.frag"));
	}

	@Test
	public void itSaysSoWhereTheWallpaperIsInTheLibrary() throws Exception {
		open();
		File snapshots = new File(activity.getFilesDir(), "wallpaper");
		assertTrue(new File(snapshots, "1").mkdirs());
		Files.write(new File(snapshots, "current").toPath(),
				"1\n1\nmain.frag\nSun/lib/noise/try.frag\n\n0\n1\n"
						.getBytes(StandardCharsets.UTF_8));
		Shadows.shadowOf((Application) activity.getApplicationContext())
				.grantPermissions("android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(activity),
				"setWallpaperComponent", ReflectionHelpers.ClassParameter.from(
						ComponentName.class, new ComponentName(activity,
								ShaderWallpaperService.class)));

		String asked = message(asked());

		assertTrue(asked, asked.contains(activity.getString(
				R.string.delete_is_wallpaper) + "\n\n") &&
				asked.contains("line 1 of main.frag"));
	}

	@Test
	public void aProjectClosedMeanwhileIsTold() {
		open();
		project.close();
		actions.remove(projects.libraryKey(), project, NOISE);
		until(() -> true);
		assertEquals(List.of(
				"noise cannot be deleted: the folder was closed"), told);
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void theSheetOffersItOnlyWhereTheLibraryIsThere() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		for (ProjectPath there : new ProjectPath[]{NOISE, null}) {
			BottomSheetDialog dialog = LibrarySheet.show(activity, "noise",
					"", "main.frag", new LibraryAdding.Look(null,
							List.of(new LibraryAdding.Include("noise.glsl",
									List.of())), "noise.glsl", List.of(), null,
							null, there), files -> {
					}, () -> {
					});
			assertEquals(there != null ? View.VISIBLE : View.GONE,
					dialog.findViewById(R.id.library_remove)
							.getVisibility());
		}
	}

	@Test
	public void aSecondTapOnTheSheetDoesNothing() {
		var controller = screens.build(AppCompatActivity.class);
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
