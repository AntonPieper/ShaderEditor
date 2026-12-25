package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;

/**
 * What the bars round the code leave of the screen to it, from the sizes
 * the layout just measured, and which of them give way for it.
 */
final class CodeRoom {
	private final EditorFragment editorFragment;
	private final View extraKeys;
	private final int keysHeight;

	CodeRoom(@NonNull View extraKeys, @NonNull EditorFragment editorFragment) {
		this.editorFragment = editorFragment;
		this.extraKeys = extraKeys;
		keysHeight = extraKeys.getLayoutParams().height;
	}

	// What the bars but except leave of the layout, which a keyboard pads,
	// to the code, the child that takes the rest.
	int beside(@NonNull FittingLinearLayout layout, @NonNull View... except) {
		List<View> left = Arrays.asList(except);
		int room = layout.getMeasuredHeight() - layout.getPaddingTop() -
				layout.getPaddingBottom();
		for (int i = layout.getChildCount(); i-- > 0; ) {
			View child = layout.getChildAt(i);
			if (!left.contains(child) && child.getVisibility() != View.GONE &&
					((LinearLayout.LayoutParams) child.getLayoutParams())
							.weight == 0) {
				room -= child == extraKeys
						? extraKeysHeight()
						: child.getMeasuredHeight();
			}
		}
		return room;
	}

	// The height the extra keys take where they are shown, also while
	// they stand aside: what comes first is decided as with them there.
	private int extraKeysHeight() {
		return extraKeys.getVisibility() != View.GONE ? keysHeight : 0;
	}

	// The height of a bar of layout, measured on its own while it is
	// aside. While it is there, the layout may have cut it short; then the
	// code has no room at all, which is too little either way.
	static int heightOf(@NonNull View bar, @NonNull View layout) {
		if (bar.getVisibility() != View.VISIBLE) {
			bar.measure(View.MeasureSpec.makeMeasureSpec(
							layout.getMeasuredWidth() - layout.getPaddingLeft() -
									layout.getPaddingRight(),
							View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(0,
							View.MeasureSpec.UNSPECIFIED));
		}
		return bar.getMeasuredHeight();
	}

	// Put Find's row that replaces beside the find row while the rows one
	// under the other leave the code too little room, as with a docked
	// keyboard in landscape. Returns whether that changed.
	boolean fitFind(@NonNull FittingLinearLayout layout) {
		FindBar find = layout.findViewById(R.id.find_bar);
		return find != null && find.setOneRow(ToolbarSpace.findInOneRow(
				find.isReplacing(),
				beside(layout, find) - find.stackedHeight(),
				editorFragment.getLineHeight()));
	}

	// Last to give way: where not one line of the code typed into would
	// be left, the extra keys do. They keep their visibility, which is
	// ExtraKeysManager's, and take no height.
	boolean fitExtraKeys(@NonNull FittingLinearLayout layout) {
		// Also while the row only keeps its room (ExtraKeysManager).
		boolean code = editorFragment.isCodeShown() ||
				extraKeys.getVisibility() == View.INVISIBLE;
		int height = ToolbarSpace.keysStepAside(
				code && SoftKeyboard.takesRoom(extraKeys),
				beside(layout), editorFragment.getLineHeight())
				? 0
				: keysHeight;
		ViewGroup.LayoutParams params = extraKeys.getLayoutParams();
		if (params.height == height) {
			return false;
		}
		params.height = height;
		return true;
	}
}
