package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextPaint;
import android.text.style.TextAppearanceSpan;
import android.util.TypedValue;

import androidx.core.content.ContextCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.highlighter.Highlight;
import de.markusfisch.android.shadereditor.syntax.Style;

// Every colour, size and stroke of a CodeView, read from resources and the
// theme in one place, and the metrics of its font. Changing the font or a size
// invalidates every LineLayout made before.
final class CodeAppearance {
	private static final String PRINTABLE;

	static {
		StringBuilder sb = new StringBuilder();
		for (char c = 0x20; c < 0x7f; ++c) {
			sb.append(c);
		}
		PRINTABLE = sb.toString();
	}

	final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	final int[] styleColors = new int[Style.values().length];
	final int textColor;
	final int lineNumberColor;
	// Of a function that can be folded, and of a folded one.
	final int foldableColor;
	final int foldedColor;
	final int foldChipColor;
	final int errorColor;
	final int warningColor;
	// Of a missing ';' in the row.
	final int hintColor;
	// Of the bar and the number of a line with an error.
	final int markColor;
	final float markWidth;
	// Of the wavy line under the token the syntax trees place an error
	// at, in markColor: how high it is, and each of its strokes as wide.
	final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	final float wave;
	// Of the row under a line that shows the messages of its errors,
	// whose text is in markColor.
	final TextPaint rowPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	final int rowColor;
	// Of the fix a row offers, a text button on a line of its own: its
	// label, its fill while pressed and how high that is, the height of
	// its line and where the label's baseline is in it, the space
	// between it and the text above, and the space beside its label.
	final TextPaint fixPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	final int fixPressedColor;
	float fixPressedHeight;
	int fixHeight;
	float fixBaseline;
	final int fixInset;
	final float fixPadding;
	// Between two fixes side by side, and between two lines of fixes
	// when they do not fit side by side.
	final float fixGap;
	final int fixLineGap;
	// Of things that float, such as the shadow of dragged text, and the
	// hairline around them.
	final int cardColor;
	final int cardOutlineColor;
	final float hairline;
	final float rowPadding;
	final int rowPaddingVertical;
	int rowLineHeight;
	int rowBaseline;
	// The widest a row is, from where the text of the code starts.
	final float rowMaxWidth;
	final float corner;
	final float tapTarget;
	final int selectionColor;
	final int foundColor;
	final int caretColor;
	final int handleColor;
	final float caretWidth;
	final float underline;
	final float padding;
	int tabWidth = 4;
	// Where the rows of a line end that wraps; 0 where none does.
	int wrapWidth;
	float charWidth;
	float digitWidth;
	int lineHeight;
	int baseline;
	// The sizes of the row's text and the label of its fix, and the
	// heights of their lines and of a pressed fix, at the code's
	// default size; measureRow scales them with the code's.
	private final float rowTextSize;
	private final float rowLine;
	private final float fixTextSize;
	private final float fixLine;
	private final float fixPressed;
	// Whether every printable ASCII character has the same width.
	boolean monospace;
	// MonoGlyphs from Android 12 on, if the font allows; null else.
	Object glyphs;

	CodeAppearance(Context context) {
		Resources res = context.getResources();
		for (Style style : Style.values()) {
			styleColors[style.ordinal()] = ContextCompat.getColor(context,
					Highlight.colorOf(style));
		}
		textColor = ContextCompat.getColor(context, R.color.editor_text);
		lineNumberColor = ContextCompat.getColor(context,
				R.color.editor_line_numbers);
		foldableColor = ContextCompat.getColor(context,
				R.color.code_line_number_foldable);
		foldedColor = MaterialColors.getColor(context,
				androidx.appcompat.R.attr.colorPrimary, lineNumberColor);
		foldChipColor = ContextCompat.getColor(context, R.color.code_fold);
		errorColor = ContextCompat.getColor(context, R.color.syntax_error);
		warningColor = ContextCompat.getColor(context,
				R.color.syntax_warning);
		hintColor = ContextCompat.getColor(context, R.color.se_warning);
		markColor = MaterialColors.getColor(context,
				androidx.appcompat.R.attr.colorError, errorColor);
		markWidth = res.getDimension(R.dimen.editor_mark_width);
		rowColor = MaterialColors.getColor(context,
				com.google.android.material.R.attr.colorSurface, textColor);
		cardColor = MaterialColors.getColor(context, com.google.android
				.material.R.attr.colorSurfaceContainerHigh, rowColor);
		cardOutlineColor = MaterialColors.getColor(context, com.google
				.android.material.R.attr.colorOutlineVariant, lineNumberColor);
		hairline = res.getDimension(R.dimen.se_hairline);
		TypedValue body = new TypedValue();
		if (context.getTheme().resolveAttribute(com.google.android.material
				.R.attr.textAppearanceBodyMedium, body, true)) {
			new TextAppearanceSpan(context, body.resourceId)
					.updateMeasureState(rowPaint);
		}
		rowPaint.setColor(markColor);
		rowTextSize = rowPaint.getTextSize();
		rowLine = res.getDimension(R.dimen.editor_row_line_height);
		rowPadding = res.getDimension(R.dimen.editor_padding);
		rowPaddingVertical = res.getDimensionPixelSize(
				R.dimen.editor_row_padding_vertical);
		rowMaxWidth = res.getDimension(R.dimen.editor_row_max_width);
		corner = res.getDimension(R.dimen.se_corner);
		tapTarget = res.getDimension(R.dimen.se_tap_target);
		caretColor = ContextCompat.getColor(context, R.color.editor_caret);
		selectionColor = ContextCompat.getColor(context,
				R.color.code_selection);
		foundColor = ContextCompat.getColor(context, R.color.code_match);
		TypedArray a = context.obtainStyledAttributes(new int[]{
				androidx.appcompat.R.attr.colorPrimary});
		try {
			handleColor = a.getColor(0, caretColor);
		} finally {
			a.recycle();
		}
		TypedValue label = new TypedValue();
		if (context.getTheme().resolveAttribute(com.google.android.material
				.R.attr.textAppearanceLabelLarge, label, true)) {
			new TextAppearanceSpan(context, label.resourceId)
					.updateMeasureState(fixPaint);
		}
		fixPaint.setColor(handleColor);
		// 12 % of the accent, as the library's text button when pressed.
		fixPressedColor = (handleColor & 0xffffff) | 0x1f000000;
		fixTextSize = fixPaint.getTextSize();
		fixLine = res.getDimension(R.dimen.editor_fix_height);
		fixPressed = res.getDimension(R.dimen.editor_fix_pressed_height);
		fixInset = res.getDimensionPixelSize(R.dimen.editor_fix_inset);
		fixPadding = res.getDimension(R.dimen.editor_fix_padding);
		fixGap = res.getDimension(R.dimen.editor_fix_gap);
		fixLineGap = res.getDimensionPixelSize(R.dimen.editor_fix_line_gap);
		caretWidth = res.getDimension(R.dimen.editor_caret_width);
		underline = res.getDimension(R.dimen.editor_composing_underline);
		wave = res.getDimension(R.dimen.editor_error_wave);
		wavePaint.setStyle(Paint.Style.STROKE);
		wavePaint.setStrokeWidth(underline);
		wavePaint.setColor(markColor);
		padding = res.getDimension(R.dimen.editor_padding);
		paint.setTypeface(Typeface.MONOSPACE);
		paint.setTextSize(res.getDimension(R.dimen.editor_text_size));
		measure();
	}

	// The row's text, and the label of its fix, is as large as the code
	// when the code is larger than their text appearances, so that the
	// message under a line reads at the size the line does.
	private void measureRow() {
		float scale = Math.max(1, paint.getTextSize() / rowTextSize);
		rowPaint.setTextSize(rowTextSize * scale);
		// Lines of 20 sp, as BodyMedium's, each baseline in the middle of
		// its line; more if the font needs more.
		Paint.FontMetricsInt rowMetrics = rowPaint.getFontMetricsInt();
		int rowText = rowMetrics.descent - rowMetrics.ascent;
		rowLineHeight = Math.max(rowText, Math.round(rowLine * scale));
		rowBaseline = (rowLineHeight - rowText) / 2 - rowMetrics.ascent;
		fixPaint.setTextSize(fixTextSize * scale);
		// LabelLarge's line of 20 sp, as the row's lines.
		Paint.FontMetricsInt fixMetrics = fixPaint.getFontMetricsInt();
		int fixText = fixMetrics.descent - fixMetrics.ascent;
		fixHeight = Math.max(fixText, Math.round(fixLine * scale));
		fixBaseline = (fixHeight - fixText) / 2f - fixMetrics.ascent;
		// 32 dp, centred on the label's line: as far below it as the
		// row's padding; more where large text makes the line higher.
		fixPressedHeight = Math.max(fixPressed,
				fixHeight + 2 * rowPaddingVertical);
	}

	// How much larger than the text a heading of so many marks is.
	static float headingScale(int level) {
		return 1.5f - .15f * Math.min(3, level);
	}

	// runs may be null for no colours.
	LineLayout layout(String text, LineStyles.Runs runs) {
		if (wrapWidth > 0 && text.length() <= LineLayout.LONG) {
			return new WrappedLineLayout(text, runs, this);
		}
		return text.length() > LineLayout.LONG ||
				(monospace && Columns.isSimple(text))
				? new MonoLineLayout(text, runs, this)
				: new PlatformLineLayout(text, runs, this);
	}

	void measure() {
		measureRow();
		Paint.FontMetricsInt fm = paint.getFontMetricsInt();
		lineHeight = fm.descent - fm.ascent;
		baseline = -fm.ascent;
		float[] widths = new float[PRINTABLE.length()];
		paint.getTextWidths(PRINTABLE, widths);
		charWidth = widths[0];
		monospace = true;
		for (float width : widths) {
			monospace &= Math.abs(width - charWidth) < .01f;
		}
		digitWidth = 0;
		for (int digit = '0'; digit <= '9'; ++digit) {
			digitWidth = Math.max(digitWidth, widths[digit - 0x20]);
		}
		glyphs = monospace && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
				? MonoGlyphs.of(paint, PRINTABLE, charWidth)
				: null;
	}
}
