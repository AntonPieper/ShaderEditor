package de.markusfisch.android.shadereditor.project;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import de.markusfisch.android.shadereditor.editor.Text;
import static org.junit.Assert.*;
/**
 * A tap on an image asks whether the file is a picture; that read must
 * not hold up a save of another project on the shared storage queue
 * (from an independent review's probe).
 */
public class ImageTapQueueTest {
	@Rule public TemporaryFolder temp = new TemporaryFolder();
	private static ProjectPath path(String s) { return ProjectPath.parse(s).value(); }
	@Test public void imageTapMustNotBlockAnotherProjectsSave() throws Exception {
		// The storage queue every project saves on and the threads that
		// only look at files, as queues the test steps.
		Steps.Queue queue = new Steps.Queue();
		Steps.Queue looks = new Steps.Queue();
		List<String> events = new ArrayList<>();
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		File root = temp.newFolder();
		Files.writeString(new File(root,"main.frag").toPath(), "void main() {}");
		String a = sessions.open(new ProjectSessions.Locator(ProjectSessions.Kind.DIRECTORY, root.getPath()));
		String b = sessions.open(new ProjectSessions.Locator(ProjectSessions.Kind.DIRECTORY, temp.newFolder().getPath()));
		OpenProject editor = OpenProject.open(a, new DirectoryProjectFiles(root), null, null, sessions, queue, Runnable::run, (r,m) -> {}, OpenProject.MAX_BUDGET);
		editor.load(path("main.frag"), ProjectFiles.UNKNOWN, problem -> events.add("loaded"));
		queue.run();
		assertEquals(List.of("loaded"), events);
		var document = editor.document(path("main.frag"));
		document.replace(0, 0, Text.of("// edit\n"));
		OpenProject images = OpenProject.open(b, new ProjectFiles() {
			public Read read(ProjectPath p) { return null; }
			public Listing list(ProjectPath p) { return new Entries(List.of()); }
			public byte[] head(ProjectPath p, int n) {
				events.add("image read");
				return new byte[]{(byte)137,80,78,71,13,10,26,10};
			}
		}, null, null, sessions, queue, Runnable::run, (r,m) -> {}, OpenProject.MAX_BUDGET);
		images.looksOn(looks);
		images.picture(path("cloud.png"), picture -> events.add("picture " + picture));
		editor.save(true, result -> events.add("saved"));
		// The image read is held: everything on the storage queue runs to
		// its end without it, the save included.
		queue.run();
		assertEquals("the save waited for the image signature read",
				List.of("loaded", "saved"), events);
		assertTrue(Files.readString(new File(root,"main.frag").toPath()).startsWith("// edit"));
		looks.run();
		assertEquals(List.of("loaded", "saved", "image read", "picture true"), events);
	}
}
