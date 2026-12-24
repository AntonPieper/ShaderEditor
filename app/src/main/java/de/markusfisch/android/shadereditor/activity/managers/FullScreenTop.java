package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.ControlPanel;

/** Full screen's small bar at the top, for the frame with the toolbar. */
final class FullScreenTop implements FullScreenBar {
	private final AppCompatActivity activity;
	private final View bar;
	private final View leave;
	private final View adjust;
	private final TextView status;
	private final View hint;
	private Runnable showError = () -> {
	};

	// A touch on the bar ends there, without making it something to click.
	@SuppressLint("ClickableViewAccessibility")
	FullScreenTop(@NonNull AppCompatActivity activity) {
		this.activity = activity;
		bar = activity.findViewById(R.id.full_screen_bar);
		leave = bar.findViewById(R.id.full_screen_leave);
		adjust = bar.findViewById(R.id.full_screen_adjust);
		status = bar.findViewById(R.id.full_screen_status);
		hint = bar.findViewById(R.id.full_screen_hint);
		ViewCompat.setTooltipText(leave,
				activity.getText(R.string.full_screen_end));
		ViewCompat.setTooltipText(adjust, activity.getText(R.string.adjust));
		ViewCompat.setAccessibilityPaneTitle(bar,
				activity.getText(R.string.full_screen));
		bar.setOnTouchListener((v, event) -> true);
		// Below where Android's bars are when they are there, also while
		// they are not, so that the bar never jumps; and outside a cutout.
		ViewCompat.setOnApplyWindowInsetsListener(bar, (v, insets) -> {
			place();
			return insets;
		});
	}

	@Override
	public void setActions(@NonNull Runnable leaves,
			@NonNull Runnable adjusts, @NonNull Runnable showError) {
		leave.setOnClickListener(v -> leaves.run());
		adjust.setOnClickListener(v -> adjusts.run());
		this.showError = showError;
	}

	// What holds the toolbar, code, sheets and drawer: a child of the
	// content, and the coordinator in it or, where the drawer holds the
	// screen (NavigationDrawer.holdScreen), the drawer layout around it,
	// which takes touches of its own. Found when needed, as that moves it.
	@NonNull
	@Override
	public View screen() {
		View view = activity.findViewById(R.id.main_coordinator);
		View content = activity.findViewById(android.R.id.content);
		while (view.getParent() != content) {
			view = (View) view.getParent();
		}
		return view;
	}

	@Override
	public void showScreen(boolean shown) {
		screen().setVisibility(shown ? View.VISIBLE : View.GONE);
	}

	@NonNull
	@Override
	public View leave() {
		return leave;
	}

	@NonNull
	@Override
	public View adjust() {
		return adjust;
	}

	// The root's insets: before Android 11 a view before this one may
	// have consumed what is handed on.
	@Override
	public void place() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(bar);
		if (insets == null) {
			return;
		}
		Insets taken = insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.displayCutout());
		var params = (ViewGroup.MarginLayoutParams) bar.getLayoutParams();
		int side = bar.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen);
		int top = taken.top + bar.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_bar_top);
		int left = side + taken.left;
		int right = side + taken.right;
		if (params.leftMargin != left || params.topMargin != top ||
				params.rightMargin != right) {
			// The side the insets are on, whichever way the layout runs.
			params.setMargins(left, top, right, 0);
			bar.setLayoutParams(params);
		}
	}

	@Override
	public void show(boolean shown, boolean hinted) {
		bar.setVisibility(shown ? View.VISIBLE : View.GONE);
		hint.setVisibility(hinted ? View.VISIBLE : View.GONE);
	}

	@Override
	public void end() {
		bar.setVisibility(View.GONE);
	}

	// The rate, or the errors with what leads to them. A new text only
	// where the words changed, and none while the bar is away.
	@Override
	public void say(@Nullable CharSequence rate, @Nullable String failed) {
		if (bar.getVisibility() != View.VISIBLE) {
			return;
		}
		CharSequence text = failed == null
				? rate != null ? rate : ""
				: failedAndShow(failed);
		if (!TextUtils.equals(text, status.getText())) {
			status.setText(text);
		}
		status.setOnClickListener(failed == null
				? null
				: v -> showError.run());
		status.setClickable(failed != null);
		status.setFocusable(failed != null);
	}

	private CharSequence failedAndShow(@NonNull String failed) {
		String show = activity.getString(R.string.full_screen_show);
		var text = new SpannableString(failed + " \u00b7 " + show);
		text.setSpan(new ForegroundColorSpan(MaterialColors.getColor(status,
						androidx.appcompat.R.attr.colorPrimary)),
				text.length() - show.length(), text.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return text;
	}

	@Override
	public boolean closeOver() {
		return false;
	}

	@Override
	public boolean needsGroundBelow() {
		return true;
	}

	// Out of the layout that is hidden, and below the place of the bar,
	// which an error brings.
	@Override
	public void lift(@NonNull ControlPanel panel) {
		ViewGroup content = (ViewGroup) bar.getParent();
		var params = new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				Gravity.BOTTOM | Gravity.END);
		params.topMargin = ((ViewGroup.MarginLayoutParams)
				bar.getLayoutParams()).topMargin +
				((View) leave.getParent()).getMinimumHeight();
		panel.lift(content, content.indexOfChild(bar), params);
	}
}
