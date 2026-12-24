package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;

import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
public class DrawerImageBackTest extends DrawerOnScreen {
	@Test
	public void anImageNotReadWhenItsFolderWasLeftIsReadOnTheWayBack()
			throws Exception {
		start();
		file("pics/photo.png", "", 1);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
				.compress(Bitmap.CompressFormat.PNG, 100, out);
		Files.write(new File(library, "pics/photo.png").toPath(), out.toByteArray());
		file("pics/sub/note.md", "x", 1);
		DrawerLayout layout = screen.findViewById(R.id.drawer_layout);
		layout.openDrawer((View) screen.findViewById(R.id.navigation_drawer),
				false);
		work();
		View lists = ReflectionHelpers.getField(browser, "lists");
		assertTrue("lists shown", lists.isShown());
		// A slow read is under way: the photo's waits.
		CountDownLatch slow = new CountDownLatch(1);
		ImageReader reader = ReflectionHelpers.getField(browser.imageFaces(), "reader");
		String key = new Projects(screen).libraryKey();
		browser.folder().forget();
		work();
		browser.go(Level.root(key).enter("pics"));
		reader.read("slow", cancel -> { slow.await(); return null; }, (f, again) -> { });
		work();
		RecyclerView pics = ReflectionHelpers.getField(browser, "list");
		java.util.Map<?, ?> queue = ReflectionHelpers.getField(reader, "queue");
		assertEquals(1, queue.size());
		String id = String.valueOf(queue.keySet().iterator().next());
		browser.go(Level.root(key).enter("pics").enter("sub"));
		work();
		slow.countDown();
		browser.go(Level.root(key).enter("pics"));
		work();
		assertSame(pics, ReflectionHelpers.getField(browser, "list"));
		long end = System.nanoTime() + 5_000_000_000L;
		while (browser.imageFaces().get(id) == null && System.nanoTime() < end) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Thread.sleep(10);
		}
		assertNotNull("the photo's face", browser.imageFaces().get(id));
	}
}
