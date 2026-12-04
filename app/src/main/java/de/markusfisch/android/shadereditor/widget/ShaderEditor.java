package de.markusfisch.android.shadereditor.widget;

import static de.markusfisch.android.shadereditor.editor.Analysis.endifEnd;
import static de.markusfisch.android.shadereditor.editor.Analysis.uniformLineEnd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LineHeightSpan;
import android.text.style.ReplacementSpan;
import android.text.style.TabStopSpan;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.highlighter.EditedRange;
import de.markusfisch.android.shadereditor.highlighter.Highlight;
import de.markusfisch.android.shadereditor.highlighter.TokenDiff;
import de.markusfisch.android.shadereditor.opengl.UniformDef;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.syntax.Tokens;
import de.markusfisch.android.shadereditor.view.UndoRedo;

public class ShaderEditor extends LineNumberEditText {
	private static final Pattern PATTERN_TRAILING_WHITE_SPACE = Pattern.compile(
			"[\\t ]+$",
			Pattern.MULTILINE);
	private static final Pattern PATTERN_PREAMBLE = Pattern.compile(
			"\\G(?:\\s+|//[^\\n]*(?:\\n|$)|/\\*[\\s\\S]*?\\*/|" +
					"#[^\\n]*(?:\\n|$)|" +
					"precision\\s+(?:lowp|mediump|highp)\\s+\\w+\\s*;)");
	private static final Pattern PATTERN_NO_BREAK_SPACE = Pattern.compile(
			"\\xA0");
	private static final Tokens NO_TOKENS = GlslSyntax.lex("");
	private static final Analysis NO_ANALYSIS = new Analysis(NO_TOKENS,
			GlslKnowledge.NONE);
	private static final List<String> BUILTIN_UNIFORMS = new ArrayList<>();

	static {
		for (UniformDef uniform : UniformTable.BUILTINS) {
			BUILTIN_UNIFORMS.add(uniform.getName());
		}
		Collections.sort(BUILTIN_UNIFORMS);
	}

	private int revision = 0;
	private int shownRevision = -1;
	private final int[] colors = new int[Style.values().length];
	private final TokenListUpdater tokenListUpdater = new TokenListUpdater(
			(tokenRevision, analysis, text) -> post(() -> {
				if (tokenRevision == revision) {
					provideCompletions(analysis, text);
					// The names of the tree come after the colours shown.
					if (shownRevision == revision &&
							analysis.tokens() != this.tokens) {
						updateHighlighting();
					}
				}
			}));
	private final Runnable updateRunnable = new Runnable() {
		@Override
		public void run() {
			Editable e = getText();

			if (e != null) {
				if (onEditPausedListener != null) {
					onEditPausedListener.onEditPaused(e.toString());
				}

				highlightWithoutChange(e);
			}

		}
	};

	@Nullable
	private OnTextModifiedListener onTextModifiedListener;
	@Nullable
	private OnEditPausedListener onEditPausedListener;
	@Nullable
	private CodeCompletionListener codeCompletionListener;
	@Nullable
	private UndoRedo undoRedo;
	private int updateDelay = 1000;
	@NonNull
	private List<ProjectDiagnostic> shaderErrors = Collections.emptyList();
	private boolean highlightErrorsAfterLayout;
	// Whether a statement is added by the rule files have (AddUniform);
	// a shader of the database keeps the place it always had.
	private boolean addsByFileRule;
	private boolean isUserInteraction = true;
	private int colorError;
	private int colorWarning;
	private int textColor;
	private int tabWidthInCharacters = 0;
	private int tabWidth = 0;
	@NonNull
	private IndentTabStop[] tabStops = new IndentTabStop[0];
	private Tokens tokens = NO_TOKENS;
	private final EditedRange editedRange = new EditedRange();
	private boolean isApplyingEdit = false;

	public ShaderEditor(Context context) {
		super(context);
		init(context);
	}

	public ShaderEditor(
			@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		init(context);
	}

	private static <T> void clearSpans(Spannable e,
			int start, int end, Class<T> clazz) {
		// Remove foreground color spans.
		T[] spans = e.getSpans(
				start,
				end,
				clazz);
		for (T span : spans) {
			e.removeSpan(span);
		}
	}

	public void setOnEditPausedListener(
			@Nullable OnEditPausedListener listener) {
		onEditPausedListener = listener;
	}

	public void setOnTextModifiedListener(
			@Nullable OnTextModifiedListener listener) {
		onTextModifiedListener = listener;
	}

	public void setOnCompletionsListener(
			@Nullable CodeCompletionListener listener) {
		codeCompletionListener = listener;
	}

	public void setUndoRedo(@Nullable UndoRedo undoRedo) {
		this.undoRedo = undoRedo;
	}

	@Override
	public boolean onKeyShortcut(int keyCode, KeyEvent event) {
		if (keyCode == KeyEvent.KEYCODE_Z &&
				event.hasModifiers(KeyEvent.META_CTRL_ON)) {
			return onTextContextMenuItem(android.R.id.undo);
		}
		if ((keyCode == KeyEvent.KEYCODE_Z && event.hasModifiers(
				KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON)) ||
				(keyCode == KeyEvent.KEYCODE_Y &&
						event.hasModifiers(KeyEvent.META_CTRL_ON))) {
			return onTextContextMenuItem(android.R.id.redo);
		}
		return super.onKeyShortcut(keyCode, event);
	}

	@Override
	public boolean onTextContextMenuItem(int id) {
		// Keyboards ask for undo and redo through this too.
		if (undoRedo != null && id == android.R.id.undo) {
			undoRedo.undo();
			return true;
		}
		if (undoRedo != null && id == android.R.id.redo) {
			undoRedo.redo();
			return true;
		}
		return super.onTextContextMenuItem(id);
	}

	public void setUpdateDelay(int ms) {
		updateDelay = ms;
	}

	public void setTabWidth(int characters) {
		if (tabWidthInCharacters == characters) {
			return;
		}

		tabWidthInCharacters = characters;
		tabWidth = Math.round(getPaint().measureText("m") * characters);

		int[] stops = IndentTabs.stops(tabWidth);
		tabStops = new IndentTabStop[stops.length];
		for (int i = 0; i < stops.length; ++i) {
			tabStops[i] = new IndentTabStop(stops[i]);
		}
		Editable e = getText();
		if (e != null) {
			convertTabs(e, 0, e.length());
		}
	}

	public boolean hasErrors() {
		return ProjectDiagnostic.anyError(shaderErrors);
	}

	public List<ProjectDiagnostic> getErrors() {
		return shaderErrors;
	}

	public void setErrors(@NonNull List<ProjectDiagnostic> errorLines) {
		this.shaderErrors = errorLines;
	}

	public void updateHighlighting() {
		Editable text = getText();
		if (text != null) {
			highlightWithoutChange(text);
		}
	}

	private void clearError(@Nullable Spannable e) {
		if (e == null) {
			return;
		}
		clearSpans(e, 0, e.length(), BackgroundColorSpan.class);
	}

	@Override
	protected void onLayout(boolean changed, int left, int top, int right,
			int bottom) {
		super.onLayout(changed, left, top, right, bottom);
		if (highlightErrorsAfterLayout && getLayout() != null) {
			highlightErrorsAfterLayout = false;
			// Not here: changing spans during a layout pass asks for another.
			post(this::updateErrorHighlighting);
		}
	}

	private void highlightErrors(List<ProjectDiagnostic> shaderErrors) {
		Spannable e = getText();
		clearError(e);
		if (e == null || e.length() == 0) {
			return;
		}
		// Errors can arrive before the first layout pass; mark them then.
		Layout layout = getLayout();
		if (layout == null) {
			highlightErrorsAfterLayout = true;
			return;
		}
		highlightErrorsAfterLayout = false;
		for (ProjectDiagnostic shaderError : shaderErrors) {
			int line = shaderError.line() - 1;
			if (line < 0 || line >= layout.getLineCount()) {
				continue;
			}
			e.setSpan(
					new BackgroundColorSpan(shaderError.severity() ==
							ProjectDiagnostic.Severity.WARNING
							? colorWarning
							: colorError),
					layout.getLineStart(line),
					layout.getLineEnd(line),
					Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
	}

	public void updateErrorHighlighting() {
		Spannable e = getText();
		clearError(e);
		if (!shaderErrors.isEmpty()) {
			highlightErrors(shaderErrors);
		}
	}

	public void setTextHighlighted(CharSequence text) {
		if (text == null) {
			text = "";
		}

		cancelUpdate();

		shaderErrors = Collections.emptyList();

		isUserInteraction = false;

		// `setText` can't be overridden
		tokenListUpdater.update(text, ++revision);
		setText(highlight(new SpannableStringBuilder(text), true));
		editedRange.reset();
		isUserInteraction = true;

		Editable e = getText();
		if (e != null) {
			var str = e.toString();
			if (onTextModifiedListener != null) {
				onTextModifiedListener.onTextModified();
			}
			if (onEditPausedListener != null) {
				onEditPausedListener.onEditPaused(str);
			}
		}
	}

	public String getCleanText() {
		Editable text = getText();
		if (text == null) {
			return "";
		}
		return PATTERN_TRAILING_WHITE_SPACE
				.matcher(text)
				.replaceAll("");
	}

	public void insert(@NonNull CharSequence text) {
		int start = getSelectionStart();
		int end = getSelectionEnd();
		Editable e = getText();
		if (e == null) {
			return;
		}
		e.replace(Math.min(start, end),
				Math.max(start, end),
				text,
				0,
				text.length());
	}

	public void navigateToLine(int lineNumber) {
		// Navigate to start of line if not already there.
		if (lineNumber < 1) {
			return;
		}
		Layout layout = getLayout();
		int lineStart = layout.getLineStart(lineNumber - 1);
		int lineEnd = layout.getLineEnd(lineNumber - 1);
		if (getSelectionStart() >= lineStart &&
				getSelectionEnd() <= lineEnd) {
			return;
		}
		setSelection(lineStart, lineStart);
	}

	/**
	 * Add statements by the rule files have: never above #version, in a
	 * conditional or a comment, after a uniform's semicolon.
	 */
	public void setAddsByFileRule(boolean byFileRule) {
		addsByFileRule = byFileRule;
	}

	public void addUniform(String statement) {
		if (statement == null) {
			return;
		}

		Editable e = getText();
		if (e == null) {
			return;
		}
		if (addsByFileRule) {
			AddUniform.Change change = AddUniform.change(e.toString(),
					statement);
			if (change.removeEnd() > change.removeStart()) {
				e.delete(change.removeStart(), change.removeEnd());
			}
			e.insert(change.insertAt(), change.inserted());
			return;
		}
		removeUniform(e, statement);

		int start = uniformLineEnd(e);
		if (start > -1) {
			// Add line break before statement because it's
			// inserted before the last line-break.
			statement = "\n" + statement;
		} else {
			// Add a line break after statement if there's no
			// uniform already.
			statement += "\n";

			// Add an empty line between the last #endif
			// and the now following uniform.
			if ((start = endIndexOfLastEndIf(e)) > -1) {
				statement = "\n" + statement;
			} else {
				start = endIndexOfPreamble(e);
				if (start > 0 && e.charAt(start - 1) != '\n') {
					statement = "\n" + statement;
				}
			}
		}

		e.insert(start, statement);
	}

	/**
	 * Define functions required for AutoFill API
	 */
	@RequiresApi(api = Build.VERSION_CODES.O)
	@Override
	public int getAutofillType() {
		return AUTOFILL_TYPE_NONE;
	}

	@Nullable
	@Override
	public InputConnection onCreateInputConnection(
			@NonNull EditorInfo outAttrs) {
		InputConnection connection = super.onCreateInputConnection(outAttrs);
		if (ShaderEditorApp.preferences.hideNativeSuggestions()) {
			outAttrs.inputType = InputType.TYPE_NULL;
		}
		return connection;
	}

	@Override
	protected void onSelectionChanged(int selStart, int selEnd) {
		super.onSelectionChanged(selStart, selEnd);
		Editable text = getText();
		Analysis completed;
		if (text != null &&
				codeCompletionListener != null &&
				getSelectionStart() == getSelectionEnd() &&
				!isApplyingEdit &&
				(completed = tokenListUpdater.getCompleted(revision)) != null) {
			provideCompletions(completed, text);
		}
	}

	private void removeUniform(Editable e, String statement) {
		if (statement == null) {
			return;
		}

		Matcher m = AddUniform.sameUniform(statement).matcher(e);
		if (m.find()) {
			e.delete(m.start(), m.end());
		}
	}

	static int endIndexOfLastEndIf(CharSequence e) {
		int idx = endifEnd(e);
		if (idx >= 0 && idx < e.length() && e.charAt(idx) == '\r') {
			++idx;
		}
		if (idx >= 0 && idx < e.length() && e.charAt(idx) == '\n') {
			++idx;
		}
		return idx;
	}

	static int endIndexOfPreamble(CharSequence source) {
		Matcher matcher = PATTERN_PREAMBLE.matcher(source);
		int end = 0;
		while (matcher.find()) {
			end = matcher.end();
			while (end < source.length() && hasLineContinuation(source, end)) {
				int next = end;
				while (next < source.length() && source.charAt(next) != '\n') {
					++next;
				}
				end = next < source.length() ? next + 1 : next;
			}
			matcher.region(end, source.length());
		}
		return end;
	}

	private static boolean hasLineContinuation(CharSequence source, int end) {
		if (end < 2 || source.charAt(end - 1) != '\n') {
			return false;
		}
		int last = end - 2;
		if (source.charAt(last) == '\r') {
			--last;
		}
		return last >= 0 && source.charAt(last) == '\\';
	}

	private void init(@NonNull Context context) {
		// Setting this through XML does not work
		setHorizontallyScrolling(true);
		// EditorFragment saves text and selection because the view state
		// would include all spans and the undo history and get too big.
		setSaveEnabled(false);

		setFilters(new InputFilter[]{(source,
				start, end,
				dest, dstart, dend) -> {
			if (isUserInteraction &&
					end - start == 1 &&
					start < source.length() &&
					dstart < dest.length()) {
				char c = source.charAt(start);

				if (c == '\n') {
					return autoIndent(source, dest, dstart, dend);
				}
			}

			return source;
		}});

		addTextChangedListener(new TextWatcher() {
			private int start = 0;
			private int count = 0;

			@Override
			public void onTextChanged(
					CharSequence s,
					int start,
					int before,
					int count) {
				this.start = start;
				this.count = count;
				editedRange.replace(start, before, count);
			}

			@Override
			public void beforeTextChanged(
					CharSequence s,
					int start,
					int count,
					int after) {
				isApplyingEdit = true;
			}

			@Override
			public void afterTextChanged(Editable e) {
				cancelUpdate();
				convertTabs(e, start, count);

				String text = e.toString();
				String converted = ShaderToySource.needsConversion(text,
						e.subSequence(start, Math.min(start + count, e.length())))
						? ShaderToySource.convert(text)
						: null;
				if (converted != null) {
					// This replaces the text: e is stale from here on,
					// and the new text is already tokenized and announced.
					setTextHighlighted(converted);
					isApplyingEdit = false;
					return;
				}

				if (!isUserInteraction) {
					isApplyingEdit = false;
					return;
				}

				if (onTextModifiedListener != null) {
					onTextModifiedListener.onTextModified();
				}

				isApplyingEdit = false;
				tokenListUpdater.update(e, ++revision);
				postDelayed(updateRunnable, updateDelay);
			}
		});

		setSyntaxColors(context);
		setUpdateDelay(ShaderEditorApp.preferences.getUpdateDelay());
		setTabWidth(ShaderEditorApp.preferences.getTabWidth());

		setOnKeyListener((v, keyCode, event) -> {
			if (ShaderEditorApp.preferences.useTabForIndent() &&
					event.getAction() == KeyEvent.ACTION_DOWN &&
					keyCode == KeyEvent.KEYCODE_TAB) {
				// Insert a tab character instead of doing focus
				// navigation.
				insert("\t");
				return true;
			}
			return false;
		});
	}

	private void setSyntaxColors(Context context) {
		for (Style style : Style.values()) {
			colors[style.ordinal()] =
					ContextCompat.getColor(context, Highlight.colorOf(style));
		}
		textColor = ContextCompat.getColor(context, R.color.editor_text);
		colorError = ContextCompat.getColor(
				context,
				R.color.syntax_error);
		colorWarning = ContextCompat.getColor(
				context,
				R.color.syntax_warning);
	}

	private void cancelUpdate() {
		removeCallbacks(updateRunnable);
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		cancelUpdate();
		tokenListUpdater.shutdown();
	}

	private void highlightWithoutChange(@NonNull Editable e) {
		isUserInteraction = false;
		highlight(e, false);
		isUserInteraction = true;
	}

	private Editable highlight(@NonNull Editable e, boolean complete) {
		int length = e.length();

		clearError(e);

		if (length == 0) {
			tokens = NO_TOKENS;
			editedRange.reset();
			return e;
		}

		// When pasting text from other apps, e.g. Github Mobile code
		// viewer, the text can be tainted with No-Break Space (U+00A0)
		// characters.
		for (Matcher m = PATTERN_NO_BREAK_SPACE.matcher(e); m.find(); ) {
			e.replace(m.start(), m.end(), " ");
		}

		if (ShaderEditorApp.preferences.disableHighlighting() &&
				length > 4096) {
			clearSpans(e, 0, length, ForegroundColorSpan.class);
			return e;
		}
		Tokens newTokens = tokenListUpdater.ensureUpdated(e, revision).tokens();

		if (complete) {
			clearSpans(e, 0, length, ForegroundColorSpan.class);
			for (int i = 0, size = newTokens.size(); i < size; ++i) {
				@ColorInt int color = colors[newTokens.style(i).ordinal()];
				if (color != textColor) {
					e.setSpan(
							new ForegroundColorSpan(color),
							newTokens.start(i), newTokens.end(i),
							Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				}
			}
		} else {
			EditedRange.Restyle restyle = editedRange.restyle(newTokens,
					TokenDiff.of(tokens, newTokens));
			if (restyle.start < restyle.end) {
				clearSpans(e, restyle.start, restyle.end, ForegroundColorSpan.class);
			}
			for (int i = restyle.firstToken; i < restyle.endToken; ++i) {
				e.setSpan(
						new ForegroundColorSpan(
								colors[newTokens.style(i).ordinal()]),
						newTokens.start(i),
						newTokens.end(i),
						Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
		}

		tokens = newTokens;
		shownRevision = revision;
		editedRange.reset();

		return e;
	}

	private void provideCompletions(
			@NonNull Analysis analysis,
			@NonNull CharSequence text) {
		CodeCompletionListener listener = codeCompletionListener;
		if (listener == null) {
			return;
		}
		GlslCompletion.Completions completions = GlslCompletion.atOffset(
				analysis.tokens(), text, getSelectionStart(),
				analysis.knowledge(), BUILTIN_UNIFORMS);
		listener.onCodeCompletions(completions.words(),
				completions.position());
	}

	private CharSequence autoIndent(
			CharSequence source,
			Spanned dest,
			int dstart,
			int dend) {
		String indent = "";
		int istart = dstart - 1;

		// Find start of this line.
		boolean dataBefore = false;
		int pt = 0;

		for (; istart > -1; --istart) {
			char c = dest.charAt(istart);

			if (c == '\n') {
				break;
			}

			if (c != ' ' && c != '\t') {
				if (!dataBefore) {
					// Indent always after those characters.
					if (c == '{' ||
							c == '+' ||
							c == '-' ||
							c == '*' ||
							c == '/' ||
							c == '%' ||
							c == '^' ||
							c == '=') {
						--pt;
					}

					dataBefore = true;
				}

				// Parenthesis counter.
				if (c == '(') {
					--pt;
				} else if (c == ')') {
					++pt;
				}
			}
		}

		// Copy indent of this line into the next.
		if (istart > -1) {
			char charAtCursor = dest.charAt(dstart);
			int iend;

			for (iend = ++istart; iend < dend; ++iend) {
				char c = dest.charAt(iend);

				// Auto expand comments.
				if (charAtCursor != '\n' &&
						c == '/' &&
						iend + 1 < dend &&
						dest.charAt(iend) == c) {
					iend += 2;
					break;
				}

				if (c != ' ' && c != '\t') {
					break;
				}
			}

			indent += dest.subSequence(istart, iend);
		}

		// Add new indent.
		if (pt < 0) {
			indent += "\t";
		}

		// Append white space of previous line and new indent.
		return source + indent;
	}

	/**
	 * Makes every tab in the lines of {@code [start, start + count]} one
	 * tab width wide.
	 * <p>
	 * Tab stops over the whole text place the tabs of the leading
	 * indentation. Only a tab after other characters gets a
	 * {@link TabWidthSpan}: that span is a ReplacementSpan, which makes
	 * the layout re-measure its line on every draw and reflow on every
	 * edit above it, so the editor keeps as few of them as it can.
	 */
	private void convertTabs(Editable e, int start, int count) {
		int length = e.length();
		int from = IndentTabs.lineStart(e, Math.min(start, length));
		int to = IndentTabs.lineEnd(e, Math.min(start + count, length));
		applyTabStops(e, from, to);
		for (TabWidthSpan span : e.getSpans(from, to, TabWidthSpan.class)) {
			if (e.getSpanStart(span) >= from && e.getSpanEnd(span) <= to) {
				e.removeSpan(span);
			}
		}
		if (tabWidth < 1) {
			return;
		}
		IndentTabs.forEachTabWithoutStop(e, from, to, tabStops.length,
				tab -> e.setSpan(
						new TabWidthSpan(tabWidth),
						tab,
						tab + 1,
						Spannable.SPAN_EXCLUSIVE_EXCLUSIVE));
	}

	/**
	 * Makes the current tab stops, and only those, cover the whole text.
	 * They need to be set again after new text, a new tab width, or an
	 * edit that moved them or put back other stops, such as an undo that
	 * inserts a copy of the text it replaced, spans included. Such an
	 * edit is inside {@code [start, end]}.
	 */
	private void applyTabStops(Editable e, int start, int end) {
		int length = e.length();
		boolean current = true;
		for (IndentTabStop stop : tabStops) {
			if (e.getSpanStart(stop) != 0 || e.getSpanEnd(stop) != length) {
				current = false;
				break;
			}
		}
		// The current stops cover every range, so any other stop in the
		// edited range makes the count differ.
		if (current && e.getSpans(start, end, IndentTabStop.class).length ==
				tabStops.length) {
			return;
		}
		for (IndentTabStop stop : e.getSpans(0, length, IndentTabStop.class)) {
			e.removeSpan(stop);
		}
		for (IndentTabStop stop : tabStops) {
			e.setSpan(stop, 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
		}
	}

	@FunctionalInterface
	public interface OnEditPausedListener {
		void onEditPaused(@NonNull CharSequence text);
	}

	@FunctionalInterface
	public interface OnTextModifiedListener {
		void onTextModified();
	}

	@FunctionalInterface
	public interface CodeCompletionListener {
		void onCodeCompletions(@NonNull List<String> completions, int position);
	}

	@FunctionalInterface
	interface OnTokenized {
		void onTokens(int revision, @NonNull Analysis analysis, @NonNull CharSequence text);
	}

	record Analysis(@NonNull Tokens tokens,
			@NonNull GlslKnowledge knowledge) {
	}

	/**
	 * One tab stop of the editor's tab width, set over the whole text.
	 */
	private static final class IndentTabStop implements TabStopSpan {
		private final int offset;

		private IndentTabStop(int offset) {
			this.offset = offset;
		}

		@Override
		public int getTabStop() {
			return offset;
		}
	}

	private static class TabWidthSpan
			extends ReplacementSpan
			implements LineHeightSpan.WithDensity {
		private final int width;

		private TabWidthSpan(int width) {
			this.width = width;
		}

		@Override
		public int getSize(
				@NonNull Paint paint,
				CharSequence text,
				int start,
				int end,
				Paint.FontMetricsInt fm) {
			return width;
		}

		@Override
		public void draw(
				@NonNull Canvas canvas,
				CharSequence text,
				int start,
				int end,
				float x,
				int top,
				int y,
				int bottom,
				@NonNull Paint paint) {
		}

		@Override
		public void chooseHeight(CharSequence text, int start, int end,
				int spanstartv, int lineHeight,
				Paint.FontMetricsInt fm, TextPaint paint) {
			paint.getFontMetricsInt(fm);
		}

		@Override
		public void chooseHeight(CharSequence text, int start, int end,
				int spanstartv, int lineHeight, Paint.FontMetricsInt fm) {
		}
	}

	static class TokenizeCalculation implements Callable<Analysis> {
		private final String text;
		private final int revision;
		@NonNull
		private final TokenListUpdater updater;
		@NonNull
		private final OnTokenized onTokenized;
		// From call to name, on the executor's thread.
		private Tokens tokens;
		private GlslKnowledge knowledge;

		public TokenizeCalculation(
				int revision,
				@NonNull String text,
				@NonNull TokenListUpdater updater,
				@NonNull OnTokenized onTokenized) {
			this.revision = revision;
			this.text = text;
			this.updater = updater;
			this.onTokenized = onTokenized;
		}

		@Override
		public Analysis call() {
			Knowledge.Builder builder = GlslKnowledge.outline();
			tokens = GlslSyntax.lex(text, Syntax.TEXT_START, 0, builder);
			knowledge = (GlslKnowledge) builder.build();
			// With the names the calculation before read: the main thread
			// waits for this, and name reads the tree after it.
			Analysis analysis = new Analysis(GlslSyntax.named(tokens, text,
					updater.names.colours()), knowledge);
			onTokenized.onTokens(revision, analysis, text);
			return analysis;
		}

		// After call, on the same thread: reads the tree, and colours
		// again only when its names changed, so that nothing flashes.
		void name() {
			Syntax.Names before = updater.names;
			if (tokens == null) {
				return;
			}
			updater.names = GlslSyntax.INSTANCE.names(text, before);
			if (!updater.names.colours().equals(before.colours())) {
				onTokenized.onTokens(revision, new Analysis(GlslSyntax.named(
						tokens, text, updater.names.colours()), knowledge), text);
			}
		}
	}

	static class TokenListUpdater {
		@NonNull
		private final OnTokenized onTokenized;
		@NonNull
		private final ExecutorService executor = Executors.newSingleThreadExecutor();
		@Nullable
		private FutureTask<Analysis> task;
		@Nullable
		private Analysis completed;
		private int revision = -1;
		private int completedRevision = -1;
		// Only on the executor's thread.
		@NonNull
		private Syntax.Names names = Syntax.Names.NONE;

		public TokenListUpdater(@NonNull OnTokenized onTokenized) {
			this.onTokenized = onTokenized;
		}

		@Nullable
		public synchronized Analysis getCompleted(int revision) {
			return revision == completedRevision ? completed : null;
		}

		private synchronized void setCompleted(int revision, @NonNull Analysis analysis) {
			if (revision != this.revision) {
				return;
			}
			completedRevision = revision;
			completed = analysis;
		}

		@NonNull
		public Analysis ensureUpdated(@NonNull CharSequence text, int revision) {
			FutureTask<Analysis> futureTask;
			synchronized (this) {
				if (task == null || revision != this.revision) {
					update(text, revision);
				}
				futureTask = task;
			}
			if (futureTask == null) {
				return NO_ANALYSIS;
			}
			try {
				Analysis analysis = futureTask.get();
				// Named since, if the names changed.
				Analysis named = getCompleted(revision);
				return named != null ? named : analysis;
			} catch (ExecutionException | InterruptedException e) {
				throw new RuntimeException(e);
			}
		}

		public void update(@NonNull CharSequence text, int revision) {
			FutureTask<Analysis> currentTask;
			TokenizeCalculation calculation;
			synchronized (this) {
				if (revision == this.revision && task != null) {
					return;
				}
				currentTask = task;
				this.revision = revision;
				calculation = new TokenizeCalculation(
						revision,
						text.toString(),
						this,
						(tokenRevision, analysis, tokenText) -> {
							setCompleted(tokenRevision, analysis);
							onTokenized.onTokens(tokenRevision, analysis, tokenText);
						});
				task = new FutureTask<>(calculation);
			}
			if (currentTask != null) {
				currentTask.cancel(false);
			}
			executor.submit(task);
			executor.submit(calculation::name);
		}

		public void shutdown() {
			if (task != null) {
				task.cancel(true);
				task = null;
			}
			executor.shutdownNow();
		}
	}
}
