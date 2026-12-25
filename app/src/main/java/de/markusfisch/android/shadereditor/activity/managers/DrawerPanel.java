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
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/** Holds the list of all shaders in a drawer over the screen. */
final class DrawerPanel implements ListHolder {
	private final AppCompatActivity activity;
	private final DrawerLayout drawerLayout;
	private final View drawer;
	private final SwipeRefreshLayout refresh;
	// A turn upright opens the page where this stands.
	private final ShaderSheet.Kept kept;
	private NavigationDrawer list;
	private ListBar bar;

	// What a drag let go before the drawer opened gives back.
	@Nullable
	private View focusBeforeOpening;
	private boolean keyboardBeforeOpening;

	/** Take the screen, which its drawer layout holds (holdScreen). */
	DrawerPanel(@NonNull AppCompatActivity activity) {
		this.activity = activity;
		drawerLayout = activity.findViewById(R.id.drawer_layout);
		drawer = activity.getLayoutInflater().inflate(
				R.layout.navigation_drawer, drawerLayout, false);
		drawer.getLayoutParams().width = getDrawerWidth(0);
		drawerLayout.addView(drawer);
		kept = new ViewModelProvider(activity).get(ShaderSheet.Kept.class);
		if (kept.all) {
			// Upright it was the page.
			drawerLayout.openDrawer(drawer, false);
		}
		refresh = drawer.findViewById(R.id.navigation_refresh);
	}

	@Override
	public void hold(@NonNull NavigationDrawer list) {
		this.list = list;
		ViewCompat.setOnApplyWindowInsetsListener(drawer, (v, insets) -> {
			// Also while Full screen hides the bars, as the screen behind it.
			Insets bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			// Its content is as wide beside a bar or a cutout.
			v.getLayoutParams().width = getDrawerWidth(bars.left);
			// What is found stands above the keyboard.
			v.setPadding(bars.left, bars.top, 0, list.browser().isSearching()
					? SystemBarMetrics.bottomInset(v, insets)
					: bars.bottom);
			return insets;
		});
		bar = new ListBar(drawer, list);
		refresh.setOnRefreshListener(list::reload);
		// The list shown is inside a frame, which never scrolls itself.
		refresh.setOnChildScrollUpCallback((parent, child) ->
				list.browser().list().canScrollVertically(-1));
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
				kept.all = true;
			}

			@Override
			public void onDrawerClosed(@NonNull View view) {
				back.setEnabled(false);
				kept.all = false;
				list.gone();
			}
		});
		// A drawer left open before a rotation is opened again without
		// telling the listener, once the layout has restored its state.
		drawer.post(() -> {
			boolean open = drawerLayout.isDrawerOpen(drawer);
			back.setEnabled(open);
			kept.all = open;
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

	@NonNull
	@Override
	public View view() {
		return drawer;
	}

	@NonNull
	@Override
	public View menu() {
		return bar.menu();
	}

	@Override
	public void open() {
		drawerLayout.openDrawer(drawer);
	}

	@Override
	public void close() {
		drawerLayout.closeDrawer(drawer);
	}

	// Not close(): before the first layout, as after a turn, that leaves the
	// screen hidden from a screen reader under no drawer, and it marks a
	// closed drawer as closing until it was open once.
	@Override
	public void giveWay() {
		drawerLayout.closeDrawers();
	}

	@Override
	public boolean isShown() {
		return drawerLayout.isDrawerVisible(drawer);
	}

	@Override
	public void setReloading(boolean reloading) {
		refresh.setRefreshing(reloading);
	}

	@Override
	public void show(@NonNull Listing listing) {
		// Said when the drawer opens; without it TalkBack says " menu".
		drawerLayout.setDrawerTitle(GravityCompat.START, listing.title());
		bar.show(listing);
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
		list.showSelected();
		list.bindAnew();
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
	static void holdScreen(@NonNull AppCompatActivity activity) {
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
		clearSystemBars(activity);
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
