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
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.tree.ValueProbe;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.VertexPanel;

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

	boolean offered(@NonNull Document document, int offset) {
		Text now = document.text();
		int n = now.lineOf(offset);
		return source != null && source.file() != null &&
				wordStart(now.line(n), offset - now.lineStart(n)) >= 0;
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
		int begin = wordStart(written, offset - lineStart);
		if (begin < 0) {
			return false;
		}
		var ask = new ValueAsk(file, n,
				CompiledSource.removeNonAscii(written.substring(0, begin)),
				written.substring(begin, wordEnd(written, begin)));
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

	// Where the word that holds column and may have a value starts, or -1.
	static int wordStart(@NonNull String line, int column) {
		int begin = Math.min(column, line.length());
		while (begin > 0 && isWord(line.charAt(begin - 1))) {
			--begin;
		}
		int end = wordEnd(line, begin);
		return end > begin && !Character.isDigit(line.charAt(begin)) &&
				!line.startsWith("(", end) &&
				ShaderTree.isName(line.substring(begin, end)) ? begin : -1;
	}

	private static int wordEnd(@NonNull String line, int begin) {
		int end = begin;
		while (end < line.length() && isWord(line.charAt(end))) {
			++end;
		}
		return end;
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
			int begin = wordStart(text.line(n), offset - text.lineStart(n));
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
		List<String> lines = lines(context, facts);
		if (lines.equals(shown)) {
			return;
		}
		boolean first = shown.isEmpty();
		shown = lines;
		view.setSaid(line, lines, context.getString(R.string.look_close),
				this::close);
		if (first) {
			view.announceForAccessibility(String.join(". ", lines));
		}
	}

	@NonNull
	static List<String> lines(@NonNull Context context,
			@NonNull ValueFacts facts) {
		var status = facts.status();
		String name = facts.expression() != null ? facts.expression()
				: facts.ask().name();
		if (status == ValueFacts.Status.OLD) {
			return List.of(context.getString(R.string.value_old));
		} else if (status == ValueFacts.Status.NONE) {
			return List.of(context.getString(R.string.value_none, name));
		}
		var lines = new ArrayList<String>();
		if (facts.value() != null) {
			var made = new StringBuilder(name).append(" = ");
			for (int i = 0; i < facts.value().length; ++i) {
				made.append(i == 0 ? "" : "  ").append(number(facts,
						facts.value()[i]));
			}
			lines.add(made.toString());
			if (facts.times() > 1) {
				lines.add(context.getString(R.string.value_last,
						count(facts.times())));
			}
		} else {
			lines.add(context.getString(facts.stage()
					? R.string.value_not_reached
					: R.string.value_not_reached_pixel, name));
		}
		if (!facts.stage()) {
			lines.add(context.getString(R.string.value_pixel,
					String.valueOf(facts.first()),
					String.valueOf(facts.second())));
			return lines;
		}
		lines.add("gl_VertexID\u00a0" + facts.first() + (facts.second() >= 0
				? "\u00a0\u00b7 gl_InstanceID\u00a0" + facts.second() : ""));
		if (facts.low() != null) {
			var all = new StringBuilder();
			for (int i = 0; i < facts.low().length; ++i) {
				// No line ends inside a range.
				all.append(i == 0 ? "" : "\u00a0\u00b7 ").append(
						context.getString(R.string.value_range,
								number(facts, facts.low()[i]),
								number(facts, facts.high()[i]))
								.replace(' ', '\u00a0'));
			}
			lines.add(context.getString(R.string.value_all, all.toString()));
			if (facts.nan() > 0) {
				lines.add(context.getString(R.string.vertex_nan,
						count(facts.nan())));
			}
			if (facts.seen() < facts.all()) {
				lines.add(context.getString(R.string.vertex_captured,
						count(facts.seen()), count(facts.all())));
			}
		}
		return lines;
	}

	@NonNull
	private static String number(@NonNull ValueFacts facts, double value) {
		return facts.kind() == ValueProbe.BOOL
				? value != 0 ? "true" : "false"
				: VertexPanel.number(value);
	}

	@NonNull
	private static String count(long count) {
		return NumberFormat.getIntegerInstance().format(count);
	}
}
