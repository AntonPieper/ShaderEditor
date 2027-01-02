package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.LabeledIntent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.provider.MediaStore;
import android.service.chooser.ChooserAction;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.film.FilmFolder;

// What "Save on the phone" in the share sheet does.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class KeepingTest {
	private static final byte[] FILM = "a film".getBytes(
			StandardCharsets.US_ASCII);

	@Rule
	public final Screens screens = new Screens();

	// The gallery and the save dialog's provider: what was made and written.
	public static final class Gallery extends ContentProvider {
		private final List<ContentValues> made = new ArrayList<>();
		private final List<Uri> deleted = new ArrayList<>();
		private File written;
		private boolean full;
		private boolean stuck;
		private boolean shut;
		private CountDownLatch gate;
		private int pending = -1;

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Uri insert(@NonNull Uri uri, ContentValues values) {
			made.add(new ContentValues(values));
			pending = values.getAsInteger(MediaStore.MediaColumns.IS_PENDING);
			return Uri.parse(uri + "/" + made.size());
		}

		@Override
		public int update(@NonNull Uri uri, ContentValues values,
				String selection, String[] args) {
			pending = values.getAsInteger(MediaStore.MediaColumns.IS_PENDING);
			return 1;
		}

		@Override
		public int delete(@NonNull Uri uri, String selection, String[] args) {
			deleted.add(uri);
			if (stuck) {
				throw new IllegalStateException("database or disk is full");
			}
			return 1;
		}

		@Override
		public Bundle call(@NonNull String method, @Nullable String arg,
				@Nullable Bundle extras) {
			// DocumentsContract.deleteDocument.
			deleted.add(extras.getParcelable("uri"));
			return new Bundle();
		}

		@Override
		public ParcelFileDescriptor openFile(@NonNull Uri uri,
				@NonNull String mode) throws FileNotFoundException {
			if (shut) {
				throw new FileNotFoundException();
			}
			if (gate != null) {
				try {
					gate.await();
				} catch (InterruptedException e) {
					throw new FileNotFoundException();
				}
			}
			return ParcelFileDescriptor.open(written, full
					// Every write fails, as on a full disk.
					? ParcelFileDescriptor.MODE_READ_ONLY
					: ParcelFileDescriptor.MODE_READ_WRITE |
							ParcelFileDescriptor.MODE_TRUNCATE);
		}

		@Override
		public Cursor query(@NonNull Uri uri, String[] projection,
				String selection, String[] args, String order) {
			return null;
		}

		@Override
		public String getType(@NonNull Uri uri) {
			return null;
		}
	}

	private Gallery gallery;
	private ActivityController<MainActivity> controller;
	private File film;

	@Before
	public void start() throws IOException {
		gallery = Robolectric.setupContentProvider(Gallery.class,
				MediaStore.AUTHORITY);
		Application app = RuntimeEnvironment.getApplication();
		gallery.written = new File(app.getCacheDir(), "kept");
		gallery.written.createNewFile();
		film = file(new File(FilmFolder.films(app.getFilesDir()), "1"),
				"Bloom.mp4");
		controller = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(controller);
	}

	private static File file(File folder, String name) throws IOException {
		folder.mkdirs();
		File file = new File(folder, name);
		Files.write(file.toPath(), FILM);
		return file;
	}

	private void tap(File file) {
		controller.newIntent(Keeping.intent(controller.get(), file));
	}

	private void assertSaid(int sentence) {
		Activity activity = controller.get();
		var found = new ArrayList<View>();
		until("the sentence", () -> {
			activity.getWindow().getDecorView().findViewsWithText(found,
					activity.getString(sentence), View.FIND_VIEWS_WITH_TEXT);
			return !found.isEmpty();
		});
	}

	private Intent startedFor(String action) {
		var shadow = Shadows.shadowOf(controller.get());
		for (Intent next; (next = shadow.getNextStartedActivity()) != null; ) {
			if (action.equals(next.getAction())) {
				return next;
			}
		}
		return null;
	}

	private void view() {
		Activity activity = controller.get();
		TextView button = activity.getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		button.performClick();
	}

	@Test
	public void aFilmGoesIntoTheGalleryWhole() throws IOException {
		tap(film);
		assertSaid(R.string.keep_in_gallery);
		ContentValues values = gallery.made.get(0);
		assertEquals("Bloom.mp4", values.getAsString(
				MediaStore.MediaColumns.DISPLAY_NAME));
		assertEquals("Movies/Shader Editor", values.getAsString(
				MediaStore.MediaColumns.RELATIVE_PATH));
		assertEquals(0, gallery.pending);
		assertArrayEquals(FILM, Files.readAllBytes(gallery.written.toPath()));
		view();
		assertEquals("video/mp4", startedFor(Intent.ACTION_VIEW).getType());
	}

	@Test
	public void aPictureGoesIntoPictures() throws IOException {
		tap(file(new File(new File(controller.get().getCacheDir(),
				LibraryShare.FOLDER), "1"), "Bloom.png"));
		assertSaid(R.string.keep_in_gallery);
		assertEquals("Pictures/Shader Editor", gallery.made.get(0).getAsString(
				MediaStore.MediaColumns.RELATIVE_PATH));
	}

	@Test
	public void aFullDiskLeavesNothing() {
		gallery.full = true;
		tap(film);
		assertSaid(R.string.keep_failed);
		assertEquals(1, gallery.deleted.size());
	}

	// What was handed to the copying thread is done.
	private static void copied() {
		Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
				Keeping.class, "COPIES"));
	}

	@Test
	public void twoTapsWhileItIsCopiedMakeOneFile() {
		gallery.gate = new CountDownLatch(1);
		tap(film);
		tap(film);
		gallery.gate.countDown();
		assertSaid(R.string.keep_in_gallery);
		copied();
		assertEquals(1, gallery.made.size());
	}

	// The clean-up fails on the same full disk.
	@Test
	public void aCleanUpThatFailsIsSaidAllTheSame() {
		gallery.full = true;
		gallery.stuck = true;
		tap(film);
		assertSaid(R.string.keep_failed);
	}

	// The process gone, and the task too: the button starts the screen.
	@Test
	public void aColdStartKeepsItOnce() {
		Intent keep = Keeping.intent(controller.get(), film);
		controller.pause().stop().destroy();
		controller = screens.build(MainActivity.class, keep).setup();
		assertSaid(R.string.keep_in_gallery);
		controller.recreate();
		copied();
		assertEquals(1, gallery.made.size());
	}

	// The task reopened from the recent ones brings its first intent again.
	@Test
	public void openedFromRecentsNothingIsKept() {
		controller.newIntent(Keeping.intent(controller.get(), film)
				.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY));
		copied();
		assertEquals(0, gallery.made.size());
	}

	@Test
	public void aFileTidiedAwayIsSaid() {
		film.delete();
		tap(film);
		assertSaid(R.string.keep_gone);
		assertEquals(0, gallery.made.size());
	}

	// Any app may start the screen with a path.
	@Test
	public void onlyWhatWeShareIsTaken() throws IOException {
		Activity activity = controller.get();
		File own = file(new File(activity.getFilesDir(), "library"),
				"secret.png");
		File films = FilmFolder.films(activity.getFilesDir());
		File link = new File(new File(films, "1"), "link.png");
		Files.createSymbolicLink(link.toPath(), own.toPath());
		for (File foreign : new File[]{own, link,
				new File(films, "1/../../library/secret.png"),
				new File("content://other/secret.png")}) {
			tap(foreign);
			assertSaid(R.string.keep_gone);
		}
		Screens.settle(activity);
		assertEquals(0, gallery.made.size());
	}

	@Test
	public void viewWithNoAppForItIsSaid() {
		tap(film);
		assertSaid(R.string.keep_in_gallery);
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.checkActivities(true);
		view();
		assertSaid(R.string.cannot_open_content);
	}

	private Intent chooser() {
		return startedFor(Intent.ACTION_CHOOSER);
	}

	@Test
	public void thePictureAndTheFilmOfferItCodeDoesNot() {
		NavigationManager navigation =
				new NavigationManager(controller.get());
		Uri uri = Uri.parse("content://shader/1");
		navigation.shareFilm(uri, film);
		ChooserAction[] actions = chooser().getParcelableArrayExtra(
				Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS, ChooserAction.class);
		assertEquals(controller.get().getString(R.string.share_keep),
				actions[0].getLabel());
		navigation.sharePicture(uri, film);
		assertEquals(1, chooser().getParcelableArrayExtra(
				Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS,
				ChooserAction.class).length);
		navigation.shareShader("void main() {}", null);
		Intent code = chooser();
		assertFalse(code.hasExtra(Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS));
		assertFalse(code.hasExtra(Intent.EXTRA_INITIAL_INTENTS));
	}

	@Test
	@Config(sdk = 23)
	public void beforeAndroid14ItIsTheFirstAppThere() {
		new NavigationManager(controller.get())
				.shareFilm(Uri.parse("content://shader/1"), film);
		Parcelable[] first = chooser().getParcelableArrayExtra(
				Intent.EXTRA_INITIAL_INTENTS);
		LabeledIntent keep = (LabeledIntent) first[0];
		assertEquals(Keeping.ACTION, keep.getAction());
		assertEquals(R.string.share_keep, keep.getLabelResource());
		assertEquals(film.getPath(), keep.getStringExtra(Keeping.FILE));
	}

	private Intent asked() {
		var request = Shadows.shadowOf(controller.get())
				.getNextStartedActivityForResult();
		return request != null ? request.intent : null;
	}

	@Test
	@Config(sdk = 23)
	public void beforeAndroid10ThePlaceIsAsked() throws IOException {
		tap(film);
		Intent dialog = asked();
		assertEquals(Intent.ACTION_CREATE_DOCUMENT, dialog.getAction());
		assertEquals("Bloom.mp4", dialog.getStringExtra(Intent.EXTRA_TITLE));
		// The process may end meanwhile.
		controller.recreate();
		chosen(dialog);
		assertSaid(R.string.keep_saved);
		assertArrayEquals(FILM, Files.readAllBytes(gallery.written.toPath()));
	}

	private void chosen(Intent dialog) {
		Shadows.shadowOf(controller.get()).receiveResult(dialog,
				Activity.RESULT_OK, new Intent().setData(Uri.parse(
						"content://" + MediaStore.AUTHORITY + "/document/1")));
	}

	// The dialog may give a file of the user's to write over.
	@Test
	@Config(sdk = 23)
	public void aFileOfTheUserStaysWhereOursIsGone() throws IOException {
		Files.write(gallery.written.toPath(), FILM);
		tap(film);
		Intent dialog = asked();
		film.delete();
		chosen(dialog);
		assertSaid(R.string.keep_gone);
		copied();
		assertEquals(0, gallery.deleted.size());
		assertArrayEquals(FILM, Files.readAllBytes(gallery.written.toPath()));
	}

	@Test
	@Config(sdk = 23)
	public void aPlaceThatDoesNotOpenIsNotDeleted() {
		gallery.shut = true;
		tap(film);
		chosen(asked());
		assertSaid(R.string.keep_failed);
		assertEquals(0, gallery.deleted.size());
	}

	@Test
	@Config(sdk = 23)
	public void aFullDiskAtThePlaceLeavesNothing() {
		gallery.full = true;
		tap(film);
		chosen(asked());
		assertSaid(R.string.keep_failed);
		assertEquals(1, gallery.deleted.size());
	}

	@Test
	@Config(sdk = 23)
	public void theDialogLeftWritesNothing() {
		tap(film);
		Intent dialog = asked();
		Shadows.shadowOf(controller.get()).receiveResult(dialog,
				Activity.RESULT_CANCELED, null);
		Screens.settle(controller.get());
		assertEquals(0, gallery.written.length());
		// And it can be asked again.
		tap(film);
		assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked().getAction());
		assertNull(asked());
	}
}
