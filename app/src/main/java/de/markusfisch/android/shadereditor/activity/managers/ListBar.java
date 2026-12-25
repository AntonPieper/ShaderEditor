package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Listing;

/** The buttons under the list of all shaders in the drawer. */
final class ListBar {
	private final View menu;
	private final MaterialButton newButton;
	private final View choices;
	private final View searchButton;
	private final View searchField;

	/** view holds the buttons, which act on list. */
	ListBar(@NonNull View view, @NonNull NavigationDrawer list) {
		menu = view.findViewById(R.id.navigation_menu);
		menu.setOnClickListener(v -> list.showLevelMenu());
		newButton = view.findViewById(R.id.navigation_new);
		newButton.setOnClickListener(v -> list.tapNew());
		choices = view.findViewById(R.id.navigation_choices);
		searchButton = view.findViewById(R.id.navigation_search);
		searchField = view.findViewById(R.id.navigation_search_hint);
		View openButton = view.findViewById(R.id.navigation_open);
		openButton.setOnClickListener(list::showOpenMenu);
		ViewCompat.setAccessibilityDelegate(openButton,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setRoleDescription(host.getContext().getString(
								R.string.nav_pop_up_menu));
					}
				});
	}

	@NonNull
	View menu() {
		return menu;
	}

	void show(@NonNull Listing listing) {
		menu.setVisibility(listing.sortable() ? View.VISIBLE : View.GONE);
		// Open stands beside the first button on every level.
		Listing.Bar action = listing.bar();
		// Where nothing can be made, the field stands in their place.
		boolean field = action == Listing.Bar.SEARCH;
		choices.setVisibility(field ? View.GONE : View.VISIBLE);
		searchButton.setVisibility(field ? View.GONE : View.VISIBLE);
		searchField.setVisibility(field ? View.VISIBLE : View.GONE);
		newButton.setVisibility(action == Listing.Bar.OPEN
				? View.GONE
				: View.VISIBLE);
		dressNew(newButton, action);
	}

	/** Have button say what action makes. */
	static void dressNew(@NonNull MaterialButton button,
			@NonNull Listing.Bar action) {
		button.setText(switch (action) {
			case NEW_SHADER -> R.string.add_shader;
			case OPEN_FOLDER -> R.string.nav_open_folder;
			default -> R.string.nav_new;
		});
		button.setIconResource(action == Listing.Bar.OPEN_FOLDER
				? R.drawable.ic_folder_open
				: R.drawable.ic_add);
	}
}
