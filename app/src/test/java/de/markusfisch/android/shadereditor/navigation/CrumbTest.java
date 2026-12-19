package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class CrumbTest {
	@Test
	public void theTopIsOnePart() {
		assertEquals(List.of(new Crumb("Folders", Level.TOP)),
				Crumb.path(Level.TOP, "Folders", null));
	}

	// The root of the app's own storage is the top itself: no second part.
	@Test
	public void theRootOfTheStorageIsTheTop() {
		Level storage = Level.root("s1");
		Level lib = storage.enter("lib");
		assertEquals(List.of(new Crumb("ShaderEditor", Level.TOP)),
				Crumb.path(storage, "ShaderEditor", null));
		assertEquals(List.of(new Crumb("ShaderEditor", Level.TOP),
						new Crumb("lib", lib),
						new Crumb("noise", lib.enter("noise"))),
				Crumb.path(lib.enter("noise"), "ShaderEditor", null));
	}

	@Test
	public void aRootComesAfterTheTopUnderItsName() {
		Level sketches = Level.root("a1");
		assertEquals(List.of(
						new Crumb("Folders", Level.TOP),
						new Crumb("Sketches", sketches)),
				Crumb.path(sketches, "Folders", "Sketches"));
	}

	@Test
	public void aFolderInARootIsNamedByItsOwnName() {
		Level aurora = Level.root("library").enter("Aurora");
		assertEquals(List.of(
						new Crumb("Folders", Level.TOP),
						new Crumb("Shaders", Level.root("library")),
						new Crumb("Aurora", aurora)),
				Crumb.path(aurora, "Folders", "Shaders"));
	}

	@Test
	public void everyPartGoesToItsOwnLevel() {
		Level root = Level.root("a1");
		Level deep = root.enter("noise").enter("lib").enter("old");
		List<Crumb> path = Crumb.path(deep, "Folders", "Sketches");
		assertEquals(List.of("Folders", "Sketches", "noise", "lib", "old"),
				path.stream().map(Crumb::name).toList());
		assertEquals(List.of(Level.TOP, root, root.enter("noise"),
						root.enter("noise").enter("lib"), deep),
				path.stream().map(Crumb::level).toList());
	}

	// The New sheet says where it creates by the whole path, as the drawer
	// shows it: in the app's own storage, in the library and elsewhere.
	@Test
	public void aFolderIsNamedByItsWholePath() {
		assertEquals(List.of("ShaderEditor"), Crumb.names(Crumb.path(
				Level.folder("s1", null), "ShaderEditor", null)));
		assertEquals(List.of("ShaderEditor", "drafts", "old"),
				Crumb.names(Crumb.path(Level.folder("s1", "drafts/old"),
						"ShaderEditor", null)));
		assertEquals(List.of("ShaderEditor", "Shaders", "Aurora"),
				Crumb.names(Crumb.path(Level.folder("library", "Aurora"),
						"ShaderEditor", "Shaders")));
		// Until the name of what was just opened is known.
		assertEquals(List.of("ShaderEditor"), Crumb.names(Crumb.path(
				Level.folder("a1", ""), "ShaderEditor", "")));
	}

	@Test
	public void aSingleFileIsTheRootOfItsLevel() {
		Level file = Level.root("f9");
		assertEquals(List.of(
						new Crumb("Folders", Level.TOP),
						new Crumb("dunes.frag", file)),
				Crumb.path(file, "Folders", "dunes.frag"));
	}

	@Test
	public void aLevelReadBackFromItsNameHasTheSameParts() {
		Level shown = Level.root("library").enter("Aurora").enter("passes");
		assertEquals(Crumb.path(shown, "Folders", "Shaders"),
				Crumb.path(Level.of(shown.name()), "Folders", "Shaders"));
	}
}
