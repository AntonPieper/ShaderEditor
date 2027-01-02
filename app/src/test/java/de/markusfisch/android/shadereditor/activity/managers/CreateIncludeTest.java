package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Create at a missing include opens the file it made, so that a paste lands
// there.
@RunWith(RobolectricTestRunner.class)
public class CreateIncludeTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theFileMadeIsOpenWithTheCaretInItAndBackLeadsToTheInclude()
			throws IOException {
		world.write("Pond/main.frag", "precision mediump float;\n" +
				"#include \"noise.glsl\"\n" +
				"void main() { gl_FragColor = vec4(1.0); }\n");
		world.start("Pond/main.frag");
		ProjectLinks links = StateWorld.field(world.library(), "links");

		links.create(new HostCompletion.Missing(
				ProjectPath.of("Pond/noise.glsl"),
				HostCompletion.Kind.INCLUDE, null, null, false), 1);

		world.until(() -> "Pond/noise.glsl".equals(world.shown()));
		world.work();
		Document made = world.file().getProject()
				.document(ProjectPath.of("Pond/noise.glsl"));
		// Between the guard's lines.
		assertEquals(2, made.text().lineOf(made.selection().head()));

		assertNotNull(links.wayBack());
		links.back();
		world.until(() -> "Pond/main.frag".equals(world.shown()));
		world.work();
		Document main = world.file().getProject()
				.document(ProjectPath.of("Pond/main.frag"));
		assertEquals(1, main.text().lineOf(main.selection().head()));
	}
}
