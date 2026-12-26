package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.VertexFacts;

/**
 * What the passes sheet says of the vertex shader shown: what no picture
 * can show, as words that go to the first such vertex, and, of the vertex
 * chosen, its numbers with arrows and what it hands on.
 */
public final class VertexPanel extends LinearLayout {
	/** Who chooses. */
	interface Target {
		/** Choose the vertex at index among all. */
		void choose(int index);

		/** Choose the first of a count: kind is its place in first(). */
		void chooseFirst(int kind);
	}

	// By kind; all in one place, which chooses vertex 0, comes after them.
	private static final int[] COUNTS = {R.string.vertex_nan,
			R.string.vertex_behind, R.string.vertex_depth,
			R.string.vertex_outside, R.string.vertex_one_place};
	private static final int OUTSIDE = 3;
	private static final int ONE_PLACE = 4;

	private final FlowLayout facts;
	private final LinearLayout ids;
	private final LinearLayout values;
	// How to choose, while none is chosen.
	private final TextView tap;
	// One for each count and each note, there all the time: a button under a
	// finger or a reader stays the same while the counts of a running picture
	// change.
	private final TextView[] counts = new TextView[COUNTS.length];
	private final TextView[] notes = new TextView[3];
	private Target target;
	// The name whose width says whether the two numbers fit one line.
	private TextView widest;
	// The numbers are made once, so that an arrow keeps the focus of a
	// screen reader; how many there are.
	private int numbers;
	@Nullable
	private VertexFacts found;
	private int chosen = -1;

	public VertexPanel(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setOrientation(VERTICAL);
		facts = new FlowLayout(context, null);
		facts.setPadding(dp(8), 0, dp(8), 0);
		for (int kind = 0; kind < counts.length; ++kind) {
			counts[kind] = addCount(kind);
		}
		for (int i = 0; i < notes.length; ++i) {
			notes[i] = text("", com.google.android.material.R.attr
					.textAppearanceBodyMedium, com.google.android.material.R
					.attr.colorOnSurfaceVariant);
			notes[i].setPadding(dp(8), dp(4), dp(8), dp(4));
			facts.addView(notes[i]);
		}
		say(null);
		addView(facts, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
		ids = new LinearLayout(context);
		ids.setPadding(dp(10), 0, dp(10), 0);
		addView(ids, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
		tap = text(context.getString(R.string.vertex_tap), com.google.android
				.material.R.attr.textAppearanceBodyMedium, com.google.android
				.material.R.attr.colorOnSurfaceVariant);
		tap.setPadding(dp(16), dp(4), dp(16), dp(4));
		tap.setVisibility(GONE);
		addView(tap, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
		values = new LinearLayout(context);
		values.setOrientation(VERTICAL);
		values.setPadding(dp(16), dp(4), dp(16), dp(4));
		addView(values, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
	}

	void setTarget(@NonNull Target target) {
		this.target = target;
	}

	/** Forget what was said of another vertex shader. */
	void clear() {
		numbers = 0;
		found = null;
		say(null);
		ids.removeAllViews();
		values.removeAllViews();
		tap.setVisibility(GONE);
	}

	/** Say found, and of chosen (-1 for none) what it has. */
	void show(@NonNull VertexFacts found, int chosen) {
		var said = found.chosen() != null &&
				found.chosen().number() == chosen ? found.chosen() : null;
		say(found);
		this.found = found;
		this.chosen = chosen;
		renderIds(found);
		tap.setVisibility(chosen < 0 && numbers > 0 ? VISIBLE : GONE);
		// Until the engine answers, those of the one before stay.
		if (said != null || chosen < 0) {
			renderValues(said);
		}
	}

	// The counts and notes of found, or none.
	private void say(@Nullable VertexFacts found) {
		int[] of = found == null ? new int[4] : new int[]{found.nan(),
				found.behind(), found.depth(), found.outside()};
		for (int kind = 0; kind < of.length; ++kind) {
			say(counts[kind], of[kind] == 0 ? null : getContext().getString(
					COUNTS[kind], count(of[kind])));
		}
		// The line of those outside stays at 0: without it all below would
		// jump, and a screen reader on it would lose its place.
		if (found != null && !found.refused() && found.captured() > 0) {
			say(counts[OUTSIDE], found.nan() == 0 && found.behind() == 0 &&
					found.depth() == 0 && found.outside() == 0
					? getContext().getString(R.string.vertex_inside)
					: getContext().getString(COUNTS[OUTSIDE],
					count(found.outside())));
			counts[OUTSIDE].setClickable(found.outside() > 0);
		}
		say(counts[ONE_PLACE], found == null || !found.onePlace() ? null
				: getContext().getString(COUNTS[ONE_PLACE]));
		long all = found == null ? 0
				: (long) found.vertices() * found.copies();
		say(notes[0], found == null || !found.refused() ? null
				: getContext().getString(R.string.vertex_refused));
		say(notes[1], found == null || found.captured() >= all ? null
				: getContext().getString(R.string.vertex_captured,
						count(found.captured()), count(all)));
		say(notes[2], found == null || found.hidden().isEmpty() ? null
				: getContext().getString(R.string.vertex_hidden,
						TextUtils.join(", ", found.hidden())));
	}

	private static void say(@NonNull TextView view, @Nullable String words) {
		view.setVisibility(words != null ? VISIBLE : GONE);
		if (words != null && !words.contentEquals(view.getText())) {
			view.setText(words);
		}
	}

	@NonNull
	private TextView addCount(int kind) {
		var button = new MaterialButton(getContext(), null,
				androidx.appcompat.R.attr.borderlessButtonStyle);
		button.setAllCaps(false);
		button.setMinHeight(dp(48));
		button.setMinWidth(0);
		button.setMinimumWidth(0);
		button.setPadding(dp(8), 0, dp(8), 0);
		button.setForeground(ContextCompat.getDrawable(getContext(),
				R.drawable.focus_ring));
		button.setTextColor(MaterialColors.getColor(this, kind == OUTSIDE
				? com.google.android.material.R.attr.colorOnSurface
				: androidx.appcompat.R.attr.colorError));
		button.setOnClickListener(v -> {
			if (kind == ONE_PLACE) {
				target.choose(0);
			} else {
				target.chooseFirst(kind);
			}
		});
		facts.addView(button);
		return button;
	}

	// The two numbers GLSL gives a vertex, each with arrows; they reach
	// what no finger hits, and a screen reader has no other way.
	private void renderIds(@NonNull VertexFacts found) {
		int needed = found.refused() || found.captured() == 0 ? 0
				: found.copies() > 1 ? 2 : 1;
		if (needed != numbers) {
			numbers = needed;
			ids.removeAllViews();
			if (needed > 0) {
				addId("gl_VertexID", false);
			}
			if (needed > 1) {
				addId("gl_InstanceID", true);
			}
		}
		int n = found.vertices();
		for (int i = 0; i < ids.getChildCount(); ++i) {
			var number = (TextView) ids.getChildAt(i)
					.findViewById(R.id.vertex_number);
			// Empty, and as high, while none is chosen.
			String said = chosen < 0 ? ""
					: String.valueOf(i == 0 ? chosen % n : chosen / n);
			if (!said.contentEquals(number.getText())) {
				number.setText(said);
			}
		}
	}

	// The two numbers stand side by side where their names fit between the
	// arrows, else one below the other.
	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		boolean stacked = ids.getChildCount() > 1 &&
				(width - ids.getPaddingLeft() - ids.getPaddingRight()) / 2 -
						dp(4) - dp(96) < widest.getPaint().measureText(
						widest.getText().toString());
		ids.setOrientation(stacked ? VERTICAL : HORIZONTAL);
		for (int i = 0; i < ids.getChildCount(); ++i) {
			var params = (LayoutParams) ids.getChildAt(i).getLayoutParams();
			params.width = stacked ? LayoutParams.MATCH_PARENT : 0;
			params.weight = stacked ? 0 : 1;
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	private void addId(@NonNull String name, boolean copies) {
		var box = new LinearLayout(getContext());
		box.setGravity(Gravity.CENTER_VERTICAL);
		box.setBackground(ContextCompat.getDrawable(getContext(),
				R.drawable.background_vertex_id));
		var params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
		params.setMargins(dp(2), dp(4), dp(2), 0);
		box.addView(arrow(R.drawable.ic_chevron_left, getContext().getString(
				R.string.vertex_previous, name), copies, -1));
		var words = new LinearLayout(getContext());
		words.setOrientation(VERTICAL);
		words.setGravity(Gravity.CENTER_HORIZONTAL);
		var label = text(name, com.google.android.material.R.attr
				.textAppearanceLabelSmall,
				com.google.android.material.R.attr.colorOnSurfaceVariant);
		label.setTypeface(Typeface.MONOSPACE);
		widest = label;
		words.addView(label);
		var number = text("", com.google.android.material.R.attr
				.textAppearanceTitleMedium,
				com.google.android.material.R.attr.colorOnSurface);
		number.setId(R.id.vertex_number);
		number.setTypeface(Typeface.MONOSPACE);
		words.addView(number);
		ViewCompat.setScreenReaderFocusable(words, true);
		// Said again when an arrow changed it.
		ViewCompat.setAccessibilityLiveRegion(words,
				ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
		box.addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
		box.addView(arrow(R.drawable.ic_chevron_right, getContext().getString(
				R.string.vertex_next, name), copies, 1));
		ids.addView(box, params);
	}

	// The index by steps on from chosen, around the vertices looked at;
	// the first where none is chosen.
	private static int step(@NonNull VertexFacts found, int chosen, int by) {
		int all = found.captured();
		// Math.floorMod is not on Android 6.
		return chosen < 0 ? 0 : (int) (((chosen + (long) by) % all + all) %
				all);
	}

	// An arrow of the vertex, or of the copy, that goes by one.
	@NonNull
	private Button arrow(int icon, @NonNull String name, boolean copies,
			int direction) {
		var button = new MaterialButton(getContext(), null,
				androidx.appcompat.R.attr.borderlessButtonStyle);
		button.setIconResource(icon);
		button.setIconSize(dp(24));
		button.setIconPadding(0);
		button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
		button.setPadding(dp(12), 0, dp(12), 0);
		button.setMinWidth(dp(48));
		button.setMinimumWidth(dp(48));
		button.setMinHeight(dp(48));
		button.setContentDescription(name);
		button.setForeground(ContextCompat.getDrawable(getContext(),
				R.drawable.focus_ring_round));
		button.setOnClickListener(v -> {
			var at = found;
			if (at != null) {
				target.choose(step(at, chosen,
						direction * (copies ? at.vertices() : 1)));
			}
		});
		button.setLayoutParams(new LayoutParams(dp(48), dp(48)));
		return button;
	}

	private void renderValues(@Nullable VertexFacts.Vertex chosen) {
		var list = chosen != null ? chosen.values()
				: List.<VertexFacts.Value>of();
		while (values.getChildCount() > list.size()) {
			values.removeViewAt(values.getChildCount() - 1);
		}
		float em = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14,
				getResources().getDisplayMetrics());
		int column = 0;
		for (var value : list) {
			column = Math.max(column, value.name().length());
		}
		for (int i = 0; i < list.size(); ++i) {
			var value = list.get(i);
			FlowLayout row = (FlowLayout) values.getChildAt(i);
			if (row == null) {
				row = new FlowLayout(getContext(), null);
				for (int k = 0; k < 2; ++k) {
					var text = text("", com.google.android.material.R.attr
							.textAppearanceBodyMedium,
							com.google.android.material.R.attr.colorOnSurface);
					text.setTypeface(Typeface.MONOSPACE);
					row.addView(text);
				}
				ViewCompat.setScreenReaderFocusable(row, true);
				values.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT,
						LayoutParams.WRAP_CONTENT));
			}
			var name = (TextView) row.getChildAt(0);
			name.setText(value.name());
			name.setMinWidth((int) (em * .6f * (column + 2)));
			name.setTextColor(MaterialColors.getColor(this,
					value.name().startsWith("gl_")
							? androidx.appcompat.R.attr.colorPrimary
							: com.google.android.material.R.attr
									.colorOnSurfaceVariant));
			var said = (TextView) row.getChildAt(1);
			var numbers = numbers(value.values());
			said.setText(TextUtils.join("  ", numbers));
			said.setTextColor(MaterialColors.getColor(this, finite(value.values())
					? com.google.android.material.R.attr.colorOnSurface
					: androidx.appcompat.R.attr.colorError));
		}
	}

	private static boolean finite(@NonNull double[] values) {
		for (double value : values) {
			if (Double.isNaN(value) || Double.isInfinite(value)) {
				return false;
			}
		}
		return true;
	}

	@NonNull
	static List<String> numbers(@NonNull double[] values) {
		var numbers = new ArrayList<String>();
		for (double value : values) {
			numbers.add(number(value));
		}
		return numbers;
	}

	// As short as tells it: whole numbers without a point, all that an int
	// or uint can be, else about four figures.
	@NonNull
	public static String number(double value) {
		String said;
		double size = Math.abs(value);
		if (Double.isNaN(value)) {
			return "NaN";
		} else if (Double.isInfinite(value)) {
			said = value < 0 ? "-\u221e" : "\u221e";
		} else if (value == Math.rint(value) && size < 1e10) {
			said = String.valueOf((long) value);
		} else if (size >= 1e4 || size < 1e-3) {
			said = String.format(Locale.ROOT, "%.2e", value);
		} else {
			int places = size < 10 ? 4 : size < 100 ? 2 : 1;
			said = String.format(Locale.ROOT, "%." + places + "f", value);
		}
		return said.replace('-', '\u2212');
	}

	@NonNull
	private static String count(long count) {
		return NumberFormat.getIntegerInstance().format(count);
	}

	@NonNull
	private TextView text(@NonNull CharSequence words, int appearance,
			int color) {
		var text = new TextView(getContext());
		var value = new TypedValue();
		getContext().getTheme().resolveAttribute(appearance, value, true);
		text.setTextAppearance(value.resourceId);
		text.setTextColor(MaterialColors.getColor(this, color));
		text.setText(words);
		return text;
	}

	private int dp(int dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}
}
