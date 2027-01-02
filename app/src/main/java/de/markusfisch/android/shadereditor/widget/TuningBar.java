package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Paint;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.tuning.LiteralText;
import de.markusfisch.android.shadereditor.tuning.Statement;
import de.markusfisch.android.shadereditor.tuning.TunedPlace;
import de.markusfisch.android.shadereditor.tuning.TuningSession;
import de.markusfisch.android.shadereditor.tuning.TuningStep;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;

/**
 * The bar that tunes numbers of the code while the picture shows (EDITOR
 * 15). What is tuned, its step and where it started are one value,
 * {@link Tuned}; the bar shows it and tells its {@link TuningSession}
 * every change. Main thread.
 */
public class TuningBar extends LinearLayout {
	/** What the screen does where the bar cannot. */
	public interface Host {
		/** A value was set: the picture shows whole again. */
		void changed();

		/**
		 * The bar closes: keep the values (Done, Back), or every number
		 * tuned is as it was when the bar opened (Revert).
		 */
		void end(boolean keep);

		/** Close what lies over the bar, as Back does first: whether any. */
		boolean closeOver();

		/** Another number is tuned: bring its line into view. */
		void retargeted(@NonNull TuningSession.Tuned tuned);

		/** Tell then whether the number, or its colour, can be a control. */
		void canControl(boolean colour, @NonNull Consumer<Boolean> then);

		/** End tuning and show its slider in Adjust, made where none is. */
		void control(boolean colour);
	}

	/** The key of the field a step of one's own is typed in. */
	public static final String STEP_FIELD = "tuning_step";
	// The narrowest the ruler shares a row, and the field there.
	private static final int MIN_RULER_DP = 160;
	private static final int MIN_FIELD_DP = 112;
	// Beside a step that is long even in its short form.
	private static final int LEAST_RULER_DP = 96;
	// As long a number as that field keeps room for.
	private static final String LONG_VALUE = "-0000.000";
	// Of a shorter piece of the statement the word Done is no use.
	private static final int MIN_LINE = 20;
	// What Compare and the menu take, and Compare with its word.
	private static final int SIGNS_DP = 96;
	private static final String[] RGBA = {"r", "g", "b", "a"};

	/**
	 * What is tuned: the place, the value it started at and has now,
	 * the step, and the literal whose style the value is written in,
	 * which is what was typed once something was.
	 */
	public record Tuned(@NonNull TunedPlace place, @NonNull BigDecimal start,
			@NonNull BigDecimal value, @NonNull BigDecimal step,
			@NonNull BigDecimal firstStep, @NonNull String style) {
		@NonNull
		Tuned with(@NonNull BigDecimal value) {
			return new Tuned(place, start, value, step,
					firstStep, style);
		}

		@NonNull
		Tuned withStep(@NonNull BigDecimal step) {
			return new Tuned(place, start, value, step,
					firstStep, style);
		}

		@NonNull
		Tuned typed(@NonNull String literal) {
			BigDecimal typedValue = LiteralText.value(literal.startsWith("-")
					? literal.substring(1)
					: literal);
			if (typedValue == null) {
				return this;
			}
			return new Tuned(place, start,
					literal.startsWith("-") ? typedValue.negate() : typedValue,
					step, firstStep, literal.startsWith("-")
					? literal.substring(1)
					: literal);
		}

		/**
		 * What is written from the place's signStart to its end: the
		 * text as it was while the value is the one it started at.
		 */
		@NonNull
		public String text() {
			return changed() || !style.equals(place.style())
					? place.text(style, value, step)
					: place.text(place.style(), value, BigDecimal.ONE);
		}

		/** Whether the value is another than the one it started at. */
		public boolean changed() {
			return value.compareTo(start) != 0;
		}

		boolean integer() {
			return place.type != de.markusfisch.android.shadereditor.opengl
					.Tuning.Type.FLOAT;
		}
	}

	@Nullable
	private Tuned tuned;
	// The literal of the tuned number's text when the bar opened: Before
	// shows its start as it was written then.
	@NonNull
	private String startStyle = "";
	@Nullable
	private TuningSession session;
	@Nullable
	private Host host;
	// The steps chosen per number while that file is open: by where the
	// number starts, and by its id in the session while edits move it.
	private final Map<String, BigDecimal> stepsByStart = new HashMap<>();
	private final Map<Integer, BigDecimal> stepsById = new HashMap<>();
	@Nullable
	private String stepsFor;
	private boolean turns;
	private TuningLine lineView;
	private android.widget.ImageButton previous;
	private android.widget.ImageButton next;
	@Nullable
	private Statement statement;
	private EditText valueView;
	// The field holds text typed for the tuned number, not taken yet:
	// only the user's edits make it so, and every move settles it.
	private boolean typing;
	private boolean showingValue;
	private MaterialButton decrease;
	private MaterialButton increase;
	private MaterialButton stepView;
	private MaterialButton beforeView;
	private MaterialButton doneView;
	private View moreView;
	// The value, its ruler and the step share one row, as in landscape.
	private boolean oneRow;
	// Whether Before was on when a press of it began, and when that was:
	// an up event's own down time is not to be trusted (Android 6's
	// input tool sends none); and whether a flip may wait for a build.
	private boolean wasBefore;
	private long pressedAt;
	private boolean flipped;
	private TuningRuler ruler;
	// The value when a drag on the ruler began.
	@NonNull
	private BigDecimal dragFrom = BigDecimal.ZERO;
	private int bottomInset;
	// The ruler takes a screen reader's focus once the bar shows and no
	// keyboard covers it: a service moves its focus off a view under one.
	private boolean focusing;
	// The id of the number the pane was last about.
	private int named;
	private boolean keyboardMoves;
	// The view the bar stays below, so the bars above it can be read.
	@Nullable
	private View ceiling;
	// Whether a vec3 or vec4 is shown as a colour, and the views of its
	// parts in either mode.
	private boolean colourMode;
	private MaterialButton colourView;
	private LinearLayout coloursView;
	private final java.util.List<SpokenSlider> sliders =
			new java.util.ArrayList<>();
	private final java.util.List<TextView> sliderValues = new java.util.ArrayList<>();
	// Whether the bar sets the sliders itself, not the user.
	private boolean showing;
	private boolean sliding;

	public TuningBar(Context context) {
		super(context);
	}

	public TuningBar(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	// Before's clicks come from a screen reader and keys; a touch holds.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		lineView = findViewById(R.id.tuning_line);
		previous = findViewById(R.id.tuning_previous);
		next = findViewById(R.id.tuning_next);
		previous.setOnClickListener(v -> step(false));
		next.setOnClickListener(v -> step(true));
		valueView = findViewById(R.id.tuning_value);
		decrease = findViewById(R.id.tuning_decrease);
		increase = findViewById(R.id.tuning_increase);
		stepView = findViewById(R.id.tuning_step);
		ruler = findViewById(R.id.tuning_ruler);
		colourView = findViewById(R.id.tuning_colour);
		coloursView = findViewById(R.id.tuning_colours);
		colourView.setOnClickListener(v -> setColourMode(!colourMode));
		lineView.setTypeface(ShaderEditorApp.preferences.getFont());
		valueView.setTypeface(ShaderEditorApp.preferences.getFont());
		decrease.setOnClickListener(v -> press(-1));
		increase.setOnClickListener(v -> press(1));
		stepView.setOnClickListener(v -> chooseStep());
		moreView = findViewById(R.id.tuning_more);
		moreView.setOnClickListener(v -> openMenu());
		name(moreView, moreView.getContentDescription());
		name(colourView, getContext().getString(R.string.tuning_colour));
		oneRow = ruler.getParent() == valueView.getParent();
		// The swatch beside it comes and goes.
		lineView.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (right - left != oldRight - oldLeft) {
				showLine();
			}
		});
		beforeView = findViewById(R.id.tuning_before);
		// A screen reader's or a key's click toggles; a touch shows Before
		// while held, and a tap toggles.
		beforeView.setOnClickListener(v -> setBefore(beforeView.isChecked()));
		beforeView.setOnTouchListener((v, event) -> {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN -> {
					v.drawableHotspotChanged(event.getX(), event.getY());
					v.setPressed(true);
					beforeDown(event.getEventTime());
				}
				case MotionEvent.ACTION_UP -> {
					v.setPressed(false);
					beforeUp(event.getEventTime());
				}
				case MotionEvent.ACTION_CANCEL -> {
					v.setPressed(false);
					setBefore(wasBefore);
				}
				default -> {
				}
			}
			return true;
		});
		valueView.setOnFocusChangeListener((v, focused) -> {
			if (focused) {
				setBefore(false);
			}
		});
		doneView = findViewById(R.id.tuning_done);
		doneView.setOnClickListener(v -> done());
		valueView.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE ||
					(event != null &&
							event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
				takeTyped();
				return true;
			}
			return false;
		});
		valueView.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				typing |= !showingValue;
			}
		});
		ruler.setListener(new TuningRuler.Listener() {
			@Override
			public void onStep(long count) {
				move(count);
			}

			@NonNull
			@Override
			public CharSequence describe() {
				Tuned now = tuned;
				return now == null
						? ""
						: getContext().getString(R.string.a11y_tuning_value,
						now.text().replace("(", "").replace(")", ""),
						LiteralText.write(now.place().style(), now.start(),
								now.step()));
			}

			@Override
			public void onDragStart() {
				// A drag ends typing: the field shows the ruler's value.
				dropTyping();
				setBefore(false);
				if (tuned != null) {
					dragFrom = tuned.value();
				}
			}

			@Override
			public void onSteps(long count) {
				if (tuned != null) {
					change(TuningStep.move(dragFrom, tuned.step(), count,
							tuned.place().type), false);
				}
			}

			@Override
			public void onRest() {
				rest();
			}
		});
		ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
			Insets bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.navigationBars() |
							WindowInsetsCompat.Type.displayCutout());
			// Above the keyboard while a value is typed.
			bottomInset = SystemBarMetrics.bottomInset(v, insets);
			setPadding(bars.left, 0, bars.right, bottomInset);
			return insets;
		});
		ViewCompat.setWindowInsetsAnimationCallback(this,
				new WindowInsetsAnimationCompat.Callback(
						WindowInsetsAnimationCompat.Callback
								.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
					@Override
					public void onPrepare(
							@NonNull WindowInsetsAnimationCompat animation) {
						if (isIme(animation)) {
							keyboardMoves = true;
						}
					}

					@NonNull
					@Override
					public WindowInsetsCompat onProgress(
							@NonNull WindowInsetsCompat insets,
							@NonNull List<WindowInsetsAnimationCompat> running) {
						return insets;
					}

					@Override
					public void onEnd(
							@NonNull WindowInsetsAnimationCompat animation) {
						if (isIme(animation)) {
							keyboardMoves = false;
							focusRuler();
						}
					}
				});
	}

	private static boolean isIme(WindowInsetsAnimationCompat animation) {
		return (animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0;
	}

	/**
	 * Keep the bar below the top of view, a view inside the bar's
	 * parent: what is above it, as the toolbar, is never covered. Where
	 * the room is shorter than the bar, its content scrolls.
	 */
	public void setCeiling(@NonNull View view) {
		ceiling = view;
		view.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (top != oldTop) {
				requestLayout();
			}
		});
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		// No higher than the room under the bars above, as in landscape
		// with a keyboard while a value is typed.
		if (ceiling != null &&
				MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
			heightMeasureSpec = MeasureSpec.makeMeasureSpec(Math.max(0,
							MeasureSpec.getSize(heightMeasureSpec) -
									ceilingTop()),
					MeasureSpec.AT_MOST);
		}
		// The content at most 600 dp wide, centred, on wide screens; where
		// one row has it all it takes the width, the ruler what is left.
		View content = findViewById(R.id.tuning_content);
		int max = oneRow ? Integer.MAX_VALUE : dp(600);
		ViewGroup.LayoutParams params = content.getLayoutParams();
		int width = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() -
				getPaddingRight();
		int wanted = width > max ? max : LayoutParams.MATCH_PARENT;
		if (params.width != wanted) {
			params.width = wanted;
			content.setLayoutParams(params);
		}
		if (tuned != null) {
			fit(Math.min(width, max) - content.getPaddingLeft() -
					content.getPaddingRight(), TuningStep.label(tuned.step()));
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	// Where room is too narrow, Done becomes its check mark first, then the
	// step loses ± and its arrow, and Compare shows its word without the
	// sign. By widths that only another step changes: nothing may move under
	// a finger, nor as Compare goes on and off or the colour opens.
	private void fit(int room, @NonNull String step) {
		String before = getContext().getString(R.string.tuning_before);
		String done = getContext().getString(R.string.tuning_done);
		int word = textWidth(beforeView, before);
		int signs = Math.max(dp(SIGNS_DP), word + dp(8));
		int doneWord = textWidth(doneView, done) + doneView.getPaddingLeft() +
				doneView.getPaddingRight();
		int doneSign = doneView.getIconSize() + doneView.getPaddingLeft() +
				doneView.getPaddingRight();
		int padding = stepView.getPaddingLeft() + stepView.getPaddingRight();
		int whole = textWidth(stepView, "±" + step) + padding +
				stepView.getIconSize();
		boolean doneWhole;
		int stepRoom;
		int shortRoom;
		int signsRoom = signs;
		if (oneRow) {
			int others = 2 * decrease.getLayoutParams().width +
					margins(valueView) + margins(ruler) + dp(MIN_RULER_DP);
			int field = Math.max(dp(MIN_FIELD_DP), Math.min(
					textWidth(valueView, LONG_VALUE) +
							valueView.getPaddingLeft() +
							valueView.getPaddingRight(),
					room - others - textWidth(stepView, "0.001") - padding));
			var params = (LayoutParams) valueView.getLayoutParams();
			if (params.width != field) {
				params.width = field;
				params.weight = 0;
				valueView.setLayoutParams(params);
			}
			stepRoom = room - others - field;
			shortRoom = stepRoom + dp(MIN_RULER_DP - LEAST_RULER_DP);
			// The swatch's place counts also where there is none.
			View all = (View) moreView.getParent();
			int line = room - margins((View) lineView.getParent()) -
					3 * next.getLayoutParams().width - signs - margins(all);
			doneWhole = line - doneWord >= textWidth(lineView, "0") * MIN_LINE;
			all.setMinimumWidth(signs);
		} else {
			// The step is in the middle; the signs begin left of the padding.
			int start = -margins((View) beforeView.getParent().getParent()) / 2;
			doneWhole = whole <= room - 2 * (doneWord + dp(12));
			stepRoom = room - 2 * Math.max(doneSign, signs - start);
			shortRoom = stepRoom;
			signsRoom = (room - Math.min(whole, stepRoom)) / 2 + start;
		}
		boolean wholeStep = whole <= stepRoom;
		setWords(stepView, wholeStep ? "±" + step : step,
				wholeStep ? R.drawable.ic_arrow_drop_down : 0);
		stepView.setMaxWidth(shortRoom);
		setWords(doneView, doneWhole ? done : "",
				doneWhole ? 0 : R.drawable.ic_check);
		boolean on = beforeView.isChecked();
		int sign = dp(12) + beforeView.getIconSize();
		boolean alone = on && sign + word + dp(12) > signsRoom;
		beforeView.setIconPadding(on ? dp(4) : 0);
		beforeView.setPadding(dp(alone ? 4 : 12), 0,
				dp(alone ? 4 : on ? 8 : 12), 0);
		setWords(beforeView, on ? before : "",
				alone ? 0 : R.drawable.ic_compare);
	}

	// Only what differs, so that a measure asks for no other.
	private static void setWords(@NonNull MaterialButton button,
			@NonNull String words, int icon) {
		if (!words.contentEquals(button.getText())) {
			button.setText(words);
		}
		if ((icon != 0) != (button.getIcon() != null)) {
			button.setIconResource(icon);
		}
	}

	private static int textWidth(@NonNull TextView view,
			@NonNull String text) {
		return (int) Math.ceil(view.getPaint().measureText(text));
	}

	private static int margins(@NonNull View view) {
		var params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
		return params.leftMargin + params.rightMargin;
	}

	private int dp(int dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}

	// Said, and shown on a long press.
	private static void name(@NonNull View view, @NonNull CharSequence name) {
		view.setContentDescription(name);
		TooltipCompat.setTooltipText(view, name);
	}

	// The top of the ceiling in the bar's parent.
	private int ceilingTop() {
		int top = 0;
		for (View view = ceiling; view != null && view != getParent();
				view = view.getParent() instanceof View parent
						? parent
						: null) {
			top += view.getTop();
		}
		return top;
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		// Enter is Done and Escape is Revert, unless a value is typed;
		// Escape closes what lies over the bar first. Ctrl+Z is Undo,
		// Ctrl+Shift+Z and Ctrl+Y are Redo; \ is Before. The arrows are
		// the focused view's: the ruler steps, a button moves on.
		if (tuned != null && !valueView.hasFocus() &&
				event.getKeyCode() == KeyEvent.KEYCODE_BACKSLASH) {
			if (event.getAction() == KeyEvent.ACTION_DOWN &&
					event.getRepeatCount() == 0) {
				beforeDown(event.getEventTime());
			} else if (event.getAction() == KeyEvent.ACTION_UP) {
				beforeUp(event.getEventTime());
			}
			return true;
		}
		if (tuned != null && !valueView.hasFocus() &&
				event.getAction() == KeyEvent.ACTION_DOWN) {
			if (event.isCtrlPressed() && (event.getKeyCode() ==
					KeyEvent.KEYCODE_Z || event.getKeyCode() ==
					KeyEvent.KEYCODE_Y)) {
				if (event.getKeyCode() == KeyEvent.KEYCODE_Y ||
						event.isShiftPressed()) {
					redo();
				} else {
					undo();
				}
				return true;
			}
			switch (event.getKeyCode()) {
				case KeyEvent.KEYCODE_ENTER:
				case KeyEvent.KEYCODE_NUMPAD_ENTER:
					// A focused button takes it as its click.
					View focused = findFocus();
					if (focused != null && focused != ruler) {
						break;
					}
					done();
					return true;
				case KeyEvent.KEYCODE_ESCAPE:
					if (host == null || !host.closeOver()) {
						revert();
					}
					return true;
				case KeyEvent.KEYCODE_TAB:
					step(!event.isShiftPressed());
					return true;
				default:
					break;
			}
		}
		return super.dispatchKeyEvent(event);
	}

	// Whether animations run: "Remove animations" makes them instant.
	private boolean animates() {
		return android.provider.Settings.Global.getFloat(
				getContext().getContentResolver(),
				android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
				1f) > 0f;
	}

	/** Whether the bar is open. */
	public boolean isOpen() {
		return tuned != null;
	}

	/** The state of the bar, or null when it is closed. */
	@Nullable
	public Tuned tuned() {
		return tuned;
	}

	/**
	 * Open the bar on place of the file, with the step chosen for that
	 * number while the file is open, or the first step for it; session
	 * hears every change.
	 */
	public void open(@NonNull TunedPlace place, @NonNull String file,
			@NonNull TuningSession session, @NonNull Host host) {
		BigDecimal first = TuningStep.first(place.style(),
				place.value.abs(), place.degrees);
		if (!file.equals(stepsFor)) {
			stepsByStart.clear();
			stepsFor = file;
		}
		stepsById.clear();
		BigDecimal step = stepsByStart.get(String.valueOf(place.start));
		this.session = session;
		this.host = host;
		tuned = new Tuned(place, place.value, place.value,
				step != null ? step : first, first, place.style());
		startStyle = place.style();
		colourMode = false;
		focusing = true;
		// Text the field kept, as across a recreation, was typed for none.
		typing = false;
		showParts();
		show();
		// Before it shows: Android says it as the pane appears. An
		// announcement was cut off by the focus, which moves here.
		TuningSession.Tuned opened = session.tuned();
		named = opened != null ? opened.id() : -1;
		namePane(place.literalWithSign());
		// Fades in and rises 16 dp, emphasized decelerate, 200 ms.
		setVisibility(VISIBLE);
		animate().cancel();
		if (animates()) {
			setAlpha(0f);
			setTranslationY(16 * getResources().getDisplayMetrics().density);
			animate().alpha(1f).translationY(0f).setDuration(200)
					.setInterpolator(new android.view.animation.PathInterpolator(
							0.05f, 0.7f, 0.1f, 1f))
					.withEndAction(this::focusRuler).start();
		} else {
			setAlpha(1f);
			setTranslationY(0f);
			post(this::focusRuler);
		}
		ruler.requestFocus();
	}

	// Whether that is another title than the pane had.
	private boolean namePane(@NonNull String number) {
		String title = getContext().getString(R.string.a11y_tuning_open,
				number);
		if (title.contentEquals(String.valueOf(
				ViewCompat.getAccessibilityPaneTitle(this)))) {
			return false;
		}
		ViewCompat.setAccessibilityPaneTitle(this, title);
		return true;
	}

	// A screen reader's focus was on the code the bar replaces. A service
	// takes a view that is not opaque yet, or is under the keyboard, for one
	// it cannot see.
	private void focusRuler() {
		if (!focusing || tuned == null || getAlpha() < 1f || keyboardMoves ||
				SoftKeyboard.isOpen(this)) {
			return;
		}
		focusing = false;
		ruler.performAccessibilityAction(android.view.accessibility
				.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
	}

	/**
	 * Tune another number, or the same with another value, with the step
	 * chosen for it or its first step; colour mode stays where the number
	 * can be a colour. announce says the number to a screen reader, where
	 * nothing else does.
	 */
	public void retarget(@Nullable TuningSession.Tuned number,
			boolean announce) {
		retarget(number, announce, true);
	}

	// Where rename is false, the pane keeps its title.
	private void retarget(@Nullable TuningSession.Tuned number,
			boolean announce, boolean rename) {
		if (tuned == null || host == null || number == null) {
			return;
		}
		BigDecimal step = stepsById.get(number.id());
		if (step == null) {
			step = stepsByStart.get(String.valueOf(number.place().start));
		}
		TunedPlace place = number.place();
		BigDecimal start = number.startValue();
		// As open takes it: a whole part of a colour is a float.
		BigDecimal first = TuningStep.first(
				LiteralText.type(number.startStyle()) == place.type
						? number.startStyle()
						: number.startStyle() + ".0", start.abs(),
				place.degrees);
		// A spelling its type cannot read is never a style.
		String style = LiteralText.type(number.style()) == place.type
				? number.style()
				: place.style();
		tuned = new Tuned(place, start, number.value(),
				step != null ? step : first, first, style);
		startStyle = number.startStyle();
		typing = false;
		flipped = false;
		showParts();
		show();
		// The title follows to another number, and Android says a title
		// that changes: not said a second time here.
		boolean said = rename && number.id() != named &&
				namePane(shownValue(tuned));
		if (rename) {
			named = number.id();
		}
		if (announce && !said) {
			// The focus stays, and a pane title says only what is new: not
			// the value Undo brings back.
			announceForAccessibility(getContext().getString(
					R.string.a11y_tuning_open, shownValue(tuned)));
		}
		host.retargeted(number);
	}

	/** Also a value typed and not taken yet. */
	public boolean canUndo() {
		Tuned now = tuned;
		return session != null && (session.canUndo() || (now != null &&
				typing && LiteralText.typed(now.place().style(),
				valueView.getText().toString()) != null &&
				!valueView.getText().toString().equals(shownValue(now))));
	}

	public boolean canRedo() {
		return session != null && session.canRedo();
	}

	public void undo() {
		if (canUndo()) {
			session.undo();
			showBefore();
		}
	}

	public void redo() {
		if (canRedo()) {
			session.redo();
			showBefore();
		}
	}

	/**
	 * What was typed and not taken is the tuned number's value if it is
	 * one, else it goes: the session asks before it ends or moves.
	 */
	public void settle() {
		takeTypedIfChanged();
		dropTyping();
	}

	private void beforeDown(long at) {
		wasBefore = session != null && session.isBefore();
		pressedAt = at;
		setBefore(true);
	}

	// Held as long as a long press, it shows Before only while held.
	private void beforeUp(long at) {
		setBefore(at - pressedAt < ViewConfiguration.getLongPressTimeout() &&
				!wasBefore);
	}

	// Nothing is written: the picture, the statement, the value and the
	// ruler show the values of when the bar opened, or those of now.
	private void setBefore(boolean on) {
		if (session == null || tuned == null || on == session.isBefore() ||
				on && !session.isChanged()) {
			return;
		}
		flipped = true;
		session.setBefore(on);
		show();
	}

	private void showBefore() {
		boolean on = session != null && session.isBefore();
		beforeView.setEnabled(session != null && session.isChanged());
		if (beforeView.isChecked() != on) {
			beforeView.setChecked(on);
			moreView.setVisibility(on ? INVISIBLE : VISIBLE);
			requestLayout();
		}
		ViewCompat.setStateDescription(beforeView, getContext().getString(on
				? R.string.tuning_before_on
				: R.string.tuning_before_off));
	}

	// What the bar shows: the start while Before is on.
	@Nullable
	private Tuned shown() {
		Tuned now = tuned;
		return now != null && session != null && session.isBefore()
				? atStart(now)
				: now;
	}

	@NonNull
	private Tuned atStart(@NonNull Tuned now) {
		return new Tuned(now.place(), now.start(), now.start(), BigDecimal.ONE,
				now.firstStep(), startStyle);
	}

	private void openMenu() {
		settle();
		Tuned now = tuned;
		if (now == null || host == null || session == null) {
			return;
		}
		PopupMenu menu = new PopupMenu(getContext(), moreView);
		Menu items = menu.getMenu();
		// Off until the answer comes, and where it is no.
		MenuItem control = items.add(R.string.tuning_control).setEnabled(false);
		host.canControl(colourMode, control::setEnabled);
		MenuItem back = items.add(getContext().getString(R.string.tuning_back,
				shownValue(atStart(now)))).setEnabled(now.changed());
		items.add(R.string.tuning_revert).setEnabled(session.isChanged());
		menu.setOnMenuItemClickListener(item -> {
			if (host == null || session == null) {
				return true;
			}
			if (item == back) {
				host.changed();
				session.putBack();
				return true;
			}
			MenuFocus.keep();
			if (item == control) {
				host.control(colourMode);
			} else {
				revert();
			}
			return true;
		});
		Runnable closed = MenuFocus.opened(moreView);
		menu.setOnDismissListener(m -> closed.run());
		menu.show();
	}

	private void selectPart(int index) {
		Tuned now = tuned;
		TunedPlace.Vector vector = now != null ? now.place().vector() : null;
		if (vector != null && index != vector.index() && session != null) {
			// A new pane title would be said after the slider's own words,
			// with the value from before.
			retarget(session.selectPart(index), false, false);
		}
	}

	// Whether what is tuned is in a vector that is a colour: a vec3 or
	// vec4.
	private boolean inColour() {
		Tuned now = tuned;
		TunedPlace.Vector vector = now != null ? now.place().vector() : null;
		return vector != null &&
				("vec3".equals(vector.type()) || "vec4".equals(vector.type()));
	}

	// Whether colour mode is offered: not at a part written as an int,
	// though it stays where a slider selects one.
	private boolean colourable() {
		return inColour() && !tuned.integer();
	}

	private void setColourMode(boolean colour) {
		colourMode = colour && colourable();
		// Numbers and colour fade through, 200 ms.
		View fading = colourMode ? coloursView : findViewById(R.id.tuning_numbers);
		if (animates()) {
			fading.setAlpha(0f);
			fading.animate().alpha(1f).setDuration(200).start();
		}
		showParts();
	}

	// The swatch of a vec3 or vec4, and while it is open a slider from 0 to 1
	// for each part in place of the number. The mode ends at a number that
	// is in no colour.
	private void showParts() {
		colourMode &= inColour();
		int numbers = colourMode ? GONE : VISIBLE;
		findViewById(R.id.tuning_numbers).setVisibility(numbers);
		stepView.setVisibility(numbers);
		coloursView.setVisibility(colourMode ? VISIBLE : GONE);
		boolean colour = colourMode || colourable();
		colourView.setVisibility(colour ? VISIBLE : GONE);
		colourView.setChecked(colourMode);
		if (!colour) {
			return;
		}
		colourView.setIcon(swatch());
		showing = true;
		try {
			showColours(tuned.place().vector().parts().size());
		} finally {
			showing = false;
		}
	}

	// What part i holds now, as written.
	@NonNull
	private String partText(int i) {
		Tuned now = tuned;
		TunedPlace.Vector vector = now.place().vector();
		return i == vector.index()
				? now.text().replace("(", "").replace(")", "")
				: vector.parts().get(i).literalWithSign();
	}

	private BigDecimal partValue(int i) {
		Tuned now = tuned;
		TunedPlace.Vector vector = now.place().vector();
		return i == vector.index() ? now.value() : vector.parts().get(i).value;
	}

	private void showColours(int count) {
		if (!colourMode) {
			return;
		}
		if (sliders.size() != count) {
			coloursView.removeAllViews();
			sliders.clear();
			sliderValues.clear();
			for (int i = 0; i < count; ++i) {
				View line = inflate(getContext(), R.layout.tuning_colour_part,
						null);
				((TextView) line.findViewById(R.id.letter)).setText(
						RGBA[Math.min(i, 3)]);
				SpokenSlider slider = line.findViewById(R.id.slider);
				TextView value = line.findViewById(R.id.value);
				value.setTypeface(ShaderEditorApp.preferences.getFont());
				final int part = i;
				// The number beside it, not the slider's hundredths, in the
				// bubble and to a screen reader.
				slider.setLabelFormatter(v -> value.getText().toString());
				slider.addOnChangeListener((s, v, fromUser) -> {
					if (fromUser && !showing) {
						setColour(part, v / s.getValueTo());
						// A key's change is whole; a drag rests on release.
						if (!sliding) {
							rest();
						}
					}
				});
				slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
					@Override
					public void onStartTrackingTouch(@NonNull Slider s) {
						sliding = true;
					}

					@Override
					public void onStopTrackingTouch(@NonNull Slider s) {
						sliding = false;
						rest();
					}
				});
				sliders.add(slider);
				sliderValues.add(value);
				coloursView.addView(line);
			}
		}
		for (int i = 0; i < count; ++i) {
			BigDecimal value = partValue(i);
			float clamped = Math.max(0f, Math.min(1f, value.floatValue()));
			SpokenSlider slider = sliders.get(i);
			slider.setValue(clamped * slider.getValueTo());
			String letter = RGBA[Math.min(i, 3)];
			slider.say(letter + ", " + partText(i), letter);
			TextView text = sliderValues.get(i);
			text.setText(partText(i));
			// Above 1 is kept, and shown in amber.
			text.setTextColor(value.compareTo(BigDecimal.ONE) > 0
					? ContextCompat.getColor(getContext(), R.color.se_warning)
					: com.google.android.material.color.MaterialColors.getColor(
					text, com.google.android.material.R.attr.colorOnSurface));
		}
	}

	private void setColour(int part, float value) {
		Tuned now = tuned;
		if (now == null || now.place().vector() == null) {
			return;
		}
		if (part != now.place().vector().index()) {
			selectPart(part);
			now = tuned;
			if (now == null || now.place().vector().index() != part) {
				return;
			}
		}
		int scale = Math.max(2, now.step().stripTrailingZeros().scale());
		change(new BigDecimal(value).setScale(scale,
				java.math.RoundingMode.HALF_EVEN), true);
	}

	// The colour the parts would be.
	@NonNull
	private android.graphics.drawable.Drawable swatch() {
		var swatch = new android.graphics.drawable.GradientDrawable();
		swatch.setCornerRadius(dp(4));
		swatch.setSize(dp(24), dp(24));
		swatch.setColor(android.graphics.Color.rgb(channel(0), channel(1),
				channel(2)));
		swatch.setStroke(dp(1), com.google.android.material.color
				.MaterialColors.getColor(this, com.google.android.material.R
						.attr.colorOnSurface));
		return swatch;
	}

	private int channel(int i) {
		return Math.round(255 * Math.max(0f, Math.min(1f,
				partValue(i).floatValue())));
	}

	/** Close the bar without telling the session: it ended. */
	public void close() {
		// A step typed for this number is no other's.
		if (isAttachedToWindow() && !turns) {
			dismissStepField();
		}
		turns = false;
		tuned = null;
		focusing = false;
		session = null;
		host = null;
		typing = false;
		showBefore();
		setNote(TuningSession.Note.NONE);
		setBuilding(false);
		SoftKeyboard.hide(getContext(), valueView);
		valueView.clearFocus();
		// Fades and sinks 16 dp, emphasized accelerate, 150 ms.
		animate().cancel();
		if (animates() && getVisibility() == VISIBLE) {
			animate().alpha(0f)
					.translationY(16 * getResources().getDisplayMetrics().density)
					.setDuration(150)
					.setInterpolator(new android.view.animation.PathInterpolator(
							0.3f, 0f, 0.8f, 0.15f))
					.withEndAction(() -> {
						if (tuned == null) {
							setVisibility(GONE);
						}
						setAlpha(1f);
						setTranslationY(0f);
					}).start();
		} else {
			setVisibility(GONE);
		}
	}

	/**
	 * The screen is about to be made again: the field of a step of one's
	 * own stays through the close that follows.
	 */
	public void keepStepField() {
		turns = true;
	}

	/** Close the field of a step of one's own, if it is there. */
	public void dismissStepField() {
		NumberDialog.dismiss(activity().getSupportFragmentManager(),
				STEP_FIELD);
	}

	/** The step of the number tuned, or null where none is. */
	@Nullable
	public BigDecimal step() {
		return tuned != null ? tuned.step() : null;
	}

	/**
	 * Say that GLSL needs a constant where the number is, so that the
	 * picture follows when the finger rests; or that an arm that is off
	 * holds it, so that the picture stays as it is.
	 */
	public void setNote(@NonNull TuningSession.Note note) {
		TextView view = findViewById(R.id.tuning_note);
		view.setVisibility(note == TuningSession.Note.NONE ? GONE : VISIBLE);
		view.setText(note == TuningSession.Note.NOT_COMPILED
				? R.string.tuning_not_compiled
				: R.string.tuning_constant);
	}

	/** Show the progress line while a build of the number runs. */
	public void setBuilding(boolean building) {
		com.google.android.material.progressindicator.LinearProgressIndicator
				progress = findViewById(R.id.tuning_building);
		if (building) {
			progress.show();
			if (flipped) {
				announceForAccessibility(getContext().getString(
						R.string.tuning_building));
			}
		} else {
			progress.hide();
		}
	}

	/** Done: the value is written. */
	public void done() {
		end(true);
	}

	/** Back keeps the value, as Done does. */
	public void back() {
		end(true);
	}

	/** Revert: every number goes back to its start (EDITOR 16). */
	public void revert() {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		// The value tried stays the session's: Revert writes it as a step
		// before it puts every number back.
		ruler.slideTo(now.start(), 250);
		end(false);
	}

	private void end(boolean keep) {
		Tuned now = tuned;
		Host ending = host;
		if (now == null || ending == null) {
			return;
		}
		ending.end(keep);
		if (tuned != null) {
			close();
		}
	}

	private void takeTypedIfChanged() {
		if (typing) {
			takeTyped();
		}
	}

	// Lets the value field go without taking what was typed, so that it
	// shows the value again.
	private void dropTyping() {
		typing = false;
		valueView.setError(null);
		leaveField();
		showValue();
	}

	// Keys go to the bar's ruler: clearFocus() would let Android 6 give
	// them to the first view of the window that takes focus.
	private void leaveField() {
		SoftKeyboard.hide(getContext(), valueView);
		if (valueView.hasFocus()) {
			ruler.requestFocus();
		}
	}

	// A screen reader's focus stays on the button: the value is said.
	private void press(long steps) {
		move(steps);
		rest();
		Tuned now = tuned;
		if (now != null) {
			announceForAccessibility(now.text().replace("(", "")
					.replace(")", ""));
		}
	}

	private void move(long steps) {
		// A value typed and not taken yet is taken: the step goes on
		// from it.
		settle();
		Tuned now = tuned;
		if (now != null) {
			change(TuningStep.move(now.value(), now.step(), steps,
					now.place().type), true);
		}
	}

	// A control's number stops at the ends of its range.
	@NonNull
	private BigDecimal within(@NonNull BigDecimal value) {
		return session != null ? session.within(value) : value;
	}

	private void change(@NonNull BigDecimal value, boolean moveRuler) {
		Tuned now = tuned;
		if (now == null || (value = within(value))
				.compareTo(now.value()) == 0) {
			return;
		}
		setBefore(false);
		tuned = now.with(value);
		flipped = false;
		if (session != null) {
			tell(tuned);
		}
		if (moveRuler) {
			ruler.show(value, tuned.start(), tuned.step());
		}
		ruler.sendAccessibilityEvent(android.view.accessibility
				.AccessibilityEvent.TYPE_VIEW_SELECTED);
		showValue();
		showLine();
		showBefore();
		showParts();
	}

	private void takeTyped() {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		String literal = LiteralText.typed(now.place().style(),
				valueView.getText().toString());
		if (literal == null) {
			valueView.setError(getContext().getString(
					R.string.tuning_not_a_number));
			return;
		}
		Tuned typed = now.typed(literal);
		typing = false;
		leaveField();
		BigDecimal to = within(typed.value());
		if (to.compareTo(now.value()) == 0) {
			// Past the end it stands at, the field shows that end again.
			tuned = to.compareTo(typed.value()) == 0 ? typed : now;
			showValue();
			return;
		}
		tuned = new Tuned(now.place(), now.start(), now.value(), now.step(), now.firstStep(),
				typed.style());
		change(to, true);
		rest();
	}

	// The session takes the value, and the step is remembered.
	private void tell(@NonNull Tuned now) {
		host.changed();
		TuningSession.Tuned at = session.tuned();
		if (at != null) {
			stepsById.put(at.id(), now.step());
			stepsByStart.put(String.valueOf(at.place().start), now.step());
		}
		session.set(now.text());
	}

	private void rest() {
		if (session != null) {
			session.rest();
		}
	}

	private void chooseStep() {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		List<BigDecimal> steps = TuningStep.menu(now.firstStep(),
				now.integer(), now.place().degrees);
		PopupMenu menu = new PopupMenu(getContext(), stepView);
		Menu items = menu.getMenu();
		for (int i = 0; i < steps.size(); ++i) {
			MenuItem item = items.add(1, i, i,
					TuningStep.label(steps.get(i)));
			item.setChecked(steps.get(i).compareTo(now.step()) == 0);
		}
		items.setGroupCheckable(1, true, true);
		items.add(2, steps.size(), steps.size(),
				R.string.number_other);
		menu.setOnMenuItemClickListener(item -> {
			if (item.getItemId() < steps.size()) {
				setStep(steps.get(item.getItemId()));
			} else {
				MenuFocus.keep();
				typeStep();
			}
			return true;
		});
		Runnable back = MenuFocus.opened(stepView);
		menu.setOnDismissListener(closed -> back.run());
		menu.show();
	}

	private void typeStep() {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		listenForStep();
		NumberDialog.show(activity().getSupportFragmentManager(), STEP_FIELD, R.string.tuning_step_title,
				R.string.tuning_step_title, TuningStep.label(now.step()),
				InputType.TYPE_CLASS_NUMBER |
						InputType.TYPE_NUMBER_FLAG_DECIMAL,
				new StepRule(now.place().type));
	}

	/** What the step field sets arrives here, also after a turn. */
	public void listenForStep() {
		var activity = activity();
		activity.getSupportFragmentManager().setFragmentResultListener(
				STEP_FIELD, activity, (key, result) -> setStep(new BigDecimal(
						result.getString(NumberDialog.VALUE))));
	}

	// The activity the bar is in, whatever wraps its context.
	private FragmentActivity activity() {
		Context context = getContext();
		while (!(context instanceof FragmentActivity)) {
			context = ((ContextWrapper) context).getBaseContext();
		}
		return (FragmentActivity) context;
	}

	public void setStep(@NonNull BigDecimal step) {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		tuned = now.withStep(step);
		if (session != null) {
			tell(tuned);
		}
		show();
	}

	private void show() {
		Tuned now = tuned;
		if (now == null) {
			return;
		}
		statement = session != null ? session.statement() : null;
		showNeighbour(previous, false, R.string.tuning_previous);
		showNeighbour(next, true, R.string.tuning_next);
		showBefore();
		ruler.show(shown().value(), now.start(), now.step());
		String step = TuningStep.label(now.step());
		// Its words follow as it is measured.
		requestLayout();
		name(stepView, getContext().getString(R.string.tuning_step, step));
		name(decrease, getContext().getString(R.string.tuning_decrease, step));
		name(increase, getContext().getString(R.string.tuning_increase, step));
		showValue();
		showLine();
	}

	private void showValue() {
		Tuned now = shown();
		if (now != null && !typing) {
			showingValue = true;
			valueView.setText(shownValue(now));
			showingValue = false;
		}
	}

	// The value as the field shows it: with its sign, without the
	// parentheses a negative one has after a binary operator.
	@NonNull
	private static String shownValue(@NonNull Tuned tuned) {
		return tuned.text().replace("(", "").replace(")", "");
	}

	// Named by where they lead.
	private void showNeighbour(@NonNull android.widget.ImageButton button,
			boolean forward, int name) {
		String number = session != null ? session.neighbour(forward) : null;
		button.setEnabled(number != null);
		name(button, getContext().getString(name,
				number != null ? number : ""));
	}

	private void step(boolean forward) {
		if (session != null) {
			retarget(session.step(forward), true);
		}
	}

	// Cut on both sides so that the digits stay in the middle.
	private void showLine() {
		Tuned now = shown();
		Statement shown = statement;
		int width = lineView.getWidth() - lineView.getPaddingLeft() -
				lineView.getPaddingRight();
		if (now == null || width <= 0) {
			return;
		}
		String text = now.text();
		String before = shown != null ? shown.before() : "";
		String after = shown != null ? shown.after() : "";
		Paint paint = lineView.getPaint();
		String ellipsis = "…";
		int left = before.length();
		int right = 0;
		// Grow the window around the digits one character at a time on
		// each side while it fits.
		boolean grew = true;
		while (grew) {
			grew = false;
			if (left > 0 && fits(paint, ellipsis, before, left - 1, text,
					after, right, width)) {
				--left;
				grew = true;
			}
			if (right < after.length() && fits(paint, ellipsis, before, left,
					text, after, right + 1, width)) {
				++right;
				grew = true;
			}
		}
		SpannableStringBuilder line = new SpannableStringBuilder();
		if (left > 0) {
			line.append(ellipsis);
		}
		int shift = line.length() - left;
		line.append(before.substring(left));
		int digits = line.length();
		line.append(text);
		int digitsEnd = line.length();
		line.append(after, 0, right);
		if (right < after.length()) {
			line.append(ellipsis);
		}
		SpannableString coloured = DocsSheet.colour(getContext(),
				line.toString());
		coloured.setSpan(new BackgroundColorSpan(ContextCompat.getColor(
						getContext(), R.color.code_selection)), digits,
				digitsEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		// The cut is no code, nor an error.
		int secondary = com.google.android.material.color.MaterialColors
				.getColor(lineView, android.R.attr.textColorSecondary);
		for (int at = line.toString().indexOf(ellipsis); at > -1;
				at = line.toString().indexOf(ellipsis, at + 1)) {
			coloured.setSpan(new android.text.style.ForegroundColorSpan(
					secondary), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		lineView.setText(coloured);
		// Only numbers shown whole.
		java.util.List<Statement.Mark> marks = new java.util.ArrayList<>();
		if (shown != null) {
			for (Statement.Mark mark : shown.marks()) {
				if (mark.inAfter() ? mark.end() <= right : mark.start() >= left) {
					marks.add(mark);
				}
			}
		}
		int[] ranges = new int[2 * marks.size() + 2];
		boolean[] changed = new boolean[marks.size() + 1];
		for (int i = 0; i < marks.size(); ++i) {
			Statement.Mark mark = marks.get(i);
			int at = mark.inAfter() ? digitsEnd : shift;
			ranges[2 * i] = at + mark.start();
			ranges[2 * i + 1] = at + mark.end();
			changed[i] = mark.changed();
		}
		ranges[2 * marks.size()] = digits;
		ranges[2 * marks.size() + 1] = digitsEnd;
		changed[marks.size()] = now.changed();
		// A tap on any number shows the values of now, as a move does.
		lineView.setMarks(ranges, changed, index -> {
			if (index < marks.size() && session != null) {
				retarget(session.move(marks.get(index).offset()), true);
			} else {
				setBefore(false);
			}
		});
	}

	private static boolean fits(@NonNull Paint paint, @NonNull String ellipsis,
			@NonNull String before, int left, @NonNull String text,
			@NonNull String after, int right, int width) {
		String shown = (left > 0 ? ellipsis : "") + before.substring(left) +
				text + after.substring(0, right) +
				(right < after.length() ? ellipsis : "");
		return paint.measureText(shown) <= width;
	}
}
