package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.MenuCompat;

import java.util.List;

import de.markusfisch.android.shadereditor.R;

/** A small menu of acts by the view that was held. */
final class ActMenu {
	private ActMenu() {
	}

	/** Show groups by anchor, a line between them. */
	@NonNull
	static PopupMenu show(@NonNull View anchor,
			@NonNull List<List<Act>> groups) {
		PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
		Menu menu = popup.getMenu();
		MenuCompat.setGroupDividerEnabled(menu, true);
		popup.setForceShowIcon(true);
		int danger = ContextCompat.getColor(anchor.getContext(),
				R.color.se_error);
		for (int group = 0; group < groups.size(); ++group) {
			for (Act act : groups.get(group)) {
				MenuItem item = menu.add(group, act.icon(), Menu.NONE,
						act.title());
				Drawable icon = AppCompatResources.getDrawable(
						anchor.getContext(), act.icon());
				item.setOnMenuItemClickListener(picked -> {
					if (act.run() != null) {
						act.run().run();
					}
					return true;
				});
				if (act.danger() && icon != null) {
					icon = DrawableCompat.wrap(icon.mutate());
					DrawableCompat.setTintList(icon,
							ColorStateList.valueOf(danger));
					SpannableString title = new SpannableString(act.title());
					title.setSpan(new ForegroundColorSpan(danger), 0,
							title.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
					item.setTitle(title);
				}
				item.setIcon(icon);
			}
		}
		popup.show();
		return popup;
	}
}
