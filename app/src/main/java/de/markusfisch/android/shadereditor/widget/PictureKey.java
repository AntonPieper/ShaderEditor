package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;

/**
 * The key of the picture with its present values: the frame rate over the
 * resolution, and the output shown where that is not the result. It draws
 * its words itself: the rate is told twice a second, and has its place kept,
 * so a new one is drawn and lays nothing out. Nor is it announced: it is
 * said when a screen reader asks.
 */
public final class PictureKey extends View {
	private static final Pattern FPS = Pattern.compile("(\\d+) fps");
	private static final String WIDEST = "000 fps";
	// No rate is claimed of a picture that rests.
	private static final String RESTS = "\u2013 fps";

	private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF tile = new RectF();
	private final float dp;
	@Nullable
	private String rate;
	@NonNull
	private String resolution = "";
	@Nullable
	private String shown;
	private boolean paused;
	private boolean wanted;
	private boolean place;

	public PictureKey(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		DisplayMetrics metrics = getResources().getDisplayMetrics();
		dp = metrics.density;
		// Two lines in the height of the row, so they grow only so far, as
		// the words of the bar.
		text.setTextSize(Math.min(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_SP, 11, metrics), 11 * 1.3f * dp));
		text.setTextAlign(Paint.Align.CENTER);
		text.setFontFeatureSettings("tnum");
		text.setColor(MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOnSurface));
		ground.setColor(MaterialColors.getColor(this,
				com.google.android.material.R.attr
						.colorSurfaceContainerHighest));
		// Over the ground, which hides what is behind it.
		setForeground(AppCompatResources.getDrawable(context,
				R.drawable.ripple_button_wide));
		ViewCompat.setTooltipText(this, context.getText(R.string.picture));
	}

	/**
	 * Count its place also while it is not there, so that nothing beside it
	 * changes its width when a picture comes or goes.
	 */
	public void keepPlace() {
		place = true;
	}

	/** The width that is its own, 0 where it never comes. */
	public int place() {
		return place ? usualWidth() : 0;
	}

	/** Take whether a picture runs that the key can be of. */
	public void setWanted(boolean wanted) {
		if (wanted != this.wanted) {
			this.wanted = wanted;
			setVisibility(wanted ? VISIBLE : GONE);
		}
	}

	public boolean isWanted() {
		return wanted;
	}

	/** Take the frame rate, or the word in its place, null for none. */
	public void setRate(@Nullable String rate) {
		if (!TextUtils.equals(rate, this.rate)) {
			this.rate = rate;
			invalidate();
		}
	}

	public void setPaused(boolean paused) {
		if (paused != this.paused) {
			this.paused = paused;
			invalidate();
		}
	}

	public void setResolution(@NonNull CharSequence resolution) {
		if (!TextUtils.equals(resolution, this.resolution)) {
			this.resolution = resolution.toString();
			changed();
		}
	}

	/** Take the name of the output shown, null for the result. */
	public void setShown(@Nullable String shown) {
		if (!TextUtils.equals(shown, this.shown)) {
			this.shown = shown;
			changed();
		}
	}

	// Another width is asked for only where there is one.
	private void changed() {
		if (width() != getMeasuredWidth()) {
			requestLayout();
		}
		invalidate();
	}

	/** Its width but for the name of an output, which comes and goes. */
	public int usualWidth() {
		return Math.max(getSuggestedMinimumWidth(),
				Math.round(text.measureText(WIDEST) + around()));
	}

	/** The width it takes where it is shown. */
	public int width() {
		return Math.max(usualWidth(), Math.min(
				Math.round(text.measureText(values()) + around()),
				getResources().getDimensionPixelSize(
						R.dimen.picture_key_max_width)));
	}

	// The ground beside the words, and the gap beside that.
	private float around() {
		return 2 * (5 + 2) * dp;
	}

	@NonNull
	private String values() {
		return shown == null ? resolution : resolution + " \u00b7 " + shown;
	}

	@NonNull
	private String rate() {
		return !paused && rate != null && FPS.matcher(rate).matches()
				? rate : RESTS;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		setMeasuredDimension(resolveSize(width(), widthSpec),
				getDefaultSize(getSuggestedMinimumHeight(), heightSpec));
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		super.onDraw(canvas);
		float middle = getHeight() / 2f;
		float half = Math.min(middle, 18 * dp);
		tile.set(2 * dp, middle - half, getWidth() - 2 * dp, middle + half);
		canvas.drawRoundRect(tile, 9 * dp, 9 * dp, ground);
		Paint.FontMetrics font = text.getFontMetrics();
		float x = getWidth() / 2f;
		canvas.drawText(rate(), x, middle - font.descent, text);
		canvas.drawText(TextUtils.ellipsize(values(), text,
				getWidth() - around() + 1, TextUtils.TruncateAt.END)
				.toString(), x, middle - font.ascent, text);
	}

	/** "Picture: 58 fps, 1/2", for a list. */
	@NonNull
	public String words() {
		return getContext().getString(R.string.picture_now, rate(), values());
	}

	/** "Picture, 58 frames a second, resolution 1/2, showing ink". */
	@NonNull
	public String spoken() {
		Context context = getContext();
		List<String> says = new ArrayList<>();
		says.add(context.getString(R.string.picture));
		Matcher fps = FPS.matcher(rate != null ? rate : "");
		if (paused) {
			says.add(context.getString(R.string.passes_paused));
		} else if (fps.matches()) {
			says.add(context.getString(R.string.passes_chip_rate,
					Integer.parseInt(fps.group(1))));
		} else if (rate != null) {
			says.add(rate);
		}
		says.add(context.getString(R.string.a11y_resolution, resolution));
		if (shown != null) {
			says.add(context.getString(R.string.passes_showing, shown));
		}
		return TextUtils.join(", ", says);
	}

	@Override
	public void onInitializeAccessibilityNodeInfo(
			AccessibilityNodeInfo info) {
		super.onInitializeAccessibilityNodeInfo(info);
		info.setClassName(Button.class.getName());
		info.setContentDescription(spoken());
	}
}
