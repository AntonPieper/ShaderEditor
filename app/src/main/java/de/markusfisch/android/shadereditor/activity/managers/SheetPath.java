package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Resources;
import android.graphics.LinearGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.graphics.PictureTone;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.SheetPicture;

/**
 * Where everything of the sheet is while it is open so far: the picture and
 * the name go from the bar to their places in the open sheet, the bar
 * fades first and the rest comes last. Moving and fading alone, so that
 * nothing is laid out on the way.
 */
final class SheetPath {
	private final Resources resources;
	private final View sheet;
	private final View scrim;
	private final View bar;
	private final TextView barName;
	private final View ground;
	private final SheetPicture picture;
	private final View pictureTap;
	private final NestedScrollView scroll;
	private final ViewGroup rest;
	private final View signs;
	private final TextView name;
	private final boolean sideways;
	private float progress;
	private boolean list;

	/** scrim lies over the code, under sheet. */
	SheetPath(@NonNull View sheet, @NonNull View scrim, boolean sideways) {
		this.sheet = sheet;
		this.scrim = scrim;
		this.sideways = sideways;
		resources = sheet.getResources();
		bar = sheet.findViewById(R.id.shader_bar);
		barName = bar.findViewById(R.id.bar_name);
		ground = sheet.findViewById(R.id.sheet_ground);
		picture = sheet.findViewById(R.id.sheet_picture);
		pictureTap = sheet.findViewById(R.id.sheet_picture_tap);
		scroll = sheet.findViewById(R.id.sheet_scroll);
		rest = sheet.findViewById(R.id.sheet_rest);
		signs = sheet.findViewById(R.id.sheet_signs);
		name = rest.findViewById(R.id.sheet_name);
		name.setPivotX(0);
		name.setPivotY(0);
		if (!sideways) {
			// As high as the rest leaves it, but never less than this.
			pictureTap.setMinimumHeight(Math.round(.3f *
					resources.getDisplayMetrics().heightPixels));
		}
		FittingLinearLayout large = rest.findViewById(R.id.sheet_large);
		large.setFits(SheetPath::fitLarge);
		scroll.setOnScrollChangeListener((NestedScrollView v, int x, int y,
				int oldX, int oldY) -> layPicture());
		sheet.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			place();
			lay(progress);
		});
		tint();
	}

	/** Take whether the list stands in place of the rest. */
	void setList(boolean list) {
		this.list = list;
		padScroll();
	}

	/** Keep clear of bars, Android's and a cutout; the grounds do not. */
	void pad(@NonNull Insets bars) {
		bar.setPadding(bars.left, 0, bars.right, 0);
		float half = sideways ? .5f : 0;
		int width = resources.getDisplayMetrics().widthPixels;
		signs.setPadding(bars.left + dp(4), bars.top + dp(4),
				bars.right + dp(4), 0);
		scroll.setPadding(half > 0 ? 0 : bars.left, 0, bars.right,
				bars.bottom);
		// The folder stands over what is beside the picture.
		View folder = (View) signs.findViewById(R.id.sheet_folder)
				.getParent();
		var params = (LinearLayout.LayoutParams) folder.getLayoutParams();
		params.setMarginStart(sideways
				? Math.max(dp(8), Math.round(width * half) - bars.left - dp(44))
				: dp(8));
		folder.setLayoutParams(params);
		padScroll();
	}

	// The list and, beside the picture, the rest begin under the signs.
	private void padScroll() {
		int top = list || sideways
				? signs.getPaddingTop() + dp(56)
				: 0;
		scroll.setPadding(scroll.getPaddingLeft(), top,
				scroll.getPaddingRight(), scroll.getPaddingBottom());
	}

	private void place() {
		View tap = bar.findViewById(R.id.bar_picture);
		float size = resources.getDimension(R.dimen.bar_picture);
		float x = bar.getLeft() + tap.getLeft() + tap.getWidth() / 2f;
		float y = bar.getTop() + tap.getTop() + tap.getHeight() / 2f;
		// As high as what the list hides leaves it, also while it is gone.
		picture.setPlaces(new RectF(x - size / 2, y - size / 2,
						x + size / 2, y + size / 2),
				sideways
						? new RectF(0, 0, pictureTap.getWidth(),
								sheet.getHeight())
						: new RectF(0, 0, sheet.getWidth(),
								pictureTap.getHeight()), sideways);
	}

	private void layPicture() {
		picture.lay(progress, sideways ? 0 : scroll.getScrollY());
	}

	// The one place that says where everything is while it is open so far.
	void lay(float p) {
		progress = p;
		layPicture();
		ground.setAlpha(p);
		// Black at the end: the picture behind the code is dark again before
		// any of it is seen.
		scrim.setAlpha(p < .8f ? .75f * p : .6f + (p - .8f) * 2);
		float gone = Math.max(0, 1 - p / .3f);
		bar.setAlpha(gone);
		bar.setVisibility(gone > 0 ? View.VISIBLE : View.INVISIBLE);
		signs.setAlpha(Math.max(0, (p - .5f) * 2));
		signs.setVisibility(p > .5f ? View.VISIBLE : View.INVISIBLE);
		// The name in the bar goes before the picture grows over it; the
		// large one comes with the picture, under it or beside it.
		((View) barName.getParent()).setAlpha(Math.max(0,
				1 - p / SheetPicture.NAMED));
		float ends = sideways ? pictureTap.getWidth()
				: pictureTap.getHeight();
		RectF at = picture.at(p);
		name.setTranslationX(sideways ? at.right - ends : 0);
		name.setTranslationY(sideways ? 0
				: at.bottom - ends + scroll.getScrollY() * (1 - p));
		float small = barName.getTextSize() / name.getTextSize();
		name.setScaleX(small + (1 - small) * p);
		name.setScaleY(small + (1 - small) * p);
		name.setAlpha(Math.max(0, Math.min(1,
				(p - SheetPicture.NAMED) / .2f)));
		float rests = Math.max(0, (p - .4f) / .6f);
		for (int i = rest.getChildCount(); i-- > 0; ) {
			View child = rest.getChildAt(i);
			if (child != name) {
				child.setAlpha(rests);
			}
		}
	}

	/** The picture is another one: the ground follows it. */
	void tint() {
		int plain = MaterialColors.getColor(sheet, com.google.android.material
				.R.attr.colorSurfaceContainer);
		int tone = PictureTone.of(picture.getPicture(), plain);
		picture.setTone(tone);
		// One colour with the end of the picture, and from there on into the
		// app's own.
		var shape = new ShapeDrawable(new RectShape());
		shape.setShaderFactory(new ShapeDrawable.ShaderFactory() {
			@Override
			public Shader resize(int width, int height) {
				float ends = sideways
						? (float) pictureTap.getWidth() / width
						: (float) pictureTap.getHeight() / height;
				return new LinearGradient(0, 0, sideways ? width : 0,
						sideways ? 0 : height, new int[]{tone, tone, plain},
						new float[]{0, Math.min(1, ends), 1},
						Shader.TileMode.CLAMP);
			}
		});
		ground.setBackground(shape);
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
