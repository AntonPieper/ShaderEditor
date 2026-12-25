package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.BarSign;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
import de.markusfisch.android.shadereditor.graphics.PictureTone;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * Where everything is while the sheet is open so far. The running shader
 * itself moves to the middle of what the sheet leaves free; the name grows
 * out of the bar. Moving and fading alone, so that nothing is laid out on
 * the way and the shader's surface keeps its size.
 */
final class SheetPath {
	private final Resources resources;
	private final View sheet;
	private final View over;
	private final View signs;
	private final View shader;
	private final View bar;
	private final CodeSwitch code;
	private final ImageView picture;
	private final View names;
	private final View state;
	private final View sound;
	private final BarSign shaders;
	private final View edge;
	private final NestedScrollView scroll;
	private final ViewGroup rest;
	private final boolean sideways;
	// What the sheet is upright, null sideways.
	@Nullable
	private final SheetPage page;
	private final View handle;
	// In portrait: from the bar to the open sheet.
	private final Grown name;
	private final Grown line;
	private final int plain;
	private int tone;
	private int tinted;
	private float progress;
	private boolean list;
	private boolean hasPicture;
	// How far the shader goes, and how far a sheet that lies sideways.
	private float shift;
	private int way;

	/** over is the shader's part of the screen, signs what stands there. */
	SheetPath(@NonNull View sheet, @NonNull View over, @NonNull View signs,
			@NonNull View shader, boolean sideways) {
		this.sheet = sheet;
		this.over = over;
		this.signs = signs;
		this.shader = shader;
		this.sideways = sideways;
		resources = sheet.getResources();
		bar = sheet.findViewById(R.id.shader_bar);
		code = bar.findViewById(R.id.bar_code);
		picture = bar.findViewById(R.id.bar_picture);
		names = bar.findViewById(R.id.bar_names);
		state = bar.findViewById(R.id.bar_state);
		sound = bar.findViewById(R.id.bar_sound);
		shaders = bar.findViewById(R.id.bar_shaders);
		edge = sheet.findViewById(R.id.sheet_edge);
		scroll = sheet.findViewById(R.id.sheet_scroll);
		page = sheet instanceof SheetPage upright ? upright : null;
		handle = sheet.findViewById(R.id.sheet_handle);
		rest = SheetPage.find(sheet, R.id.sheet_rest);
		name = new Grown(bar.findViewById(R.id.bar_name),
				rest.findViewById(R.id.sheet_name));
		line = new Grown(bar.findViewById(R.id.bar_line),
				rest.findViewById(R.id.sheet_line));
		plain = MaterialColors.getColor(sheet, com.google.android.material
				.R.attr.colorSurfaceContainer);
		if (sideways) {
			bar.setBackgroundColor(plain);
		}
		edge.setBackground(new GradientDrawable(sideways
				? GradientDrawable.Orientation.LEFT_RIGHT
				: GradientDrawable.Orientation.TOP_BOTTOM,
				new int[]{0, 0x8c000000, 0xff000000}));
		((FittingLinearLayout) rest.findViewById(R.id.sheet_large)).setFits(
				SheetPath::fitLarge);
		sheet.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			place();
			lay(progress);
		});
		setPicture(null);
	}

	/** Take whether the list stands in place of the rest. */
	void setList(boolean list) {
		this.list = list;
		padScroll();
	}

	/** Take how far a sheet that lies sideways goes. */
	void setWay(int way) {
		if (way != this.way) {
			this.way = way;
			lay(progress);
		}
	}

	/** Keep clear of bars, Android's and a cutout; the grounds do not. */
	void pad(@NonNull Insets bars) {
		bar.setPadding(bars.left, 0, bars.right, sideways ? bars.bottom : 0);
		int width = resources.getDisplayMetrics().widthPixels;
		signs.setPadding(bars.left + dp(4), bars.top + dp(4),
				bars.right + dp(4), 0);
		// Its top is padScroll's: set back in between, it would ask for a
		// layout each time.
		scroll.setPadding(sideways ? 0 : bars.left, scroll.getPaddingTop(),
				bars.right, bars.bottom);
		// The folder stands over what is beside the shader.
		View folder = (View) signs.findViewById(R.id.sheet_folder)
				.getParent();
		var params = (LinearLayout.LayoutParams) folder.getLayoutParams();
		int start = sideways
				? Math.max(dp(8), width / 2 - bars.left - dp(44))
				: dp(8);
		// Not for the same insets, see SystemBarMetrics.setHeight.
		if (params.getMarginStart() != start) {
			params.setMarginStart(start);
			folder.setLayoutParams(params);
		}
		// Android's signs are white, whatever the shader draws.
		var strip = new LayerDrawable(new Drawable[]{new ColorDrawable(
				ContextCompat.getColor(sheet.getContext(),
						R.color.se_bars_ground))});
		strip.setLayerGravity(0, Gravity.TOP);
		strip.setLayerHeight(0, bars.top);
		over.setBackground(strip);
		padScroll();
	}

	// Beside the shader the rest and the list begin under the signs.
	private void padScroll() {
		scroll.setPadding(scroll.getPaddingLeft(), sideways
						? signs.getPaddingTop() + dp(56) : 0,
				scroll.getPaddingRight(), scroll.getPaddingBottom());
	}

	private void place() {
		int room = page != null ? page.getRoom() : 0;
		int free = ((View) sheet.getParent()).getHeight() -
				sheet.getHeight() + room;
		if (sideways) {
			shift = scroll.getWidth() / 2f;
		} else if (!list || shift == 0) {
			// The list reaches higher: the shader stays where it is.
			shift = (shader.getHeight() - Math.max(0, free)) / 2f;
		}
		if (name.large.isAttachedToWindow()) {
			int scrolled = page != null ? page.scrolled() : 0;
			int moved = pictureRoom();
			// Closed the bar is at the page's top, wherever it is laid out.
			int up = room - (page != null ? bar.getTop() : 0);
			name.place(sheet, moved, up, scrolled);
			line.place(sheet, moved, up, scrolled);
		}
	}

	/** The page stands at the shader again: its names are where they are. */
	void stands() {
		place();
		lay(progress);
	}

	/** The page was scrolled. */
	void scrolled() {
		lay(progress);
	}

	/** Whether nothing of the shader is seen. */
	boolean covers() {
		return page != null && !list && progress == 1 && page.share() == 1;
	}

	/**
	 * Take whether the bar shows the picture beside the name, for the list;
	 * it is laid out for that where nobody sees it. A large font needs all
	 * of its width for the name.
	 */
	void setPictured(boolean pictured) {
		boolean shown = pictured && hasPicture &&
				resources.getConfiguration().fontScale <= 1.3f;
		picture.setVisibility(shown ? View.VISIBLE : View.GONE);
	}

	// How far the picture has moved the name.
	private int pictureRoom() {
		return picture.getVisibility() == View.GONE ? 0
				: resources.getDimensionPixelSize(R.dimen.bar_picture) +
						2 * resources.getDimensionPixelSize(
								R.dimen.bar_picture_gap);
	}

	// The one place that says where everything is while it is open so far.
	void lay(float p) {
		progress = p;
		if (page != null) {
			layPage(p);
			return;
		}
		code.setAlpha(1 - between(0, .3f, p));
		shaders.setAlpha(1 - between(0, .2f, p));
		state.setAlpha(1 - between(0, .3f, p));
		sound.setAlpha(1 - between(0, .3f, p));
		over.setAlpha(between(.6f, 1, p));
		signs.setAlpha(between(.6f, 1, p));
		signs.setVisibility(p > .6f ? View.VISIBLE : View.INVISIBLE);
		bar.setVisibility(p < .4f ? View.VISIBLE : View.INVISIBLE);
		laySideways(p);
	}

	// From the bar to the shader's first screen, and from there, scrolled,
	// to the list, where the bar stands at the foot again: there it stays
	// while the page comes or goes with the list.
	private void layPage(float p) {
		float q = list ? 0 : page.share();
		boolean grows = q == 0;
		code.setAlpha(grows ? 1 - between(0, .3f, p) : 1);
		shaders.setAlpha(grows ? 1 - between(0, .2f, p) : 1);
		state.setAlpha(grows ? 1 - between(0, .3f, p) : 1);
		sound.setAlpha(grows ? 1 - between(0, .3f, p) : 1);
		float there = between(.7f, 1, q);
		// The keyboard stands in its place while one searches.
		boolean bars = grows ? p < .4f : there > 0 && !page.isTyping();
		bar.setAlpha(grows ? 1 : there);
		layLit(grows ? 0 : p);
		show(bar, bars);
		int foot = ((View) sheet.getParent()).getHeight() -
				page.footHeight() - sheet.getTop();
		bar.setTranslationY((grows ? page.getRoom() : foot) - bar.getTop());
		page.foot().setTranslationY(foot);
		page.foot().setAlpha(there);
		page.placeNew(there * between(.5f, 1, p), foot);
		float topped = between(.6f, 1, q);
		page.top().setAlpha(topped);
		show(page.top(), topped > 0);
		over.setAlpha(between(.6f, 1, p));
		float signed = between(.6f, 1, p) * (1 - between(0, .5f, q));
		signs.setAlpha(signed);
		show(signs, signed > 0);
		page.layGround();
		// Closed, the list reaches under Android's bar where the open
		// shader's row is short. It is there before its first text is seen.
		page.setListAlpha(grows ? between(0, .1f, p) : 1);
		edge.setTranslationY(page.getRoomLeft());
		handle.setTranslationY(page.getRoom());
		layUpright(grows ? p : 1);
		shader.setTranslationY(-shift * p);
		if (!grows) {
			name.putBack();
			line.putBack();
		}
	}

	// What is lit says where one is: at the code, or in the list.
	private void layLit(float listed) {
		code.setUnder(listed);
		shaders.setLit(listed);
		if (shaders.isSelected() != listed > 0) {
			shaders.setSelected(listed > 0);
		}
		picture.setAlpha(listed);
		names.setTranslationX(-pictureRoom() * (1 - listed));
	}

	// Not told again: a view that hears it draws itself anew.
	private static void show(@NonNull View view, boolean shown) {
		int visibility = shown ? View.VISIBLE : View.INVISIBLE;
		if (view.getVisibility() != visibility) {
			view.setVisibility(visibility);
		}
	}

	private void layUpright(float p) {
		float toned = between(.2f, .8f, p);
		page.setGroundAlpha(Math.round(255 * toned));
		int melts = ColorUtils.blendARGB(plain, tone, toned);
		if (melts != tinted) {
			tinted = melts;
			edge.getBackground().setTint(melts);
		}
		// Its upper end melts into the shader, but for the list's.
		edge.setPivotY(edge.getHeight());
		edge.setScaleY(list ? 0 : between(.28f, 1, p));
		name.lay(p);
		line.lay(p);
		float rests = between(.05f, .3f, p);
		for (int i = rest.getChildCount(); i-- > 0; ) {
			View child = rest.getChildAt(i);
			if (child != name.large && child != line.large) {
				child.setAlpha(rests);
			}
		}
		handle.setAlpha(between(.02f, .1f, p) * (1 - between(.35f, .7f, p)));
	}

	// The finger moves the whole up; the bar stays at the foot, and the
	// panel comes from the end at its full height.
	private void laySideways(float p) {
		View panel = sheet.findViewById(R.id.sheet_panel);
		panel.setVisibility(p > 0 ? View.VISIBLE : View.INVISIBLE);
		panel.setTranslationY(-(1 - p) * way);
		panel.setTranslationX((1 - p) * (2 * shift + edge.getWidth()));
		bar.setTranslationY(p * way);
		bar.setAlpha(1 - between(.1f, .4f, p));
		names.setAlpha(1 - between(.05f, .28f, p));
		shader.setTranslationX(-shift * p);
	}

	/** Take the picture of what is open: the ground has its tone. */
	void setPicture(@Nullable Bitmap bitmap) {
		hasPicture = bitmap != null;
		picture.setImageBitmap(bitmap);
		// While the ground is seen, its hue does not jump for a like one.
		tone = PictureTone.of(bitmap, plain,
				progress > 0 && tone != plain ? tone : 0);
		var ground = new GradientDrawable(sideways
				? GradientDrawable.Orientation.LEFT_RIGHT
				: GradientDrawable.Orientation.TOP_BOTTOM,
				new int[]{tone, plain});
		if (page != null) {
			page.setGround(ground);
		} else {
			scroll.setBackground(ground);
		}
		tinted = tone;
		edge.getBackground().setTint(tone);
		lay(progress);
	}

	/** Return how far p is on its way from a to b, eased at both ends. */
	static float between(float a, float b, float p) {
		float t = Math.max(0, Math.min(1, (p - a) / (b - a)));
		return t * t * (3 - 2 * t);
	}

	/** A text of the bar and the large one it becomes, at one place. */
	private static final class Grown {
		private final TextView small;
		private final TextView large;
		private final Rect from = new Rect();
		private final Rect to = new Rect();

		Grown(@NonNull TextView small, @NonNull TextView large) {
			this.small = small;
			this.large = large;
			for (View view : new View[]{small, large}) {
				view.setPivotX(0);
				view.setPivotY(0);
			}
		}

		// From the bar, moved down to below the room, to the unscrolled page.
		void place(@NonNull View sheet, int moved, int down, int scrolled) {
			from.setEmpty();
			to.setEmpty();
			((ViewGroup) sheet).offsetDescendantRectToMyCoords(small, from);
			((ViewGroup) sheet).offsetDescendantRectToMyCoords(large, to);
			from.offset(-moved, down);
			to.offset(0, scrolled);
		}

		/** The small one stands in the bar again. */
		void putBack() {
			put(small, 0, 0, 1);
			small.setAlpha(1);
		}

		void lay(float p) {
			float least = small.getTextSize() / large.getTextSize();
			float scale = least + (1 - least) * between(0, .8f, p);
			float x = from.left + (to.left - from.left) *
					between(.2f, .75f, p);
			float y = from.top + (to.top - from.top) * p;
			put(small, x - from.left, y - from.top, scale / least);
			put(large, x - to.left, y - to.top, scale);
			float changed = between(.1f, .25f, p);
			small.setAlpha(1 - changed);
			large.setAlpha(changed);
		}

		private static void put(@NonNull View view, float x, float y,
				float scale) {
			view.setTranslationX(x);
			view.setTranslationY(y);
			view.setScaleX(scale);
			view.setScaleY(scale);
		}
	}

	// One under the other where the two words do not fit side by side.
	private static boolean fitLarge(@NonNull FittingLinearLayout row) {
		boolean below = false;
		int shown = 0;
		for (int i = row.getChildCount(); i-- > 0; ) {
			shown += row.getChildAt(i).getVisibility() == View.VISIBLE ? 1 : 0;
		}
		for (int i = row.getChildCount(); shown > 1 && i-- > 0; ) {
			var button = (MaterialButton)
					row.getChildAt(i);
			float needs = button.getPaint().measureText(
					button.getText().toString()) + button.getIconSize() +
					button.getIconPadding() + button.getPaddingLeft() +
					button.getPaddingRight();
			below |= needs > row.getMeasuredWidth() / 2f -
					8 * row.getResources().getDisplayMetrics().density;
		}
		int orientation = below ? LinearLayout.VERTICAL
				: LinearLayout.HORIZONTAL;
		if (row.getOrientation() == orientation) {
			return false;
		}
		row.setOrientation(orientation);
		for (int i = row.getChildCount(); i-- > 0; ) {
			var params = (LinearLayout.LayoutParams)
					row.getChildAt(i).getLayoutParams();
			params.width = below ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
			params.weight = below ? 0 : 1;
		}
		return true;
	}

	private int dp(int value) {
		return Math.round(value * resources.getDisplayMetrics().density);
	}
}
