package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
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
import androidx.core.text.BidiFormatter;
import androidx.core.util.Consumer;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.navigation.Description;
import de.markusfisch.android.shadereditor.widget.ShortText;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Chosen;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.Mouse;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.RanWords;
import de.markusfisch.android.shadereditor.widget.SheetPage;
import de.markusfisch.android.shadereditor.widget.TilePlace;

/**
 * What the open sheet offers of the shader: the wallpaper, sharing, its
 * folder, what was opened last, and the list of the rest. It is asked for
 * as the sheet opens, and drawn as it is told.
 */
public final class SheetContent {
	/** What is open, as the screen that has it tells. */
	public interface Subject {
		/** Which it is: equal for the same alone; null for none. */
		@Nullable
		Object id();

		/** What leads to its folder, null where it has none to show. */
		@Nullable
		String folder();

		void showFolder();

		/** Null where it can be none, else named as the button says it. */
		@Nullable
		Act wallpaper();

		/** What the button of the wallpaper says. */
		@NonNull
		CharSequence wallpaperWord();

		/**
		 * What the wallpaper would show in place of the open file, said in
		 * words of its own; null when it is that.
		 */
		@Nullable
		CharSequence wallpaperOf();

		/** How it ran as the wallpaper; null for none, "" until read. */
		@Nullable
		CharSequence howItRan();

		@Nullable
		Act share();

		/** The other things, in groups that belong together. */
		@NonNull
		List<List<Act>> acts();

		/** What the open file says of itself; null where nothing does. */
		@Nullable
		Description about();

		/** Whose shader it is a copy of; null where nothing says so. */
		@Nullable
		CommunityShaders.Origin origin();

		/** Open that shader. */
		void openOrigin();

		/** Read both again; changed runs once one is another. */
		void describe(@NonNull Runnable changed);

		/** Show all of it, title on top. */
		void showAbout(@NonNull String title);

		/** Whether the open file can be described. */
		boolean canDescribe();

		/** Write its description, title on top. */
		void write(@NonNull String title);

		/** The sheet opens; changed runs once more is known to offer. */
		void opens(@NonNull Runnable changed);

		/** Those opened before the open one, the last first. */
		void lastOpened(@NonNull Consumer<List<Projects.Seen>> opened);

		void open(@NonNull Projects.Seen seen);

		/** Show all shaders. */
		void showAll();
	}

	/** Which of Last opened are chosen, as the list has them. */
	interface Choice {
		boolean isOn();

		boolean has(@NonNull Projects.Seen seen);

		void toggle(@NonNull Projects.Seen seen);
	}

	private final AppCompatActivity activity;
	private final SheetPage sheet;
	private final View signs;
	private final Runnable close;
	private final ViewGroup seen;
	private final ViewGroup acts;
	@Nullable
	private Subject subject;
	// Told the one opened before the open one, null for none.
	@NonNull
	private Consumer<Projects.Seen> onSeen = before -> {
	};
	// What the places the tiles lie in are called.
	@NonNull
	private Chosen.Places places = entry -> List.of();
	// Whose lines of how it ran were asked for.
	@Nullable
	private Object ranOf;
	private int ranLines;
	// What the strip shows, which is not made again for the same.
	private List<Projects.Seen> shown = List.of();
	@Nullable
	private Choice choice;
	@Nullable
	private CommunityShaders.Origin origin;
	// What the rows of the list offer now. They are made again only for a
	// list that looks different, as it is asked for with every key typed.
	private List<List<Act>> offered = List.of();

	SheetContent(@NonNull AppCompatActivity activity, @NonNull SheetPage sheet,
			@NonNull View signs, @NonNull Runnable close) {
		this.activity = activity;
		this.sheet = sheet;
		this.signs = signs;
		this.close = close;
		seen = find(R.id.sheet_seen);
		acts = find(R.id.list_acts);
		// Within a row of the list it is not stopped at by itself.
		View title = find(R.id.sheet_seen_title);
		ViewCompat.setAccessibilityHeading(title, true);
		ViewCompat.setScreenReaderFocusable(title, true);
		ViewCompat.setScreenReaderFocusable(find(R.id.sheet_ran), true);
		asButton(find(R.id.sheet_origin));
		setSeen(List.of());
	}

	private <T extends View> T find(int id) {
		return sheet.find(id);
	}

	void setSubject(@NonNull Subject subject) {
		this.subject = subject;
	}

	void setOnSeen(@NonNull Consumer<Projects.Seen> seen) {
		onSeen = seen;
	}

	void setChoice(@NonNull Choice choice) {
		this.choice = choice;
		choiceChanged();
	}

	/** Others are chosen now. */
	void choiceChanged() {
		boolean on = choice != null && choice.isOn();
		// It leads away from them.
		find(R.id.sheet_all).setVisibility(on ? View.INVISIBLE : View.VISIBLE);
		for (int i = 0; i < seen.getChildCount(); ++i) {
			View tile = seen.getChildAt(i);
			boolean has = on && choice.has(shown.get(i));
			View mark = tile.findViewById(R.id.seen_chosen);
			mark.setVisibility(on ? View.VISIBLE : View.GONE);
			mark.setActivated(has);
			((TilePlace) tile.findViewById(R.id.seen_tile)).setChosen(has);
		}
	}

	private void choose(@NonNull Projects.Seen one) {
		if (choice != null) {
			choice.toggle(one);
		}
	}

	@Nullable
	Object id() {
		return subject != null ? subject.id() : null;
	}

	/** Ask what is offered now; open: one looks at it. */
	void refresh(boolean open) {
		if (subject == null) {
			return;
		}
		String folder = subject.folder();
		MaterialButton chip = signs.findViewById(R.id.sheet_folder);
		chip.setText(folder);
		chip.setVisibility(folder != null ? View.VISIBLE : View.GONE);
		chip.setOnClickListener(v -> subject.showFolder());
		showOrigin();
		showAbout();
		large(R.id.sheet_wallpaper, subject.wallpaper());
		MaterialButton wallpaper = find(R.id.sheet_wallpaper);
		CharSequence word = subject.wallpaperWord();
		if (!TextUtils.equals(word, wallpaper.getText())) {
			wallpaper.setText(word);
			// As wide as the row, it would ask for no place beside Share.
			wallpaper.requestLayout();
		}
		large(R.id.sheet_share, subject.share());
		CharSequence of = subject.wallpaperOf();
		TextView note = find(R.id.sheet_wallpaper_of);
		note.setText(of);
		note.setVisibility(of != null ? View.VISIBLE : View.GONE);
		showRan(open);
		find(R.id.sheet_all).setOnClickListener(
				v -> subject.showAll());
		showActs();
	}

	// Nothing below moves while one looks: lines that come or go wait until
	// the sheet is closed.
	private void showRan(boolean open) {
		TextView lines = find(R.id.sheet_ran);
		CharSequence ran = subject.howItRan();
		if ("".equals(ran)) {
			// After a turn the open sheet asks before it is read.
			return;
		}
		int count = ran == null ? 0 : ran.toString().split("\n").length;
		if (!open || !Objects.equals(ranOf, subject.id()) ||
				count == ranLines) {
			ranOf = subject.id();
			ranLines = count;
			lines.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
			lines.setText(ran);
			// One sentence to hear.
			lines.setContentDescription(ran == null ? null : ran.toString()
					.replace(RanWords.AND, ", ").replace("\n", ", "));
		}
	}

	/** The sheet opens; changed runs once there is more to refresh. */
	void opens(@NonNull Runnable changed) {
		if (subject != null) {
			subject.opens(changed);
		}
	}

	/** The open file may say something else of itself. */
	void describe(@NonNull Runnable changed) {
		if (subject != null) {
			subject.describe(changed);
		}
	}

	private void showOrigin() {
		CommunityShaders.Origin of = subject.origin();
		if (Objects.equals(of, origin)) {
			return;
		}
		origin = of;
		TextView line = find(R.id.sheet_origin);
		line.setVisibility(of != null ? View.VISIBLE : View.GONE);
		if (of == null) {
			return;
		}
		// Each keeps its own direction.
		BidiFormatter bidi = BidiFormatter.getInstance();
		String name = bidi.unicodeWrap(of.name());
		SpannableStringBuilder words = new SpannableStringBuilder(
				activity.getString(R.string.copy_of, name));
		int from = words.toString().lastIndexOf(name);
		words.setSpan(new ForegroundColorSpan(MaterialColors.getColor(line,
						androidx.appcompat.R.attr.colorPrimary)), from,
				from + name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		words.append(" \u00b7 ").append(bidi.unicodeWrap(of.author()));
		if (!of.licence().isEmpty()) {
			words.append(" \u00b7 ").append(of.licence().equals("other")
					? activity.getString(R.string.about_licence_other)
					: bidi.unicodeWrap(of.licence()));
		}
		line.setText(words);
		line.setOnClickListener(v -> {
			close.run();
			subject.openOrigin();
		});
	}

	private void showAbout() {
		Description about = subject.about();
		ShortText text = find(R.id.sheet_about);
		text.setVisibility(about != null ? View.VISIBLE : View.GONE);
		if (about != null) {
			text.show(about.line(), about.more(), v -> subject.showAbout(
					name()));
		}
		View describe = find(R.id.sheet_describe);
		describe.setVisibility(about == null && subject.canDescribe()
				? View.VISIBLE : View.GONE);
		describe.setOnClickListener(v -> subject.write(name()));
	}

	private String name() {
		return ((FileNameView) find(R.id.sheet_name)).getName();
	}

	/** Ask what was opened last; told says when it may be shown. */
	void readSeen(@NonNull Consumer<Runnable> told) {
		if (subject != null) {
			subject.lastOpened(opened ->
					told.accept(() -> setSeen(opened)));
		}
	}

	private void large(int id, @Nullable Act act) {
		MaterialButton button = find(id);
		button.setVisibility(act != null ? View.VISIBLE : View.GONE);
		if (act != null) {
			// Short to see, and whole to hear.
			button.setContentDescription(act.title());
			button.setOnClickListener(v -> act.run().run());
		}
	}

	// Nothing says that nothing was opened.
	private void setSeen(@NonNull List<Projects.Seen> opened) {
		onSeen.accept(opened.isEmpty() ? null : opened.get(0));
		int visibility = opened.isEmpty() ? View.GONE : View.VISIBLE;
		find(R.id.sheet_seen_head).setVisibility(visibility);
		find(R.id.sheet_seen_scroll).setVisibility(visibility);
		// The same shaders keep their tiles: one made anew under a finger
		// would not get the tap, and a picture can be read at any time.
		if (same(opened, shown)) {
			List<Projects.Seen> before = shown;
			shown = List.copyOf(opened);
			for (int i = 0; i < shown.size(); ++i) {
				if (!Objects.equals(before.get(i).shot(), shown.get(i).shot())) {
					showPicture(seen.getChildAt(i), shown.get(i));
				}
			}
			nameSeen();
			return;
		}
		shown = List.copyOf(opened);
		seen.removeAllViews();
		LayoutInflater inflater = activity.getLayoutInflater();
		for (int i = 0; i < shown.size(); ++i) {
			// What the tile stands for, as last read.
			int index = i;
			View tile = inflater.inflate(R.layout.sheet_seen_tile, seen, false);
			tile.<FileNameView>findViewById(R.id.seen_name).setTwoLines(true);
			showPicture(tile, shown.get(i));
			tile.setOnLongClickListener(v -> {
				choose(shown.get(index));
				return true;
			});
			Mouse.onTile(tile);
			tile.setOnKeyListener((v, code, event) -> {
				if (code == KeyEvent.KEYCODE_SPACE && event.getAction() ==
						KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
					choose(shown.get(index));
				}
				return code == KeyEvent.KEYCODE_SPACE;
			});
			tile.setOnClickListener(v -> {
				if (choice != null && choice.isOn()) {
					choose(shown.get(index));
					return;
				}
				close.run();
				if (subject != null) {
					subject.open(shown.get(index));
				}
			});
			ViewCompat.setAccessibilityDelegate(tile,
					new AccessibilityDelegateCompat() {
				@Override
				public void onInitializeAccessibilityNodeInfo(
						@NonNull View host,
						@NonNull AccessibilityNodeInfoCompat info) {
					super.onInitializeAccessibilityNodeInfo(host, info);
					info.setClassName(android.widget.Button.class.getName());
					info.addAction(new AccessibilityNodeInfoCompat
							.AccessibilityActionCompat(
							AccessibilityNodeInfoCompat.ACTION_LONG_CLICK,
							activity.getString(R.string.nav_choose)));
					boolean on = choice != null && choice.isOn();
					info.setCheckable(on);
					info.setChecked(on && choice.has(shown.get(index)));
				}
			});
			seen.addView(tile);
		}
		nameSeen();
		choiceChanged();
	}

	private static void showPicture(@NonNull View tile,
			@NonNull Projects.Seen one) {
		byte[] png = one.png();
		((ImageView) tile.findViewById(R.id.seen_picture)).setImageBitmap(
				png != null
						? BitmapFactory.decodeByteArray(png, 0, png.length)
						: null);
	}

	/** What stands in Last opened. */
	@NonNull
	List<Projects.Seen> shown() {
		return shown;
	}

	/** Calls the tiles as what the folders hold says now; reads nothing. */
	void nameSeen() {
		for (int i = 0; i < seen.getChildCount(); ++i) {
			View tile = seen.getChildAt(i);
			String called = nameOf(shown.get(i));
			// As the list's pictures: a shader without its ending, and the
			// whole name to hear, with where it lies if two sound alike.
			String said = said(shown.get(i), called);
			if (!said.contentEquals(String.valueOf(
					tile.getContentDescription()))) {
				tile.<FileNameView>findViewById(R.id.seen_name).setName(
						Naming.shown(called));
				tile.setContentDescription(said);
			}
		}
	}

	// The name to hear, with where it lies if two tiles sound alike.
	@NonNull
	private String said(@NonNull Projects.Seen one, @NonNull String called) {
		List<Chosen.Entry> entries = new ArrayList<>();
		for (Projects.Seen seen : shown) {
			entries.add(entry(seen));
		}
		Chosen.Entry entry = entry(one);
		String in = Chosen.where(entries, entry.key(), entry.path(), called,
				places);
		return in != null
				? called + ", " + activity.getString(R.string.nav_in_folder, in)
				: called;
	}

	/** What the tile of seen stands for. */
	@NonNull
	static Chosen.Entry entry(@NonNull Projects.Seen seen) {
		return Chosen.seen(seen.id(), seen.path().toString(), nameOf(seen),
				seen.site(), false);
	}

	void setPlaces(@NonNull Chosen.Places places) {
		this.places = places;
	}

	/** What the sheet calls it. */
	@NonNull
	static String nameOf(@NonNull Projects.Seen seen) {
		return Kept.of(seen.id()).called(seen.path().toString(),
				seen.kind() != null ? seen.name() : null);
	}

	private static boolean same(@NonNull List<Projects.Seen> a,
			@NonNull List<Projects.Seen> b) {
		boolean same = a.size() == b.size();
		for (int i = 0; same && i < a.size(); ++i) {
			same = a.get(i).id().equals(b.get(i).id()) &&
					a.get(i).path().equals(b.get(i).path());
		}
		return same;
	}

	/** Show what can be done now. */
	void showActs() {
		List<List<Act>> before = offered;
		offered = subject != null ? subject.acts() : List.of();
		signs.findViewById(R.id.sheet_more).setEnabled(!offered.isEmpty());
		if (looks(offered).equals(looks(before))) {
			return;
		}
		acts.removeAllViews();
		for (int group = 0; group < offered.size(); ++group) {
			for (int i = 0; i < offered.get(group).size(); ++i) {
				addAct(group, i);
			}
		}
	}

	private static List<List<Act>> looks(@NonNull List<List<Act>> groups) {
		List<List<Act>> looks = new ArrayList<>();
		for (List<Act> group : groups) {
			List<Act> look = new ArrayList<>();
			for (Act act : group) {
				look.add(act.look());
			}
			looks.add(look);
		}
		return looks;
	}

	private void addAct(int group, int index) {
		Act act = offered.get(group).get(index);
		boolean top = index == 0;
		boolean bottom = index == offered.get(group).size() - 1;
		int gap = !top ? 2 : group > 0 ? 10 : 0;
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
		if (act.run() != null) {
			row.setOnClickListener(v -> {
				Act now = offered.get(group).get(index);
				close.run();
				now.run().run();
			});
			asButton(row);
		} else {
			// Read out whole, but nothing to press.
			row.setClickable(false);
			row.setFocusable(false);
			ViewCompat.setScreenReaderFocusable(row, true);
		}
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

	private static void asButton(@NonNull View view) {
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
