package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.AppIcons;

/** The icons the app can have, as a home screen shows them; a tap chooses. */
public class AppIconSheet extends BottomSheetDialogFragment {
	public static final String TAG = "AppIconSheet";

	/** As many columns as fit, each as wide as the widest name needs. */
	static int columns(float available, float cell) {
		return Math.max(1, (int) (available / cell));
	}

	@Override
	public void onStart() {
		super.onStart();
		if (getDialog() instanceof BottomSheetDialog dialog) {
			BottomSheetBehavior<?> behavior = dialog.getBehavior();
			behavior.setSkipCollapsed(true);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		}
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		View view = inflater.inflate(R.layout.sheet_app_icons, container,
				false);
		GridLayout grid = view.findViewById(R.id.icons);
		Context context = requireContext();
		float density = getResources().getDisplayMetrics().density;
		var cells = new ArrayList<View>();
		float widest = 56 * density;
		for (AppIcons.Icon icon : AppIcons.list(context)) {
			View cell = inflater.inflate(R.layout.row_app_icon, grid, false);
			((ImageView) cell.findViewById(R.id.icon))
					.setImageDrawable(icon.drawable());
			TextView name = cell.findViewById(R.id.name);
			name.setText(icon.name());
			// At the text size in use, so that no name breaks in a word.
			widest = Math.max(widest, name.getPaint().measureText(
					icon.name()));
			cell.setActivated(icon.chosen());
			// One choice of several: a radio button that is checked or not.
			ViewCompat.setAccessibilityDelegate(cell,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								@NonNull View host,
								@NonNull AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							info.setClassName(RadioButton.class.getName());
							info.setCheckable(true);
							info.setChecked(icon.chosen());
						}
					});
			cell.setOnClickListener(v -> {
				AppIcons.choose(context, icon.component());
				getParentFragmentManager().setFragmentResult(TAG,
						Bundle.EMPTY);
				dismiss();
			});
			cells.add(cell);
		}
		// The cell's own padding is 8 dp on each side. The sheet is as wide
		// as the screen, but no wider than its own limit, less its margins.
		int width = getResources().getDisplayMetrics().widthPixels;
		if (getDialog() instanceof BottomSheetDialog dialog &&
				dialog.getBehavior().getMaxWidth() > 0) {
			width = Math.min(width, dialog.getBehavior().getMaxWidth());
		}
		grid.setColumnCount(columns(width - 2 * getResources()
				.getDimensionPixelSize(R.dimen.se_margin_sheet),
				widest + 16 * density));
		ViewCompat.setAccessibilityDelegate(grid,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						int columns = ((GridLayout) host).getColumnCount();
						info.setCollectionInfo(
								AccessibilityNodeInfoCompat.CollectionInfoCompat
										.obtain((cells.size() + columns - 1)
														/ columns, columns, false,
												AccessibilityNodeInfoCompat
														.CollectionInfoCompat
														.SELECTION_MODE_SINGLE));
					}
				});
		for (View cell : cells) {
			var params = new GridLayout.LayoutParams(
					GridLayout.spec(GridLayout.UNDEFINED, 1f),
					GridLayout.spec(GridLayout.UNDEFINED, 1f));
			params.width = 0;
			grid.addView(cell, params);
		}
		return view;
	}
}
