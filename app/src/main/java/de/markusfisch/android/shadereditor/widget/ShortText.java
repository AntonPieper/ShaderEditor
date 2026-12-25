package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.text.BidiFormatter;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * A text of three lines at most that ends with "more" where it is cut or
 * where more follows it elsewhere. A tap opens the rest.
 */
public class ShortText extends AppCompatTextView {
	private static final int LINES = 3;

	private String text = "";
	private boolean more;
	@Nullable
	private OnClickListener open;
	// What the text was fitted to.
	private int fitted = -1;

	public ShortText(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/**
	 * Show text, and "more" at its end if more follows or it does not fit;
	 * open shows all of it.
	 */
	public void show(@NonNull String text, boolean more,
			@NonNull OnClickListener open) {
		this.open = open;
		if (!text.equals(this.text) || more != this.more) {
			this.text = text;
			this.more = more;
			fitted = -1;
			requestLayout();
		}
	}

	@Override
	public CharSequence getAccessibilityClassName() {
		return isClickable()
				? android.widget.Button.class.getName()
				: super.getAccessibilityClassName();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec) -
				getCompoundPaddingLeft() - getCompoundPaddingRight();
		if (width > 0 && width != fitted) {
			fitted = width;
			fit(width);
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	private void fit(int width) {
		CharSequence shown = with(text, more);
		boolean cut = lines(shown, width) > LINES;
		if (cut) {
			// From the end of the third line back, a word at a time.
			Layout all = layout(text, width);
			int end = all.getLineCount() > LINES
					? all.getLineEnd(LINES - 1)
					: text.length();
			do {
				int space = text.lastIndexOf(' ', end - 1);
				end = space > end - 20 ? space : end - 1;
				if (end > 0 && Character.isHighSurrogate(
						text.charAt(end - 1))) {
					--end;
				}
				shown = with(text.substring(0, Math.max(0, end)).trim() +
						"\u2026", true);
			} while (end > 0 && lines(shown, width) > LINES);
		}
		setText(shown);
		boolean opens = more || cut;
		setOnClickListener(opens ? open : null);
		setClickable(opens);
		// Up to Android 7 what is clickable takes no focus by itself.
		setFocusable(opens);
		setMinHeight(opens
				? Math.round(48 * getResources().getDisplayMetrics().density)
				: 0);
	}

	private CharSequence with(String words, boolean ends) {
		if (!ends) {
			return words;
		}
		SpannableStringBuilder all = new SpannableStringBuilder(words);
		if (all.length() > 0) {
			all.append(' ');
		}
		int from = all.length();
		// Isolated, so that it stays at the end of a right-to-left text.
		all.append(BidiFormatter.getInstance().unicodeWrap(
				getContext().getString(R.string.description_more)));
		all.setSpan(new ForegroundColorSpan(MaterialColors.getColor(this,
						androidx.appcompat.R.attr.colorPrimary)), from,
				all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return all;
	}

	private int lines(CharSequence words, int width) {
		return layout(words, width).getLineCount();
	}

	private Layout layout(CharSequence words, int width) {
		return StaticLayout.Builder.obtain(words, 0, words.length(),
						getPaint(), width)
				.setLineSpacing(getLineSpacingExtra(),
						getLineSpacingMultiplier())
				.setIncludePad(getIncludeFontPadding())
				.setBreakStrategy(getBreakStrategy())
				.setHyphenationFrequency(getHyphenationFrequency())
				.build();
	}
}
