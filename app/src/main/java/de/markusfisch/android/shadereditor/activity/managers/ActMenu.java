package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.ListPopupWindow;
import androidx.core.content.ContextCompat;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.MenuFocus;

/**
 * A small menu of acts by the view that was held, drawn as a menu of
 * Android's but with words that wrap: at large text they do not fit in a
 * line.
 */
final class ActMenu {
	private ActMenu() {
	}

	/** Show groups by anchor, a line between them; gone as it closes. */
	@NonNull
	static ListPopupWindow show(@NonNull View anchor,
			@NonNull List<List<Act>> groups, @NonNull Runnable gone) {
		Context context = anchor.getContext();
		Acts acts = new Acts(context, groups);
		// Android never ends an exit transition of a popup whose screen goes
		// before the next frame, as when the screen is made again, and the
		// popup's window then keeps that screen. A window's animation is not
		// the app's to end.
		ListPopupWindow popup = new ListPopupWindow(context, null, 0,
				R.style.Widget_ShaderEditor_ActMenu);
		popup.setAnimationStyle(R.style.Animation_ShaderEditor_ActMenu);
		popup.setAnchorView(anchor);
		popup.setAdapter(acts);
		popup.setContentWidth(acts.width());
		popup.setModal(true);
		popup.setOnItemClickListener((list, row, at, id) -> {
			MenuFocus.keep();
			popup.dismiss();
			Act act = acts.getItem(at);
			if (act.run() != null) {
				act.run().run();
			}
		});
		Runnable back = MenuFocus.opened(anchor);
		popup.setOnDismissListener(() -> {
			back.run();
			gone.run();
		});
		popup.show();
		return popup;
	}

	private static final class Acts extends BaseAdapter {
		private final Context context;
		private final List<Act> acts = new ArrayList<>();
		// Those that begin a group after the first.
		private final List<Act> parted = new ArrayList<>();

		private Acts(@NonNull Context context,
				@NonNull List<List<Act>> groups) {
			this.context = context;
			for (List<Act> group : groups) {
				if (!acts.isEmpty() && !group.isEmpty()) {
					parted.add(group.get(0));
				}
				acts.addAll(group);
			}
		}

		// As wide as the widest row, and never wider than the screen.
		private int width() {
			DisplayMetrics metrics = context.getResources()
					.getDisplayMetrics();
			int most = metrics.widthPixels - Math.round(32 * metrics.density);
			int width = Math.round(196 * metrics.density);
			FrameLayout parent = new FrameLayout(context);
			for (int i = 0; i < getCount(); ++i) {
				View row = getView(i, null, parent);
				// Unbounded, or the line between the groups takes it all.
				row.measure(View.MeasureSpec.UNSPECIFIED,
						View.MeasureSpec.UNSPECIFIED);
				width = Math.max(width, row.getMeasuredWidth());
			}
			return Math.min(width, most);
		}

		@Override
		public int getCount() {
			return acts.size();
		}

		@Override
		public Act getItem(int position) {
			return acts.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View row, ViewGroup parent) {
			if (row == null) {
				row = LayoutInflater.from(context).inflate(R.layout.menu_act,
						parent, false);
			}
			Act act = acts.get(position);
			row.findViewById(R.id.menu_act_line).setVisibility(
					parted.contains(act) ? View.VISIBLE : View.GONE);
			int color = act.danger()
					? ContextCompat.getColor(context, R.color.se_error)
					: MaterialColors.getColor(row, com.google.android.material
							.R.attr.colorOnSurface);
			ImageView icon = row.findViewById(R.id.menu_act_icon);
			icon.setImageResource(act.icon());
			icon.setImageTintList(ColorStateList.valueOf(color));
			TextView title = row.findViewById(R.id.menu_act_title);
			title.setText(act.title());
			title.setTextColor(color);
			return row;
		}
	}
}
