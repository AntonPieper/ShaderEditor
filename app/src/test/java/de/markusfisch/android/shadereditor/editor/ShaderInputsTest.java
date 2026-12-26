package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class ShaderInputsTest {
	private static final ProjectPath MAIN = path("main.frag");

	private final Map<ProjectPath, String> stored = new HashMap<>();
	private final Map<ProjectPath, String> unsaved = new HashMap<>();
	private final List<ProjectPath> read = new ArrayList<>();
	private final ShaderInputs inputs = new ShaderInputs(path -> {
		read.add(path);
		String text = stored.get(path);
		return text != null
				? new ProjectFiles.Content(
						text.getBytes(StandardCharsets.UTF_8), "1")
				: null;
	}, unsaved);

	// Pictures have their sheet, and what cannot be an input is no choice.
	@Test
	public void theShadersWithTheEditedOneInTheOrderListed() {
		List<OpenProject.Item> items = new ArrayList<>();
		items.add(new OpenProject.Item(path("old.frag"), true, 0, 0));
		for (String name : new String[]{"z.frag", "main.frag", "a.FRAG",
				"noise.glsl", "noise.png", "README.md",
				"shader-project.json", "blur.wgsl", "LICENSE", "b.fsh",
				"c.fs", "sub/main.frag"}) {
			items.add(new OpenProject.Item(path(name), false, 0, 0));
		}
		assertEquals(List.of(path("z.frag"), path("main.frag"),
				path("a.FRAG"), path("b.fsh"), path("c.fs"),
				path("sub/main.frag")),
				ShaderInputs.among(items));
	}

	// Pictures are told by their names, as the drawer tells them, in the
	// order the walk gives them: the nearest first.
	@Test
	public void thePicturesInTheOrderListed() {
		List<OpenProject.Item> items = new ArrayList<>();
		items.add(new OpenProject.Item(path("art.png"), true, 0, 0));
		for (String name : new String[]{"photo.png", "Shot.JPG", "a.jpeg",
				"main.frag", "notes.txt", "sub/deep.png", "anim.gif"}) {
			items.add(new OpenProject.Item(path(name), false, 0, 0));
		}
		assertEquals(List.of(path("photo.png"), path("Shot.JPG"),
				path("a.jpeg"), path("sub/deep.png")),
				ShaderInputs.picturesAmong(items));
	}

	@Test
	public void theFolderOfAFile() {
		assertNull(ShaderInputs.folder(MAIN));
		assertEquals(path("a/b"), ShaderInputs.folder(path("a/b/c.frag")));
	}

	@Test
	public void aFileReadsWhatItsIncludesBring() {
		stored.put(path("shader-project.json"), "{}");
		stored.put(path("a.frag"), "#include <pen/pen.glsl>\n");
		stored.put(path("lib/pen/pen.glsl"), "#include \"more.glsl\"\n");
		stored.put(path("lib/pen/more.glsl"), "#include \"pen.glsl\"\n" +
				input("../../b.frag"));
		stored.put(path("b.frag"), "void main() {}");
		assertTrue(inputs.reads(path("a.frag"), path("b.frag")));
		assertFalse(inputs.reads(path("a.frag"), MAIN));
	}

	@Test
	public void aFileReadsItDirectlyOrThroughOthers() {
		stored.put(path("near.frag"), input("main.frag"));
		stored.put(path("sub/far.frag"), input("../near.frag"));
		stored.put(path("alone.frag"), "void main() {}");
		assertTrue(inputs.reads(path("near.frag"), MAIN));
		assertTrue(inputs.reads(path("sub/far.frag"), MAIN));
		assertFalse(inputs.reads(path("alone.frag"), MAIN));
		assertFalse(inputs.reads(path("gone.frag"), MAIN));
	}

	// The last frame is there before this one is drawn: no circle.
	@Test
	public void theLastFrameIsNoCircle() {
		stored.put(path("echo.frag"), 
				"#pragma se input \"main.frag\" frame=previous\n" +
						"uniform sampler2D s;");
		assertFalse(inputs.reads(path("echo.frag"), MAIN));
		stored.put(path("both.frag"), input("main.frag") + "\n" +
				stored.get(path("echo.frag")));
		assertTrue(inputs.reads(path("both.frag"), MAIN));
	}

	// The pass that says its tiles is drawn before it, as an input is.
	@Test
	public void theTilesOfAPassAreReadToo() {
		stored.put(path("life.frag"), "#pragma se pass size=8x8 " +
				"where=\"main.frag\"\nvoid main() {}");
		assertTrue(inputs.reads(path("life.frag"), MAIN));
	}

	// X.vert and X.frag are one pass: what one of them reads, both do.
	@Test
	public void aVertexShaderIsItsPass() {
		ProjectPath vertex = path("sub/dots.vert");
		ProjectPath pass = path("sub/dots.frag");
		stored.put(pass, "void main() {}");
		assertTrue(inputs.reads(pass, vertex));
		assertTrue(inputs.reads(vertex, pass));
		// Read by what the pass reads, and by a vertex shader.
		stored.put(path("ink.frag"), "void main() {}");
		stored.put(path("ink.vert"), input("sub/dots.frag"));
		assertTrue(inputs.reads(path("ink.frag"), vertex));
		assertTrue(inputs.reads(path("ink.frag"), pass));
		// Of another folder or stem it is another pass.
		stored.put(path("dots.frag"), "void main() {}");
		assertFalse(inputs.reads(path("dots.frag"), vertex));
	}

	// Files that read each other, without the edited one, end it.
	@Test
	public void aCircleOfOthersEnds() {
		stored.put(path("a.frag"), input("b.frag"));
		stored.put(path("b.frag"), input("a.frag"));
		assertFalse(inputs.reads(path("a.frag"), MAIN));
	}

	@Test
	public void whatIsTypedCountsBeforeWhatIsStored() {
		stored.put(path("a.frag"), input("main.frag"));
		unsaved.put(path("a.frag"), "void main() {}");
		assertFalse(inputs.reads(path("a.frag"), MAIN));
	}

	// Once each, however many rows ask; a picture is not read for text.
	@Test
	public void eachShaderIsReadOnce() {
		stored.put(path("a.frag"), input("big.png") + "\n" +
				input("b.frag"));
		stored.put(path("b.frag"), "void main() {}");
		inputs.reads(path("a.frag"), MAIN);
		inputs.reads(path("a.frag"), MAIN);
		inputs.reads(path("b.frag"), MAIN);
		// A vertex shader may be beside each.
		assertEquals(List.of(path("a.frag"), path("a.vert"), path("b.frag"),
				path("b.vert")), read);
	}

	private static String input(String path) {
		return "#pragma se input \"" + path + "\"\nuniform sampler2D s;";
	}

	@Test
	public void aFileThereIsNoRoomForIsNotKnownToReadNothing() {
		stored.put(path("near.frag"), input("main.frag"));
		RoomKept.none(() -> assertNull(
				inputs.reads(path("near.frag"), MAIN)));
		// It is asked again.
		assertTrue(inputs.reads(path("near.frag"), MAIN));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
