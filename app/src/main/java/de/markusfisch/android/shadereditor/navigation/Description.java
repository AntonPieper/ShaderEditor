package de.markusfisch.android.shadereditor.navigation;

import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.syntax.DocComment;

/**
 * What a shader's page says of the open file: a short line and what there
 * is beyond it. A file's doc comments say it; a README beside main.frag
 * says it where the file has none, an example's translated line before
 * both, and the list of Community last.
 *
 * @param line     the short line, plain; empty where only more can be said
 * @param more     whether there is more than the line, however long it is
 * @param comments the file's free doc comments, as they stand
 * @param readme   the name of the README beside main.frag, or null
 */
public record Description(String line, boolean more, List<String> comments,
		String readme) {
	// The most of a paragraph that can show in three lines.
	private static final int MOST = 500;

	public Description {
		comments = List.copyOf(comments);
	}

	/**
	 * @param comments the free doc comments, first first
	 * @param readme   the name of the README beside main.frag, or null
	 * @param text     its text, or null
	 * @param own      an example's line in the reader's language, or null
	 * @param listed   the sentence of Community's list, or null
	 * @return null where nothing says anything of the file
	 */
	public static Description of(List<String> comments, String readme,
			String text, String own, String listed) {
		if (isSaid(own)) {
			return new Description(cut(own), !comments.isEmpty(), comments,
					null);
		}
		if (!comments.isEmpty()) {
			return ofComments(comments, readme);
		}
		String intro = text != null ? Readme.intro(text) : null;
		if (intro != null) {
			return new Description(intro, hasBesides(text, intro), comments,
					readme);
		}
		return isSaid(listed)
				? new Description(cut(listed), false, comments, null)
				: null;
	}

	private static boolean isSaid(String line) {
		return line != null && !line.trim().isEmpty();
	}

	private static String cut(String line) {
		if (line.length() <= MOST) {
			return line;
		}
		// After a word, if one ends near.
		int space = line.lastIndexOf(' ', MOST);
		int end = space > MOST - 20 ? space
				: MOST - (Character.isHighSurrogate(line.charAt(MOST - 1))
						? 1 : 0);
		return line.substring(0, end) + "\u2026";
	}

	// The first paragraph of the first comment, or what comes nearest to
	// one. Its title is not more than the line: the sheet shows it, and
	// nothing else says more.
	private static Description ofComments(List<String> comments,
			String readme) {
		List<MarkdownRender.Block> blocks = DocComment.blocks(comments.get(0));
		int lead = lead(blocks);
		String line = lead < 0
				? ""
				: Readme.words(blocks.get(lead).text());
		boolean more = readme != null || comments.size() > 1 || lead < 0 ||
				line.length() > MOST;
		for (int i = 0; !more && i < blocks.size(); ++i) {
			more = i != lead && blocks.get(i).kind() !=
					MarkdownRender.Kind.HEADING;
		}
		return new Description(cut(line), more, comments, readme);
	}

	// The first paragraph, else the first other words but code, else the
	// title.
	private static int lead(List<MarkdownRender.Block> blocks) {
		int words = -1;
		int title = -1;
		for (int i = 0; i < blocks.size(); ++i) {
			MarkdownRender.Block block = blocks.get(i);
			MarkdownRender.Kind kind = block.kind();
			if (Readme.words(block.text()).isEmpty() ||
					kind == MarkdownRender.Kind.CODE ||
					kind == MarkdownRender.Kind.PICTURE) {
				continue;
			}
			if (kind == MarkdownRender.Kind.PARAGRAPH) {
				return i;
			}
			if (kind == MarkdownRender.Kind.HEADING) {
				title = title < 0 ? i : title;
			} else {
				words = words < 0 ? i : words;
			}
		}
		return words < 0 ? title : words;
	}

	// Whether the README says more than a title and intro.
	private static boolean hasBesides(String text, String intro) {
		boolean taken = false;
		for (MarkdownRender.Block block :
				MarkdownRender.blocks(text, null)) {
			if (!taken && block.kind() == MarkdownRender.Kind.PARAGRAPH &&
					Readme.words(block.text()).startsWith(intro)) {
				taken = true;
			} else if (block.kind() != MarkdownRender.Kind.HEADING ||
					block.level() > 1) {
				return true;
			}
		}
		return false;
	}
}
