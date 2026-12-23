package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Update all files: one step in each, one Undo for all of them.
public class UpdateLinesTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final ProjectPath PASS = ProjectPath.of("pass.frag");
	private static final String OLD = "#pragma se target format=r8\n" +
			"void main() {}\n";
	private static final String NOW = OLD.replace("target", "output");

	private final Document main = new Document(Text.of(OLD));
	private final Document pass = new Document(Text.of(OLD));
	private final Map<ProjectPath, Document> documents = Map.of(MAIN, main,
			PASS, pass);
	private final UpdateLines.Update update = new UpdateLines.Update();
	private Document stuck;

	public UpdateLinesTest() {
		main.addListener(new Document.Listener() {
			@Override
			public void onUndoLinked(Document.Link link) {
				stuck = WordUses.takeBack(List.of(main, pass), link);
			}
		});
	}

	@Test
	public void oneUndoTakesAllFilesBackTheUnsavedOneToItsEdit() {
		pass.replace(0, 0, Text.of("// not saved\n"));
		assertNull(write(folder()));
		assertEquals(NOW, main.text().toString());
		assertEquals("// not saved\n" + NOW, pass.text().toString());

		main.undo();

		assertNull(stuck);
		assertEquals(OLD, main.text().toString());
		assertEquals("// not saved\n" + OLD, pass.text().toString());
	}

	@Test
	public void undoTakesNothingBackWhenAFileChangedSince() {
		assertNull(write(folder()));
		pass.replace(0, 0, Text.of("// mine\n"));

		main.undo();

		assertSame(pass, stuck);
		assertEquals(NOW, main.text().toString());
		assertEquals("// mine\n" + NOW, pass.text().toString());
	}

	@Test
	public void nothingIsWrittenWhenAFileChangedWhileItWasRead() {
		OpenProject.FolderTexts folder = folder();
		pass.replace(0, 0, Text.of("// mine\n"));

		assertEquals("pass.frag", write(folder));

		assertEquals(OLD, main.text().toString());
		assertFalse(main.canUndo());
	}

	// It is a step like any other there: nothing else has to go back.
	@Test
	public void aShaderWithoutAFolderIsTakenBackByItself() {
		OpenProject.FolderTexts one = new OpenProject.FolderTexts(
				Map.of(MAIN, main.text()), Map.of(), List.of(), null,
				file -> null);
		new UpdateLines(null, new FileFixes.Host() {
			@Override
			public FileLinks links() {
				return null;
			}

			@Override
			public Document document() {
				return main;
			}
		}, null).write(UpdateLines.find(one), one, documents::get);
		assertEquals(NOW, main.text().toString());

		main.undo();

		assertEquals(OLD, main.text().toString());
	}

	private OpenProject.FolderTexts folder() {
		Map<ProjectPath, Text> texts = new LinkedHashMap<>();
		texts.put(MAIN, main.text());
		texts.put(PASS, pass.text());
		return new OpenProject.FolderTexts(texts, Map.of(), List.of(), null,
				file -> texts.containsKey(file)
						? ProjectFiles.content(texts.get(file)) : null);
	}

	private String write(OpenProject.FolderTexts folder) {
		return UpdateLines.write(UpdateLines.find(folder), folder.texts(),
				documents::get, update);
	}
}
