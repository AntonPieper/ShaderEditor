package de.markusfisch.android.shadereditor.widget;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.PassLine;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// A share typed, as quality and the size of a pass take it.
public final class ShareRules {
	private static final Pattern BY = Pattern.compile(
			// The Cyrillic letter looks the same as x.
			"[x×*\u0445]",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Pattern PIXELS = Pattern.compile(
			"(\\d+)" + BY + "(\\d+)", BY.flags());
	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
	private static final BigDecimal THREE = BigDecimal.valueOf(3);
	// Longer than any number that is meant: it keeps the arithmetic small.
	private static final int LONGEST = 20;

	private ShareRules() {
	}

	// What text says as a decimal of at most six digits: 0.4, 0,4, 40 %,
	// 2/5, or a bare 3 to 100 as per cent, as a number keyboard may lack
	// both signs; null when it says none.
	@Nullable
	static BigDecimal parse(@NonNull String text) {
		String t = NumberDialog.plain(text);
		if (t.length() > LONGEST) {
			return null;
		}
		try {
			BigDecimal share;
			int slash = t.indexOf('/');
			if (slash >= 0) {
				share = number(t.substring(0, slash)).divide(
						number(t.substring(slash + 1)), 6,
						RoundingMode.HALF_UP);
			} else if (t.endsWith("%")) {
				share = number(t.substring(0, t.length() - 1))
						.divide(HUNDRED);
			} else {
				share = number(t);
				if (share.compareTo(THREE) >= 0 &&
						share.compareTo(HUNDRED) <= 0) {
					share = share.divide(HUNDRED);
				}
			}
			return share.setScale(6, RoundingMode.HALF_UP)
					.stripTrailingZeros();
		} catch (NumberFormatException | ArithmeticException e) {
			return null;
		}
	}

	private static boolean isShare(@Nullable BigDecimal share) {
		return share != null && share.signum() > 0 &&
				share.compareTo(BigDecimal.ONE) <= 0;
	}

	// Digits and a point only: an exponent would ask for any length.
	private static BigDecimal number(String text) {
		String t = text.trim();
		if (!t.matches("\\d*\\.?\\d+|\\d+\\.")) {
			throw new NumberFormatException(t);
		}
		return new BigDecimal(t);
	}

	/** A quality that is none of the chips, as it is read. */
	@NonNull
	public static String label(float quality) {
		return new BigDecimal(Float.toString(quality))
				.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
				.toPlainString();
	}

	// The picture behind context, of at least a pixel; null before it is
	// laid out.
	@Nullable
	private static View picture(Context context) {
		View picture = context instanceof Activity activity
				? activity.findViewById(R.id.preview)
				: null;
		return picture != null && picture.getWidth() > 0 ? picture : null;
	}

	private static NumberDialog.Reading tooLarge(Context context, long width,
			long height, int max) {
		return new NumberDialog.Reading(null, context.getString(
				R.string.number_too_large, width, height, max));
	}

	// The render quality, 0.01 to 2, on a device of textures up to max.
	record Quality(int max) implements NumberDialog.Rule {
		@NonNull
		@Override
		public NumberDialog.Reading read(@NonNull Context context,
				@NonNull String text) {
			BigDecimal share = parse(text);
			if (share == null || share.compareTo(new BigDecimal("0.01")) < 0
					|| share.compareTo(BigDecimal.valueOf(2)) > 0) {
				return new NumberDialog.Reading(null,
						context.getString(R.string.number_quality_range));
			}
			float quality = share.floatValue();
			String value = String.valueOf(quality);
			View picture = picture(context);
			if (picture == null) {
				return new NumberDialog.Reading(value, "");
			}
			int width = Math.round(picture.getWidth() * quality);
			int height = Math.round(picture.getHeight() * quality);
			if (width > max || height > max) {
				return tooLarge(context, width, height, max);
			}
			return new NumberDialog.Reading(value, context.getString(
					R.string.passes_size, Math.max(1, width),
					Math.max(1, height)));
		}
	}

	// The size of the pass of file at quality: a share up to 1 or pixels,
	// as the property of its target line; the share is of of, null for the
	// picture.
	record PassSize(String file, float quality, int max, RenderPlan.Target of)
			implements NumberDialog.Rule {
		@NonNull
		@Override
		public NumberDialog.Reading read(@NonNull Context context,
				@NonNull String text) {
			Matcher pixels = PIXELS.matcher(text);
			if (pixels.matches() && text.length() <= LONGEST) {
				long width = Long.parseLong(pixels.group(1));
				long height = Long.parseLong(pixels.group(2));
				if (width > max || height > max) {
					return tooLarge(context, width, height, max);
				} else if (width > 0 && height > 0) {
					return new NumberDialog.Reading(
							"size=" + width + "x" + height, context.getString(
							R.string.passes_size, (int) width, (int) height));
				}
			}
			// Of both axes, or by axis.
			String[] axes = BY.split(text, 3);
			BigDecimal x = parse(axes.length > 2 ? text : axes[0]);
			BigDecimal y = axes.length == 1 ? x : parse(axes[1]);
			if (!isShare(x) || !isShare(y)) {
				return new NumberDialog.Reading(null,
						context.getString(R.string.number_size_range));
			}
			var scale = new RenderPlan.Scale(x.doubleValue(), y.doubleValue());
			String value = PassLine.scaleProperty(scale);
			View picture = picture(context);
			if (picture == null) {
				return new NumberDialog.Reading(value, "");
			}
			var render = RenderPlan.Size.project(picture.getWidth(),
					Math.max(1, picture.getHeight()), quality,
					Integer.MAX_VALUE).value();
			var size = RenderPlan.Target.share(scale, of)
					.size(render);
			return new NumberDialog.Reading(value, context.getString(
					R.string.passes_size, size.width(), size.height()));
		}
	}
}
