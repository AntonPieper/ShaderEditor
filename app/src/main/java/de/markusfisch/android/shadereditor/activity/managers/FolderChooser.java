package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.FolderChoice;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Tap;

/**
 * Chooses the folder something new is created in, or a file is moved
 * to: the drawer's list in a sheet, where only folders go in, as
 * {@link FolderChoice} says.
 */
final class FolderChooser {
	interface Host {
		/**
		 * The folder of level was chosen: the sheet stays until it is
		 * dismissed.
		 */
		void onUse(@NonNull Level level);

		/**
		 * Choose a folder through the system's picker, which starts at
		 * was if that is not null.
		 */
		void onElsewhere(@Nullable Uri was);

		/** See {@link FolderBrowser.Host#onTop()}. */
		void onTop();

		/** Try once more to have the top's own files. */
		void onRetryTop();

		void onDismissed();
	}

	private static final float MAX_HEIGHT = .9f;

	private final BottomSheetDialog dialog;
	private final FolderBrowser browser;
	private final View view;
	private final TextView use;
	private final TextView refused;

	/**
	 * Opens at level, or as it was saved in state if that is not null.
	 *
	 * @param moving the folder of the file to move, or null when
	 *               something is created
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	FolderChooser(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull StorageRoot storageRoot,
			@NonNull LibraryRoot libraryRoot, @NonNull Level level,
			@Nullable Level moving, @Nullable Bundle state,
			@NonNull Host host) {
		view = LayoutInflater.from(context).inflate(
				R.layout.sheet_folder_chooser, null);
		dialog = new BottomSheetDialog(context);
		use = view.findViewById(R.id.chooser_use);
		refused = view.findViewById(R.id.chooser_refused);
		browser = new FolderBrowser(view, holds, listings, handler,
				storageRoot, libraryRoot, null, null,
				new FolderBrowser.Host() {
					@Override
					public void onListed(@NonNull NavigationAdapter adapter,
							@NonNull Level level, @NonNull Listing listing) {
						FolderSource folder = browser.folder();
						FolderChoice.Use offer = FolderChoice.use(
								listing.notice(), folder != null &&
										folder.creates(level),
								level, moving);
						use.setEnabled(offer == FolderChoice.Use.OFFERED);
						refused.setText(R.string.nav_cannot_change_folder);
						refused.setVisibility(
								offer == FolderChoice.Use.REFUSED
										? View.VISIBLE
										: View.GONE);
						adapter.setItems(FolderChoice.items(listing, level,
								storageRoot::find, moving == null &&
										browser.isTop()
										? context.getString(
												R.string.nav_another_folder)
										: null, moving), false,
								FolderChoice.notice(listing.notice(),
										moving));
					}

					@Override
					public void onTop() {
						host.onTop();
					}

					@Override
					public void onTap(@NonNull Item item) {
						if (item.tap() == Tap.ELSEWHERE) {
							host.onElsewhere(null);
						}
					}

					@Override
					public void onLongPress(@NonNull Item item,
							@NonNull View view) {
					}

					@Override
					public void onNotice(@NonNull Notice.Action action) {
						FolderSource folder = browser.folder();
						if (folder == null) {
							host.onRetryTop();
						} else {
							host.onElsewhere(folder.uri());
						}
					}
				});
		use.setOnClickListener(v -> {
			// Once, however often it is tapped.
			use.setEnabled(false);
			host.onUse(browser.level());
		});
		view.findViewById(R.id.chooser_cancel).setOnClickListener(v ->
				dialog.dismiss());
		view.findViewById(R.id.chooser_close).setOnClickListener(v ->
				dialog.dismiss());
		dialog.setTitle(moving != null
				? R.string.nav_move
				: R.string.nav_location);
		if (moving != null) {
			use.setText(R.string.nav_move_here);
		}
		dialog.setContentView(view);
		dialog.setOnDismissListener(d -> {
			browser.destroy();
			host.onDismissed();
		});
		fill(context);
		if (state != null) {
			browser.restore(state);
			browser.refresh();
		} else {
			browser.go(level);
		}
		dialog.show();
	}

	@NonNull
	FolderBrowser browser() {
		return browser;
	}

	/** Say why the folder shown cannot be used after all. */
	void refuse(@NonNull String why) {
		use.setEnabled(false);
		refused.setText(why);
		refused.setVisibility(View.VISIBLE);
	}

	void tell(int message) {
		Snackbar.make(view, message, Snackbar.LENGTH_LONG).show();
	}

	void dismiss() {
		dialog.dismiss();
	}

	// As high on every level, so that nothing moves from one to the next.
	// The sheet's frame keeps clear of the system's bars, and is in the
	// middle where the screen is wider than it: what is left of a cutout
	// is kept clear here.
	private void fill(@NonNull Context context) {
		View frame = (View) view.getParent();
		frame.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
		int width = context.getResources().getDisplayMetrics().widthPixels;
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setMaxHeight(Math.round(MAX_HEIGHT *
				context.getResources().getDisplayMetrics().heightPixels));
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars());
			Insets cutout = insets.getInsets(
					WindowInsetsCompat.Type.displayCutout());
			int beside = Math.max(0, (width - behavior.getMaxWidth()) / 2);
			v.setPadding(Math.max(0, cutout.left - Math.max(bars.left, beside)),
					0,
					Math.max(0, cutout.right - Math.max(bars.right, beside)),
					Math.max(0, cutout.bottom - bars.bottom));
			return insets;
		});
		if (dialog.getWindow() != null) {
			// The keyboard of the sheet under it waits there.
			dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams
					.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
		}
	}
}
