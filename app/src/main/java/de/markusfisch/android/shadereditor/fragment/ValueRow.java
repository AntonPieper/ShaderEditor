package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.opengl.ValueFacts;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ValueText;

// The value of a name, in the row under its line, while the text is the one
// that runs. Open, it follows the caret to other names.
final class ValueRow {
	@NonNull
	private final CodeView view;
	@Nullable
	private ValueSource source;
	// What is asked, in which text, and at what offset; null while closed.
	@Nullable
	private ValueAsk asked;
	@Nullable
	private Text text;
	private int start;
	private int line;
	// The row as last shown.
	private List<String> shown = List.of();

	ValueRow(@NonNull CodeView view) {
		this.view = view;
	}

	void setSource(@Nullable ValueSource source) {
		close();
		this.source = source;
	}

	boolean offered() {
		return source != null && source.file() != null;
	}

	boolean isOpen() {
		return asked != null;
	}

	// Asks for the name at offset of the document; false where there is
	// none.
	boolean ask(@NonNull Document document, int offset) {
		ProjectPath file = source != null ? source.file() : null;
		if (file == null) {
			return false;
		}
		Text now = document.text();
		int n = now.lineOf(offset);
		int lineStart = now.lineStart(n);
		String written = now.line(n);
		int column = Math.min(offset - lineStart, written.length());
		int begin = wordStart(written, column);
		if (begin < 0) {
			return false;
		}
		var ask = new ValueAsk(file, n, written.codePointCount(0, begin));
		text = now;
		start = lineStart + begin;
		line = n;
		if (ask.equals(asked)) {
			return true;
		}
		asked = ask;
		shown = List.of();
		source.ask(ask, facts -> view.post(() -> show(facts)));
		return true;
	}

	// Where the word holding column starts, or -1.
	static int wordStart(@NonNull String line, int column) {
		int begin = column;
		while (begin > 0 && isWord(line.charAt(begin - 1))) {
			--begin;
		}
		boolean word = begin < line.length() && isWord(line.charAt(begin));
		return word && !Character.isDigit(line.charAt(begin)) ? begin : -1;
	}

	private static boolean isWord(char c) {
		return c == '_' || c < 128 && Character.isLetterOrDigit(c);
	}

	// After a change of the text or the caret.
	void updated(@NonNull Document document) {
		if (asked == null) {
			return;
		}
		if (document.text() != text) {
			close();
			return;
		}
		var selection = document.selection();
		if (selection.isEmpty()) {
			int offset = selection.head();
			int n = text.lineOf(offset);
			int begin = wordStart(text.line(n),
					Math.min(offset - text.lineStart(n),
							text.line(n).length()));
			if (begin >= 0 && text.lineStart(n) + begin != start) {
				ask(document, offset);
			}
		}
	}

	void close() {
		if (asked == null) {
			return;
		}
		asked = null;
		text = null;
		shown = List.of();
		if (source != null) {
			source.ask(null, null);
		}
		view.setSaid(0, null, "", () -> {
		});
	}

	private void show(@NonNull ValueFacts facts) {
		if (!facts.ask().equals(asked)) {
			return;
		}
		Context context = view.getContext();
		List<String> lines = lines(context, facts, word());
		if (lines.equals(shown)) {
			return;
		}
		boolean first = shown.isEmpty();
		shown = lines;
		view.setSaid(line, lines, context.getString(R.string.value_close),
				this::close);
		if (first) {
			view.announceForAccessibility(String.join(". ", lines));
		}
	}

	@NonNull
	private String word() {
		int n = text.lineOf(start);
		String written = text.line(n);
		int from = start - text.lineStart(n);
		int to = from;
		while (to < written.length() && isWord(written.charAt(to))) {
			++to;
		}
		return written.substring(from, to);
	}

	@NonNull
	static List<String> lines(@NonNull Context context,
			@NonNull ValueFacts facts, @NonNull String word) {
		var lines = new ArrayList<String>();
		String name = facts.expression() != null ? facts.expression() : word;
		switch (facts.status()) {
			case NONE -> lines.add(context.getString(R.string.value_none,
					name));
			case NOT_REACHED -> lines.add(context.getString(
					R.string.value_not_reached, name));
			case OLD -> lines.add(context.getString(R.string.value_old));
			case VALUE -> {
				var made = new StringBuilder(name).append(" =");
				for (double value : facts.value()) {
					made.append(' ').append(' ').append(
							ValueText.of(facts.kind(), value));
				}
				lines.add(made.toString().replaceFirst("= {2}", "= "));
			}
		}
		var integers = NumberFormat.getIntegerInstance();
		boolean asked = facts.status() == ValueFacts.Status.VALUE ||
				facts.status() == ValueFacts.Status.NOT_REACHED;
		if (asked && facts.stage()) {
			if (facts.low() != null) {
				var all = new StringBuilder();
				for (int i = 0; i < facts.low().length; ++i) {
					all.append(i == 0 ? "" : " \u00b7 ").append(
							context.getString(R.string.value_range,
									ValueText.of(facts.kind(), facts.low()[i]),
									ValueText.of(facts.kind(),
											facts.high()[i])));
				}
				if (facts.nan() > 0) {
					all.append(" \u00b7 ").append(context.getString(
							R.string.vertex_nan,
							integers.format(facts.nan())));
				}
				lines.add(context.getString(R.string.value_all,
						all.toString()));
			}
			lines.add("gl_VertexID " + facts.first() + (facts.second() >= 0
					? " \u00b7 gl_InstanceID " + facts.second() : ""));
		} else if (asked) {
			lines.add("gl_FragCoord " + facts.first() + " " + facts.second());
		}
		return lines;
	}
}
