package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.HistogramDiff;
import org.eclipse.jgit.diff.Sequence;
import org.eclipse.jgit.diff.SequenceComparator;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The lines of a file before and after a change, all of them, the changed
 * ones marked. Without Android and Git; anything but the main thread.
 */
@RequiresApi(26)
final class FileDiff {
	/** Of each side; above it no lines are shown. */
	static final int LIMIT = 8 * 1024 * 1024;

	enum Kind { SAME, ADDED, REMOVED }

	/**
	 * @param number the line's number, from 1: in the file before for a
	 *               removed one, else in the file after
	 * @param text   without the line break
	 */
	record Line(Kind kind, int number, String text) {
	}

	/** Why there are no lines, or why lines that differ look alike. */
	enum Note {
		NONE, NOT_TEXT, TOO_LARGE, LINK, NOTHING, LINE_ENDS, LAST_BREAK
	}

	record Lines(@NonNull List<Line> lines, @NonNull Note note) {
		static Lines of(Note note) {
			return new Lines(List.of(), note);
		}

		/** The first line that is not as before, or 0. */
		int firstChanged() {
			for (int i = 0; i < lines.size(); ++i) {
				if (lines.get(i).kind() != Kind.SAME) {
					return i;
				}
			}
			return 0;
		}
	}

	private static final class Items extends Sequence {
		final List<String> items;

		Items(List<String> items) {
			this.items = items;
		}

		@Override
		public int size() {
			return items.size();
		}
	}

	private static final SequenceComparator<Items> EQUAL =
			new SequenceComparator<>() {
				@Override
				public boolean equals(Items a, int i, Items b, int j) {
					return a.items.get(i).equals(b.items.get(j));
				}

				@Override
				public int hash(Items of, int i) {
					return of.items.get(i).hashCode();
				}
			};

	private FileDiff() {
	}

	/**
	 * What differs between before and after; null is a file that is not
	 * there. Lines is null where stop says so.
	 */
	@Nullable
	static Lines of(@Nullable byte[] before, @Nullable byte[] after,
			BooleanSupplier stop) {
		String old = decode(before);
		String now = decode(after);
		if (old == null || now == null) {
			return Lines.of(Note.NOT_TEXT);
		}
		if (old.equals(now)) {
			return Lines.of(Note.NOTHING);
		}
		// With their breaks, so a change of a break alone is seen.
		List<String> from = split(old);
		List<String> to = split(now);
		if (stop.getAsBoolean()) {
			return null;
		}
		HistogramDiff diff = new HistogramDiff();
		// Without it, lines that all come many times are taken as one
		// block: Git's other way takes seconds over thousands of them.
		diff.setFallbackAlgorithm(null);
		EditList edits = diff.diff(EQUAL, new Items(from), new Items(to));
		if (stop.getAsBoolean()) {
			return null;
		}
		List<Line> lines = new ArrayList<>(to.size());
		int at = 0;
		for (Edit edit : edits) {
			for (; at < edit.getBeginB(); ++at) {
				lines.add(line(Kind.SAME, at, to.get(at)));
			}
			for (int i = edit.getBeginA(); i < edit.getEndA(); ++i) {
				lines.add(line(Kind.REMOVED, i, from.get(i)));
			}
			for (; at < edit.getEndB(); ++at) {
				lines.add(line(Kind.ADDED, at, to.get(at)));
			}
		}
		for (; at < to.size(); ++at) {
			lines.add(line(Kind.SAME, at, to.get(at)));
		}
		return new Lines(lines, note(old, now));
	}

	private static Note note(String old, String now) {
		String a = old.replace("\r\n", "\n");
		String b = now.replace("\r\n", "\n");
		if (a.equals(b)) {
			return Note.LINE_ENDS;
		}
		return a.equals(b + "\n") || b.equals(a + "\n")
				? Note.LAST_BREAK
				: Note.NONE;
	}

	private static Line line(Kind kind, int at, String text) {
		int end = text.length();
		if (end > 0 && text.charAt(end - 1) == '\n') {
			--end;
			if (end > 0 && text.charAt(end - 1) == '\r') {
				--end;
			}
		}
		return new Line(kind, at + 1, text.substring(0, end));
	}

	private static List<String> split(String text) {
		List<String> lines = new ArrayList<>();
		for (int start = 0; start < text.length(); ) {
			int end = text.indexOf('\n', start);
			end = end < 0 ? text.length() : end + 1;
			lines.add(text.substring(start, end));
			start = end;
		}
		return lines;
	}

	// Null where it is no text: it holds a NUL, or is not UTF-8.
	@Nullable
	private static String decode(@Nullable byte[] bytes) {
		if (bytes == null) {
			return "";
		}
		for (byte b : bytes) {
			if (b == 0) {
				return null;
			}
		}
		try {
			String text = StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes)).toString();
			return text.startsWith("\uFEFF") ? text.substring(1) : text;
		} catch (CharacterCodingException e) {
			return null;
		}
	}
}
