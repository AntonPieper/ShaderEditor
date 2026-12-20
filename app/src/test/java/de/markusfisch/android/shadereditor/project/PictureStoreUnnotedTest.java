package de.markusfisch.android.shadereditor.project;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;
/**
 * A move that cannot be noted, and the examples' store (from an
 * independent review's probes).
 */
public class PictureStoreUnnotedTest {
	@Rule public TemporaryFolder temp = new TemporaryFolder();
	private static ProjectPath path(String s) { return ProjectPath.parse(s).value(); }
	@Test public void unnotableMoveDoesNotShowOldPictureForReusedName() throws Exception {
		File folder = temp.newFolder();
		PictureStore store = Previews.store(folder);
		assertNull(Previews.put(store, path("a.frag"), "a", new byte[]{1}));
		FileTexts.Kept kept = store.kept();
		File blocker = new File(folder, "following");
		assertTrue(blocker.mkdir());
		Files.write(new File(blocker,"block").toPath(), new byte[]{1});
		assertFalse(kept.follow(new Journal.Move(path("a.frag"), path("b.frag"))));
		assertNull("new a.frag must not inherit the removed a.frag picture", Previews.of(store).get(path("a.frag")));
	}
	@Test public void examplesStoreAcceptsCaptureWithoutTouchingAssets() throws Exception {
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		String id = sessions.open(new ProjectSessions.Locator(ProjectSessions.Kind.EXAMPLES, "examples"));
		PictureStore store = Previews.store(sessions.folder(id));
		assertNull(Previews.put(store, path("a.frag"), Previews.NOT_CAPTURED, new byte[]{1}));
		assertNull(Previews.put(store, path("a.frag"), "capture", new byte[]{2}));
		assertArrayEquals(new byte[]{2}, Previews.of(store).get(path("a.frag")).png());
	}
}
