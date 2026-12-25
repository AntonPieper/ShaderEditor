package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * What a tool of a Markdown text does in a doc comment. It works on a copy:
 * all of it is done, or nothing where no whole comment would be left.
 *
 * @param changes what to change in the comment, in this order
 */
public record DocTool(List<Document.Change> changes,
		Document.Selection selection) {
	/** The words of lines as Markdown, with the selection it has there. */
	public static Document prose(DocEdit lines, Document.Selection selection) {
		DocEdit.Prose prose = lines.prose();
		Document words = new Document(Text.of(prose.text()));
		words.select(prose.of(selection.anchor()), prose.of(selection.head()));
		return words;
	}

	/** Whether tool can do something at selection in lines. */
	public static boolean isUsable(MarkdownTool tool, DocEdit lines,
			Document.Selection selection) {
		int from = selection.start();
		int to = selection.end();
		return lines.isWhole() && lines.isWords(from, to) &&
				(tool != MarkdownTool.HEADING || lines.takesHeading(from)) &&
				(tool != MarkdownTool.LIST || lines.takesItems(from, to));
	}

	/** Use tool at selection in comment; null for no change. */
	public static DocTool of(MarkdownTool tool, String comment,
			Document.Selection selection) {
		DocEdit lines = new DocEdit(comment);
		if (!isUsable(tool, lines, selection)) {
			return null;
		}
		Document copy = new Document(Text.of(comment));
		copy.select(selection.anchor(), selection.head());
		List<Document.Change> changes = recorded(copy);
		ready(tool, lines, copy);
		apply(tool, copy);
		return changes.isEmpty() ||
				!new DocEdit(copy.text().toString()).isWhole() ? null
				: new DocTool(changes, copy.selection());
	}

	private static List<Document.Change> recorded(Document document) {
		List<Document.Change> changes = new ArrayList<>();
		document.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				changes.add(change);
			}
		});
		return changes;
	}

	// Changes the lines so that they mean the same without the marks that
	// tool takes off, or have room for those it puts.
	private static void ready(MarkdownTool tool, DocEdit lines,
			Document copy) {
		Document.Selection selection = copy.selection();
		int from = selection.start();
		int to = selection.end();
		DocEdit.Edit room = selection.isEmpty() ? lines.room(from) : null;
		List<DocEdit.Edit> edits = List.of();
		if (room != null) {
			edits = List.of(room);
		} else if (tool == MarkdownTool.HEADING) {
			edits = tool.isOn(prose(lines, selection))
					? lines.parted(from, from) : lines.inOneLine(from);
		} else if (tool == MarkdownTool.LIST && lines.isItems(from, to)) {
			edits = lines.parted(from, to);
		} else if (selection.isEmpty() && tool != MarkdownTool.LIST) {
			// Before the mark of a line, which the page hides, it would take
			// that apart.
			int words = lines.wordsAt(from);
			from = Math.max(from, words + MarkdownTool.marksLength(
					copy.text().substring(words, lines.endAt(from))));
			copy.select(from, from);
			return;
		}
		int anchor = selection.anchor();
		int head = selection.head();
		for (DocEdit.Edit edit : edits) {
			copy.replace(edit.from(), edit.to(), Text.of(edit.text()));
			anchor = moved(anchor, edit);
			head = moved(head, edit);
		}
		copy.select(anchor, head);
	}

	private static int moved(int at, DocEdit.Edit edit) {
		return at < edit.from() ? at
				: at < edit.to() ? edit.from()
				: at == edit.to() ? edit.caret()
				: at + edit.text().length() - edit.to() + edit.from();
	}

	// Does in the comment what tool does in its Markdown.
	private static void apply(MarkdownTool tool, Document copy) {
		DocEdit lines = new DocEdit(copy.text().toString());
		Document words = prose(lines, copy.selection());
		List<Document.Change> changes = recorded(words);
		tool.apply(words);
		int[] at = lines.prose().at();
		for (Document.Change change : changes) {
			int first = change.start();
			int removed = change.removed().length();
			int added = change.inserted().length();
			int from = at[first];
			int to = removed > 0 ? at[first + removed - 1] + 1 : from;
			String s = copy.text().toString();
			String put = change.inserted().toString();
			// A star beside the marks of the block would be one of them.
			int lead = put.startsWith("*") && from > 0 &&
					s.charAt(from - 1) == '*' &&
					new DocEdit(s).wordsAt(from) == from ? 1 : 0;
			// The blank behind a mark would be the one before the end.
			int trail = put.endsWith("*") && ends(s, to) ||
					put.endsWith(" ") && ends(s, to) && s.charAt(to) == '*'
					? 1 : 0;
			copy.replace(from, to, Text.of((lead > 0 ? " " : "") + put +
					(trail > 0 ? " " : "")));
			int[] now = new int[at.length + added - removed];
			for (int i = 0; i < now.length; ++i) {
				now[i] = i < first ? at[i] : i < first + added
						? from + lead + i - first
						: at[i - added + removed] + lead + added + trail -
								(to - from);
			}
			if (trail > 0) {
				now[first + added] = from + lead + added;
			}
			at = now;
		}
		Document.Selection now = words.selection();
		copy.select(at[now.anchor()], at[now.head()]);
	}

	// Whether a star before at would end a block.
	private static boolean ends(String s, int at) {
		while (at < s.length() && s.charAt(at) == '*') {
			++at;
		}
		return at < s.length() && s.charAt(at) == '/';
	}
}
