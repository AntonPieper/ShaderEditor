package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.provider.DocumentsContract;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/** Storage that answers wrongly or fails around a deletion. */
public class DeleteUnaskedTest {
	private static final ProjectPath A = ProjectPath.of("lib/a.glsl");

	// Leaves a.glsl out of the listing numbered miss, as while another app
	// replaces it.
	private static final class Flickering extends FakeDocuments {
		int listings;
		int miss = -1;

		@Override
		public List<DocumentResolver.Document>
				children(String id) throws IOException {
			var all = super.children(id);
			if (all.stream().anyMatch(d -> d.name().equals("a.glsl")) &&
					++listings == miss) {
				all.removeIf(d -> d.name().equals("a.glsl"));
			}
			return all;
		}
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final Steps steps = new Steps();
	private final FaultyDisk disk = new FaultyDisk();
	private final Flickering documents = new Flickering();
	private OpenProject project;

	private void open() throws IOException {
		documents.put("main.frag", "void main() {}\n");
		documents.put("lib/a.glsl", "a");
		documents.put("lib/b.glsl", "b");
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		sessions.disk = disk;
		project = OpenProject.open(sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.TREE, "content://it")),
				new SafProjectFiles(documents, documents.root.id, true),
				null, null, sessions, steps.worker, steps.main, steps.timers,
				OpenProject.MAX_BUDGET, null);
		steps.settle();
	}

	private boolean stored() {
		return documents.nodes.values().stream()
				.anyMatch(n -> n.name.equals("a.glsl") ||
						n.name.startsWith(".shadereditor-deleted-"));
	}

	private void missing(int miss) throws IOException {
		open();
		boolean[] undoable = {false};
		project.undoable(A, kept -> undoable[0] = kept);
		steps.settle();
		assertTrue(undoable[0]);
		documents.listings = 0;
		documents.miss = miss;
		OpenProject.Moved[] moved = {null};
		project.delete(A, Map.of(), done -> moved[0] = done);
		steps.settle();
		assertTrue("listing " + miss + ": gone for good, unasked: " +
				moved[0], stored());
	}

	@Test
	public void leftOutOnce1() throws IOException {
		missing(1);
	}

	@Test
	public void leftOutOnce2() throws IOException {
		missing(2);
	}

	@Test
	public void leftOutOnce3() throws IOException {
		missing(3);
	}

	private void heldAfterAFailedWrite(boolean delete) throws IOException {
		documents.fileFlags &=
				~DocumentsContract.Document.FLAG_SUPPORTS_RENAME;
		open();
		Said[] problem = {null};
		project.load(A, ProjectStore.UNKNOWN, done -> problem[0] = done);
		steps.settle();
		assertNull(problem[0]);
		Document document = project.document(A);
		assertNotNull(document);
		document.replace(0, 1, Text.of("typed"));
		disk.full = true;
		OpenProject.Moved[] moved = {null};
		if (delete) {
			project.delete(A, Map.of(A, document.revision()),
					done -> moved[0] = done);
		} else {
			project.persist();
		}
		steps.settle();
		if (delete) {
			assertEquals(new OpenProject.NoUndo(A), moved[0]);
		}
		assertTrue(!project.settled(A));
		disk.full = false;
		project.persist();
		steps.settle();
		assertTrue("not written again", project.settled(A));
	}

	@Test
	public void aFailedWriteIsMadeUpFor() throws IOException {
		heldAfterAFailedWrite(false);
	}

	@Test
	public void aFailedWriteIsMadeUpForAfterNoUndo() throws IOException {
		heldAfterAFailedWrite(true);
	}
}
