package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.color.MaterialColors;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.LineTools;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;

/**
 * The tools of a Markdown text as keys in a row at the keyboard, or words to
 * put in, in their place: under a description, and in a comment of the code.
 */
public final class MarkdownKeys {
	private static final float OFF = .38f;

	private final LinearLayout row;
	private final Context context;
	private final float density;
	private final boolean besideCode;
	private final Consumer<MarkdownTool> use;
	private int width;
	@Nullable
	private View tag;

	/**
	 * @param besideCode whether the sign for code means something else in
	 *                   that row
	 */
	public MarkdownKeys(@NonNull LinearLayout row, boolean besideCode,
			@NonNull Consumer<MarkdownTool> use) {
		this.row = row;
		this.besideCode = besideCode;
		this.use = use;
		context = row.getContext();
		density = context.getResources().getDisplayMetrics().density;
		width = Math.round(48 * density);
	}

	/** Show tools, behind a key for a parameter with ask, if not null. */
	public void showTools(@NonNull Collection<MarkdownTool> tools,
			@Nullable Runnable ask) {
		row.removeAllViews();
		tag = null;
		if (ask != null) {
			tag = letter("@");
			tag.setContentDescription(context.getString(
					R.string.write_parameter));
			tag.setOnClickListener(v -> ask.run());
			add(tag, width);
		}
		for (MarkdownTool tool : tools) {
			View button = switch (tool) {
				case HEADING -> letter("H");
				case BOLD -> letter("B");
				case LIST -> sign(R.drawable.ic_list);
				case LINK -> sign(R.drawable.ic_link);
				case CODE -> besideCode ? quoted()
						: sign(R.drawable.ic_code);
			};
			button.setContentDescription(context.getString(switch (tool) {
				case HEADING -> R.string.write_heading;
				case BOLD -> R.string.write_bold;
				case LIST -> R.string.write_list;
				case LINK -> R.string.write_link;
				case CODE -> R.string.write_code;
			}));
			button.setTag(tool);
			button.setOnClickListener(v -> use.accept(tool));
			// Said as on or off.
			ViewCompat.setAccessibilityDelegate(button,
					new AccessibilityDelegateCompat() {
				@Override
				public void onInitializeAccessibilityNodeInfo(
						@NonNull View host,
						@NonNull AccessibilityNodeInfoCompat info) {
					super.onInitializeAccessibilityNodeInfo(host, info);
					info.setClassName(android.widget.ToggleButton.class
							.getName());
					info.setCheckable(true);
					info.setChecked(host.isActivated());
					// Of a toggle it says the text as its state: a letter
					// would be said for on and off.
					info.setText(null);
				}
			});
			add(button, width);
		}
	}

	/** Show the tools for several selected lines, each doing run. */
	public void showLines(@NonNull Consumer<LineTools.Act> run) {
		row.removeAllViews();
		tag = null;
		for (LineTools.Act act : LineTools.Act.values()) {
			View key = switch (act) {
				case COMMENT -> letter("//");
				case OUTDENT -> sign(R.drawable.ic_indent_less);
				case INDENT -> sign(R.drawable.ic_indent_more);
				case UP -> sign(R.drawable.ic_keyboard_arrow_up);
				case DOWN -> sign(R.drawable.ic_keyboard_arrow_down);
			};
			key.setContentDescription(context.getString(switch (act) {
				case COMMENT -> R.string.comment_out;
				case OUTDENT -> R.string.a11y_lines_outdent;
				case INDENT -> R.string.a11y_lines_indent;
				case UP -> R.string.a11y_lines_up;
				case DOWN -> R.string.a11y_lines_down;
			}));
			key.setTag(act);
			key.setOnClickListener(v -> run.accept(act));
			add(key, width);
		}
	}

	/** Light the sign of comments while all the lines are commented out,
	 * and grey what cannot be done. */
	public void setLines(@NonNull LineTools.State state) {
		for (LineTools.Act act : LineTools.Act.values()) {
			View key = row.findViewWithTag(act);
			boolean usable = switch (act) {
				case UP -> state.up();
				case DOWN -> state.down();
				default -> true;
			};
			key.setEnabled(usable);
			key.setAlpha(usable ? 1 : OFF);
			if (act == LineTools.Act.COMMENT) {
				key.setVisibility(state.commentable()
						? View.VISIBLE : View.GONE);
				key.setActivated(state.commented());
				key.setContentDescription(context.getString(state.commented()
						? R.string.comment_in : R.string.comment_out));
			}
		}
	}

	/** Whether the tools for lines show. */
	public boolean holdsLines() {
		return row.getChildCount() > 0 && row.getChildAt(0).getTag()
				instanceof LineTools.Act;
	}

	/** Light the tools that are on, and grey those that can do nothing. */
	public void setOn(@NonNull Set<MarkdownTool> on,
			@NonNull Set<MarkdownTool> usable) {
		for (int i = 0; i < row.getChildCount(); ++i) {
			View key = row.getChildAt(i);
			if (key.getTag() instanceof MarkdownTool tool) {
				key.setActivated(on.contains(tool));
				key.setEnabled(usable.contains(tool));
				key.setAlpha(usable.contains(tool) ? 1 : OFF);
			}
		}
	}

	/** Grey the key for a parameter where none is left. */
	public void setTag(boolean enabled) {
		if (tag != null) {
			tag.setEnabled(enabled);
			tag.setAlpha(enabled ? 1 : OFF);
		}
	}

	public void showWords(@NonNull List<String> words,
			@NonNull Consumer<String> put) {
		row.removeAllViews();
		tag = null;
		int side = Math.round(12 * density);
		for (String word : words) {
			TextView button = button(new TextView(context));
			button.setText(word.equals(MarkdownTool.ADDRESS)
					? word + "\u2026" : word);
			if (besideCode) {
				button.setTypeface(Typeface.MONOSPACE);
			}
			button.setPadding(side, 0, side, 0);
			button.setOnClickListener(v -> put.accept(word));
			add(button, ViewGroup.LayoutParams.WRAP_CONTENT);
		}
	}

	/** How many tools show; none while words do. */
	public int count() {
		int count = row.getChildCount();
		if (count == 0) {
			return 0;
		}
		Object last = row.getChildAt(count - 1).getTag();
		return last instanceof MarkdownTool || last instanceof LineTools.Act
				? count : 0;
	}

	/** Take how wide each tool is; returns whether that changed any. */
	public boolean setWidth(int width) {
		this.width = width;
		boolean changed = false;
		for (int i = 0; i < count(); ++i) {
			View key = row.getChildAt(i);
			ViewGroup.LayoutParams params = key.getLayoutParams();
			if (params.width != width) {
				params.width = width;
				key.setLayoutParams(params);
				changed = true;
			}
		}
		return changed;
	}

	private TextView letter(String letter) {
		// A button to TalkBack, with no style of the theme.
		TextView button = button(new Button(context, null, 0));
		button.setText(letter);
		button.setTypeface(Typeface.DEFAULT_BOLD);
		// A sign, as large as the others at every font size.
		button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
		return button;
	}

	private TextView quoted() {
		TextView button = letter("`a`");
		button.setTypeface(Typeface.MONOSPACE);
		button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
		return button;
	}

	private ImageButton sign(int icon) {
		ImageButton button = new ImageButton(context);
		button.setImageResource(icon);
		ImageViewCompat.setImageTintList(button, colors());
		button.setBackground(ground());
		return button;
	}

	private TextView button(TextView button) {
		button.setGravity(Gravity.CENTER);
		button.setTextColor(colors());
		button.setBackground(ground());
		button.setClickable(true);
		button.setFocusable(true);
		return button;
	}

	private void add(View button, int width) {
		row.addView(button, new LinearLayout.LayoutParams(width,
				ViewGroup.LayoutParams.MATCH_PARENT));
	}

	private ColorStateList colors() {
		return new ColorStateList(new int[][]{
				{android.R.attr.state_activated}, {}}, new int[]{
				color(com.google.android.material.R.attr.colorOnPrimary),
				color(com.google.android.material.R.attr.colorOnSurface)});
	}

	// Filled where the tool is on, and seen to be pressed or focused.
	private Drawable ground() {
		GradientDrawable on = new GradientDrawable();
		on.setColor(color(androidx.appcompat.R.attr.colorPrimary));
		on.setCornerRadius(12 * density);
		on.setStroke(Math.round(4 * density), 0);
		GradientDrawable focused = new GradientDrawable();
		focused.setColor(color(
				androidx.appcompat.R.attr.colorControlHighlight));
		focused.setCornerRadius(12 * density);
		StateListDrawable ground = new StateListDrawable();
		ground.addState(new int[]{android.R.attr.state_activated}, on);
		ground.addState(new int[]{android.R.attr.state_pressed}, focused);
		ground.addState(new int[]{android.R.attr.state_focused}, focused);
		return ground;
	}

	private int color(int attribute) {
		return MaterialColors.getColor(context, attribute, 0);
	}
}
