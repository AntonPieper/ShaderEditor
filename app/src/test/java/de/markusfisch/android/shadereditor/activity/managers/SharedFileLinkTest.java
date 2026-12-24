package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Looper;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** A file:// link to a shader that another app opens. */
@RunWith(RobolectricTestRunner.class)
public class SharedFileLinkTest {
	@Rule
	public final Screens screens = new Screens();

	private final Uri uri = Uri.parse("file:///sdcard/tide.glsl");
	private ActivityController<MainActivity> screen;

	@Test
	@Config(sdk = 23)
	public void itAsksForTheStorageAndOpensTheFile() {
		ShadowActivity.PermissionsRequest asked = open();
		assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE,
				asked.requestedPermissions[0]);

		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(asked.requestedPermissions);
		answer(asked, PackageManager.PERMISSION_GRANTED);

		until("the library has it", () -> made().isFile());
	}

	@Test
	@Config(sdk = 23)
	public void refusedItSaysWhy() {
		answer(open(), PackageManager.PERMISSION_DENIED);

		TextView said = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		assertEquals(screen.get().getString(R.string.read_access_required),
				said.getText().toString());
	}

	// A start that was left to the link goes on as any other.
	@Test
	@Config(sdk = 23)
	public void refusedOnAColdStartTheStartGoesOn() {
		screen = screens.build(MainActivity.class, view(uri)).setup();
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		answer(Shadows.shadowOf(screen.get()).getLastRequestedPermission(),
				PackageManager.PERMISSION_DENIED);

		assertStartedWith(R.string.read_access_required);
	}

	@Test
	public void unreadableOnAColdStartTheStartGoesOn() {
		Uri gone = Uri.parse("content://files/gone.glsl");
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(gone,
				() -> new InputStream() {
					@Override
					public int read() throws IOException {
						throw new IOException("gone");
					}
				});

		screen = screens.build(MainActivity.class, view(gone)).setup();

		assertStartedWith(R.string.unsuitable_text);
	}

	private static Intent view(Uri uri) {
		return new Intent(Intent.ACTION_VIEW).setDataAndType(uri,
				"text/plain");
	}

	private void assertStartedWith(int said) {
		Screens.awaitFirstFile(screen);
		until("the screen says why", () -> {
			TextView text = screen.get().findViewById(
					com.google.android.material.R.id.snackbar_text);
			return text != null && screen.get().getString(said)
					.equals(text.getText().toString());
		});
	}

	@Test
	@Config(sdk = 35)
	public void laterAndroidAsksForNothing() {
		assertNull(open());

		until("the library has it", () -> made().isFile());
	}

	private ShadowActivity.PermissionsRequest open() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Shadows.shadowOf(screen.get().getContentResolver())
				.registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(
						"void main() {}\n".getBytes()));
		screen.newIntent(view(uri));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return Shadows.shadowOf(screen.get()).getLastRequestedPermission();
	}

	private void answer(ShadowActivity.PermissionsRequest asked, int with) {
		screen.get().onRequestPermissionsResult(asked.requestCode,
				asked.requestedPermissions, new int[]{with});
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static File made() {
		return new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), "tide.frag");
	}
}
