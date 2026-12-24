package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Item;

// A folder with a main shader is that shader, on the real screen.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class DrawerProjectTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	private void water() throws IOException {
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"wide.frag\"}", 3);
		file("Water/Pond/wide.frag", TEXT, 3);
		file("Water/Pond/waves.frag", TEXT, 2);
		file("Water/Glow/main.frag", TEXT, 4);
		file("Water/Studies/a.frag", TEXT, 5);
		file("Water/Lost/shader-project.json",
				"{\"entry\": \"gone.frag\"}", 6);
		file("Water/Lost/a.frag", TEXT, 6);
	}

	private String open() {
		Item.Place open = ReflectionHelpers.getField(drawer, "open");
		return open != null ? open.key() : null;
	}

	private static int button(View row) {
		return row.findViewById(R.id.navigation_files).getVisibility();
	}

	@Test
	public void aTapStartsAndTheButtonLeadsIn() throws IOException {
		for (boolean pictures : new boolean[]{true, false}) {
			if (screen == null) {
				start();
				water();
			}
			ShaderEditorApp.preferences.setDrawerPictures(pictures);
			enter("Water");
			assertEquals("4 shaders", line());
			assertEquals(List.of("Pond", "Glow", "Studies", "Lost"),
					names());
			assertEquals(View.VISIBLE, button(shown("Glow")));
			assertEquals(View.GONE, button(shown("Studies")));
			assertEquals(View.GONE, button(shown("Lost")));

			shown("Pond").performClick();
			work();
			assertEquals("Water/Pond/wide.frag", open());
			enter("Water");
			shown("Glow").performClick();
			work();
			assertEquals("Water/Glow/main.frag", open());

			enter("Water");
			shown("Pond").findViewById(R.id.navigation_files).performClick();
			work();
			assertEquals("Water/Pond", browser.level().path());
			assertEquals("Water/Glow/main.frag", open());
			// The main shader first, whichever was changed last.
			assertEquals(List.of("wide.frag", "waves.frag",
					"shader-project.json"), names());
			assertEquals("Main shader", rows().get(0).detail());
			assertEquals("Runs wide.frag", rows().get(2).detail());

			enter("Water");
			shown("Studies").performClick();
			work();
			assertEquals("Water/Studies", browser.level().path());
		}
	}

	// Its reason stands under its name in both orders.
	@Test
	public void aProjectWithoutItsMainShaderIsAFolderThatSaysWhy()
			throws IOException {
		start();
		water();
		for (boolean changed : new boolean[]{true, false}) {
			ShaderEditorApp.preferences.setSortByLastModification(changed);
			enter("Water");
			var lost = rows().get(names().indexOf("Lost"));
			assertNull(lost.main());
			assertEquals("No main shader", lost.picture().under());
			shown("Lost").performClick();
			work();
			assertEquals("Water/Lost", browser.level().path());
			assertEquals(List.of("a.frag", "shader-project.json"), names());
			assertEquals("Runs gone.frag", rows().get(1).detail());
		}
		// The file is there again.
		file("Water/Lost/gone.frag", TEXT, 1);
		enter("Water");
		assertEquals("Water/Lost/gone.frag",
				rows().get(names().indexOf("Lost")).main());
	}

	// What is read late changes what a tile shows, not where any stands.
	@Test
	public void allTilesAreAsHigh() throws IOException {
		start();
		water();
		file("Water/Loose.frag", TEXT, 7);
		enter("Water");
		for (String name : new String[]{"Loose.frag", "Pond", "Studies",
				"Lost"}) {
			View tile = shown(name).findViewById(R.id.navigation_tile);
			assertEquals(name, tile.getWidth() * 5 / 4, tile.getHeight());
		}
	}

	// Another app wrote another name into the manifest.
	@Test
	public void aManifestIsReadAgainWhenItChanged() throws IOException {
		start();
		water();
		enter("Water");
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"waves.frag\"}", 1);
		enter("Water");
		assertEquals("Water/Pond/waves.frag",
				rows().get(names().indexOf("Pond")).main());
		new File(library, "Water/Pond/shader-project.json").delete();
		enter("Water");
		assertNull(rows().get(names().indexOf("Pond")).main());
	}
}
