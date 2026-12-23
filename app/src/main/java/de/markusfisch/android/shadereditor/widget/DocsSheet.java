package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.highlighter.Highlight;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * What a word of the code is, in a sheet. Code is in the editor's font and
 * colours, laid out to fit its box: no line is wider than the box. A part
 * that is null is not shown.
 */
public final class DocsSheet {
	// spoken is what TalkBack says for code instead of its characters;
	// functions are those of a file.
	public record Content(@NonNull String word, @NonNull String kind,
			@Nullable String text, @Nullable String code,
			@Nullable String spoken, @Nullable String detail,
			@Nullable String note, @Nullable String example,
			@NonNull List<Function> functions) {
		public Content(@NonNull String word, @NonNull String kind,
				@Nullable String text, @Nullable String code,
				@Nullable String spoken, @Nullable String detail,
				@Nullable String note, @Nullable String example) {
			this(word, kind, text, code, spoken, detail, note, example,
					List.of());
		}
	}

	// What it does, in words, and its declaration.
	public record Function(@Nullable String text, @NonNull String code) {
	}

	private static final float MAX_HEIGHT = .9f;
	// The indents of a part, widest first: four characters where they
	// fit, else two, else one.
	private static final String[] STEPS = {"    ", "  ", " "};
	private static final String OPERATORS = "+-*/%=<>&|^?:";
	// Binary operators, lowest precedence first.
	private static final String[] PRECEDENCE = {"= += -= *= /=", "? :",
			"|| ^^", "&&", "== !=", "< > <= >=", "+ -", "* / %"};
	// The head of a #define: the name and its parameters, if any.
	private static final Pattern DEFINE = Pattern.compile(
			"\\s*#\\s*define\\s+\\w+(\\([^)]*\\))?");

	private final BottomSheetDialog dialog;
	private final View view;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public DocsSheet(@NonNull Context context, @NonNull Content content,
			@Nullable String action, @Nullable Runnable onAction) {
		View scroll = LayoutInflater.from(context).inflate(
				R.layout.sheet_docs, null);
		view = scroll.findViewById(R.id.docs_content);
		TextView word = view.findViewById(R.id.docs_word);
		word.setTypeface(ShaderEditorApp.preferences.getFont());
		word.setText(content.word());
		ViewCompat.setAccessibilityHeading(word, true);
		((TextView) view.findViewById(R.id.docs_kind)).setText(content.kind());
		setText(view.findViewById(R.id.docs_text), content.text());
		TextView code = view.findViewById(R.id.docs_code);
		setCode(code, content.code());
		code.setContentDescription(content.spoken() != null
				? content.spoken()
				: content.code());
		setText(view.findViewById(R.id.docs_detail), content.detail());
		setText(view.findViewById(R.id.docs_note), content.note());
		setCode(view.findViewById(R.id.docs_example), content.example());
		view.findViewById(R.id.docs_example_heading).setVisibility(
				content.example() != null ? View.VISIBLE : View.GONE);
		int bottom = view.getPaddingBottom();
		ViewGroup list = content.functions().isEmpty() ? null
				: list((ViewGroup) scroll, content.functions());
		ViewCompat.setOnApplyWindowInsetsListener(list != null ? list
				: view, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.navigationBars());
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(), bottom + bars.bottom);
			return insets;
		});
		dialog = new BottomSheetDialog(context) {
			// Opening, a service hears the word, not every text of the
			// sheet, which TalkBack read once backwards before reading on.
			@Override
			public boolean dispatchPopulateAccessibilityEvent(
					@NonNull AccessibilityEvent event) {
				if (event.getEventType() ==
						AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
					event.getText().add(content.word());
					return true;
				}
				return super.dispatchPopulateAccessibilityEvent(event);
			}
		};
		TextView button = view.findViewById(R.id.docs_action);
		if (action != null && onAction != null) {
			button.setText(action);
			button.setOnClickListener(v -> {
				dialog.dismiss();
				onAction.run();
			});
		} else {
			button.setVisibility(View.GONE);
		}
		dialog.setTitle(content.word());
		dialog.setContentView(list != null ? list : scroll);
		// The sheet's frame offers to be read as one, which TalkBack did,
		// every text of the sheet backwards, before the word: its texts
		// are read one by one instead.
		View frame = dialog.findViewById(
				com.google.android.material.R.id.design_bottom_sheet);
		if (frame != null) {
			frame.setImportantForAccessibility(
					View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		}
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setMaxHeight(Math.round(MAX_HEIGHT *
				context.getResources().getDisplayMetrics().heightPixels));
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
	}

	// The sheet for a file of any number of functions: only those in view
	// are made, under what stands above them.
	@NonNull
	private RecyclerView list(@NonNull ViewGroup scroll,
			@NonNull List<Function> functions) {
		scroll.removeView(view);
		view.setPadding(0, 0, 0, 0);
		RecyclerView list = new RecyclerView(scroll.getContext());
		list.setClipToPadding(false);
		list.setLayoutManager(new LinearLayoutManager(scroll.getContext()));
		list.setAdapter(new RecyclerView.Adapter<>() {
			@Override
			public int getItemCount() {
				return 1 + functions.size();
			}

			@Override
			public int getItemViewType(int position) {
				return Math.min(position, 1);
			}

			@NonNull
			@Override
			public RecyclerView.ViewHolder onCreateViewHolder(
					@NonNull ViewGroup parent, int type) {
				return new RecyclerView.ViewHolder(type == 0 ? view
						: LayoutInflater.from(parent.getContext()).inflate(
								R.layout.docs_function, parent, false)) {
				};
			}

			@Override
			public void onBindViewHolder(
					@NonNull RecyclerView.ViewHolder holder, int position) {
				if (position > 0) {
					Function function = functions.get(position - 1);
					setText(holder.itemView.findViewById(
							R.id.docs_function_text), function.text());
					setCode(holder.itemView.findViewById(
							R.id.docs_function_code), function.code());
				}
			}
		});
		return list;
	}

	public void show() {
		dialog.show();
	}

	/**
	 * The screen goes: the sheet goes with it, but runs nothing of its
	 * going, which is for a sheet the user closes.
	 */
	public void close() {
		dialog.setOnDismissListener(null);
		dialog.dismiss();
	}

	// Each where it is not null. Where the three do not fit side by side,
	// as at the largest text sizes, they stand one under the other.
	public void setActions(@Nullable String goTo, @Nullable Runnable onGoTo,
			@Nullable Runnable uses, @Nullable Runnable rename) {
		LinearLayout row = view.findViewById(R.id.docs_actions);
		Runnable go = goTo != null ? onGoTo : null;
		TextView button = row.findViewById(R.id.docs_go_to);
		button.setText(goTo);
		bind(button, go);
		bind(row.findViewById(R.id.docs_uses), uses);
		bind(row.findViewById(R.id.docs_rename), rename);
		row.setVisibility(go != null || uses != null ||
				rename != null ? View.VISIBLE : View.GONE);
		row.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			int wide = 0;
			for (int i = 0; i < row.getChildCount(); ++i) {
				View child = row.getChildAt(i);
				if (child.getVisibility() == View.VISIBLE) {
					child.measure(View.MeasureSpec.UNSPECIFIED,
							View.MeasureSpec.UNSPECIFIED);
					wide += child.getMeasuredWidth() + ((ViewGroup
							.MarginLayoutParams) child.getLayoutParams())
							.getMarginEnd();
				}
			}
			int orientation = wide > right - left
					? LinearLayout.VERTICAL
					: LinearLayout.HORIZONTAL;
			if (row.getOrientation() != orientation) {
				row.post(() -> row.setOrientation(orientation));
			}
		});
	}

	private void bind(@NonNull View button, @Nullable Runnable action) {
		button.setVisibility(action != null ? View.VISIBLE : View.GONE);
		button.setOnClickListener(action == null ? null : v -> {
			dialog.dismiss();
			action.run();
		});
	}

	public void setOnDismiss(@NonNull Runnable gone) {
		dialog.setOnDismissListener(d -> gone.run());
	}

	/**
	 * Lays out each line too wide as a code formatter does: by its parts
	 * (the arguments of a call, the statements of a block, the operands of
	 * its lowest operators), each a step further in, so that a part that
	 * fits stays whole. A line that fits at no step is cut.
	 */
	@NonNull
	static String wrap(@NonNull String code, @NonNull TextPaint paint,
			float width) {
		return wrap(code, paint::measureText, width);
	}

	@NonNull
	static String wrap(@NonNull String code,
			@NonNull MessageRow.Measure measure, float width) {
		StringBuilder sb = new StringBuilder();
		for (String line : code.split("\n", -1)) {
			if (sb.length() > 0) {
				sb.append('\n');
			}
			sb.append(measure.width(line) <= width
					? line
					: fit(line, measure, width));
		}
		return sb.toString();
	}

	// line laid out at the indent step that gives the fewest lines that
	// all fit, the wider step where two give as many: fewer lines are
	// fewer calls broken that a narrower indent leaves whole. Where no
	// step fits, the lines still too wide are cut.
	@NonNull
	private static String fit(@NonNull String line,
			@NonNull MessageRow.Measure measure, float width) {
		String best = null;
		int lines = Integer.MAX_VALUE;
		for (String step : STEPS) {
			StringBuilder sb = new StringBuilder();
			Matcher define = DEFINE.matcher(line);
			if (define.lookingAt() && define.end() < line.length()) {
				// A head too wide breaks after a comma, the rest two steps
				// in, so its parameters are not taken for its body.
				breakStatement(sb, define.group().trim(), step + step,
						measure, width);
				sb.append('\n');
				lay(sb, step, step, "", line.substring(define.end()).trim(),
						"", measure, width);
			} else if (line.endsWith(";")) {
				breakStatement(sb, line, step, measure, width);
			} else {
				lay(sb, step, "", "", line, "", measure, width);
			}
			String laid = sb.toString();
			int count = laid.split("\n").length;
			if (count < lines && fits(laid, measure, width)) {
				best = laid;
				lines = count;
			}
			if (step.length() == 1 && best == null) {
				best = cut(laid, measure, width);
			}
		}
		return best;
	}

	private static boolean fits(@NonNull String text,
			@NonNull MessageRow.Measure measure, float width) {
		for (String line : text.split("\n")) {
			if (measure.width(line) > width) {
				return false;
			}
		}
		return true;
	}

	// Each line of text still wider than width broken after the last
	// blank, comma or opening bracket that fits, else after as much as
	// fits, the rest one column further in than the line: never wider
	// than the box, which would go on at its left edge.
	@NonNull
	private static String cut(@NonNull String text,
			@NonNull MessageRow.Measure measure, float width) {
		StringBuilder sb = new StringBuilder();
		for (String line : text.split("\n", -1)) {
			if (sb.length() > 0) {
				sb.append('\n');
			}
			int lead = lead(line);
			String hang = measure.width(line.substring(0, lead) + "  ") <=
					width ? line.substring(0, lead) + " " : "";
			while (measure.width(line) > width) {
				int at = 0;
				int fits = lead + 1;
				for (int i = lead + 1; i < line.length() &&
						measure.width(line.substring(0, i)) <= width; ++i) {
					fits = i;
					if (" ,(".indexOf(line.charAt(i - 1)) > -1) {
						at = i;
					}
				}
				at = at > lead ? at : fits;
				sb.append(stripEnd(line.substring(0, at))).append('\n');
				line = hang + line.substring(at).trim();
				lead = hang.length();
			}
			sb.append(line);
		}
		return sb.toString();
	}

	private static int lead(@NonNull String line) {
		int lead = 0;
		while (lead < line.length() && line.charAt(lead) == ' ') {
			++lead;
		}
		return lead;
	}

	// Appends head, text and tail at indent: on one line where that fits,
	// else by the parts of text, each a step further in.
	private static void lay(@NonNull StringBuilder sb, @NonNull String step,
			@NonNull String indent, @NonNull String head,
			@NonNull String text, @NonNull String tail,
			@NonNull MessageRow.Measure measure, float width) {
		String line = indent + head + text + tail;
		int open = text.indexOf(text.startsWith("{") ? '{' : '(');
		List<String> parts = measure.width(line) > width
				? parts(text, open)
				: null;
		if (parts != null && open > 0) {
			// A call: its arguments.
			sb.append(indent).append(head).append(text, 0, open + 1);
			for (int i = 0, n = parts.size(); i < n; ++i) {
				sb.append('\n');
				lay(sb, step, indent + step, "", parts.get(i),
						i < n - 1 ? "," : ")" + tail, measure, width);
			}
		} else if (parts != null && text.startsWith("{")) {
			sb.append(indent).append(head).append('{');
			for (String statement : parts) {
				sb.append('\n').append(indent).append(step)
						.append(statement).append(';');
			}
			sb.append('\n').append(indent).append('}').append(tail);
		} else if (parts != null) {
			lay(sb, step, indent, head + "(",
					text.substring(1, text.length() - 1), ")" + tail, measure,
					width);
		} else if (measure.width(line) > width &&
				(parts = operands(text)).size() > 2) {
			lay(sb, step, indent, head, parts.get(0), "", measure, width);
			for (int i = 1; i < parts.size(); i += 2) {
				sb.append('\n');
				lay(sb, step, indent + step, parts.get(i) + " ",
						parts.get(i + 1), i + 2 < parts.size() ? "" : tail,
						measure, width);
			}
		} else if (measure.width(line) > width && head.isEmpty()) {
			breakStatement(sb, line, step, measure, width);
		} else {
			sb.append(line);
		}
	}

	// The parts of text when the bracket at open closes at its end: the
	// arguments of a call or a group, the statements of a block; null for
	// anything else.
	@Nullable
	private static List<String> parts(@NonNull String text, int open) {
		boolean block = text.startsWith("{") && text.endsWith("}");
		if (open < 0 || !block && !text.endsWith(")")) {
			return null;
		}
		List<String> parts = new ArrayList<>();
		int depth = 0;
		int start = open + 1;
		for (int i = open; i < text.length(); ++i) {
			char c = text.charAt(i);
			if ("([{".indexOf(c) > -1) {
				++depth;
			} else if (")]}".indexOf(c) > -1 && --depth == 0 &&
					i < text.length() - 1) {
				return null;
			} else if (depth == 1 && c == (block ? ';' : ',')) {
				parts.add(text.substring(start, i).trim());
				start = i + 1;
			}
		}
		String last = text.substring(start, text.length() - 1).trim();
		if (!block || !last.isEmpty()) {
			parts.add(last);
		}
		return depth != 0 || parts.isEmpty() || parts.contains("")
				? null
				: parts;
	}

	// Text split around its operators of the lowest precedence outside
	// brackets: operand, operator, operand and so on.
	@NonNull
	private static List<String> operands(@NonNull String text) {
		String[] tokens = text.split(" ", -1);
		int lowest = PRECEDENCE.length;
		int depth = 0;
		for (String token : tokens) {
			lowest = Math.min(lowest, depth == 0 ? level(token) : lowest);
			depth += count(token, "([{") - count(token, ")]}");
		}
		List<String> parts = new ArrayList<>();
		StringBuilder operand = new StringBuilder();
		depth = 0;
		for (String token : tokens) {
			if (depth == 0 && level(token) == lowest && operand.length() > 0) {
				parts.add(operand.toString().trim());
				parts.add(token);
				operand.setLength(0);
			} else {
				operand.append(token).append(' ');
			}
			depth += count(token, "([{") - count(token, ")]}");
		}
		parts.add(operand.toString().trim());
		return parts;
	}

	private static int level(@NonNull String token) {
		for (int i = 0; i < PRECEDENCE.length; ++i) {
			if ((" " + PRECEDENCE[i] + " ").contains(" " + token + " ")) {
				return i;
			}
		}
		return PRECEDENCE.length;
	}

	private static int count(@NonNull String token, @NonNull String chars) {
		int n = 0;
		for (int i = 0; i < token.length(); ++i) {
			n += chars.indexOf(token.charAt(i)) > -1 ? 1 : 0;
		}
		return n;
	}

	// Appends line, wider than width, to sb broken after the last comma
	// or operator that fits, the rest indented by continuation more than
	// the line, as often as it takes; never in the middle of a word.
	private static void breakStatement(@NonNull StringBuilder sb,
			@NonNull String line, @NonNull String continuation,
			@NonNull MessageRow.Measure measure, float width) {
		int lead = lead(line);
		String indent = line.substring(0, lead) + continuation;
		String rest = line;
		String prefix = "";
		while (measure.width(prefix + rest) > width) {
			int at = -1;
			for (int i = prefix.isEmpty() ? lead : 0, n = rest.length();
					i < n - 1; ++i) {
				if (breaksAfter(rest, i) && measure.width(prefix +
						rest.substring(0, i + 1)) <= width) {
					at = i + 1;
				}
			}
			if (at < 0) {
				break;
			}
			sb.append(prefix).append(stripEnd(rest.substring(0, at)))
					.append('\n');
			rest = rest.substring(at).trim();
			prefix = indent;
		}
		sb.append(prefix).append(rest);
	}

	// Whether a line may break after the character at i of text: a
	// comma, or an operator with a blank on both sides.
	private static boolean breaksAfter(@NonNull String text, int i) {
		char c = text.charAt(i);
		if (c == ',') {
			return true;
		}
		return OPERATORS.indexOf(c) > -1 && i > 0 && i + 1 < text.length() &&
				text.charAt(i - 1) == ' ' && text.charAt(i + 1) == ' ';
	}

	@NonNull
	private static String stripEnd(@NonNull String text) {
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == ' ') {
			--end;
		}
		return text.substring(0, end);
	}

	private static void setText(@NonNull TextView view,
			@Nullable String text) {
		view.setText(text);
		view.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}

	private static void setCode(@NonNull TextView view,
			@Nullable String code) {
		if (code == null) {
			view.setVisibility(View.GONE);
			return;
		}
		view.setTypeface(ShaderEditorApp.preferences.getFont());
		// What is said is the code, not how it is laid out.
		view.setContentDescription(code);
		if (view.getTag() == null) {
			view.addOnLayoutChangeListener((v, left, top, right, bottom,
					oldLeft, oldTop, oldRight, oldBottom) -> {
				if (right - left != oldRight - oldLeft) {
					view.post(() -> layCode(view));
				}
			});
		}
		view.setTag(code);
		layCode(view);
	}

	// Wrapped where the box is too narrow, once it is laid out.
	private static void layCode(@NonNull TextView view) {
		String code = (String) view.getTag();
		int width = view.getWidth() - view.getTotalPaddingLeft() -
				view.getTotalPaddingRight();
		String laid = width > 0 ? wrap(code, view.getPaint(), width) : code;
		if (!laid.equals(view.getText().toString())) {
			view.setText(colour(view.getContext(), laid));
		}
	}

	// Colours code as the editor does, but for names it takes for types,
	// which here are the letters of the forms, T, B and the like.
	@NonNull
	static SpannableString colour(@NonNull Context context,
			@NonNull String code) {
		SpannableString spans = new SpannableString(code);
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		int start = 0;
		while (start <= code.length()) {
			int end = code.indexOf('\n', start);
			boolean breakFollows = end > -1;
			if (!breakFollows) {
				end = code.length();
			}
			state = GlslSyntax.INSTANCE.lexLine(code.substring(start, end),
					breakFollows, state, tokens);
			for (int i = 0, n = tokens.size(); i < n; ++i) {
				Style style = tokens.style(i);
				if (style != Style.IDENTIFIER && style != Style.TYPE) {
					spans.setSpan(new ForegroundColorSpan(ContextCompat
									.getColor(context, Highlight.colorOf(style))),
							start + tokens.start(i), start + tokens.end(i),
							Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				}
			}
			start = end + 1;
		}
		return spans;
	}
}
