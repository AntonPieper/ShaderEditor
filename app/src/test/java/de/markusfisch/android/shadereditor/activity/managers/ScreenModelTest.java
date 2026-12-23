package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.ViewModelStore;
import androidx.lifecycle.viewmodel.ViewModelInitializer;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.activity.ScreenModel;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class ScreenModelTest {
	private static final ProjectPath MAIN = path("main.frag");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final ViewModelStore store = new ViewModelStore();
	private ScreenModel model;
	private ProjectHolds holds;
	private ProjectOnDisk disk;
	private OpenProject project;

	@Before
	public void setUp() throws IOException {
		// Without projects: asking them for one fails the test.
		model = new ViewModelProvider(store, ViewModelProvider.Factory.from(
				new ViewModelInitializer<>(ScreenModel.class, extras ->
						new ScreenModel(new ProjectHolds.Shared(null)))))
				.get(ScreenModel.class);
		holds = new ProjectHolds(model.holds());
		disk = new ProjectOnDisk(temp.getRoot(), "main.frag",
				"#include \"foo.glsl\"\nvoid main() {}\n",
				"foo.glsl", "float foo;\n");
		project = disk.project;
		project.load(MAIN, -1, problem -> {
		});
		disk.settle();
		holds.hold(project);
	}

	@Test
	public void aProjectNoneHoldsClosesAndForgetsItsWayBack() {
		WayBack way = holds.wayBack(project);
		holds.release(project);
		assertClosed();
		assertNotSame(way, holds.wayBack(project));
	}

	@Test
	public void theWayBackStaysWhileOneHolds() {
		WayBack way = holds.wayBack(project);
		// The drawer looks into the same folder, and lets it go again.
		holds.hold(project);
		holds.release(project);
		assertOpen();
		assertSame(way, holds.wayBack(project));
	}

	// Leaving a file closes its project when nobody else holds it; the
	// screen that opens it again may be the next one.
	@Test
	public void whatWasDrawnOutlivesItsProjectAndItsScreen() {
		Object drawn = new Object();
		holds.setDrawn(List.of("key", MAIN), drawn);
		holds.release(project);
		assertClosed();
		holds.end();
		ProjectHolds next = new ProjectHolds(model.holds());
		assertNull(next.takeDrawn(List.of("key", path("foo.glsl"))));
		assertSame(drawn, next.takeDrawn(List.of("key", MAIN)));
		assertNull(next.takeDrawn(List.of("key", MAIN)));
	}

	@Test
	public void onlyWhatWasDrawnLastIsKept() {
		for (int i = 0; i < 4; ++i) {
			holds.setDrawn(i, "drawn");
		}
		holds.setDrawn(0, "again");
		holds.setDrawn(4, "drawn");
		assertNull(holds.takeDrawn(1));
		assertSame("again", holds.takeDrawn(0));
		assertSame("drawn", holds.takeDrawn(2));
	}

	// The New sheet is told that it was dismissed when the next screen is
	// made already and holds nothing yet.
	@Test
	public void whatAnOldScreenLetsGoLateStaysForTheNextScreen() {
		WayBack way = holds.wayBack(project);
		holds.hold(project);
		holds.end();
		holds.release(project);
		ProjectHolds next = new ProjectHolds(model.holds());
		holds.release(project);
		assertOpen();
		next.hold(project);
		assertSame(way, next.wayBack(project));
		next.release(project);
		assertClosed();
	}

	@Test
	public void whatOnlyTheOldScreenHeldClosesWithTheModel() {
		holds.end();
		holds.release(project);
		assertOpen();
		store.clear();
		assertClosed();
	}

	// The model is cleared before the screen is destroyed, or after it.
	@Test
	public void aMoveChangesTheLinesAlsoAfterTheScreenIsLeft()
			throws IOException {
		ProjectPath from = path("foo.glsl");
		ProjectPath to = path("sub/foo.glsl");
		var named = disk.lines(from);
		var rename = new RenameReferences.Rename("key", project, from, to);
		holds.hold(project);
		project.rename(from, to, moved -> RenameReferences.change(project,
				named, from, to, rename, () -> holds.release(project)));
		store.clear();
		holds.end();
		holds.release(project);
		disk.settle();
		assertClosed();
		project = disk.restart();
		project.load(MAIN, -1, problem -> {
		});
		disk.settle();
		assertEquals("#include \"sub/foo.glsl\"\nvoid main() {}\n",
				project.document(MAIN).text().toString());
	}

	// As the drawer does when the examples are found after it is gone.
	@Test
	public void aScreenThatEndedOpensNothing() {
		holds.end();
		holds.look("examples", opened -> {
		});
		holds.open("examples", opened -> {
		});
	}

	// Also of a project that is not the one shown, which the drawer holds.
	@Test
	public void noWayBackKeepsAScreenThatIsGone() throws IOException {
		OpenProject examples = new ProjectOnDisk(temp.newFolder(),
				"main.frag", "").project;
		holds.hold(examples);
		Object screen = new Object();
		WayBack.Place[] places = new WayBack.Place[2];
		OpenProject[] projects = {examples, project};
		for (int i = 0; i < 2; ++i) {
			WayBack way = holds.wayBack(projects[i]);
			way.push(screen, MAIN, new Document(Text.of("x")), 0, () -> {
			});
			places[i] = way.top(screen);
			assertNotNull(places[i].then);
		}
		holds.releaseWaysBack(screen);
		assertNull(places[0].then);
		assertNull(places[1].then);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private void assertOpen() {
		assertNotNull(project.document(MAIN));
	}

	private void assertClosed() {
		assertNull(project.document(MAIN));
	}
}
