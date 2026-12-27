package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.appcompat.widget.TooltipCompat;

import de.markusfisch.android.shadereditor.navigation.NameCut;

/**
 * A file's or folder's name on one line, shortened in its middle where
 * it does not fit, its start and its end kept, the ending whole
 * ({@link NameCut}): "A very long sket…at sunset.frag". Set the name
 * with {@link #setName}; text set otherwise is shown as a text view
 * shows it. TalkBack hears the whole name, and where
 * {@link #setWholeOnLongPress} asks for it, a long press shows it.
 * On two lines, a name of one word that is a little too wide for them is
 * set just small enough, as by {@link WholeWordsTextView}; one that is
 * far too wide takes both lines and is cut in the second.
 */
public class FileNameView extends AppCompatTextView {
	@Nullable
	private String name;
	// The name as it was given, with the marks of a search.
	private CharSequence given;
	private boolean wholeOnLongPress;
	// Cut at the end by the view's own ellipsis instead of in the middle.
	private boolean cutsAtEnd;
	// On two lines where one does not hold it, parted before the ending.
	private boolean twoLines;
	// Whole on the lines the view may have, as Android breaks them.
	private boolean wraps;
	// The text size asked for, where the name may be set smaller.
	private float size;

	public FileNameView(@NonNull Context context) {
		super(context);
	}

	public FileNameView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public FileNameView(@NonNull Context context,
			@Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	/** Show name, cut to the room there is as the class says. */
	public void setName(@Nullable CharSequence name) {
		super.setText(name, BufferType.NORMAL);
		// After the text, which forgets the name of text set otherwise.
		this.name = name != null ? name.toString() : null;
		given = name;
		requestLayout();
	}

	/** The whole name shown, or null when the text is not a name. */
	@Nullable
	public String getName() {
		return name;
	}

	/**
	 * Cut the name at its end where it does not fit, as the last thing
	 * that gives way in a crowded toolbar, instead of in its middle.
	 */
	public void setCutsAtEnd(boolean atEnd) {
		if (cutsAtEnd != atEnd) {
			cutsAtEnd = atEnd;
			requestLayout();
		}
	}

	/**
	 * Let the name stand on two lines where one does not hold it, the
	 * second starting with the ending ({@link NameCut#wrapped}), as
	 * under a tile's picture. Set the lines of the view to two.
	 */
	public void setTwoLines(boolean two) {
		if (twoLines != two) {
			twoLines = two;
			if (two) {
				size = getTextSize();
			}
			requestLayout();
		}
	}

	/**
	 * Let the name run on over the view's lines, broken anywhere, and cut
	 * it in its middle only where they do not hold it.
	 */
	public void setWraps(boolean wraps) {
		if (this.wraps != wraps) {
			this.wraps = wraps;
			requestLayout();
		}
	}

	/**
	 * Show the whole name in a tooltip on a long press while it is
	 * cut; for a name with no long press of its own, as a title.
	 */
	public void setWholeOnLongPress(boolean whole) {
		wholeOnLongPress = whole;
	}

	@Override
	public void setText(CharSequence text, BufferType type) {
		// Text that is not a name is not cut.
		name = null;
		super.setText(text, type);
	}

	@Override
	public void onInitializeAccessibilityNodeInfo(
			@NonNull AccessibilityNodeInfo info) {
		super.onInitializeAccessibilityNodeInfo(info);
		if (name != null) {
			info.setText(name);
		}
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		String whole = name;
		// Where the width is not limited, as in a row that scrolls, a
		// maximum width set limits it.
		int width = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
				? MeasureSpec.getSize(widthSpec)
				: getMaxWidth();
		if (whole != null && width > 0 && width < Integer.MAX_VALUE) {
			// Rounded down, so that what is measured to fit is never
			// cut once more by the view's own ellipsis.
			float room = width -
					getCompoundPaddingLeft() - getCompoundPaddingRight() - 1;
			NameCut.Fits fits = wraps
					? text -> lines(text, (int) room + 1) <= getMaxLines()
					: text -> getPaint().measureText(text) <= room;
			if (twoLines) {
				float wanted = fitting(whole, room);
				if (wanted != getTextSize()) {
					setTextSize(TypedValue.COMPLEX_UNIT_PX, wanted);
				}
			}
			String shown = cutsAtEnd
					? whole
					: twoLines
					? NameCut.wrapped(whole, fits)
					: NameCut.cut(whole, fits);
			if (!TextUtils.equals(shown, getText())) {
				super.setText(marked(given, shown), BufferType.NORMAL);
				name = whole;
			}
			if (wholeOnLongPress) {
				TooltipCompat.setTooltipText(this,
						shown.equals(whole) && fits.fits(whole)
								? null
								: whole);
			}
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	// Broken as the view breaks it: else a name taken to fit may need one
	// line more, and the view cuts its end off.
	private int lines(String text, int room) {
		return StaticLayout.Builder.obtain(text, 0, text.length(), getPaint(),
						Math.max(1, room))
				.setBreakStrategy(getBreakStrategy())
				.setHyphenationFrequency(getHyphenationFrequency())
				.build().getLineCount();
	}

	// The largest size, down to three quarters, at which a name without a
	// space, which has no second line to go to, is not cut; else the size
	// asked for, and it is cut as ever.
	private float fitting(String whole, float room) {
		if (whole.indexOf(' ') < 0) {
			TextPaint paint = new TextPaint(getPaint());
			String ending = NameCut.ending(whole);
			String parted = whole.substring(0,
					whole.length() - ending.length()) + "\n" + ending;
			for (float at = size; at >= size * 3 / 4; --at) {
				paint.setTextSize(at);
				NameCut.Fits fits = text -> paint.measureText(text) <= room;
				String shown = NameCut.wrapped(whole, fits);
				if (shown.equals(whole) || shown.equals(parted)) {
					return at;
				}
			}
		}
		return size;
	}

	// shown with the marks of the name given, which it is whole or on two
	// lines; a name that is cut has none.
	private static CharSequence marked(CharSequence given, String shown) {
		SpannableStringBuilder text = new SpannableStringBuilder(given);
		int at = shown.indexOf('\n');
		int end = at + given.length() - shown.length() + 1;
		if (at > -1 && at <= end && end <= given.length()) {
			text.replace(at, end, "\n");
		}
		return TextUtils.equals(text, shown) ? text : shown;
	}
}
