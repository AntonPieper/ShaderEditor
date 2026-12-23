package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// A document to look at the text another one edits.
public class DocumentReadOnlyTest {
	private static final Text CODE = Text.of("float a;\n\tfloat b;\n}");

	private final Document edited = new Document(CODE);
	private final Document looked = Document.readOnly(CODE);

	@Test
	public void eachHasASelectionOfItsOwn() {
		edited.select(3, 5);
		looked.select(9, 9);
		assertEquals(new Document.Selection(3, 5), edited.selection());
		assertEquals(new Document.Selection(9, 9), looked.selection());
	}

	// The look keeps what it showed.
	@Test
	public void anEditOfTheOneLeavesTheOther() {
		looked.select(2, 4);
		edited.replace(0, 5, Text.of("vec2"));
		assertSame(CODE, looked.text());
		assertEquals(new Document.Selection(2, 4), looked.selection());
		assertTrue(edited.canUndo());
		assertFalse(looked.canUndo());
		edited.undo();
		assertEquals(CODE.toString(), edited.text().toString());
	}

	@Test
	public void itRefusesEveryEdit() {
		looked.select(0, 3);
		assertFalse(looked.replace(0, 1, Text.EMPTY));
		assertFalse(looked.type(0, 1, Text.of("x")));
		assertFalse(looked.replace(0, 1, Text.of("f")));
		assertUnchanged();
	}

	@Test
	public void itTakesNoHistory() {
		edited.replace(0, 5, Text.of("vec2"));
		assertFalse(Document.readOnly(edited.text())
				.restore(edited.history()));
	}

	// Of every command of the keys, with every kind of selection.
	@Test
	public void noCommandEditsIt() {
		EditCommands commands = new EditCommands(looked);
		commands.setIndentation(GlslSyntax.INSTANCE.indentation());
		KeyCommands keys = new KeyCommands(looked, commands,
				new KeyCommands.Clipboard() {
					@Override
					public Text read() {
						return Text.of("a longer text than the code there is");
					}

					@Override
					public boolean set(Text text, int start, int end) {
						return true;
					}
				});
		int end = CODE.length();
		for (KeyCommands.Command command : KeyCommands.Command.values()) {
			for (int[] at : new int[][]{{0, 0}, {end, end}, {2, 5},
					{0, end}, {end, 0}}) {
				looked.select(at[0], at[1]);
				keys.run(command, false, 1);
				assertUnchanged();
			}
		}
	}

	private void assertUnchanged() {
		assertSame(CODE, looked.text());
		assertEquals(0, looked.revision());
		assertFalse(looked.isModified());
		assertFalse(looked.canUndo());
	}
}
