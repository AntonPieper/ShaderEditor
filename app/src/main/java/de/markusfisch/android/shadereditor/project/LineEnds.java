package de.markusfisch.android.shadereditor.project;

import java.io.OutputStream;

import de.markusfisch.android.shadereditor.editor.Conflicts;

/**
 * How the lines of the file written to it end. The marks of a conflict do
 * not count, as Git writes them its own way, nor do the lines of the other
 * side: a file is saved with this side's ends, whichever side is kept.
 */
final class LineEnds extends OutputStream {
	// The beginning of a line, as much of it as tells a mark.
	private final StringBuilder head = new StringBuilder(8);
	private boolean cr;
	private boolean conflict;
	private boolean other;
	// Lines that end at "\r\n" less those that do not; those of the other
	// side apart, as without an end they are no side.
	private int more;
	private int skipped;

	@Override
	public void write(int b) {
		if (b != '\n') {
			if (cr) {
				head('\r');
			}
			cr = b == '\r';
			if (!cr) {
				head((char) (b & 0xff));
			}
			return;
		}
		int end = cr ? 1 : -1;
		switch (Conflicts.mark(head.toString())) {
			case '<' -> {
				conflict = true;
				other = false;
			}
			case '|', '=' -> other = conflict;
			case '>' -> {
				conflict = other = false;
				skipped = 0;
			}
			default -> {
				if (other) {
					skipped += end;
				} else {
					more += end;
				}
			}
		}
		head.setLength(0);
		cr = false;
	}

	private void head(char c) {
		if (head.length() < 8) {
			head.append(c);
		}
	}

	/** Whether most end at "\r\n". */
	boolean withCr() {
		return more + skipped > 0;
	}
}
