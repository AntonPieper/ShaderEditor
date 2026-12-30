package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.util.TypedValue;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.FolderChoice;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.RenameDialog;
import de.markusfisch.android.shadereditor.widget.SaidWords;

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

		/** A folder was made at path of key, in the drawer's list too. */
		void onMade(@NonNull String key, @NonNull ProjectPath path);

		void onDismissed();
	}

	private static final float MAX_HEIGHT = .9f;
	// The title's 22 sp, a third larger.
	private static final float TITLE_MAX_DP = 22 * 1.3f;

	private final BottomSheetDialog dialog;
	private final FolderBrowser browser;
	private final View view;
	private final TextView use;
	private boolean library;
	private boolean adds;
	// Whether what Use asked for is being done.
	private boolean busy;
	private static final String WHY = "why";

	// Why Use failed, and of which level: said until another is shown.
	@Nullable
	private String why;
	private Level whyAt;
	// What ends once the chooser closed or shows another level.
	private Level asked;
	private Runnable gone;
	private final TextView refused;
	private final View newFolder;
	private final ProjectHolds holds;
	private final Host host;

	/**
	 * Opens at level, or as it was saved in state if that is not null.
	 *
	 * @param moving what moves, or null when something is created
	 * @param moved  what that is called, or null
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	FolderChooser(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull StorageRoot storageRoot,
			@NonNull LibraryRoot libraryRoot, @NonNull Level level,
			@Nullable FolderChoice.Moving moving, @Nullable String moved,
			@Nullable Bundle state, @NonNull Host host) {
		this.holds = holds;
		this.host = host;
		view = LayoutInflater.from(context).inflate(
				R.layout.sheet_folder_chooser, null);
		dialog = new BottomSheetDialog(context);
		use = view.findViewById(R.id.chooser_use);
		refused = view.findViewById(R.id.chooser_refused);
		newFolder = view.findViewById(R.id.chooser_new_folder);
		browser = new FolderBrowser(view, holds, listings, handler,
				storageRoot, libraryRoot, null,
				new FolderBrowser.Host() {
					@Override
					public void onListed(@NonNull NavigationAdapter adapter,
							@NonNull Level level, @NonNull Listing listing) {
						FolderSource folder = browser.folder();
						FolderChoice.Use offer = FolderChoice.use(
								listing.notice(), folder != null &&
										folder.creates(level),
								level, moving);
						// The top of My shaders is no one library.
						use.setEnabled(!busy && offer == FolderChoice.Use.OFFERED &&
								!(library && level.path() == null && holds
										.projects().isLibrary(level.key())));
						if (library && adds) {
							use.setText(context.getString(
									R.string.library_add_named, name(level)));
						}
						newFolder.setVisibility(folder != null &&
								folder.creates(level)
								? View.VISIBLE
								: View.GONE);
						if (!busy && why == null) {
							refused.setText(R.string.nav_cannot_change_folder);
							refused.setVisibility(
									offer == FolderChoice.Use.REFUSED
											? View.VISIBLE
											: View.GONE);
						}
						List<Item> items = FolderChoice.items(listing, level,
								storageRoot::find, moving == null &&
										browser.isTop()
										? context.getString(
												R.string.nav_another_folder)
										: null, moving,
								library && adds ? context.getString(
										R.string.library_stays) : null);
						adapter.setItems(items, false, FolderChoice.notice(
								listing.notice(), moving, items));
					}

					@Override
					public void onGo(@NonNull Level to) {
						if (why != null && !to.equals(whyAt)) {
							why = null;
							refused.setVisibility(View.GONE);
						}
						if (gone != null && !to.equals(asked)) {
							if (!busy) {
								refused.setVisibility(View.GONE);
							}
							end();
						}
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
		newFolder.setOnClickListener(v -> askFolder(context));
		if (moved != null) {
			TextView file = view.findViewById(R.id.chooser_moving);
			file.setText(moved);
			file.setVisibility(View.VISIBLE);
		}
		dialog.setTitle(moving != null
				? R.string.nav_move
				: R.string.nav_location);
		if (moving != null) {
			use.setText(R.string.nav_move_here);
		}
		dialog.setContentView(view);
		dialog.setOnDismissListener(d -> {
			browser.destroy();
			end();
			host.onDismissed();
		});
		fill(context);
		if (state != null) {
			browser.restore(state);
			String said = state.getString(WHY);
			if (said != null) {
				refuse(said);
			}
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

	/** Keep what it shows, to be opened again as it is. */
	void save(@NonNull Bundle state) {
		browser.save(state);
		if (why != null) {
			state.putString(WHY, why);
		}
	}

	// A folder in the one shown, which is gone into once it is made, so
	// that Use this folder is the next tap. Nothing is made before the
	// name is confirmed.
	private void askFolder(@NonNull Context context) {
		FolderSource folder = browser.folder();
		Level at = browser.level();
		var inside = ProjectPath.parse(at.path() != null
				? at.path() + "/-"
				: "-");
		if (folder == null || !folder.creates(at) || !inside.isSuccess()) {
			return;
		}
		List<String> names = new ArrayList<>(folder.namesBeside(
				inside.value()));
		if (at.path() == null && holds.projects().isLibrary(at.key())) {
			names.addAll(NewFile.LIBRARY_NAMES);
		}
		Naming naming = new Naming(names);
		RenameDialog.Shown[] shown = {null};
		shown[0] = RenameDialog.show(context, R.string.nav_new_folder_here,
				R.string.nav_create, "", name ->
						NewSheet.describe(context, naming.check(name), name),
				null, null, name -> {
					var made = ProjectPath.parse(at.path() != null
							? at.path() + "/" + name
							: name);
					if (!made.isSuccess()) {
						return;
					}
					ProjectPath path = made.value();
					holds.projects().change(at.key(),
							files -> files.createFolder(path), change -> {
						if (change instanceof ProjectStore.Refused refused) {
							shown[0].fail(context.getString(
									refused.refusal() ==
											ProjectStore.Refusal.EXISTS
											? R.string.nav_name_taken
											: R.string.nav_cannot_create,
									name, SaidWords.of(context, refused.said())));
							return;
						}
						shown[0].dismiss();
						host.onMade(at.key(), path);
						// The sheet may be gone by now.
						if (dialog.isShowing()) {
							folder.reread(at);
							browser.go(Level.folder(at.key(),
									path.toString()));
						}
					});
				});
	}

	/**
	 * Choose a library, asked for by asked; with null, to add it: the
	 * button says which folder.
	 */
	void library(@Nullable String asked) {
		setTitle(asked != null ? asked
				: view.getContext().getString(R.string.library_add_mine));
		adds = asked == null;
		library = true;
		// Listed before it was known what for.
		browser.refresh();
	}

	/** Choose where the ZIP called name is unpacked. */
	void unpack(@NonNull String name) {
		setTitle(view.getContext().getString(R.string.nav_unpack, name));
		use.setText(R.string.nav_unpack_here);
	}

	private void setTitle(@NonNull String text) {
		dialog.setTitle(text);
		TextView title = view.findViewById(R.id.chooser_title);
		title.setText(text);
		// A heading needs no more than this: at twice the size it took
		// three lines, and the list was one row.
		title.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(
				title.getTextSize(), TITLE_MAX_DP *
						title.getResources().getDisplayMetrics().density));
		title.setVisibility(View.VISIBLE);
		ViewCompat.setAccessibilityHeading(title, true);
	}

	/**
	 * What Use asked for is being done, and says tells how far it is:
	 * until {@link #refuse}, only Cancel ends it.
	 */
	void setBusy(@NonNull String says) {
		// Read out once, not with every number.
		ViewCompat.setAccessibilityLiveRegion(refused, busy
				? ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE
				: ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
		busy = true;
		this.why = null;
		// Neither Back, nor a touch outside, nor a swipe.
		dialog.setCancelable(false);
		// Collapsed where it is expanded: without a swipe or the handle
		// taking Cancel out of sight.
		dialog.getBehavior().setPeekHeight(dialog.getBehavior().getMaxHeight());
		use.setEnabled(false);
		refused.setText(says);
		refused.setVisibility(View.VISIBLE);
	}

	/** The name of the folder of level, as its path shows it. */
	@NonNull
	String name(@NonNull Level level) {
		List<String> names = Crumb.names(browser.path(level));
		return names.get(names.size() - 1);
	}

	/** The names in the folder shown, as far as it was read. */
	@NonNull
	List<String> names() {
		FolderSource folder = browser.folder();
		String at = browser.level().path();
		return folder == null ? List.of() : folder.namesBeside(
				ProjectPath.of(at != null ? at + "/-" : "-"));
	}

	/** Say why the folder shown cannot be used after all. */
	void refuse(@NonNull String why) {
		this.why = why;
		whyAt = browser.level();
		busy = false;
		dialog.setCancelable(true);
		// Collapsed by the handle while busy, it would slide down now.
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		dialog.getBehavior().setPeekHeight(
				BottomSheetBehavior.PEEK_HEIGHT_AUTO);
		ViewCompat.setAccessibilityLiveRegion(refused,
				ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
		use.setEnabled(false);
		refused.setText(why);
		refused.setVisibility(View.VISIBLE);
	}

	void tell(int message) {
		Message.whole(Snackbar.make(view, message, Snackbar.LENGTH_LONG))
				.show();
	}

	void dismiss() {
		dialog.dismiss();
	}

	/** Run gone once it closed or shows another level than at. */
	void onGone(@NonNull Level at, @NonNull Runnable gone) {
		asked = at;
		this.gone = gone;
	}

	private void end() {
		Runnable ending = gone;
		gone = null;
		if (ending != null) {
			ending.run();
		}
	}

	/** Whether it is open, at level. */
	boolean shows(@NonNull Level level) {
		return dialog.isShowing() && level.equals(browser.level());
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
