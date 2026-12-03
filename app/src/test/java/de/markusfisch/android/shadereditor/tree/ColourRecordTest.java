package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexerBefore;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Every character's colour on the recorded cases before the tree's lexer
 * coloured them (LexerBefore line by line, with the struct names of
 * GlslKnowledge) against now (GlslSyntax line by line, with the names
 * of the tree), as the new editor paints them, by class of difference:
 * what a character was painted as, and is now. White space is not
 * compared. The classes are judged in the pull request that made them;
 * any other difference fails until it is judged and the record,
 * colours.txt, is replaced by build/colours.txt, which every run writes.
 */
public class ColourRecordTest {
	private static final String RECORD = "src/test/resources/tree/colours.txt";
	private static final int SAMPLES = 8;

	@Test
	public void differencesAreThoseRecorded() throws IOException {
		Map<String, String> texts = new TreeMap<>();
		for (MeaningOracle.Case c : MeaningOracle.cases()) {
			texts.put(c.name(), c.text());
		}
		String now = report(texts);
		Files.writeString(new File("build/colours.txt").toPath(), now,
				StandardCharsets.UTF_8);
		assertEquals(Files.readString(new File(RECORD).toPath(),
				StandardCharsets.UTF_8), now);
	}

	/**
	 * Prints the report of the texts of the files listed in args[0], read
	 * with FRAGMENT defined.
	 */
	public static void main(String[] args) throws IOException {
		Map<String, String> texts = new TreeMap<>();
		for (String path : Files.readAllLines(new File(args[0]).toPath())) {
			if (!path.isBlank()) {
				texts.put(path, MainOracle.read(new File(path), "FRAGMENT"));
			}
		}
		System.out.print(report(texts));
	}

	static String report(Map<String, String> texts) {
		// Per class: characters, runs, texts, and samples.
		Map<String, int[]> counts = new TreeMap<>();
		Map<String, Set<String>> samples = new HashMap<>();
		int differing = 0;
		for (Map.Entry<String, String> entry : texts.entrySet()) {
			Text text = Text.of(entry.getValue());
			Style[] before = colours(text, true);
			Style[] now = colours(text, false);
			String s = text.toString();
			Set<String> classes = new HashSet<>();
			for (int i = 0; i < s.length(); ) {
				if (before[i] == now[i] ||
						Character.isWhitespace(s.charAt(i))) {
					++i;
					continue;
				}
				String key = before[i] + " -> " + now[i];
				int j = i;
				while (j < s.length() && before[j] == before[i] &&
						now[j] == now[i]) {
					++j;
				}
				int[] c = counts.computeIfAbsent(key, k -> new int[3]);
				c[0] += j - i;
				++c[1];
				if (classes.add(key)) {
					++c[2];
				}
				samples.computeIfAbsent(key, k -> new TreeSet<>()).add(
						entry.getKey().replaceAll(".*/", "") + ": " +
								s.substring(i, Math.min(j, i + 30))
										.replace("\n", "\\n"));
				i = j;
			}
			differing += classes.isEmpty() ? 0 : 1;
		}
		StringBuilder sb = new StringBuilder();
		sb.append(String.format(Locale.ROOT,
				"%d texts, %d differ: before -> now, characters, runs, texts%n",
				texts.size(), differing));
		for (Map.Entry<String, int[]> e : counts.entrySet()) {
			int[] c = e.getValue();
			sb.append(String.format(Locale.ROOT, "%s\t%d\t%d\t%d%n",
					e.getKey(), c[0], c[1], c[2]));
			int n = 0;
			for (String sample : samples.get(e.getKey())) {
				if (n++ < SAMPLES) {
					sb.append('\t').append(sample).append('\n');
				}
			}
		}
		return sb.toString();
	}

	// The colour of each character as the new editor paints it, before
	// the tree's lexer or now; null for none.
	private static Style[] colours(Text text, boolean before) {
		String s = text.toString();
		Style[] styles = new Style[s.length()];
		Set<String> types = new HashSet<>();
		Map<String, Style> names = new HashMap<>();
		if (before) {
			for (Knowledge.Symbol symbol : GlslKnowledge.of(s).symbols()) {
				if (symbol.kind() == Knowledge.Kind.TYPE) {
					types.add(symbol.name());
				}
			}
		} else {
			names = GlslSyntax.INSTANCE.names(s, Syntax.Names.NONE).colours();
		}
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		for (int n = 0, lines = text.lineCount(); n < lines; ++n) {
			String line = text.line(n);
			state = before
					? LexerBefore.lexLine(line, n < lines - 1, state, tokens)
					: GlslSyntax.INSTANCE.lexLine(line, n < lines - 1, state,
							tokens);
			for (int t = 0; t < tokens.size(); ++t) {
				Style style = tokens.style(t);
				String word = line.substring(tokens.start(t), tokens.end(t));
				if (style == Style.IDENTIFIER) {
					style = before
							? types.contains(word) ? Style.TYPE : style
							: names.getOrDefault(word, style);
				}
				for (int i = tokens.start(t); i < tokens.end(t); ++i) {
					styles[text.lineStart(n) + i] = style;
				}
			}
		}
		return styles;
	}
}
