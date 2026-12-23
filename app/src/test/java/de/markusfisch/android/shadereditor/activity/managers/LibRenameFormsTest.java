package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

// Renames with both forms of a line to one file, of lib/ and of a project.
public class LibRenameFormsTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String BOTH = "#include <n/x.glsl>\n" +
			"#include \"lib/n/x.glsl\"\n#include <n/y.glsl>\n" + END;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;
	private List<HostDirectives.Reference> named;

	private void open(String prefix) throws IOException {
		disk = new ProjectOnDisk(temp.newFolder(), prefix + "main.frag", BOTH,
				prefix + "lib/n/x.glsl", "#include <n/y.glsl>\n",
				prefix + "lib/n/y.glsl", "float y;\n",
				prefix + "sub/main.frag", BOTH,
				prefix + "sub/lib/n/x.glsl", "float z;\n");
		project = disk.project;
		disk.build(path(prefix + "main.frag"));
	}

	private void rename(String at, String target) {
		ProjectPath from = path(at);
		ProjectPath to = path(target);
		named = disk.lines(from);
		rename = new RenameReferences.Rename("key", project, from, to);
		RenameReferences.load(project, named, rename, () ->
				project.rename(from, to, moved ->
						RenameReferences.change(project, named, from, to,
								rename, () -> {
								})));
		disk.settle();
	}

	private String text(String path) throws IOException {
		return project.document(path(path)) != null
				? project.document(path(path)).text().toString()
				: disk.stored(path);
	}

	@Test
	public void bothFormsUnsavedTextNestedProjectAndUndo()
			throws IOException {
		open("");
		project.load(path("main.frag"), ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		project.document(path("main.frag")).replace(0, 0,
				Text.of("// unsaved\n"));
		disk.settle();
		rename("lib/n/x.glsl", "lib/n/w.glsl");
		assertEquals("// unsaved\n" + BOTH.replace("x.glsl", "w.glsl"),
				text("main.frag"));
		assertEquals(BOTH, text("sub/main.frag"));
		undo();
		assertEquals("// unsaved\n" + BOTH, text("main.frag"));
		assertEquals(BOTH, disk.stored("main.frag"));
	}

	@Test
	public void renamingLibItselfAndUndo() throws IOException {
		open("");
		rename("lib", "bib");
		assertEquals("#include \"bib/n/x.glsl\"\n#include \"bib/n/x.glsl\"\n" +
				"#include \"bib/n/y.glsl\"\n" + END, text("main.frag"));
		assertEquals("#include \"y.glsl\"\n", text("bib/n/x.glsl"));
		undo();
		assertEquals(BOTH, text("main.frag"));
		assertEquals("#include <n/y.glsl>\n", text("lib/n/x.glsl"));
	}

	// "Also change lines 1, 3 of main.frag" where none changes.
	@Test
	public void renamingAProjectNamesNoLineThatStays() throws IOException {
		open("Rain/");
		rename("Rain", "Snow");
		assertEquals(BOTH, text("Snow/main.frag"));
		List<String> told = new ArrayList<>();
		for (HostDirectives.Reference line : named) {
			told.add(line.file() + ":" + line.line());
		}
		assertEquals(List.of(), told);
	}

	private void undo() {
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
