package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.AppIcons;

/** The icons the app can have, as a home screen shows them; a tap chooses. */
public class AppIconSheet extends BottomSheetDialogFragment {
	public static final String TAG = "AppIconSheet";

	private static final int CELL_DP = 80;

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
		// The sheet is as wide as the screen, less its margins.
		int available = getResources().getDisplayMetrics().widthPixels -
				2 * getResources().getDimensionPixelSize(
						R.dimen.se_margin_sheet);
		int columns = Math.max(1, (int) (available / (CELL_DP * density)));
		grid.setColumnCount(columns);
		for (AppIcons.Icon icon : AppIcons.list(context)) {
			View cell = inflater.inflate(R.layout.row_app_icon, grid, false);
			((ImageView) cell.findViewById(R.id.icon))
					.setImageDrawable(icon.drawable());
			((TextView) cell.findViewById(R.id.name)).setText(icon.name());
			cell.setActivated(icon.chosen());
			ViewCompat.setStateDescription(cell, icon.chosen()
					? getString(R.string.app_icon_chosen)
					: null);
			cell.setOnClickListener(v -> {
				AppIcons.choose(context, icon.component());
				getParentFragmentManager().setFragmentResult(TAG,
						Bundle.EMPTY);
				dismiss();
			});
			var params = new GridLayout.LayoutParams(
					GridLayout.spec(GridLayout.UNDEFINED, 1f),
					GridLayout.spec(GridLayout.UNDEFINED, 1f));
			params.width = 0;
			grid.addView(cell, params);
		}
		return view;
	}
}
