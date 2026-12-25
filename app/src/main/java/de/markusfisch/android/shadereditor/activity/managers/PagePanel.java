package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.KeptFocusLayout;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * Holds the list of all shaders in the open sheet, where one scrolls on to
 * it from the open shader. It is shown while the page stands in the list:
 * the rows seen under the shader are not what one looks at.
 */
final class PagePanel implements ListHolder, ShaderSheet.PageHost {
	private final AppCompatActivity activity;
	private final ShaderSheet sheet;
	private final SheetPage page;
	private NavigationDrawer list;
	private final View up;
	private final View menu;
	private final MaterialButton make;
	// The keyboard was up as the list came over the code.
	private boolean keyboard;

	PagePanel(@NonNull AppCompatActivity activity,
			@NonNull ShaderSheet sheet) {
		this.activity = activity;
		this.sheet = sheet;
		page = sheet.page();
		up = page.findViewById(R.id.page_up);
		menu = page.findViewById(R.id.navigation_menu);
		make = page.findViewById(R.id.navigation_new);
		sheet.setPageHost(this);
	}

	@Override
	public void hold(@NonNull NavigationDrawer list) {
		this.list = list;
		up.setOnClickListener(v -> {
			if (v.isFocused()) {
				// It is gone on the first level: the keys go on in the list,
				// at the folder one came from.
				((KeptFocusLayout) list.browser().list().getLayoutManager())
						.hold();
			}
			list.browser().goUp();
		});
		menu.setOnClickListener(v -> list.showLevelMenu());
		make.setOnClickListener(v -> list.tapNew());
	}

	@NonNull
	@Override
	public View view() {
		return page;
	}

	@NonNull
	@Override
	public View menu() {
		return menu;
	}

	@Override
	public void open() {
		sheet.openList();
	}

	@Override
	public void close() {
		if (isShown()) {
			sheet.close();
		}
	}

	// What comes in front is the sheet, and the list in it.
	@Override
	public void giveWay() {
	}

	// The shader with the first of the list below it does not count: the
	// list may be made anew there, as behind a closed drawer.
	@Override
	public boolean isShown() {
		return sheet.isAtList();
	}

	@Override
	public void setReloading(boolean reloading) {
		page.findViewById(R.id.page_reloading).setVisibility(reloading
				? View.VISIBLE : View.GONE);
	}

	@Override
	public void show(@NonNull Listing listing) {
		// Said as the page comes to the list, and for each level there.
		ViewCompat.setAccessibilityPaneTitle(page.top(), listing.title());
		up.setVisibility(list.browser().isTop() ? View.GONE : View.VISIBLE);
		Listing.Bar action = listing.bar();
		boolean makes = action != Listing.Bar.OPEN &&
				action != Listing.Bar.SEARCH;
		if (!makes) {
			make.setVisibility(View.GONE);
		} else if (make.getVisibility() == View.GONE) {
			// The page says how much of it is seen.
			make.setVisibility(View.INVISIBLE);
		}
		ListBar.dressNew(make, action);
	}

	@Override
	public boolean hasOpen() {
		return false;
	}

	// Last opened is the page's own, above the list.
	@Override
	public boolean hasRecent() {
		return true;
	}

	@Override
	public void onShader() {
		list.arrives();
		list.bindAnew();
	}

	@Override
	public void onList(boolean again) {
		RecyclerView rows = list.browser().list();
		keyboard = SoftKeyboard.isOpen(rows);
		// Before the keys come here: the end of tuning can give them, and
		// the keyboard, to the code.
		list.opening(again);
		if (!list.browser().typeOn()) {
			if (!rows.isInTouchMode()) {
				((KeptFocusLayout) rows.getLayoutManager()).enter();
			}
			SoftKeyboard.hide(activity, rows);
		}
		list.arrives();
		// Before the rows are laid out, so that it is done once.
		list.bindAnew();
	}

	@Override
	public void onListShown() {
		list.showSelected();
	}

	@Override
	public void onListStands() {
		list.stands();
	}

	@Override
	public void onClosed() {
		list.gone();
		if (keyboard && activity.getCurrentFocus() instanceof CodeView code) {
			code.showKeyboardWhenFocused();
		}
		keyboard = false;
	}

	@Override
	public boolean back() {
		return list.browser().endSearch() || list.browser().goUp();
	}
}
