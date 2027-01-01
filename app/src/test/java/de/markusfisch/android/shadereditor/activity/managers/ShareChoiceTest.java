package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;

// What Share asks of the shader that runs, at the largest text of a small
// screen.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		fontScale = 2f)
public class ShareChoiceTest {
	private static final ProjectPath TIDE = ProjectPath.of("Low tide.frag");
	private static final String TEXT = "void main() {}\n";

	private AppCompatActivity activity;
	private Projects projects;
	private ProjectHolds holds;
	private LibraryShare share;
	private ProjectFile file;
	private ProjectFile.Listener listener;
	// What the preview shows, and how often it was asked for.
	private byte[] onScreen;
	private int shots;
	// Whether the device films, and what was asked to be.
	private boolean films;
	private String filmSays;
	private final List<String> filmed = new ArrayList<>();
	// The exact numbers the preview has, null for none but the picture's.
	private PassValues values;
	private final List<PassValues.Pass> read = new ArrayList<>();
	// What the preview is given to draw.
	private ProjectHolds.Picture drawn;

	@Rule
	public final Screens screens = new Screens();

	@Before
	public void open() throws ReflectiveOperationException, IOException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		holds = new ProjectHolds(new ProjectHolds.Shared(projects, 0));
		boolean[] opened = {false};
		projects.openLibrary(library -> {
			holds.hold(library.project());
			holds.release(library.project());
			opened[0] = true;
		});
		until("the library", () -> opened[0] &&
				projects.libraryKey() != null);
		write(TIDE, TEXT);
		write(ProjectPath.of("other.frag"), "void main() { }\n");
		OpenProject[] project = {null};
		holds.look(projects.libraryKey(), it -> project[0] = it.project());
		until("the project", () -> project[0] != null);
		project[0].runThisFile(TIDE);
		boolean[] loaded = {false};
		project[0].load(TIDE, TEXT.length(), problem -> loaded[0] = true);
		until("the file", () -> loaded[0]);
		listener = (ProjectFile.Listener) Proxy.newProxyInstance(
				ProjectFile.Listener.class.getClassLoader(),
				new Class<?>[]{ProjectFile.Listener.class},
				(proxy, method, args) -> null);
		file = new ProjectFile(activity, project[0], TIDE, false, () -> true,
				listener);
		var png = new ByteArrayOutputStream();
		Bitmap.createBitmap(3, 5, Bitmap.Config.ARGB_8888)
				.compress(Bitmap.CompressFormat.PNG, 100, png);
		onScreen = png.toByteArray();
		drawn = holds.picture(project[0], TIDE);
		share = screen();
	}

	private LibraryShare screen() {
		return screen(taken -> {
			byte[] now = onScreen;
			taken.accept(now == null ? null
					: new ShaderEngine.Screenshot(() -> now, values != null));
		});
	}

	private LibraryShare screen(
			Consumer<Consumer<ShaderEngine.Screenshot>> camera) {
		return new LibraryShare(activity, holds,
				new NavigationManager(activity), () -> file,
				new LibraryShare.Preview() {
					@Override
					public String key() {
						return projects.libraryKey();
					}

					@Override
					public ProjectHolds.Picture picture() {
						return drawn;
					}

					@Override
					public void take(Object picture,
							Consumer<ShaderEngine.Screenshot> taken) {
						++shots;
						camera.accept(taken);
					}

					@Override
					public void read(PassValues.Pass pass,
							Consumer<PassValues> hears) {
						read.add(pass);
						hears.accept(pass == null ? values : numbers(
								values.passes(), pass));
					}

					@Override
					public Supplier<Boolean> canFilm() {
						return () -> {
							assertNotSame(Looper.getMainLooper(),
									Looper.myLooper());
							return films;
						};
					}

					@Override
					public String filmSays() {
						return filmSays;
					}

					@Override
					public void film(String name) {
						filmed.add(name);
					}
				});
	}

	private void write(ProjectPath path, String text) {
		boolean[] done = {false};
		projects.change(projects.libraryKey(), store -> store.write(
				path, text.getBytes(StandardCharsets.UTF_8), store.read(path)
						instanceof ProjectFiles.Content there
						? there.revision() : null), change -> {
			assertTrue(change instanceof ProjectStore.Done);
			done[0] = true;
		});
		until("the file written", () -> done[0]);
	}

	private static AlertDialog choice() {
		until("the choice", () -> ShadowDialog.getLatestDialog() != null &&
				ShadowDialog.getLatestDialog().isShowing());
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private static List<String> rows(AlertDialog dialog) {
		ListView list = dialog.getListView();
		List<String> rows = new ArrayList<>();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			rows.add(list.getAdapter().getItem(i).toString());
		}
		return rows;
	}

	private static void tap(AlertDialog dialog, int row) {
		ListView list = dialog.getListView();
		list.performItemClick(null, row, row);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private Intent sent() {
		Intent[] started = {null};
		until("what was started", () -> (started[0] = Shadows.shadowOf(activity)
				.getNextStartedActivity()) != null);
		return started[0].getParcelableExtra(Intent.EXTRA_INTENT);
	}

	private File[] shared() {
		File[] folders = new File(activity.getCacheDir(), "share").listFiles();
		return folders != null ? folders : new File[0];
	}

	// Until what was asked to be written and removed is.
	private static void behind() {
		var done = new CountDownLatch(1);
		LibraryShare.BEHIND.execute(done::countDown);
		until("the files behind", done);
	}

	@Test
	public void thePictureGoesOutUnderTheShadersName() throws IOException {
		share.share(file, projects.libraryKey());
		assertEquals(1, shots);
		AlertDialog dialog = choice();
		assertEquals(List.of(activity.getString(R.string.share_as_code),
				activity.getString(R.string.share_as_picture)), rows(dialog));
		tap(dialog, 1);
		Intent intent = sent();
		assertEquals("image/png", intent.getType());
		assertTrue((intent.getFlags() &
				Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
		Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
		assertEquals("Low tide.png", uri.getLastPathSegment());
		try (InputStream in = activity.getContentResolver()
				.openInputStream(uri)) {
			assertArrayEquals(onScreen, in.readAllBytes());
		}
		assertFalse(dialog.isShowing());
	}

	@Test
	public void theCodeGoesOutAsItDid() {
		share.share(file, projects.libraryKey());
		tap(choice(), 0);
		assertEquals(TEXT, sent().getStringExtra(Intent.EXTRA_TEXT));
		// Its picture is not kept.
		behind();
		for (File folder : shared()) {
			assertEquals(0, folder.list().length);
		}
	}

	@Test
	public void aMarkedShaderThatRunsIsOfferedTheSame() {
		share.share(projects.libraryKey(), List.of(TIDE), "Low tide");
		assertEquals(2, rows(choice()).size());
	}

	@Test
	public void oneThatDoesNotRunIsSharedAtOnce() {
		share.share(projects.libraryKey(),
				List.of(ProjectPath.of("other.frag")), "other");
		assertEquals("void main() { }\n",
				sent().getStringExtra(Intent.EXTRA_TEXT));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void withNothingDrawnShareAsksNothing() {
		onScreen = null;
		share.share(file, projects.libraryKey());
		assertEquals(TEXT, sent().getStringExtra(Intent.EXTRA_TEXT));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void theChoiceComesBackOnTheScreenMadeAgain() {
		share.share(file, projects.libraryKey());
		choice();
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		// Another app's intent brings none back.
		screen().restore(state, false);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertFalse(ShadowDialog.getLatestDialog().isShowing());

		LibraryShare again = screen();
		again.restore(state, true);
		AlertDialog dialog = choice();
		tap(dialog, 1);
		assertEquals("image/png", sent().getType());
		// The picture is the one of the tap on Share.
		assertEquals(1, shots);
		Bundle after = new Bundle();
		again.save(after);
		assertTrue(after.isEmpty());
	}

	@Test
	public void theCodeCanStillBeSharedAfterATurn() {
		share.share(file, projects.libraryKey());
		choice();
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		screen().restore(state, true);
		tap(choice(), 0);
		assertEquals(TEXT, sent().getStringExtra(Intent.EXTRA_TEXT));
	}

	@Test
	public void cancelledNothingIsLeft() {
		share.share(file, projects.libraryKey());
		AlertDialog dialog = choice();
		dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		behind();
		assertEquals(0, shared().length);
		Bundle state = new Bundle();
		share.save(state);
		assertTrue(state.isEmpty());
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
	}

	@Test
	public void theChoiceGoesWhereAnotherShaderOpens() {
		// None is no matter.
		share.closeChoice();
		share.share(file, projects.libraryKey());
		AlertDialog dialog = choice();
		share.closeChoice();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertFalse(dialog.isShowing());
		behind();
		assertEquals(0, shared().length);
	}

	@Test
	public void codeGoesOutWhereThePictureCannotBeWritten()
			throws IOException {
		assertTrue(new File(activity.getCacheDir(), "share").createNewFile());
		share.share(file, projects.libraryKey());
		tap(choice(), 0);
		assertEquals(TEXT, sent().getStringExtra(Intent.EXTRA_TEXT));
	}

	@Test
	public void aPictureThatCannotBeWrittenSaysSoWhenItIsAskedFor()
			throws IOException {
		assertTrue(new File(activity.getCacheDir(), "share").createNewFile());
		share.share(file, projects.libraryKey());
		tap(choice(), 1);
		String said = activity.getString(R.string.not_shared, "").trim();
		until("the sentence", () -> shownText(said));
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
	}

	@Test
	public void theChoiceDoesNotWaitForThePng() throws InterruptedException {
		var written = new CountDownLatch(1);
		LibraryShare slow = screen(taken -> taken.accept(new ShaderEngine.Screenshot(() -> {
			try {
				written.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return onScreen;
		}, false)));
		slow.share(file, projects.libraryKey());
		AlertDialog dialog = choice();
		tap(dialog, 1);
		// Waits without a word, and takes no second Share meanwhile.
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
		slow.share(file, projects.libraryKey());
		assertEquals(1, shots);
		written.countDown();
		assertEquals("image/png", sent().getType());
	}

	@Test
	public void noPictureIsTakenOfWhatDoesNotRun() {
		share.share(projects.libraryKey(),
				List.of(ProjectPath.of("other.frag")), "other");
		sent();
		assertEquals(0, shots);
	}

	@Test
	public void aSecondTapTakesNoSecondPicture() {
		share.share(projects.libraryKey(), List.of(TIDE), "Low tide");
		share.share(projects.libraryKey(), List.of(TIDE), "Low tide");
		choice();
		assertEquals(1, shots);
	}

	@Test
	public void theScreenOfAnotherShaderIsNotOffered() {
		drawn = holds.picture(file.getProject(),
				ProjectPath.of("other.frag"));
		share.share(file, projects.libraryKey());
		assertEquals(TEXT, sent().getStringExtra(Intent.EXTRA_TEXT));
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals(0, shots);
	}

	@Test
	public void codeAfterATurnOfAFileOpenedOnItsOwnOffersNoMore() {
		file = new ProjectFile(activity, file.getProject(), TIDE, true,
				() -> true, listener);
		share.share(file, projects.libraryKey());
		choice();
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		screen().restore(state, true);
		tap(choice(), 0);
		Intent[] started = {null};
		until("what was started", () -> (started[0] = Shadows.shadowOf(activity)
				.getNextStartedActivity()) != null);
		assertNull(started[0].getParcelableArrayExtra(
				Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS));
	}

	@Test
	public void aFilmIsMadeUnderTheShadersNameAlsoAfterATurn() {
		films = true;
		share.share(file, projects.libraryKey());
		assertEquals(List.of(activity.getString(R.string.share_as_code),
				activity.getString(R.string.share_as_picture),
				activity.getString(R.string.share_as_film)), rows(choice()));
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		LibraryShare again = screen();
		again.restore(state, true);
		tap(choice(), 2);
		assertEquals(List.of("Low tide"), filmed);
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
		// The picture is not kept, and Share is free again.
		behind();
		for (File folder : shared()) {
			assertEquals(0, folder.list().length);
		}
		again.share(file, projects.libraryKey());
		assertEquals(3, rows(choice()).size());
	}

	// Whoever shares hands on somebody's music.
	@Test
	public void aSongIsNamedWhereItGoesAlongAlsoAfterATurn() {
		write(ProjectPath.of("Night drive.mp3"), "\0" + "x".repeat(1 << 20));
		write(TIDE, "#pragma se sound \"Night drive.mp3\"\n" + TEXT);
		boolean[] read = {false};
		file.getProject().refresh(files -> read[0] = true);
		until("the shader read again", () -> read[0]);
		films = true;
		filmSays = "from 1:12, with Night drive";
		share.share(file, projects.libraryKey());
		List<String> rows = List.of(
				"ZIP file\nwith Night drive.mp3 · 1.1 MB", "Picture",
				"Film\nfrom 1:12, with Night drive");
		assertEquals(rows, rows(choice()));
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		filmSays = null;
		screen().restore(state, true);
		assertEquals(rows, rows(choice()));
	}

	@Test
	public void aFilmGoesOutAsThePictureDoes() throws IOException {
		File film = new File(activity.getCacheDir(), "share/1/Low tide.mp4");
		assertTrue(film.getParentFile().mkdirs() && film.createNewFile());
		share.shareFilm(film);
		Intent intent = sent();
		assertEquals("video/mp4", intent.getType());
		assertTrue((intent.getFlags() &
				Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
		Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
		assertEquals("Low tide.mp4", uri.getLastPathSegment());
	}

	private static PassValues.Pass pass(String file, String output) {
		return new PassValues.Pass(ProjectPath.of(file), 0, output, 2, 1);
	}

	private static PassValues numbers(List<PassValues.Pass> passes,
			PassValues.Pass pass) {
		return new PassValues(passes, pass, Format.R32F, new byte[8], null);
	}

	private String sentValues() throws IOException {
		Intent intent = sent();
		assertEquals("application/octet-stream", intent.getType());
		Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
		try (InputStream in = activity.getContentResolver()
				.openInputStream(uri)) {
			assertEquals(0x76, in.read());
		}
		return uri.getLastPathSegment();
	}

	@Test
	public void theOnlyExactPassGoesOutAtOnce() throws IOException {
		films = true;
		var main = pass("main.frag", null);
		values = numbers(List.of(main), main);
		share.share(file, projects.libraryKey());
		AlertDialog dialog = choice();
		assertEquals(List.of("Code", "Picture",
				"Exact values\nfor other programs", "Film"), rows(dialog));
		tap(dialog, 2);
		assertEquals("Low tide-main.exr", sentValues());
		assertEquals(Collections.singletonList(null), read);
		// Of what Share wrote only that is left.
		behind();
		assertEquals(1, shared().length);
		Bundle state = new Bundle();
		share.save(state);
		assertTrue(state.isEmpty());
	}

	@Test
	public void aShaderOfOneFileIsNotNamedTwice() throws IOException {
		var tide = pass("Low tide.frag", null);
		values = numbers(List.of(tide), tide);
		share.share(file, projects.libraryKey());
		tap(choice(), 2);
		assertEquals("Low tide.exr", sentValues());
	}

	@Test
	public void twoLongNamesFitTheStorage() throws IOException {
		// Two names a phone takes, 65 letters of two bytes each, and the
		// storage takes 255 bytes.
		String name = "\u0436".repeat(65);
		var folder = ProjectPath.of(name + ".frag");
		write(folder, TEXT);
		var pass = pass("\u0437".repeat(65) + ".frag", null);
		values = numbers(List.of(pass), pass);
		OpenProject project = file.getProject();
		project.runThisFile(folder);
		drawn = holds.picture(project, folder);
		share.share(projects.libraryKey(), List.of(folder), name);
		tap(choice(), 2);
		String sent = sentValues();
		assertTrue(sent, sent.getBytes(StandardCharsets.UTF_8).length <= 255);
	}

	@Test
	public void twoPassesOfOneNameGoOutUnderTwo() throws IOException {
		var passes = List.of(pass("a/sim.frag", null), pass("b/sim.frag", null));
		var names = new ArrayList<String>();
		for (int i = 0; i < 2; ++i) {
			values = new PassValues(passes, null, null, null, null);
			share.share(file, projects.libraryKey());
			tap(choice(), 2);
			tap(choice(), i);
			names.add(sentValues());
		}
		assertFalse(names.toString(), names.get(0).equals(names.get(1)));
	}

	@Test
	public void aPassIsNamedFromItsShadersFolderOn() throws IOException {
		var main = ProjectPath.of("Two/main.frag");
		write(main, TEXT);
		values = new PassValues(List.of(pass("Two/main.frag", null),
				pass("Two/a/sim.frag", null)), null, null, null, null);
		OpenProject project = file.getProject();
		project.runThisFile(main);
		drawn = holds.picture(project, main);
		share.share(projects.libraryKey(), List.of(main), "Two");
		tap(choice(), 2);
		assertEquals(List.of("main.frag\n2 × 1", "a/sim.frag\n2 × 1"),
				rows(choice()));
		tap(choice(), 1);
		assertTrue(sentValues().endsWith("-a_sim.exr"));
	}

	@Test
	public void ofSeveralItAsksWhichAlsoAfterATurn() throws IOException {
		var passes = List.of(pass("main.frag", null), pass("sim.frag", "ink"));
		values = new PassValues(passes, null, null, null, null);
		share.share(file, projects.libraryKey());
		tap(choice(), 2);
		AlertDialog which = choice();
		assertEquals(List.of("main.frag\n2 × 1", "sim.frag · ink\n2 × 1"),
				rows(which));
		Bundle state = new Bundle();
		share.save(state);
		share.close();
		screen().restore(state, true);
		tap(choice(), 2);
		tap(choice(), 1);
		assertEquals("Low tide-sim-ink.exr", sentValues());
		assertEquals(passes.get(1), read.get(read.size() - 1));
		behind();
		assertEquals(1, shared().length);
	}

	@Test
	public void cancelledAtThePassesNothingIsLeft() {
		values = new PassValues(List.of(pass("a.frag", null),
				pass("b.frag", null)), null, null, null, null);
		share.share(file, projects.libraryKey());
		tap(choice(), 2);
		choice().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		behind();
		assertEquals(0, shared().length);
		assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
		share.share(file, projects.libraryKey());
		assertEquals(3, rows(choice()).size());
	}

	@Test
	public void valuesThatCannotBeReadSaySo() {
		for (var why : List.of(Said.Kind.VALUES_NOT_READ,
				Said.Kind.OUT_OF_MEMORY)) {
			values = PassValues.notRead(why);
			share.share(file, projects.libraryKey());
			tap(choice(), 2);
			String said = activity.getString(R.string.not_shared,
					Said.of(why).toString());
			until("the sentence", () -> shownText(said));
			assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
		}
	}

	@Test
	public void memoryThatEndsWhileItIsWrittenIsSaid() {
		// A row of it is more than the test's memory.
		var wide = new PassValues.Pass(ProjectPath.of("main.frag"), 0, null,
				400000000, 1);
		values = numbers(List.of(wide), wide);
		share.share(file, projects.libraryKey());
		tap(choice(), 2);
		String said = activity.getString(R.string.not_shared,
				Said.of(Said.Kind.OUT_OF_MEMORY).toString());
		until("the sentence", () -> shownText(said));
		behind();
		assertEquals(0, shared().length);
	}

	private boolean shownText(String said) {
		var found = new ArrayList<View>();
		activity.getWindow().getDecorView().findViewsWithText(found, said,
				View.FIND_VIEWS_WITH_TEXT);
		return !found.isEmpty();
	}
}
