package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/**
 * Holds the list of all shaders in a drawer over the screen: its views, its
 * way in and out, the keys and Back while it is open. What the list shows
 * and does is {@link NavigationDrawer}'s, which knows no more of where it is
 * held than this class's methods.
 */
final class DrawerPanel {
	private final AppCompatActivity activity;
	private final NavigationDrawer list;
	private final DrawerLayout drawerLayout;
	private final View drawer;
	private final View menu;
	private final SwipeRefreshLayout refresh;
	private final MaterialButton newButton;
	private final View choices;
	private final View searchButton;
	private final View searchField;

	// What a drag let go before the drawer opened gives back.
	@Nullable
	private View focusBeforeOpening;
	private boolean keyboardBeforeOpening;

	/** Asks list for its browser only later: that is made in view(). */
	DrawerPanel(@NonNull AppCompatActivity activity,
			@NonNull NavigationDrawer list) {
		this.activity = activity;
		this.list = list;
		// Takes the place of the old drawer, from the top edge to the
		// bottom edge.
		drawerLayout = holdScreen(activity);
		drawer = activity.getLayoutInflater().inflate(
				R.layout.navigation_drawer, drawerLayout, false);
		drawer.getLayoutParams().width = getDrawerWidth(0);
		drawerLayout.addView(drawer);
		ViewCompat.setOnApplyWindowInsetsListener(drawer, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() |
					WindowInsetsCompat.Type.displayCutout());
			// Its content is as wide beside a bar or a cutout.
			v.getLayoutParams().width = getDrawerWidth(bars.left);
			// What is found stands above the keyboard.
			v.setPadding(bars.left, bars.top, 0, list.browser().isSearching()
					? SystemBarMetrics.bottomInset(v, insets)
					: bars.bottom);
			return insets;
		});
		clearSystemBars(activity);

		menu = drawer.findViewById(R.id.navigation_menu);
		menu.setOnClickListener(v -> list.showLevelMenu());
		refresh = drawer.findViewById(R.id.navigation_refresh);
		refresh.setOnRefreshListener(list::reload);
		// The list shown is inside a frame, which never scrolls itself.
		refresh.setOnChildScrollUpCallback((parent, child) ->
				list.browser().list().canScrollVertically(-1));
		newButton = drawer.findViewById(R.id.navigation_new);
		newButton.setOnClickListener(v -> list.tapNew());
		choices = drawer.findViewById(R.id.navigation_choices);
		searchButton = drawer.findViewById(R.id.navigation_search);
		searchField = drawer.findViewById(R.id.navigation_search_hint);
		View openButton = drawer.findViewById(R.id.navigation_open);
		openButton.setOnClickListener(list::showOpenMenu);
		ViewCompat.setAccessibilityDelegate(openButton,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setRoleDescription(activity.getString(
								R.string.nav_pop_up_menu));
					}
				});

		View bar = activity.findViewById(R.id.toolbar);
		bar.setOnClickListener(v -> open());
		// A tap on the bar opens the drawer; for keys its button does.
		bar.setFocusable(false);
		OnBackPressedCallback back = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				if (!list.browser().endSearch()) {
					close();
				}
			}
		};
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
		drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
			@Override
			public void onDrawerStateChanged(int newState) {
				if (drawerLayout.isDrawerOpen(drawer)) {
					return;
				} else if (newState == DrawerLayout.STATE_IDLE) {
					codeIsDefaultFocus(true);
					giveBackFocus();
				} else {
					opening();
				}
			}

			@Override
			public void onDrawerOpened(@NonNull View view) {
				// The drawer is invisible when it starts to open, and from
				// Android 8 on a view that is not visible takes no focus: the
				// request there is lost, and the keys would go on into the
				// code under the drawer.
				if (!drawer.hasFocus()) {
					list.browser().list().requestFocus();
				}
				focusBeforeOpening = null;
				back.setEnabled(true);
			}

			@Override
			public void onDrawerClosed(@NonNull View view) {
				back.setEnabled(false);
				list.gone();
			}
		});
		// A drawer left open before a rotation is opened again without
		// telling the listener, once the layout has restored its state.
		drawer.post(() -> {
			boolean open = drawerLayout.isDrawerOpen(drawer);
			back.setEnabled(open);
			codeIsDefaultFocus(!open);
			if (open) {
				list.shownAgain();
			}
			// Keys go on in it; the screen made again starts at its bar.
			if (open && !drawer.isInTouchMode() && !drawer.hasFocus()) {
				list.browser().list().requestFocus();
			}
		});
	}

	/** Holds the path and the lists, for the {@link FolderBrowser}. */
	@NonNull
	View view() {
		return drawer;
	}

	/** What the menu of the level hangs on. */
	@NonNull
	View menu() {
		return menu;
	}

	void open() {
		drawerLayout.openDrawer(drawer);
	}

	void close() {
		drawerLayout.closeDrawer(drawer);
	}

	/** Whether any of the list is in sight, also on its way in or out. */
	boolean isShown() {
		return drawerLayout.isDrawerVisible(drawer);
	}

	/** Shows whether the level is being read again. */
	void setReloading(boolean reloading) {
		refresh.setRefreshing(reloading);
	}

	/** Shows around the list what listing lets one do. */
	void show(@NonNull Listing listing) {
		menu.setVisibility(listing.sortable() ? View.VISIBLE : View.GONE);
		// Said when the drawer opens; without it TalkBack says " menu".
		drawerLayout.setDrawerTitle(GravityCompat.START, listing.title());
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
		newButton.setText(switch (action) {
			case NEW_SHADER -> R.string.add_shader;
			case OPEN_FOLDER -> R.string.nav_open_folder;
			default -> R.string.nav_new;
		});
		newButton.setIconResource(action == Listing.Bar.OPEN_FOLDER
				? R.drawable.ic_folder_open
				: R.drawable.ic_add);
	}

	private void opening() {
		RecyclerView rows = list.browser().list();
		if (!rows.hasFocus()) {
			focusBeforeOpening = activity.getCurrentFocus();
			keyboardBeforeOpening = SoftKeyboard.isOpen(rows);
		}
		// Before the keys come here: the end of tuning can give them, and
		// the keyboard, to the code.
		list.opening();
		codeIsDefaultFocus(false);
		// The code's keyboard does not stay over the drawer,
		// nor come back when a dialog opened from it closes.
		rows.requestFocus();
		SoftKeyboard.hide(activity, rows);
		list.arrives();
	}

	// Android gives the focus to the code whenever none is set; while the
	// drawer is over it, that must not take it from the drawer.
	private void codeIsDefaultFocus(boolean is) {
		View code = activity.findViewById(R.id.code_view);
		if (code != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			code.setFocusedByDefault(is);
			list.browser().list().setFocusedByDefault(!is);
		}
	}

	private void giveBackFocus() {
		View focus = focusBeforeOpening;
		focusBeforeOpening = null;
		View code = activity.findViewById(R.id.code_view);
		if (!drawer.isInTouchMode() && code != null) {
			// Keys are in use: the next one types into the code.
			code.requestFocus();
		} else if (focus != null && focus.requestFocus() &&
				keyboardBeforeOpening &&
				focus instanceof CodeView before) {
			before.showKeyboardWhenFocused();
		}
	}

	// The drawer layout moves out from under the toolbar and holds the
	// whole screen but the picture behind it, so that the drawer runs
	// behind both system bars and its scrim covers the toolbar too.
	@NonNull
	private static TouchThruDrawerLayout holdScreen(
			@NonNull AppCompatActivity activity) {
		TouchThruDrawerLayout drawerLayout = activity.findViewById(
				R.id.drawer_layout);
		View content = activity.findViewById(R.id.content_frame);
		ViewGroup column = (ViewGroup) drawerLayout.getParent();
		int index = column.indexOfChild(drawerLayout);
		drawerLayout.removeAllViews();
		column.removeView(drawerLayout);
		column.addView(content, index, drawerLayout.getLayoutParams());
		View screen = activity.findViewById(R.id.main_coordinator);
		ViewGroup root = (ViewGroup) screen.getParent();
		ViewGroup.LayoutParams params = screen.getLayoutParams();
		index = root.indexOfChild(screen);
		root.removeView(screen);
		drawerLayout.addView(screen, new DrawerLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		root.addView(drawerLayout, index, params);
		// A tap beside the open drawer closes it, also while the code
		// is hidden and touches go through to the shader.
		drawerLayout.setKeepsTouchesWhileOpen(true);
		return drawerLayout;
	}

	// Nothing translucent of the system's may lie over the drawer, so
	// the app draws the bars' backgrounds itself, as from Android 15.
	private static void clearSystemBars(@NonNull AppCompatActivity activity) {
		Window window = activity.getWindow();
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
			window.setStatusBarColor(Color.TRANSPARENT);
			window.setNavigationBarColor(Color.TRANSPARENT);
			activity.findViewById(R.id.navbar).setVisibility(View.VISIBLE);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			window.setNavigationBarContrastEnforced(false);
		}
	}

	// The standard drawer, but never closer to the screen's edge.
	private int getDrawerWidth(int inset) {
		Resources res = activity.getResources();
		return Math.min(inset +
						res.getDimensionPixelSize(R.dimen.se_drawer_max_width),
				res.getDisplayMetrics().widthPixels - res.getDimensionPixelSize(
						R.dimen.navigation_drawer_screen_margin));
	}
}
