package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.os.Handler;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.List;

import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Said;

@RunWith(RobolectricTestRunner.class)
public class LibraryRootTest {
	// A library whose only row is a texture still offers to make a shader.
	@Test
	public void aTextureLeftBehindIsNoShader() {
		assertEquals(Notice.Kind.NO_SHADERS, notice(-5).kind());
		assertEquals(null, notice(5));
	}

	private static Notice notice(long id) {
		LibraryRoot root = new LibraryRoot(
				RuntimeEnvironment.getApplication(), new StorageRoot(null),
				Runnable::run, new Handler(Looper.getMainLooper()), () -> {
		});
		root.setNotMoved(List.of(new LibraryMove.Failed(id, "grain",
				Said.of(Said.Kind.IS_GONE))));
		return root.decorate(Level.root("library"), new Listing(
				"ShaderEditor", null, false, true, Listing.Bar.NEW, List.of(),
				new Notice(Notice.Kind.EMPTY, null))).notice();
	}
}
