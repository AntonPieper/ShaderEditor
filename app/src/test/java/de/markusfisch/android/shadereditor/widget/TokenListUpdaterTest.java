package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Tokens;

/** The old editor's colours, which its main thread waits for. */
public class TokenListUpdaterTest {
	private static final String TEXT = "Light l;\nstruct Light { float x; };";

	@Test
	public void theMainThreadDoesNotWaitForTheTree() throws Exception {
		List<ShaderEditor.Analysis> delivered = new ArrayList<>();
		ShaderEditor.TokenListUpdater updater =
				new ShaderEditor.TokenListUpdater((revision, analysis, text) -> {
					synchronized (delivered) {
						delivered.add(analysis);
					}
				});
		// Coloured first without the names of the tree, then named.
		assertEquals(Style.IDENTIFIER,
				styleAt(updater.ensureUpdated(TEXT, 1).tokens(), 0));
		assertEquals(Style.TYPE, styleAt(namedSince(updater, 1).tokens(), 0));
		assertEquals(Style.TYPE,
				styleAt(updater.ensureUpdated(TEXT, 1).tokens(), 0));

		// With unchanged names, nothing is coloured twice.
		String edited = TEXT + "\nLight m;";
		assertEquals(Style.TYPE,
				styleAt(updater.ensureUpdated(edited, 2).tokens(), 0));
		updater.ensureUpdated(edited + " ", 3);
		updater.shutdown();
		assertEquals(4, delivered.size());
	}

	private static ShaderEditor.Analysis namedSince(
			ShaderEditor.TokenListUpdater updater, int revision)
			throws InterruptedException {
		ShaderEditor.Analysis first = updater.getCompleted(revision);
		for (int i = 0; i < 5000 && updater.getCompleted(revision) == first;
				++i) {
			Thread.sleep(1);
		}
		return updater.getCompleted(revision);
	}

	private static Style styleAt(Tokens tokens, int offset) {
		for (int i = 0; i < tokens.size(); ++i) {
			if (tokens.start(i) == offset) {
				return tokens.style(i);
			}
		}
		throw new AssertionError("no token at " + offset);
	}
}
