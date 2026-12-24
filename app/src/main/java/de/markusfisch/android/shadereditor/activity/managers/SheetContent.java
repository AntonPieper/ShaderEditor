package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.drawable.RippleDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.PathName;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;

/**
 * What the open sheet offers of the shader: the wallpaper, sharing, its
 * folder, what was opened last, and the list of the rest. It is asked for
 * as the sheet opens, and drawn as it is told.
 */
public final class SheetContent {
	/** What is open, as the screen that has it tells. */
	public interface Subject {
		/** What leads to its folder, null where it has none to show. */
		@Nullable
		String folder();

		void showFolder();

		/** Null where it can be none, else named as the button says it. */
		@Nullable
		Act wallpaper();

		/**
		 * What the wallpaper would show in place of the open file, said in
		 * words of its own; null when it is that.
		 */
		@Nullable
		CharSequence wallpaperOf();

		@Nullable
		Act share();

		/** The other things, in groups that belong together. */
		@NonNull
		List<List<Act>> acts();

		/** The sheet opens; changed runs once more is known to offer. */
		void opens(@NonNull Runnable changed);

		/** Those opened before the open one, the last first. */
		void lastOpened(@NonNull Consumer<List<Projects.Seen>> opened);

		void open(@NonNull Projects.Seen seen);

		/**
		 * What goes on below those, of what is on the phone; seen is
		 * what stands above and is left out.
		 */
		void more(@NonNull List<Projects.Seen> seen,
				@NonNull Consumer<List<SheetMore.Section>> told);

		/** Show all shaders. */
		void showAll();
	}

	private final AppCompatActivity activity;
	private final View sheet;
	private final View signs;
	private final Runnable close;
	// Runs what may lay the sheet out, once it rests.
	private final Consumer<Runnable> atRest;
	private final SheetMore more;
	private final ViewGroup seen;
	private final ViewGroup acts;
	@Nullable
	private Subject subject;
	// What the strip shows, which is not made again for the same.
	private List<Projects.Seen> shown = List.of();
	private boolean resting;
	// Counts what was asked for below it: an older answer shows nothing.
	private int reads;

	SheetContent(@NonNull AppCompatActivity activity, @NonNull View sheet,
			@NonNull View signs, @NonNull Runnable close,
			@NonNull Consumer<Runnable> atRest) {
		this.activity = activity;
		this.sheet = sheet;
		this.signs = signs;
		this.close = close;
		this.atRest = atRest;
		more = new SheetMore(sheet.findViewById(R.id.sheet_more_shaders),
				close);
		seen = sheet.findViewById(R.id.sheet_seen);
		acts = sheet.findViewById(R.id.list_acts);
		setSeen(List.of());
	}

	void setSubject(@NonNull Subject subject) {
		this.subject = subject;
	}

	/** Ask what is offered now. */
	void refresh() {
		if (subject == null) {
			return;
		}
		String folder = subject.folder();
		MaterialButton chip = signs.findViewById(R.id.sheet_folder);
		chip.setText(folder);
		chip.setVisibility(folder != null ? View.VISIBLE : View.GONE);
		chip.setOnClickListener(v -> {
			close.run();
			subject.showFolder();
		});
		large(R.id.sheet_wallpaper, subject.wallpaper());
		large(R.id.sheet_share, subject.share());
		CharSequence of = subject.wallpaperOf();
		TextView note = sheet.findViewById(R.id.sheet_wallpaper_of);
		note.setText(of);
		note.setVisibility(of != null ? View.VISIBLE : View.GONE);
		sheet.findViewById(R.id.sheet_all).setOnClickListener(v -> {
			close.run();
			subject.showAll();
		});
		showActs();
	}

	/** The sheet opens; changed runs once there is more to refresh. */
	void opens(@NonNull Runnable changed) {
		if (subject != null) {
			subject.opens(changed);
		}
	}

	/** Ask what was opened last. */
	void readSeen() {
		if (subject != null) {
			subject.lastOpened(opened ->
					atRest.accept(() -> setSeen(opened)));
		}
	}

	/** It rests: open, what goes on below is read; closed, that goes. */
	void rest(boolean open) {
		if (open != resting) {
			resting = open;
			readMore();
		}
	}

	// Again whenever what stands above it is another.
	private void readMore() {
		int asked = ++reads;
		if (!resting) {
			more.clear();
		} else if (subject != null) {
			subject.more(shown, sections -> atRest.accept(() -> {
				if (asked == reads) {
					more.show(sections);
				}
			}));
		}
	}

	private void large(int id, @Nullable Act act) {
		MaterialButton button = sheet.findViewById(id);
		button.setVisibility(act != null ? View.VISIBLE : View.GONE);
		if (act != null) {
			// Short to see, and whole to hear.
			button.setContentDescription(act.title());
			button.setOnClickListener(v -> act.run().run());
		}
	}

	// Nothing says that nothing was opened.
	private void setSeen(@NonNull List<Projects.Seen> opened) {
		int visibility = opened.isEmpty() ? View.GONE : View.VISIBLE;
		sheet.findViewById(R.id.sheet_seen_head).setVisibility(visibility);
		sheet.findViewById(R.id.sheet_seen_scroll).setVisibility(visibility);
		if (same(opened, shown)) {
			return;
		}
		shown = List.copyOf(opened);
		seen.removeAllViews();
		LayoutInflater inflater = activity.getLayoutInflater();
		for (Projects.Seen one : shown) {
			View tile = inflater.inflate(R.layout.sheet_seen_tile, seen, false);
			FileNameView name = tile.findViewById(R.id.seen_name);
			// The library, which has no kind, is no name of a shader.
			name.setName(PathName.called(one.path().toString(),
					one.kind() != null ? one.name() : null));
			byte[] png = one.png();
			if (png != null) {
				((ImageView) tile.findViewById(R.id.seen_picture))
						.setImageBitmap(BitmapFactory.decodeByteArray(png, 0,
								png.length));
			}
			tile.setOnClickListener(v -> {
				close.run();
				if (subject != null) {
					subject.open(one);
				}
			});
			asButton(tile);
			seen.addView(tile);
		}
		readMore();
	}

	private static boolean same(@NonNull List<Projects.Seen> a,
			@NonNull List<Projects.Seen> b) {
		boolean same = a.size() == b.size();
		for (int i = 0; same && i < a.size(); ++i) {
			same = a.get(i).id().equals(b.get(i).id()) &&
					a.get(i).path().equals(b.get(i).path()) &&
					java.util.Arrays.equals(a.get(i).png(), b.get(i).png());
		}
		return same;
	}

	/** Make the list anew, from what can be done now. */
	void showActs() {
		acts.removeAllViews();
		if (subject == null) {
			return;
		}
		boolean first = true;
		for (List<Act> group : subject.acts()) {
			for (int i = 0; i < group.size(); ++i) {
				addAct(group.get(i), i == 0, i == group.size() - 1,
						i > 0 ? 2 : first ? 0 : 10);
				first = false;
			}
		}
		signs.findViewById(R.id.sheet_more).setEnabled(!first);
	}

	private void addAct(@NonNull Act act, boolean top, boolean bottom,
			int gap) {
		View row = activity.getLayoutInflater().inflate(R.layout.sheet_act,
				acts, false);
		int color = act.danger()
				? ContextCompat.getColor(activity, R.color.se_error)
				: MaterialColors.getColor(row, com.google.android.material.R
						.attr.colorOnSurface);
		ImageView icon = row.findViewById(R.id.act_icon);
		icon.setImageResource(act.icon());
		icon.setImageTintList(ColorStateList.valueOf(color));
		TextView title = row.findViewById(R.id.act_title);
		title.setText(act.title());
		title.setTextColor(color);
		TextView value = row.findViewById(R.id.act_value);
		value.setText(act.value());
		value.setVisibility(act.value() != null ? View.VISIBLE : View.GONE);
		((FittingLinearLayout) row.findViewById(R.id.act_words))
				.setFits(SheetContent::fitWords);
		row.setBackground(ground(top, bottom));
		row.setOnClickListener(v -> {
			close.run();
			act.run().run();
		});
		asButton(row);
		float density = activity.getResources().getDisplayMetrics().density;
		((ViewGroup.MarginLayoutParams) row.getLayoutParams()).topMargin =
				Math.round(gap * density);
		acts.addView(row);
	}

	private static boolean fitWords(@NonNull FittingLinearLayout words) {
		TextView title = (TextView) words.getChildAt(0);
		View value = words.getChildAt(1);
		boolean below = value.getVisibility() == View.VISIBLE &&
				title.getPaint().measureText(title.getText().toString()) +
						value.getMeasuredWidth() > words.getMeasuredWidth() -
						12 * words.getResources().getDisplayMetrics().density;
		int orientation = below ? LinearLayout.VERTICAL
				: LinearLayout.HORIZONTAL;
		if (words.getOrientation() == orientation) {
			return false;
		}
		words.setOrientation(orientation);
		var params = (LinearLayout.LayoutParams) title.getLayoutParams();
		params.width = below ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
		params.weight = below ? 0 : 1;
		return true;
	}

	@NonNull
	private RippleDrawable ground(boolean top, boolean bottom) {
		float round = 20 * activity.getResources().getDisplayMetrics().density;
		var shape = new MaterialShapeDrawable(ShapeAppearanceModel.builder()
				.setTopLeftCornerSize(top ? round : 0)
				.setTopRightCornerSize(top ? round : 0)
				.setBottomLeftCornerSize(bottom ? round : 0)
				.setBottomRightCornerSize(bottom ? round : 0)
				.build());
		shape.setFillColor(ColorStateList.valueOf(ContextCompat.getColor(
				activity, R.color.sheet_group)));
		return new RippleDrawable(ColorStateList.valueOf(
				MaterialColors.getColor(acts, androidx.appcompat.R.attr
						.colorControlHighlight)), shape, null);
	}

	static void asButton(@NonNull View view) {
		ViewCompat.setAccessibilityDelegate(view,
				new AccessibilityDelegateCompat() {
			@Override
			public void onInitializeAccessibilityNodeInfo(@NonNull View host,
					@NonNull AccessibilityNodeInfoCompat info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				info.setClassName(android.widget.Button.class.getName());
			}
		});
	}
}
