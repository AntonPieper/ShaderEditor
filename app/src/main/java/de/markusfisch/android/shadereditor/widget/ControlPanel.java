package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Tried;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

/**
 * The open panel of a shader's controls: a row each, a number a slider,
 * a choice its words, a colour a colour, and before them the switch of its
 * sound, where it has one. While a finger drags, only that row stays. A
 * changed row has a small arrow beside its name, which brings it back;
 * Reset all brings back every one, then offers to undo that. Main thread.
 */
public final class ControlPanel extends LinearLayout {
	// A slider goes from 0 to this, a whole number's by its steps: in the
	// control's own numbers a range may be too narrow for a float.
	private static final int RANGE = 100;
	// So near the author's value a slider under a finger stops at it, and
	// one that is not is back at it.
	private static final float DETENT = 2;
	private static final float NEAR = 1e-3f;
	// An ordinary row's height, in dp.
	private static final int ROW = 52;
	// How wide the picture in a photo's button is, in dp.
	private static final int PHOTO = 68;
	// From this font scale on, names stand above their controls.
	private static final float NAMES_ABOVE = 1.5f;

	/** Where the photos for a shader's pictures come from. */
	public interface Photos {
		/** Have somebody choose one for control. */
		void choose(@NonNull Control control);

		/** Tell done how value looks, width pixels wide, or null. */
		void picture(@NonNull Control.Value value, int width,
				@NonNull Consumer<Bitmap> done);
	}

	private final List<Row> rows = new ArrayList<>();
	@Nullable
	private Photos photos;
	@Nullable
	private Adjusting adjusting;
	@Nullable
	private Runnable done;
	@Nullable
	private View ceiling;
	// Where it stands in the layout, while it is lifted out of it.
	@Nullable
	private ViewGroup home;
	private ViewGroup.LayoutParams homeParams;
	private LinearLayout list;
	private Rows scroll;
	private View footer;
	private View soundRow;
	private SoundChip sound;
	private SongRow song;
	private TryRows tries;
	private Button reset;
	@Nullable
	private Drawable background;
	// Values set here, not by a person.
	private boolean showing;
	@StringRes
	private int authorSaid = R.string.controls_author;
	private boolean dragging;
	// The row whose colour opened or closed, to be in sight once laid out.
	@Nullable
	private View toShow;

	public ControlPanel(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		list = findViewById(R.id.control_list);
		soundRow = findViewById(R.id.control_sound_row);
		sound = findViewById(R.id.control_sound);
		song = new SongRow(this);
		tries = new TryRows(this);
		scroll = findViewById(R.id.control_rows);
		footer = findViewById(R.id.control_footer);
		reset = findViewById(R.id.control_reset);
		reset.setOnClickListener(v -> {
			if (adjusting != null && adjusting.canUndoReset()) {
				adjusting.undoReset();
				tries.undoReset();
			} else if (adjusting != null) {
				adjusting.resetAll();
				tries.reset();
			}
			showValues();
		});
		findViewById(R.id.control_done).setOnClickListener(v -> {
			if (done != null) {
				done.run();
			}
		});
		// Also where Android's bars are hidden, as in Full screen: they
		// come with an error or a stroke, and Done stays clear of them.
		ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
			Insets bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.navigationBars() |
							WindowInsetsCompat.Type.displayCutout());
			setPadding(isLandscape() ? 0 : bars.left, 0, bars.right,
					bars.bottom);
			return insets;
		});
	}

	/**
	 * How TalkBack says the value a row goes back to, where that is not
	 * the author's.
	 */
	public void setAuthorSaid(@StringRes int text) {
		authorSaid = text;
	}

	/** Never above the top of view, as the toolbar above it. */
	public void setCeiling(@NonNull View view) {
		ceiling = view;
	}

	/** Stand in content, with nothing above it, until it closes. */
	public void lift(@NonNull ViewGroup content, int index,
			@NonNull ViewGroup.LayoutParams params) {
		home = (ViewGroup) getParent();
		homeParams = getLayoutParams();
		home.removeView(this);
		content.addView(this, index, params);
		ViewCompat.requestApplyInsets(this);
	}

	/** turn: the switch of the sound was tapped. */
	public void setOnSound(
			@NonNull CompoundButton.OnCheckedChangeListener turn) {
		sound.setOnCheckedChangeListener(turn);
	}

	/** Take what has the song of the shader. */
	public void setSong(@NonNull SongRow.Host host) {
		song.setHost(host);
	}

	/** Take what has the photos of the shader. */
	public void setPhotos(@NonNull Photos host) {
		photos = host;
	}

	/** Take what is tried with the shader, and who draws with it. */
	public void setTrying(@NonNull Trying tried,
			@NonNull Consumer<Tried> shows) {
		tries.set(tried, shows);
	}

	/** Show what there is to try, which became another. */
	public void showTries() {
		tries.show();
		showValues();
	}

	/** The clock on the wall went on, and the hour that is tried with it. */
	public void showHour() {
		if (!dragging) {
			tries.showHour();
		}
	}

	/**
	 * Take whether the shader has a sound, and as {@link SoundChip#show}
	 * whether it is heard. That is
	 * no control of it: Reset all leaves it.
	 */
	public void showSound(boolean there, boolean heard, boolean atZero) {
		soundRow.setVisibility(!there ? GONE
				: dragging ? INVISIBLE : VISIBLE);
		sound.show(heard, atZero);
		song.update();
	}

	/** done: Done was tapped; Back and Escape close it, too. */
	public void open(@NonNull Adjusting adjusting, @NonNull Runnable done) {
		this.adjusting = adjusting;
		this.done = done;
		for (Control control : adjusting.controls()) {
			Row row = new Row(control);
			rows.add(row);
			list.addView(row.view);
		}
		findViewById(R.id.control_try_end).setVisibility(
				rows.isEmpty() ? GONE : VISIBLE);
		tries.show();
		showValues();
		song.setOpen(true);
		setVisibility(VISIBLE);
		scroll.scrollTo(0, 0);
	}

	public void close() {
		adjusting = null;
		done = null;
		drag(null);
		toShow = null;
		reset.setMinHeight(dp(48));
		song.setOpen(false);
		setVisibility(GONE);
		for (Row row : rows) {
			list.removeView(row.view);
		}
		rows.clear();
		if (home != null) {
			((ViewGroup) getParent()).removeView(this);
			home.addView(this, homeParams);
			home = null;
		}
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int height = MeasureSpec.getSize(heightMeasureSpec);
		int top = 0;
		for (View view = home == null ? ceiling : null;
				view != null && view != getParent().getParent();
				view = view.getParent() instanceof View parent
						? parent
						: null) {
			top += view.getTop();
		}
		int room = height - top;
		if (isLandscape()) {
			// At the side, under the bar; the picture keeps the rest.
			widthMeasureSpec = MeasureSpec.makeMeasureSpec(Math.min(
					MeasureSpec.getSize(widthMeasureSpec) / 2, dp(480)),
					MeasureSpec.EXACTLY);
		} else {
			room = Math.min(room, height / 2);
		}
		measureChild(footer, widthMeasureSpec, heightMeasureSpec);
		// Also while a finger drags and it does not show: it keeps its
		// place, so the row under the finger does, too.
		scroll.maxHeight = Math.max(0, room - getPaddingBottom() -
				footer.getMeasuredHeight());
		super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(
				Math.max(0, room), MeasureSpec.AT_MOST));
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		if (toShow != null) {
			// Of a row taller than the rows, its top.
			toShow.requestRectangleOnScreen(new Rect(0, 0, toShow.getWidth(),
					Math.min(toShow.getHeight(), scroll.getHeight())), true);
			toShow = null;
		}
	}

	boolean namesAbove() {
		return getResources().getConfiguration().fontScale >= NAMES_ABOVE;
	}

	boolean isDragging() {
		return dragging;
	}

	/** What is tried is another: that is what Reset all takes then. */
	void triedOther() {
		if (adjusting != null && tries.isTried()) {
			adjusting.forgetReset();
		}
		showValues();
	}

	/** A name as a row has it; reset: its arrow was tapped. */
	@NonNull
	TextView name(@StringRes int text, @NonNull Runnable reset) {
		return name(getContext().getText(text), reset);
	}

	@NonNull
	private TextView name(@NonNull CharSequence text,
			@NonNull Runnable reset) {
		TextView name = (TextView) LayoutInflater.from(getContext()).inflate(
				R.layout.control_name, this, false);
		name.setText(text);
		name.setOnClickListener(v -> reset.run());
		return name;
	}

	/** A row of name and value, one above the other in a large font. */
	@NonNull
	LinearLayout row(@NonNull TextView name, @NonNull View value) {
		Context context = getContext();
		boolean above = namesAbove();
		LinearLayout view = new LinearLayout(context);
		view.setOrientation(above ? VERTICAL : HORIZONTAL);
		view.setGravity(above ? Gravity.NO_GRAVITY : Gravity.CENTER_VERTICAL);
		view.setMinimumHeight(dp(ROW));
		view.setPaddingRelative(dp(8), 0, dp(8), 0);
		if (above) {
			view.addView(name, new LayoutParams(
					ViewGroup.LayoutParams.WRAP_CONTENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
		} else {
			// The controls align; the arrow sits right beside the name.
			// Beside the first line of a tall control: as high as an
			// ordinary row, at its top.
			FrameLayout column = new FrameLayout(context);
			column.setMinimumHeight(dp(ROW));
			column.addView(name, new FrameLayout.LayoutParams(
					ViewGroup.LayoutParams.WRAP_CONTENT,
					ViewGroup.LayoutParams.WRAP_CONTENT,
					Gravity.CENTER_VERTICAL | Gravity.START));
			LayoutParams top = new LayoutParams(dp(96),
					ViewGroup.LayoutParams.WRAP_CONTENT);
			top.gravity = Gravity.TOP;
			view.addView(column, top);
		}
		view.addView(value, new LayoutParams(above
				? ViewGroup.LayoutParams.MATCH_PARENT
				: 0, ViewGroup.LayoutParams.WRAP_CONTENT, above ? 0 : 1));
		return view;
	}

	/** While a finger has its slider, only row stays. */
	@NonNull
	Slider.OnSliderTouchListener drags(@NonNull View row) {
		return new Slider.OnSliderTouchListener() {
			@Override
			public void onStartTrackingTouch(@NonNull Slider s) {
				drag(row);
			}

			@Override
			public void onStopTrackingTouch(@NonNull Slider s) {
				drag(null);
			}
		};
	}

	/** Give name the arrow that resets it, or take it away. */
	void showReset(@NonNull TextView name, boolean changed) {
		// The name says it once; changed, a tap on it resets.
		Drawable arrow = changed
				? AppCompatResources.getDrawable(getContext(),
				R.drawable.ic_history)
				: null;
		if (arrow != null) {
			arrow = arrow.mutate();
			arrow.setBounds(0, 0, dp(18), dp(18));
			arrow.setTint(MaterialColors.getColor(name,
					androidx.appcompat.R.attr.colorPrimary));
		}
		name.setCompoundDrawablesRelative(null, null, arrow, null);
		name.setClickable(changed);
		// What holds a focus keeps it: after its reset the name stays,
		// or the focus would jump to the top of the screen.
		name.setFocusable(changed || name.isFocused());
		name.setContentDescription(changed
				? getContext().getString(R.string.controls_reset,
				name.getText())
				: null);
		name.setImportantForAccessibility(
				changed || name.isAccessibilityFocused()
				? IMPORTANT_FOR_ACCESSIBILITY_YES
				: IMPORTANT_FOR_ACCESSIBILITY_NO);
	}

	private boolean isLandscape() {
		return getResources().getConfiguration().orientation ==
				Configuration.ORIENTATION_LANDSCAPE;
	}

	private int dp(float dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}

	// Every row as the values are now, the arrows and Reset all with them.
	public void showValues() {
		Adjusting now = adjusting;
		if (now == null) {
			return;
		}
		showing = true;
		for (Row row : rows) {
			row.show(now);
		}
		showing = false;
		if (dragging) {
			// It does not show, and a new text asks for a layout.
			return;
		}
		// Two lines for one text, one for the other: the footer keeps the
		// higher, so no row moves when a finger lifts.
		reset.setMinHeight(Math.max(reset.getMinHeight(), reset.getHeight()));
		reset.setText(now.canUndoReset()
				? R.string.controls_undo_reset
				: R.string.controls_reset_all);
		reset.setEnabled(now.canUndoReset() || now.anyChanged() ||
				tries.isTried());
	}

	// While a finger drags, only its row stays; when it lifts, it is kept.
	void drag(@Nullable View dragged) {
		dragging = dragged != null;
		// The row stays under the finger, on a card; the picture shows
		// around it.
		if (dragging && background == null) {
			background = getBackground();
			setBackground(null);
		} else if (!dragging && background != null) {
			setBackground(background);
			background = null;
		}
		scroll.setVerticalScrollBarEnabled(!dragging);
		for (Row row : rows) {
			aside(row.view, dragged);
		}
		aside(findViewById(R.id.control_try), dragged);
		if (soundRow.getVisibility() != GONE) {
			soundRow.setVisibility(dragged == null ? VISIBLE : INVISIBLE);
		}
		song.setAside(dragging);
		footer.setVisibility(dragged == null ? VISIBLE : INVISIBLE);
		if (!dragging && adjusting != null) {
			adjusting.rest();
			showValues();
		}
	}

	// Of a row that is there only dragged stays, or all for null; of those
	// to try each by itself.
	private void aside(@NonNull View row, @Nullable View dragged) {
		if (row.getId() == R.id.control_try ||
				row.getId() == R.id.control_weather) {
			for (int i = 0; i < ((ViewGroup) row).getChildCount(); ++i) {
				aside(((ViewGroup) row).getChildAt(i), dragged);
			}
		} else if (row.getVisibility() != GONE) {
			row.setVisibility(dragged == null || row == dragged
					? VISIBLE : INVISIBLE);
			row.setBackground(row == dragged ? card() : null);
		}
	}

	// A key's change, a tap or a choice is whole; a drag rests on lifting.
	private void moved(@NonNull Control control,
			@NonNull Control.Value value,
			boolean resting) {
		if (showing || adjusting == null) {
			return;
		}
		adjusting.move(control, value);
		if (resting) {
			adjusting.rest();
		}
		showValues();
	}

	private Drawable card() {
		GradientDrawable card = new GradientDrawable();
		card.setColor(ContextCompat.getColor(getContext(),
				R.color.se_level_bar));
		card.setCornerRadius(dp(16));
		return card;
	}

	// Whether its slider goes by whole numbers: a float counts no further.
	private static boolean steps(@NonNull Control control) {
		return control.kind() == Control.Kind.INT &&
				control.max() - control.min() <= 1 << 24;
	}

	/** Where on its slider value is. */
	static float position(@NonNull Control control, double value) {
		double from = value - control.min();
		return (float) (steps(control)
				? from
				: from / (control.max() - control.min()) * RANGE);
	}

	/** The value at position, the very author's where it stops at that. */
	static double valueAt(@NonNull Control control, float position,
			boolean dragging) {
		double author = control.author().number();
		boolean steps = steps(control);
		if (Math.abs(position - position(control, author)) <
				(dragging && !steps ? DETENT : NEAR)) {
			return author;
		}
		if (steps) {
			return control.min() + position;
		}
		double range = control.max() - control.min();
		// To a millionth of the range, finer than a finger: a copy and a
		// shared text show the number.
		return new BigDecimal(control.min() + range * position / RANGE)
				.setScale(6 - (int) Math.floor(Math.log10(range)),
						RoundingMode.HALF_EVEN)
				.doubleValue();
	}

	private static String said(@NonNull Control control, float position) {
		return control.kind() == Control.Kind.INT
				? String.valueOf(Math.round(valueAt(control, position,
				false)))
				: NumberFormat.getPercentInstance().format(position / RANGE);
	}

	/**
	 * What TalkBack says of a slider: its name, its value, and the
	 * author's where that is another one.
	 */
	static String spoken(@NonNull Control control, double value,
			boolean changed, @NonNull String authors) {
		return control.name() + ", " +
				said(control, position(control, value)) +
				(changed ? ", " + authors : "");
	}

	private final class Row {
		@NonNull
		final Control control;
		@NonNull
		final LinearLayout view;
		@NonNull
		final TextView name;
		@Nullable
		SpokenSlider slider;
		@Nullable
		MaterialButtonToggleGroup choices;
		@Nullable
		ColourControl colour;
		@Nullable
		MaterialButton photo;
		// What its button shows the picture of.
		@Nullable
		private Control.Value pictured;
		// Whether the name offers a reset; null before it first shows.
		@Nullable
		private Boolean changed;

		Row(@NonNull Control control) {
			this.control = control;
			Context context = getContext();
			name = name(control.name(), this::reset);
			View value = switch (control.kind()) {
				case CHOICE -> choices = choices();
				case COLOUR -> colour = new ColourControl(context,
						control.name(), new ColourControl.Listener() {
					@Override
					public void onColour(@NonNull double[] rgb,
							boolean resting) {
						moved(control, Control.Value.of(rgb), resting);
					}

					@Override
					public void onDrag(boolean down) {
						drag(down ? view : null);
					}

					@Override
					public void onOpen() {
						toShow = view;
					}
				});
				case PICTURE -> photo = photo();
				default -> slider = slider();
			};
			view = ControlPanel.this.row(name, value);
			if (slider != null) {
				slider.addOnSliderTouchListener(drags(view));
			}
			ViewCompat.addAccessibilityAction(value, context.getString(
					R.string.controls_reset, control.name()), (v, args) -> {
				reset();
				return true;
			});
		}

		void reset() {
			if (adjusting != null) {
				adjusting.reset(control);
				showValues();
			}
		}

		void show(@NonNull Adjusting adjusting) {
			Control.Value value = adjusting.value(control);
			if (changed == null || changed != adjusting.isChanged(control)) {
				changed = adjusting.isChanged(control);
				showReset(name, changed);
			}
			if (choices != null) {
				choices.check(choices.getChildAt((int) value.number()).getId());
				// The chosen word says what it was, as a slider does.
				for (int i = 0; i < choices.getChildCount(); ++i) {
					MaterialButton word = (MaterialButton) choices.getChildAt(i);
					word.setContentDescription(changed && i == (int) value.number()
							? word.getText() + ", " + getContext().getString(
									authorSaid, control.choices().get(
											(int) control.author().number()))
							: null);
				}
			} else if (photo != null) {
				photo.setText(value.photo() != null
						? R.string.controls_other_photo
						: R.string.controls_own_photo);
				photo.setContentDescription(
						control.name() + ", " + photo.getText());
				showPicture(value);
			} else if (colour != null) {
				colour.setColour(value.numbers());
			} else if (slider != null) {
				slider.setValue(position(control, value.number()));
				String authors = getContext().getString(
						authorSaid, said(control, position(
								control, control.author().number())));
				slider.say(spoken(control, value.number(), changed, authors),
						control.name() + (changed ? ", " + authors : ""));
			}
		}

		private MaterialButtonToggleGroup choices() {
			MaterialButtonToggleGroup group = new Choices(getContext());
			group.setSingleSelection(true);
			group.setSelectionRequired(true);
			group.setContentDescription(control.name());
			for (String word : control.choices()) {
				MaterialButton button = new MaterialButton(getContext(), null,
						com.google.android.material.R.attr
								.materialButtonOutlinedStyle);
				button.setText(word);
				// A word wider than the panel breaks, and is not cut.
				button.setEllipsize(null);
				button.setPaddingRelative(dp(4), button.getPaddingTop(),
						dp(4), button.getPaddingBottom());
				group.addView(button, new LayoutParams(0,
						ViewGroup.LayoutParams.WRAP_CONTENT));
			}
			group.addOnButtonCheckedListener((g, id, checked) -> {
				if (checked) {
					moved(control, Control.Value.of(
							g.indexOfChild(g.findViewById(id))), true);
				}
			});
			return group;
		}

		// A small picture at its start, flush with the frame.
		private MaterialButton photo() {
			MaterialButton button = new MaterialButton(getContext(), null,
					com.google.android.material.R.attr
							.materialButtonOutlinedStyle);
			button.setInsetTop(0);
			button.setInsetBottom(0);
			button.setMinHeight(dp(48));
			button.setCornerRadius(dp(8));
			button.setClipToOutline(true);
			button.setEllipsize(null);
			button.setPaddingRelative(0, 0, dp(12), 0);
			button.setIconPadding(dp(12));
			button.setIconTint(null);
			button.setIconGravity(MaterialButton.ICON_GRAVITY_START);
			showPicture(button, null);
			button.setOnClickListener(v -> {
				if (photos != null) {
					photos.choose(control);
				}
			});
			return button;
		}

		private void showPicture(@NonNull Control.Value value) {
			if (photos == null || value.equals(pictured)) {
				return;
			}
			pictured = value;
			photos.picture(value, dp(PHOTO), picture -> {
				if (value.equals(pictured)) {
					showPicture(photo, picture);
				}
			});
		}

		// Its middle, as a screen shows a photo; empty while there is none.
		private void showPicture(@NonNull MaterialButton button,
				@Nullable Bitmap picture) {
			Bitmap icon = Bitmap.createBitmap(dp(PHOTO), dp(48),
					Bitmap.Config.ARGB_8888);
			if (picture != null) {
				float scale = Math.max((float) icon.getWidth() /
						picture.getWidth(), (float) icon.getHeight() /
						picture.getHeight());
				Canvas canvas = new Canvas(icon);
				canvas.translate(icon.getWidth() / 2f, icon.getHeight() / 2f);
				canvas.scale(scale, scale);
				canvas.drawBitmap(picture, -picture.getWidth() / 2f,
						-picture.getHeight() / 2f,
						new Paint(Paint.FILTER_BITMAP_FLAG));
			}
			button.setIcon(new BitmapDrawable(getResources(), icon));
		}

		private SpokenSlider slider() {
			SpokenSlider slider = new SpokenSlider(getContext());
			slider.setRing(position(control, control.author().number()));
			slider.setValueTo(position(control, control.max()));
			if (steps(control)) {
				slider.setStepSize(1);
				slider.setTickVisible(false);
			}
			slider.setLabelBehavior(LabelFormatter.LABEL_GONE);
			slider.setTrackStopIndicatorSize(0);
			slider.setLabelFormatter(v -> said(control, v));
			slider.addOnChangeListener((s, v, fromUser) -> {
				if (fromUser) {
					moved(control, Control.Value.of(
							valueAt(control, v, dragging)), !dragging);
				}
			});
			return slider;
		}
	}

	/** Rows that scroll, cut between two of them where that costs little. */
	public static final class Rows extends ScrollView {
		int maxHeight = Integer.MAX_VALUE;

		public Rows(Context context, @Nullable AttributeSet attrs) {
			super(context, attrs);
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(
					maxHeight, MeasureSpec.AT_MOST));
			ViewGroup content = (ViewGroup) getChildAt(0);
			if (content == null ||
					content.getMeasuredHeight() <= getMeasuredHeight()) {
				return;
			}
			var rows = new ArrayList<View>();
			addRows(content, rows);
			int[] heights = new int[rows.size()];
			// An ordinary row at this font is a slider's; where there is
			// none, the lowest.
			int slider = 0;
			int lowest = Integer.MAX_VALUE;
			for (int i = 0; i < heights.length; ++i) {
				View row = rows.get(i);
				heights[i] = row.getMeasuredHeight();
				lowest = Math.min(lowest, heights[i]);
				// Its control comes after its name.
				if (slider == 0 && row instanceof ViewGroup group &&
						(group.getChildAt(1) instanceof Slider ||
								row.getId() == R.id.weather_row)) {
					slider = heights[i];
				}
			}
			setMeasuredDimension(getMeasuredWidth(), cut(getMeasuredHeight(),
					content.getPaddingTop(), heights,
					slider > 0 ? slider : lowest));
		}

		// Those to try count one by one: together they are higher
		// than the panel may be.
		private static void addRows(@NonNull ViewGroup in,
				@NonNull List<View> rows) {
			for (int i = 0; i < in.getChildCount(); ++i) {
				View row = in.getChildAt(i);
				if ((row.getId() == R.id.control_try ||
						row.getId() == R.id.control_weather) &&
						row.getVisibility() != GONE) {
					addRows((ViewGroup) row, rows);
				} else if (row.getVisibility() != GONE) {
					rows.add(row);
				}
			}
		}

		/**
		 * How high rows, below top, show in room: up to the last that is
		 * whole where that gives away less than give, else all of room.
		 */
		static int cut(int room, int top, @NonNull int[] rows, int give) {
			int whole = top;
			int count = 0;
			while (count < rows.length && whole + rows[count] <= room) {
				whole += rows[count++];
			}
			return count > 0 && room - whole < give ? whole : room;
		}
	}
}
