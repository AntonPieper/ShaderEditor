package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.project.ProjectPath;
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
 * @param cut      whether there are more or longer ones
 * @param readme   the name of the README beside main.frag, or null
 */
public record Description(String line, boolean more, List<String> comments,
		boolean cut, String readme) {
	// The most of a paragraph that can show in three lines.
	private static final int MOST = 500;
	// Some file, so that a link to one is told as one.
	private static final ProjectPath BESIDE = ProjectPath.of("a/b/c.frag");
	// How much of a comment the line is looked for in.
	private static final int LOOKED = 4096;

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
		List<String> kept = new ArrayList<>();
		int room = MarkdownRender.HEAD;
		boolean cut = false;
		for (String comment : comments) {
			cut = comment.length() > room;
			if (room > 0) {
				kept.add(cut ? head(comment, room) : comment);
			}
			room -= comment.length();
			if (cut) {
				break;
			}
		}
		comments = kept;
		// Where the comments are but tags, what else there is says more.
		List<String> said = new ArrayList<>();
		for (String comment : comments) {
			if (!isTags(comment)) {
				said.add(comment);
			}
		}
		if (isSaid(own)) {
			// Tags alone are not more to read.
			return new Description(cut(own), !said.isEmpty(), comments,
					cut, null);
		}
		boolean nothingElse = !isSaid(listed) &&
				(text == null || Readme.intro(text) == null);
		if (!comments.isEmpty() && (!said.isEmpty() || nothingElse)) {
			return ofComments(said.isEmpty() ? comments : said, cut, readme,
					comments);
		}
		String intro = text != null ? Readme.intro(text) : null;
		if (intro != null) {
			// What is as long as an intro gets was cut there.
			boolean longer = intro.length() >= MOST;
			return new Description(longer ? cutShort(intro) : intro,
					longer || hasBesides(text, intro), comments, cut, readme);
		}
		return isSaid(listed)
				? new Description(cut(listed), false, comments, cut, null)
				: null;
	}

	// The start of text, to the end of a line where there is one.
	private static String head(String text, int most) {
		int end = text.lastIndexOf('\n', most);
		end = end > 0 ? end : Character.isHighSurrogate(text.charAt(most - 1))
				? most - 1 : most;
		return text.substring(0, end);
	}

	private static boolean isSaid(String line) {
		return line != null && !line.trim().isEmpty();
	}

	// A line that was cut where it is, to end after a word.
	private static String cutShort(String line) {
		int space = line.lastIndexOf(' ');
		int end = space > line.length() - 20 ? space : line.length();
		end -= Character.isHighSurrogate(line.charAt(end - 1)) ? 1 : 0;
		return line.substring(0, end) + "\u2026";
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
			boolean cut, String readme, List<String> all) {
		String first = comments.get(0);
		boolean longer = first.length() > LOOKED;
		List<MarkdownRender.Block> blocks = DocComment.blocks(
				longer ? head(first, LOOKED) : first, BESIDE);
		int lead = lead(blocks);
		String line = lead < 0
				? ""
				: Readme.words(blocks.get(lead).text());
		boolean more = readme != null || all.size() > 1 || lead < 0 ||
				longer || cut || line.length() > MOST ||
				// The line is plain: its link is followed in the sheet.
				lead >= 0 && hasLink(blocks.get(lead));
		for (int i = 0; !more && i < blocks.size(); ++i) {
			more = i != lead && blocks.get(i).kind() !=
					MarkdownRender.Kind.HEADING;
		}
		return new Description(cut(line), more, all, cut, readme);
	}

	// Whether there is nothing in the comment but lines of #words.
	private static boolean isTags(String comment) {
		List<MarkdownRender.Block> blocks = DocComment.blocks(comment.length()
				> LOOKED ? head(comment, LOOKED) : comment, BESIDE);
		for (MarkdownRender.Block block : blocks) {
			String words = Readme.words(block.text());
			if (!words.isEmpty() && !Tags.isLine(words)) {
				return false;
			}
		}
		return !blocks.isEmpty();
	}

	private static boolean hasLink(MarkdownRender.Block block) {
		for (MarkdownRender.Mark mark : block.text().marks()) {
			if (mark.style() == MarkdownRender.Style.LINK) {
				return true;
			}
		}
		return false;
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
			if (kind == MarkdownRender.Kind.PARAGRAPH &&
					!Tags.isLine(Readme.words(block.text()))) {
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
		if (Readme.hasPictureBelow(text)) {
			return true;
		}
		boolean taken = false;
		for (MarkdownRender.Block block :
				MarkdownRender.blocks(Readme.clean(text), null)) {
			if (!taken && block.kind() == MarkdownRender.Kind.PARAGRAPH &&
					Readme.words(block.text()).isEmpty()) {
				// What a badge in a link leaves.
				continue;
			} else if (!taken &&
					block.kind() == MarkdownRender.Kind.PARAGRAPH &&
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
