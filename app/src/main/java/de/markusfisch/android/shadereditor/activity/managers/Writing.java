package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.DocWriter;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * A description or a README while it is written: the Markdown of it, and
 * its way into the file. The file gets it as one step of its Undo, also
 * when that is done again and again as the app is left. It never takes
 * the place of what somebody else wrote there meanwhile.
 * <p>
 * It holds no screen, so it lasts over a turn.
 */
public final class Writing {
	final Object id;
	final OpenProject project;
	final ProjectPath path;
	final String title;
	final Document markdown;
	// Whether the file is the README, all of it the Markdown.
	private final boolean whole;
	// The README as it was opened, to know what was written into it since.
	private final String opened;
	// The comment as it stands in the file, null for none yet; for the README
	// null once the Markdown is only a part added to it. And the Markdown as
	// it was last put there.
	@Nullable
	private String standing;
	private String written;
	// The two as they were before the step this wrote last.
	@Nullable
	private String standingBefore;
	private String writtenBefore;
	// Which of the file's descriptions, where two are alike.
	private final int index;
	// Lets the file leave memory again.
	private final Runnable release;
	// The file's state once this wrote it, or -1.
	private int state = -1;

	private Writing(Object id, OpenProject project, ProjectPath path,
			String title, boolean whole, @Nullable String found, int index,
			String markdown, int caret) {
		this.id = id;
		this.project = project;
		this.path = path;
		this.title = title;
		this.whole = whole;
		this.index = index;
		standing = found;
		opened = whole ? markdown : "";
		written = markdown;
		release = project.keep(path);
		this.markdown = new Document(Text.of(markdown));
		int at = Math.max(0, Math.min(caret, this.markdown.text().length()));
		this.markdown.select(at, at);
	}

	/**
	 * A description of the shader at path: the comment at index, with the
	 * caret where its character at offset is, or at its end for -1; for an
	 * index of -1 a new one.
	 */
	static Writing comment(Object id, OpenProject project, ProjectPath path,
			String title, String text, int index, int offset) {
		if (index < 0) {
			return new Writing(id, project, path, title, false, null, 0, "",
					0);
		}
		int[] range = ranges(text).get(index);
		String markdown = DocWriter.read(text, range[0], range[1]);
		int caret = markdown.length();
		if (offset >= 0) {
			int at = Math.min(range[1], range[0] + offset);
			// What is read of its start ends at the character tapped, or
			// before it where that is white and would not be read.
			int in = at < range[1] && text.charAt(at) > ' ' ? 1 : 0;
			caret = DocWriter.read(text.substring(0, at + in), range[0],
					at + in).length() - in;
		}
		return new Writing(id, project, path, title, false,
				text.substring(range[0], range[1]), index, markdown, caret);
	}

	/** The README at path, with the caret at offset. */
	static Writing readme(Object id, OpenProject project, ProjectPath path,
			String title, String text, int offset) {
		return new Writing(id, project, path, title, true, text, 0, text,
				offset < 0 ? text.length() : offset);
	}

	/** Nothing more will be kept. */
	void end() {
		release.run();
	}

	/** What keeping what is written did. */
	enum Kept {
		/** Nothing to do. */
		NOTHING,
		WRITTEN,
		/** Added, as what stood there was changed meanwhile. */
		BESIDE
	}

	/** Put what is written into the file, which is loaded. */
	@NonNull
	Kept keep() {
		Document file = project.document(path);
		String now = markdown.text().toString();
		if (file == null || now.equals(written)) {
			return Kept.NOTHING;
		}
		// The step made before goes, so that there is one.
		boolean undone = false;
		if (file.state() == state && file.canUndo()) {
			file.undo();
			standing = standingBefore;
			written = writtenBefore;
			undone = true;
		}
		state = -1;
		if (now.equals(written)) {
			return Kept.WRITTEN;
		}
		String text = file.text().toString();
		Kept kept = Kept.WRITTEN;
		DocWriter.Edit edit;
		if (whole) {
			edit = standing != null ? merged(written, text, now)
					: added(text, now);
			if (edit == null) {
				edit = new DocWriter.Edit(text.length(), text.length(),
						(text.endsWith("\n") ? "\n" : "\n\n") + now);
				kept = Kept.BESIDE;
			}
		} else {
			int[] range = standing != null ? find(text) : null;
			if (range != null) {
				edit = DocWriter.write(text, range[0], range[1], now);
			} else {
				edit = DocWriter.create(text, now);
				kept = standing != null && edit != null ? Kept.BESIDE : kept;
			}
		}
		standingBefore = standing;
		writtenBefore = written;
		written = now;
		if (edit == null) {
			// What was taken back is still to be saved.
			return undone ? Kept.WRITTEN : Kept.NOTHING;
		}
		file.replace(edit.from(), edit.to(), Text.of(edit.text()));
		state = file.state();
		// A README added to is no longer the Markdown here.
		standing = !whole ? standingAt(file.text().toString(), edit)
				: kept == Kept.BESIDE ? null : standing;
		return kept;
	}

	/** The state of the file this left, or -1. */
	int state() {
		return state;
	}

	static List<int[]> ranges(String text) {
		return GlslKnowledge.descriptions(ShaderTree.read(text), text);
	}

	// Where what stands is, the one at its place first.
	@Nullable
	private int[] find(String text) {
		List<int[]> ranges = ranges(text);
		int[] found = null;
		for (int i = 0; i < ranges.size(); ++i) {
			int[] range = ranges.get(i);
			if ((found == null || i <= index) && text.substring(range[0],
					range[1]).equals(standing)) {
				found = range;
			}
		}
		return found;
	}

	// The comment that edit left, or null where it took it away.
	@Nullable
	private static String standingAt(String text, DocWriter.Edit edit) {
		for (int[] range : ranges(text)) {
			if (range[0] >= edit.from() &&
					range[0] < edit.from() + edit.text().length()) {
				return text.substring(range[0], range[1]);
			}
		}
		return null;
	}

	// What makes the change from base to now in text, which somebody else may
	// have changed elsewhere; null where both changed the same place.
	@Nullable
	private DocWriter.Edit merged(String base, String text, String now) {
		DocWriter.Edit ours = difference(base, now);
		if (text.equals(base)) {
			return ours;
		}
		DocWriter.Edit theirs = difference(base, text);
		// A change at what was written here may have taken that back, as an
		// older copy of the file does: it is then not merged.
		if (!base.equals(opened)) {
			DocWriter.Edit written = difference(opened, base);
			if (theirs.to() >= written.from() && theirs.from() <=
					written.from() + written.text().length()) {
				return null;
			}
		}
		if (ours.to() < theirs.from()) {
			return ours;
		}
		int moved = text.length() - base.length();
		return ours.from() > theirs.to()
				? new DocWriter.Edit(ours.from() + moved, ours.to() + moved,
						ours.text())
				: null;
	}

	// The change within the copy added before; null where that is gone.
	@Nullable
	private DocWriter.Edit added(String text, String now) {
		// The same letters within their words are not it.
		int at = text.lastIndexOf(written);
		while (at > 0 && !(text.startsWith("\n\n", at - 2) &&
				(at + written.length() == text.length() ||
						text.charAt(at + written.length()) == '\n'))) {
			at = text.lastIndexOf(written, at - 1);
		}
		if (at < 0) {
			return null;
		}
		DocWriter.Edit ours = difference(written, now);
		return new DocWriter.Edit(at + ours.from(), at + ours.to(),
				ours.text());
	}

	// What turns a into b, without what both start and end with.
	private static DocWriter.Edit difference(String a, String b) {
		int most = Math.min(a.length(), b.length());
		int from = 0;
		while (from < most && a.charAt(from) == b.charAt(from)) {
			++from;
		}
		int same = 0;
		while (same < most - from && a.charAt(a.length() - 1 - same) ==
				b.charAt(b.length() - 1 - same)) {
			++same;
		}
		// Not between the halves of a character.
		from -= from > 0 && Character.isHighSurrogate(a.charAt(from - 1))
				? 1 : 0;
		same -= same > 0 && Character.isLowSurrogate(
				a.charAt(a.length() - same)) ? 1 : 0;
		return new DocWriter.Edit(from, a.length() - same,
				b.substring(from, b.length() - same));
	}
}
