package de.markusfisch.android.shadereditor.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.animation.PathInterpolatorCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.sidesheet.SideSheetBehavior;
import com.google.android.material.sidesheet.SideSheetCallback;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.NameCut;
import de.markusfisch.android.shadereditor.opengl.Fit;
import de.markusfisch.android.shadereditor.opengl.PassFacts;
import de.markusfisch.android.shadereditor.opengl.PassPicture;
import de.markusfisch.android.shadereditor.opengl.PassTimes;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PassLine;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/**
 * The passes sheet, opened from the frame-rate chip where the shaders
 * are files: what the running shader is made of, and its controls.
 * Pause, Step and Restart act on the picture; quality is a menu. While
 * the sheet is open the code is set aside, so that the picture is seen
 * as it is.
 *
 * <p>What it shows is one {@link State}, changed only through
 * {@link #set}, and drawn in one place, {@link #render}. It hears the
 * engine only while it is open. Call it on the main thread.
 */
public final class PassesSheet {
	/** The picture the sheet acts on, and the chip it opens from. */
	public interface Engine {
		/** Run opener on a tap on the chip instead of its list. */
		void setChipOpener(@Nullable Runnable opener);

		/** The passes of the build that draws, or none; any thread. */
		@NonNull
		RunningPasses passes();

		/** Tell passes, on any thread, what draws from now on. */
		void setPassesListener(@Nullable Consumer<RunningPasses> passes);

		/** Let watcher hear the passes' pictures and facts. */
		void watchPasses(@Nullable ShaderEngine.PassWatcher watcher);

		void setPaused(boolean paused);

		void step();

		void restart();

		/** Show the pass of file full size, the output for null. */
		void showPass(@Nullable ProjectPath file);

		// Of a pass with several out variables, the one at location.
		default void showPass(@Nullable ProjectPath file, int location) {
			showPass(file);
		}

		void setFit(@Nullable Fit fit);

		/** The largest side of a texture here. */
		default int maxTextureSize() {
			return Integer.MAX_VALUE;
		}

		/** Choose quality as if it were chosen in the chip. */
		void chooseQuality(float quality);

		float getQuality();

		/** The most frames a second drawn, 0 for as fast as the screen. */
		int getFrameRateLimit();
	}

	/** The code over the picture. */
	public interface Code {
		/** Set the code aside while the sheet is open, or give it back. */
		void setAside(boolean aside, boolean animate);
	}

	/** The toolbar's second line. */
	public interface Line {
		/**
		 * Take whether a pass is shown, so that the frame rate leads the
		 * line, how many rows the sheet has to name in the chip (0 while
		 * nothing can run), and whether the picture is paused.
		 */
		void setPicture(boolean passShown, int passes, boolean paused);

		/**
		 * Take which of chips stands in the chip's place, or null for
		 * none; the others are not shown.
		 */
		void setChipSlot(@Nullable View chip, @NonNull View... chips);

		/** The least room of the title, cut at its end. */
		int titleLeast();

		/**
		 * Return the width from the title's start to where the chip of
		 * pass may end, or 0 before it is known.
		 */
		int passChipRoom(@NonNull String pass);

		/**
		 * Take the pass shown, "" for none, and whether the line under
		 * the toolbar names it, so that no chip of its own stands there.
		 */
		void setShown(@NonNull String pass, boolean lined);
	}

	/** Where the sheet goes to the code and to what is kept of it. */
	public interface Host {
		/**
		 * Open file of what runs at line, from 1, or where its caret is
		 * for 0, with a way back to the line the editor is on.
		 */
		void open(@NonNull ProjectPath file, int line);

		/**
		 * Draw at most limit frames a second, as fast as the screen for
		 * 0, and keep it with what runs.
		 */
		void keepFrameRateLimit(int limit);

		/** The sheet opens: what would lie in its place makes way. */
		void opening();

		/** Show the list of errors of the newest build. */
		void showErrors();

		/**
		 * The files the last build of what runs read, in the order it
		 * read them; none while that is not known.
		 */
		@NonNull
		List<OpenProject.Used> reads();

		/** Show the picture at file of what runs in its sheet. */
		void showImage(@NonNull ProjectPath file);

		/** Whether the size of a pass can be written: a project is open. */
		boolean canResize();

		/** Whether a project is open that can change. */
		boolean canAddInput();

		/** Open Add uniform/texture for file; its lines go into it. */
		void addInput(@NonNull ProjectPath file);

		boolean canAddPass();

		/** Ask for the name of a new shader that reads file. */
		void addPass(@NonNull ProjectPath file);

		/**
		 * Give the pass of file the size property says, by writing its
		 * target line in its text as a change of that file, and run what
		 * runs. Run otherwise where the line cannot be told for sure.
		 */
		void resize(@NonNull ProjectPath file, @NonNull String property,
				@NonNull Runnable otherwise);
	}

	// What the frame-rate limit offers, 0 for none.
	private static final int[] LIMITS = {60, 30, 15, 5};
	// The key of the field a limit of one's own is typed in.
	static final String LIMIT_FIELD = "passes_limit";
	static final String QUALITY_FIELD = "passes_quality";
	static final String SIZE_FIELD = "passes_size";

	/**
	 * What the sheet shows.
	 *
	 * @param open      whether it is open
	 * @param available whether something that can run is open, so that
	 *                  the chip is in the toolbar
	 * @param paused    whether the picture is paused
	 * @param passes    what draws now
	 * @param shown     the pass shown full size, null for the output
	 * @param location  which of its out variables is shown, 0 for the first
	 * @param quality   the quality chosen
	 * @param pictures  the latest small picture of each pass that draws
	 * @param facts     the latest facts of each pass
	 * @param times     what the passes cost the GPU
	 * @param fit       the range the pass shown is fitted from, or null
	 * @param limit     the most frames a second, 0 for none
	 * @param frame     the number of the frame drawn last
	 * @param problems  what the newest build reported, which may have
	 *                  failed while the one before it draws
	 * @param tapped    whether the output was tapped, which grows its row
	 *                  as a pass shown is grown; closing and showing
	 *                  another pass undo it
	 * @param restoring whether shown comes back from a rotation and waits
	 *                  for the first build's rows; it is never dropped
	 *                  for the rows before them
	 */
	// The picture of the out variable at location of a pass's file.
	record PictureKey(@NonNull ProjectPath file, int location) {
	}

	record State(boolean open, boolean available, boolean paused,
			@NonNull RunningPasses passes, @Nullable ProjectPath shown,
			int location, float quality, @NonNull Map<PictureKey, Bitmap> pictures,
			@NonNull Map<ProjectPath, PassFacts> facts,
			@NonNull PassTimes times, @Nullable Fit fit,
			int limit, int frame, @NonNull List<ProjectDiagnostic> problems,
			boolean tapped, boolean restoring) {
		static final State CLOSED = new State(false, false, false,
				RunningPasses.NONE, null, 0, 1f, Map.of(), Map.of(),
				PassTimes.NONE, null, 0, 0, List.of(), false, false);

		boolean runs() {
			return !passes.rows().isEmpty();
		}

		// The errors the newest build reported.
		int errors() {
			int errors = 0;
			for (var problem : problems) {
				if (problem.severity() == ProjectDiagnostic.Severity.ERROR) {
					++errors;
				}
			}
			return errors;
		}

		// Of a pass with several pictures, the one its row stands for: the one
		// shown where this pass is shown, else the first, as the facts are
		// taken. An index of row.outputs().
		int chosen(@NonNull RunningPasses.Row row) {
			int want = row.file().equals(shown) ? location : 0;
			var outputs = row.outputs();
			for (int k = 0; k < outputs.size(); ++k) {
				if (outputs.get(k).location() == want) {
					return k;
				}
			}
			return 0;
		}

		// The row selected: the pass shown, else the output.
		int selected() {
			var rows = passes.rows();
			for (int r = 0; r < rows.size(); ++r) {
				var row = rows.get(r);
				if (shown != null ? row.file().equals(shown) : row.output()) {
					return r;
				}
			}
			return rows.size() - 1;
		}

		State withOpen(boolean open) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withAvailable(boolean available) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withPaused(boolean paused) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withPasses(@NonNull RunningPasses passes) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withShown(@Nullable ProjectPath shown) {
			return withShown(shown, 0);
		}

		// Of a pass with several out variables, the one at location.
		State withShown(@Nullable ProjectPath shown, int location) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, false);
		}

		// What a rotation left: the sheet open or not, the pass that was
		// shown (null for none) shown from now on, until the rows say.
		State withRestored(boolean open, @Nullable ProjectPath shown) {
			return new State(open, available, paused, passes, shown, 0, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped,
					shown != null);
		}

		// What draws now: a pass shown that no longer draws is not shown.
		// A restored one waits for the first rows.
		State heard(@NonNull RunningPasses passes) {
			if (shown == null || restoring && passes.rows().isEmpty()) {
				return withPasses(passes);
			}
			int row = passes.indexOf(shown);
			boolean drawn = row >= 0 && passes.rows().get(row).drawn();
			return withPasses(passes).withShown(drawn ? shown : null);
		}

		// A restored pass of a build that failed will not be there.
		State withProblemsHeard(@NonNull List<ProjectDiagnostic> problems) {
			State next = withProblems(problems);
			return restoring && next.errors() > 0 ? next.withShown(null) : next;
		}

		State withQuality(float quality) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withPictures(@NonNull Map<PictureKey, Bitmap> pictures) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withFacts(@NonNull Map<ProjectPath, PassFacts> facts) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withTimes(@NonNull PassTimes times) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withFit(@Nullable Fit fit) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		/** The limit chosen, else the running file's own; 0 for none. */
		int mostFrames() {
			return ShaderView.limit(limit, passes.fps());
		}

		State withLimit(int limit) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withFrame(int frame) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withProblems(@NonNull List<ProjectDiagnostic> problems) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		State withTapped(boolean tapped) {
			return new State(open, available, paused, passes, shown, location, quality,
					pictures, facts, times, fit, limit, frame, problems, tapped, restoring);
		}

		// Whether row shows its actions: the pass shown, or the output
		// once it is tapped.
		boolean grown(@NonNull RunningPasses.Row row) {
			return shown != null ? row.file().equals(shown)
					: tapped && row.output();
		}

		// The newest build's first error in file, else its first
		// warning, else what the build that draws says of it.
		@Nullable
		ProjectDiagnostic problem(@NonNull RunningPasses.Row row,
				@Nullable PassFacts facts) {
			ProjectDiagnostic warning = null;
			for (var problem : problems) {
				if (!row.file().equals(problem.file())) {
					continue;
				} else if (problem.severity() ==
						ProjectDiagnostic.Severity.ERROR) {
					return problem;
				} else if (warning == null) {
					warning = problem;
				}
			}
			if (warning != null) {
				return warning;
			}
			return facts != null
					? PassFactLine.problem(facts)
					: row.problems().isEmpty() ? null : row.problems().get(0);
		}
	}

	private final AppCompatActivity activity;
	private final Engine view;
	private final Code editor;
	private final Line ui;
	private final Host files;
	private final PassFactLine.Words words;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final View sheet;
	// A bottom sheet, or in landscape a side sheet under the toolbar.
	@Nullable
	private final BottomSheetBehavior<View> behavior;
	// Where the code began, and how high it was, when the sheet was
	// placed last.
	private int placedTop = -1;
	private int placedHeight = -1;
	@Nullable
	private final SideSheetBehavior<View> side;
	private final OnBackPressedCallback back;
	private final MaterialButton pause;
	private final View step;
	// What runs, for a pause to be of it alone.
	private Object running;
	private final View restart;
	private final TextView frame;
	// The render size at the quality chosen, and the quality.
	private final TextView renderText;
	private final Chip quality;
	private final Chip limit;
	private final Button notRunning;
	// What all passes cost the GPU, of the time there is for a frame.
	private final View gpuLine;
	private final TextView gpuText;
	private final float[] qualityValues;
	// What the menu calls them.
	private final String[] qualityNames;
	// The quality typed last, "" for none yet.
	private String typedQuality = "";
	private final FrameBar bar;
	private final View scroll;
	private final PassList list;
	private final TextView key;
	// What the running shader also reads, under the passes; from what
	// list, and whether all of it is shown.
	private final ViewGroup also;
	private final View addInput;
	private final View addPass;
	private List<AlsoReads.File> alsoFiles = List.of();
	@Nullable
	private List<OpenProject.Used> alsoFrom;
	private boolean allAlso;
	@NonNull
	private State state = State.CLOSED;
	// The limit typed last, 0 for none yet: the field offers it again.
	private int typedLimit;
	// The pass's name as its chip shows it, cut where it has to be.
	@NonNull
	private String shownCut = "";
	// Whether the line under the toolbar names the pass shown, not a chip.
	private boolean lined;
	private final FittingLinearLayout shownLine;
	private final View qualityChip;
	private final Chip shownChip;
	private final FileNameView title;
	private final TextView subtitle;
	// The room for the name of the pass shown in its chip, which gives
	// way in a crowded toolbar before the title does.
	private float nameRoom;
	// What hears the passes, while the sheet is open or a pass is
	// shown, and what watches their pictures, while it is open; each
	// drops what it heard after it was replaced.
	// Whether even the selected row's lines need more lanes than there
	// are, so that what it reads is listed under it instead.
	private boolean listed;
	// Material's standard easing; made with the sheet, as the class is
	// loaded without Android too.
	private final Interpolator standard =
			PathInterpolatorCompat.create(.2f, 0f, 0f, 1f);
	// Fit opening or closing its range, while it does.
	@Nullable
	private ValueAnimator fitting;
	// Whether the rail shows only the selected row's lines, so that
	// another selection lays the rows out again.
	private boolean collapsed;
	private final FrameParts.Colors colors = new FrameParts.Colors();
	// What the rows show, which keep up only while the sheet is open.
	private State listedState = State.CLOSED;
	// Whether the sheet was open when the screen stopped.
	private boolean leftOpen;
	@Nullable
	private Object hearing;
	@Nullable
	private Object watching;

	public PassesSheet(@NonNull AppCompatActivity activity,
			@NonNull Engine view, @NonNull Code editor,
			@NonNull Line ui, @NonNull Host files) {
		this.activity = activity;
		this.view = view;
		this.editor = editor;
		this.ui = ui;
		this.files = files;
		words = words(activity);
		ViewGroup coordinator = activity.findViewById(R.id.main_coordinator);
		sheet = LayoutInflater.from(activity).inflate(R.layout.sheet_passes,
				coordinator, false);
		coordinator.addView(sheet);
		if (activity.getResources().getConfiguration().orientation ==
				Configuration.ORIENTATION_LANDSCAPE) {
			behavior = null;
			side = new SideSheetBehavior<>();
			var params = (CoordinatorLayout.LayoutParams) sheet.getLayoutParams();
			params.width = Math.round(412 *
					activity.getResources().getDisplayMetrics().density);
			params.height = ViewGroup.LayoutParams.MATCH_PARENT;
			params.gravity = Gravity.END;
			params.setBehavior(side);
			var shape = new MaterialShapeDrawable(ShapeAppearanceModel.builder()
					.setTopLeftCorner(CornerFamily.ROUNDED, activity.getResources()
							.getDimension(R.dimen.se_corner_container))
					.build());
			shape.setFillColor(ColorStateList.valueOf(MaterialColors.getColor(
					sheet, com.google.android.material.R.attr
							.colorSurfaceContainerLow)));
			sheet.setBackground(shape);
			// Its background goes behind the bar and the cutout at its
			// side, its content does not.
			ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
				Insets bars = insets.getInsets(
						WindowInsetsCompat.Type.systemBars() |
								WindowInsetsCompat.Type.displayCutout());
				v.setPadding(0, 0, bars.right, bars.bottom);
				return insets;
			});
			sheet.findViewById(R.id.passes_handle).setVisibility(View.GONE);
			side.setState(SideSheetBehavior.STATE_HIDDEN);
			side.addCallback(new SideSheetCallback() {
				@Override
				public void onStateChanged(@NonNull View sheet, int newState) {
					if (newState == SideSheetBehavior.STATE_HIDDEN && state.open) {
						close();
					}
				}

				@Override
				public void onSlide(@NonNull View sheet, float slideOffset) {
				}
			});
		} else {
			side = null;
			behavior = BottomSheetBehavior.from(sheet);
			behavior.setState(BottomSheetBehavior.STATE_HIDDEN);
			behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
				@Override
				public void onStateChanged(@NonNull View bottomSheet, int newState) {
					// Dragged away.
					if (newState == BottomSheetBehavior.STATE_HIDDEN && state.open) {
						close();
					}
				}

				@Override
				public void onSlide(@NonNull View bottomSheet, float slideOffset) {
				}
			});
		}
		blockFocusWhenClosed();
		back = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				close();
			}
		};
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
		// The bar above the code comes and goes with the file shown, and
		// the keyboard with a tap, which makes the code's frame another
		// height. A sheet opened while the keyboard leaves was given the
		// place of its edge and settles there: it is sent on to the new one.
		activity.findViewById(R.id.content_frame).addOnLayoutChangeListener(
				(v, left, top, right, bottom, oldLeft, oldTop, oldRight,
						oldBottom) -> {
					if (state.open && (codeTop() != placedTop ||
							bottom - top != placedHeight)) {
						place();
						if (behavior != null) {
							behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
						}
					}
				});

		pause = sheet.findViewById(R.id.passes_pause);
		pause.setOnClickListener(v -> setPaused(!state.paused));
		step = sheet.findViewById(R.id.passes_step);
		step.setOnClickListener(v -> {
			view.step();
			// A light tick, as the system's touch feedback allows.
			v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
		});
		restart = sheet.findViewById(R.id.passes_restart);
		frame = sheet.findViewById(R.id.passes_frame);
		restart.setOnClickListener(v -> {
			view.restart();
			lightFirstFrames();
		});
		ViewCompat.setTooltipText(step, step.getContentDescription());
		ViewCompat.setTooltipText(restart, restart.getContentDescription());
		notRunning = sheet.findViewById(R.id.passes_not_running);
		notRunning.setOnClickListener(v -> files.showErrors());
		gpuLine = sheet.findViewById(R.id.passes_gpu);
		// One stop for a screen reader, as the quality's line.
		ViewCompat.setScreenReaderFocusable(gpuLine, true);
		gpuText = sheet.findViewById(R.id.passes_gpu_time);
		limit = sheet.findViewById(R.id.passes_limit);
		limit.setOnClickListener(this::chooseLimit);
		limit.setOnCloseIconClickListener(this::chooseLimit);
		limit.setCloseIconContentDescription(activity.getText(
				R.string.passes_limit_menu));
		// The arrow opens what the chip opens: one stop for a screen
		// reader, not a second one for the chip's close icon.
		ViewCompat.setAccessibilityDelegate(limit, null);

		quality = sheet.findViewById(R.id.passes_quality);
		quality.setOnClickListener(this::chooseQuality);
		quality.setOnCloseIconClickListener(this::chooseQuality);
		// One stop for a screen reader, as the limit's box.
		ViewCompat.setAccessibilityDelegate(quality, null);
		renderText = sheet.findViewById(R.id.passes_render_size);
		// The picture is smaller while the keyboard is up. Posted, as a text
		// set during a layout keeps the width of the one before.
		activity.findViewById(R.id.preview).addOnLayoutChangeListener(
				(v, left, top, right, bottom, oldLeft, oldTop, oldRight,
						oldBottom) -> {
					if (state.open && (right - left != oldRight - oldLeft ||
							bottom - top != oldBottom - oldTop)) {
						v.post(this::renderQuality);
					}
				});
		qualityNames = activity.getResources()
				.getStringArray(R.array.quality_names);
		var values = activity.getResources().getStringArray(R.array.quality_values);
		qualityValues = new float[values.length];
		for (int i = 0; i < values.length; ++i) {
			qualityValues[i] = Float.parseFloat(values[i]);
		}
		var inflater = LayoutInflater.from(activity);
		bar = sheet.findViewById(R.id.passes_bar);
		bar.setOnPass(this::showRow);
		// As wide as the bar right under it.
		gpuLine.setOnTouchListener((v, event) -> bar.onTouchEvent(event));
		scroll = sheet.findViewById(R.id.passes_scroll);
		list = sheet.findViewById(R.id.passes_list);
		addInput = sheet.findViewById(R.id.passes_add_input);
		addPass = sheet.findViewById(R.id.passes_add_pass);
		key = sheet.findViewById(R.id.passes_key);
		also = sheet.findViewById(R.id.passes_also);
		// In the frame-rate chip's place while a pass is shown.
		Toolbar toolbar = activity.findViewById(R.id.toolbar);
		qualityChip = toolbar.findViewById(R.id.quality);
		shownChip = (Chip) inflater.inflate(R.layout.chip_shown_pass, toolbar,
				false);
		var chipParams = new Toolbar.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				Gravity.END | Gravity.CENTER_VERTICAL);
		// What fitShownChip() keeps free before it.
		chipParams.setMarginStart(Math.round(4 *
				activity.getResources().getDisplayMetrics().density));
		chipParams.setMarginEnd(((ViewGroup.MarginLayoutParams)
				qualityChip.getLayoutParams()).getMarginEnd());
		toolbar.addView(shownChip, toolbar.indexOfChild(qualityChip) + 1,
				chipParams);
		title = toolbar.findViewById(R.id.toolbar_title);
		subtitle = toolbar.findViewById(R.id.toolbar_subtitle);
		nameRoom = 120 * activity.getResources().getDisplayMetrics().density;
		// Of what holds the toolbar: it is laid out also while Find has
		// taken the toolbar's place.
		((View) toolbar.getParent()).addOnLayoutChangeListener(
				(v, l, t, r, b, ol, ot, or, ob) -> fitShownChip());
		shownChip.setOnClickListener(v -> toggle());
		shownChip.setOnCloseIconClickListener(v -> show(null));
		shownChip.setCloseIconContentDescription(activity.getText(
				R.string.passes_show_output));
		// Under the toolbar, where the chip has no room for the name.
		shownLine = activity.findViewById(R.id.shown_line);
		shownLine.setFits(PassesSheet::fitShownLine);
		shownLine.findViewById(R.id.shown_line_output)
				.setOnClickListener(v -> show(null));
		view.setChipOpener(this::toggle);
		render(state);
		renderRows();
		// Heard here and not where it is asked, so that a field that came
		// back after a turn is heard too.
		activity.getSupportFragmentManager().setFragmentResultListener(
				LIMIT_FIELD, activity, (key, result) -> {
					typedLimit = Integer.parseInt(
							result.getString(NumberDialog.VALUE));
					keepLimit(typedLimit);
				});
		activity.getSupportFragmentManager().setFragmentResultListener(
				QUALITY_FIELD, activity, (key, result) -> {
					typedQuality = result.getString(NumberDialog.TYPED);
					chooseQuality(Float.parseFloat(
							result.getString(NumberDialog.VALUE)));
				});
		activity.getSupportFragmentManager().setFragmentResultListener(
				SIZE_FIELD, activity, (key, result) -> {
					var rule = (ShareRules.PassSize) result.getSerializable(
							NumberDialog.RULE);
					resize(ProjectPath.of(rule.file()),
							result.getString(NumberDialog.VALUE));
				});
	}

	/**
	 * Take whether something that can run is open: the chip is in the
	 * toolbar only then, and without it the sheet closes and the output
	 * is shown again.
	 */
	public void setAvailable(boolean available) {
		if (!available) {
			close();
			if (state.shown != null) {
				show(null);
			}
		}
		set(state.withAvailable(available));
	}

	/** Open the sheet, or close it when it is open. */
	public void toggle() {
		if (state.open) {
			close();
		} else {
			open();
		}
	}

	public boolean isOpen() {
		return state.open;
	}

	/** Close the sheet; nothing of it is watched any more. */
	public void close() {
		if (state.open) {
			// What it showed stays while it slides away.
			set(state.withOpen(false));
		}
	}

	/**
	 * What the newest build reported, none when it built or nothing
	 * runs: a pass whose file has an error says so, also while the
	 * build before it keeps drawing.
	 */
	public void setProblems(@NonNull List<ProjectDiagnostic> problems) {
		// Every run reports: the same problems show the same sheet.
		if (!problems.equals(state.problems)) {
			State next = state.withProblemsHeard(List.copyOf(problems));
			if (next.shown == null && state.shown != null) {
				view.showPass(null);
				fit(null);
			}
			set(next);
		}
	}

	/** The screen stops: the sheet closes, and is told to open again. */
	public void onStop() {
		leftOpen = state.open;
		close();
	}

	/** The screen starts: what was left open is not kept for a save. */
	public void onStart() {
		leftOpen = false;
	}

	/** Whether the sheet is open, or was when the screen stopped. */
	public boolean wasOpen() {
		return state.open || leftOpen;
	}

	/** The pass shown, null for the output. */
	@Nullable
	public ProjectPath shownPass() {
		return state.shown;
	}

	/**
	 * Show again what a rotation left, once the file it was left in is
	 * shown: the sheet open, a pass shown from the first frame on.
	 */
	public void restore(boolean open, @Nullable ProjectPath pass) {
		view.showPass(pass);
		if (open) {
			// Placed again by the layout listener, as the layout is not
			// measured yet when a screen comes back.
			open();
		}
		set(state.withRestored(open, pass));
	}

	/** The quality and the limit of the view were set: the sheet says so. */
	public void viewChanged() {
		if (state.quality != view.getQuality() ||
				state.limit != view.getFrameRateLimit()) {
			set(state.withQuality(view.getQuality())
					.withLimit(view.getFrameRateLimit()));
		}
	}

	/** Another file is shown: a pass that waited for its build is not. */
	public void forgetRestored() {
		if (state.restoring) {
			show(null);
		}
	}

	public void destroy() {
		close();
		set(state.withShown(null));
		view.setPassesListener(null);
		handler.removeCallbacksAndMessages(null);
		view.setChipOpener(null);
	}

	private void open() {
		files.opening();
		place();
		colors.clear();
		set(state.withOpen(true).withTapped(false).withPasses(view.passes())
				.withTimes(PassTimes.NONE)
				.withQuality(view.getQuality())
				.withLimit(view.getFrameRateLimit()));
	}

	// The sheet lies over the code only, never over the toolbar or the
	// bar above the code that says a file changed outside: in landscape
	// from the code's top down, else at most 70 % of the screen and not
	// above the code's top.
	private void place() {
		int top = placedTop = codeTop();
		placedHeight = activity.findViewById(R.id.content_frame).getHeight();
		if (behavior != null) {
			int height = ((View) sheet.getParent()).getHeight();
			behavior.setMaxHeight(Math.min(Math.round(height * .7f),
					height - top));
			sheet.requestLayout();
		} else {
			var params = (ViewGroup.MarginLayoutParams) sheet.getLayoutParams();
			params.topMargin = top;
			sheet.setLayoutParams(params);
		}
	}

	// Return where the code begins, from the top of the layout the sheet
	// is a child of: under the toolbar and, when it shows, the bar.
	// Measured in the window, so it holds wherever the two are in the
	// layout; a frame's own top is 0 in its parent, whatever is above.
	private int codeTop() {
		int[] code = new int[2];
		int[] parent = new int[2];
		activity.findViewById(R.id.content_frame).getLocationInWindow(code);
		((View) sheet.getParent()).getLocationInWindow(parent);
		return Math.max(0, code[1] - parent[1]);
	}

	// The numbers the menu lists below what file says, highest first: the
	// common ones and the one chosen.
	static List<Integer> limits(int chosen, int file) {
		var limits = new TreeSet<Integer>(Collections.reverseOrder());
		for (int limit : LIMITS) {
			if (limit != file) {
				limits.add(limit);
			}
		}
		if (chosen > 0) {
			limits.add(chosen);
		}
		return new ArrayList<>(limits);
	}

	// The limits, in a menu at the chip.
	private void chooseLimit(@NonNull View anchor) {
		var menu = new PopupMenu(activity, anchor);
		var output = state.passes.output();
		int file = output != null ? output.fps() : 0;
		// Where that limit is written.
		String source = file > 0 ? output.file().getFileName() : "";
		// An item's id is its limit, 0 for the file's or none.
		menu.getMenu().add(1, 0, 0, file > 0
				? file + " · " + source
				: activity.getString(R.string.passes_limit_none))
				.setChecked(state.limit == 0);
		for (int limit : limits(state.limit, file)) {
			menu.getMenu().add(1, limit, 0, String.valueOf(limit))
					.setChecked(limit == state.limit);
		}
		menu.getMenu().setGroupCheckable(1, true, true);
		menu.getMenu().add(2, -1, 0, R.string.number_other);
		menu.setOnMenuItemClickListener(item -> {
			if (item.getItemId() < 0) {
				typeLimit(file, source);
			} else {
				keepLimit(item.getItemId());
			}
			return true;
		});
		menu.show();
	}

	// The field offers the limit of one's own chosen, else the last one.
	private void typeLimit(int file, @NonNull String source) {
		if (state.limit > 0 && !isListed(state.limit)) {
			typedLimit = state.limit;
		}
		NumberDialog.show(activity.getSupportFragmentManager(), LIMIT_FIELD,
				R.string.passes_limit_menu, R.string.passes_limit_field,
				typedLimit > 0 ? String.valueOf(typedLimit) : "",
				InputType.TYPE_CLASS_NUMBER,
				new WholeNumberRule(1, HostDirective.MAX_FPS, file, source,
						Math.round(ContextCompat.getDisplayOrDefault(activity)
								.getRefreshRate())));
	}

	private static boolean isListed(int limit) {
		for (int listed : LIMITS) {
			if (listed == limit) {
				return true;
			}
		}
		return false;
	}

	private void keepLimit(int limit) {
		files.keepFrameRateLimit(limit);
		set(state.withLimit(limit));
	}

	/**
	 * Show the pass of file full size, the output for null, as a tap on
	 * its row does, also from outside the sheet.
	 */
	public void show(@Nullable ProjectPath file) {
		show(file, false);
	}

	// After a tap on a row the output's row grows too, as any other does.
	private void show(@Nullable ProjectPath file, boolean tapped) {
		show(file, 0, tapped);
	}

	// Of a pass with several out variables, the one at location.
	private void show(@Nullable ProjectPath file, int location,
			boolean tapped) {
		view.showPass(file, location);
		fit(null);
		set(state.withShown(file, location).withTapped(tapped));
	}

	// Map the pass shown from range of facts to black and white, or not
	// for null; one range for red, green and blue.
	private void fit(@Nullable PassFacts facts) {
		Fit fit = null;
		if (facts != null && PassFactLine.outside(facts)) {
			float low = PassFactLine.low(facts);
			float high = PassFactLine.high(facts);
			if (high > low && !Float.isInfinite(low) &&
					!Float.isInfinite(high)) {
				fit = new Fit(facts.file(), low, high);
			}
		}
		animateFit(state.fit, fit);
		set(state.withFit(fit));
	}

	// Fit opens its range over 200 ms, from 0..1 to the pass's, and
	// closes it the same way, so that it reads as a stretch of the same
	// picture. Only where no frame of the shader is drawn for it: while
	// paused only the frame drawn last is presented again, and while it
	// runs unthrottled it draws every frame anyway; throttled, each step
	// would draw a frame the limit holds back, so it changes at once.
	// A range across 0 also changes at once: it maps 0 to grey, and no
	// range of that kind leaves the picture as it is to start from.
	private void animateFit(@Nullable Fit from, @Nullable Fit to) {
		if (fitting != null) {
			fitting.cancel();
			fitting = null;
		}
		Fit range = to != null ? to : from;
		if (range == null || to != null && from != null ||
				range.low() < 0 || !animates(activity) ||
				(!state.paused && state.mostFrames() > 0)) {
			view.setFit(to);
			return;
		}
		boolean opens = to != null;
		var animator = ValueAnimator.ofFloat(0f, 1f);
		animator.setDuration(200);
		animator.setInterpolator(standard);
		animator.addUpdateListener(a -> {
			float f = (float) a.getAnimatedValue();
			float t = opens ? f : 1f - f;
			view.setFit(new Fit(range.file(), range.low() * t,
					1f + (range.high() - 1f) * t));
		});
		animator.addListener(new AnimatorListenerAdapter() {
			private boolean cancelled;

			@Override
			public void onAnimationCancel(Animator animation) {
				cancelled = true;
			}

			@Override
			public void onAnimationEnd(Animator animation) {
				if (!cancelled) {
					view.setFit(to);
				}
			}
		});
		fitting = animator;
		animator.start();
	}

	// Restart draws the first frames again: their rows light for 300 ms
	// and fade over 150 ms, or go out at once without animations.
	private void lightFirstFrames() {
		var rows = state.passes.rows();
		int color = MaterialColors.getColor(list,
				androidx.appcompat.R.attr.colorPrimary);
		float width = 2 * activity.getResources().getDisplayMetrics().density;
		for (int r = 0; r < rows.size() && r < list.getChildCount(); ++r) {
			if (rows.get(r).kind() != RunningPasses.Kind.FIRST_FRAME) {
				continue;
			}
			ShapeableImageView picture = list.getChildAt(r).findViewById(
					R.id.pass_picture);
			picture.setStrokeWidth(width);
			picture.setStrokeColor(ColorStateList.valueOf(color));
			Runnable off = () -> picture.setStrokeWidth(0);
			if (!animates(activity)) {
				picture.postDelayed(off, 300);
				continue;
			}
			var fade = ValueAnimator.ofInt(255, 0);
			fade.setStartDelay(300);
			fade.setDuration(150);
			fade.setInterpolator(standard);
			fade.addUpdateListener(a -> picture.setStrokeColor(
					ColorStateList.valueOf(ColorUtils.setAlphaComponent(
							color, (int) a.getAnimatedValue()))));
			fade.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					off.run();
				}
			});
			fade.start();
		}
	}

	// What draws now: a pass shown that no longer draws is not shown.
	private void heard(@NonNull RunningPasses passes) {
		State next = state.heard(passes).withQuality(view.getQuality());
		if (next.shown == null && state.shown != null) {
			view.showPass(null);
			fit(null);
		}
		set(next);
	}

	// The engine is heard as the state needs: its passes while the
	// sheet is open, a pass is shown or something can run (the chip names
	// them), the pictures while it is open. The engine tells a change of
	// passes once, when a build's passes differ; nothing is polled.
	// Calls come on the GL thread; one that comes after it was replaced
	// is dropped.
	private void hear() {
		boolean passes = state.open || state.shown != null || state.available;
		if (passes != (hearing != null)) {
			Object token = passes ? new Object() : null;
			hearing = token;
			view.setPassesListener(token == null ? null : running ->
					handler.post(() -> {
						if (hearing == token) {
							heard(running);
						}
					}));
			// What drew before it listened.
			if (token != null && !view.passes().equals(state.passes)) {
				heard(view.passes());
			}
		}
		if (state.open != (watching != null)) {
			Object token = state.open ? new Object() : null;
			watching = token;
			view.watchPasses(token == null ? null : new ShaderEngine.PassWatcher() {
				// Last round's pixels and pictures; a picture that did
				// not change is not made or shown again.
				private final Map<PictureKey, int[]> pixels = new HashMap<>();
				private Map<PictureKey, Bitmap> last = Map.of();

				@Override
				public void onPictures(@NonNull List<PassPicture> pictures) {
					// Copied before this returns, off the main thread:
					// the next round fills the pictures again.
					var bitmaps = new HashMap<PictureKey, Bitmap>();
					for (var picture : pictures) {
						var key = new PictureKey(picture.file(),
								picture.location());
						int[] argb = opaque(picture);
						Bitmap bitmap = last.get(key);
						if (!Arrays.equals(argb, pixels.put(key, argb)) ||
								bitmap == null) {
							bitmap = Bitmap.createBitmap(argb, picture.width(),
									picture.height(), Bitmap.Config.ARGB_8888);
						}
						bitmaps.put(key, bitmap);
					}
					if (!bitmaps.equals(last)) {
						last = bitmaps;
						handler.post(() -> {
							if (watching == token) {
								set(state.withPictures(bitmaps));
							}
						});
					}
				}

				@Override
				public void onFrame(int frame) {
					handler.post(() -> {
						if (watching == token) {
							set(state.withFrame(frame));
						}
					});
				}

				@Override
				public void onTimes(@NonNull PassTimes times) {
					handler.post(() -> {
						if (watching == token) {
							set(state.withTimes(times));
						}
					});
				}

				@Override
				public void onFacts(@NonNull List<PassFacts> facts) {
					var kept = new HashMap<ProjectPath, PassFacts>();
					for (var f : facts) {
						kept.put(f.file(), copy(f));
					}
					handler.post(() -> {
						if (watching == token) {
							set(state.withFacts(kept));
						}
					});
				}
			});
		}
	}

	/**
	 * Take what runs from now on, told apart by equals(): another shader
	 * than the one paused plays, or it would stand black in its first frame.
	 */
	public void runs(@NonNull Object shader) {
		if (state.paused && !shader.equals(running)) {
			setPaused(false);
		}
		running = shader;
	}

	private void setPaused(boolean paused) {
		view.setPaused(paused);
		set(state.withPaused(paused));
	}

	private void chooseQuality(float quality) {
		view.chooseQuality(quality);
		set(state.withQuality(quality));
	}

	// The qualities, in a menu at the box.
	private void chooseQuality(@NonNull View anchor) {
		var menu = new PopupMenu(activity, anchor);
		var items = menu.getMenu();
		// An item's id is its place in the list, or own for one's own.
		int own = qualityValues.length;
		int chosen = listed(state.quality);
		for (int i = 0; i < own; ++i) {
			items.add(1, i, 0, qualityNames[i]).setChecked(i == chosen);
		}
		float ownValue = state.quality;
		if (chosen < 0) {
			items.add(1, own, 0, ShareRules.label(ownValue)).setChecked(true);
		}
		items.setGroupCheckable(1, true, true);
		items.add(2, -1, 0, R.string.number_other);
		menu.setOnMenuItemClickListener(item -> {
			int id = item.getItemId();
			if (id < 0) {
				typeQuality();
			} else {
				chooseQuality(id < own ? qualityValues[id] : ownValue);
			}
			return true;
		});
		menu.show();
	}

	// Its place in the list, -1 for one of one's own.
	private int listed(float quality) {
		for (int i = 0; i < qualityValues.length; ++i) {
			if (qualityValues[i] == quality) {
				return i;
			}
		}
		return -1;
	}

	private void typeQuality() {
		// The one chosen as it was typed, else as it reads.
		var typed = ShareRules.parse(typedQuality);
		if (listed(state.quality) < 0 &&
				(typed == null || typed.floatValue() != state.quality)) {
			typedQuality = ShareRules.label(state.quality);
		}
		NumberDialog.show(activity.getSupportFragmentManager(), QUALITY_FIELD,
				R.string.passes_quality_label, R.string.number_quality_label,
				typedQuality, InputType.TYPE_CLASS_TEXT |
						InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
				new ShareRules.Quality(view.maxTextureSize()));
	}

	private void set(@NonNull State next) {
		State was = state;
		state = next;
		render(was);
		hear();
	}

	// What the chip may name: the rows, while something can run.
	private static int named(@NonNull State state) {
		return state.available ? state.passes.rows().size() : 0;
	}

	// What is not shown cannot hold the focus.
	private void blockFocusWhenClosed() {
		((ViewGroup) sheet).setDescendantFocusability(state.open
				? ViewGroup.FOCUS_AFTER_DESCENDANTS
				: ViewGroup.FOCUS_BLOCK_DESCENDANTS);
	}

	// The one place that shows the state.
	private void render(@NonNull State was) {
		boolean animates = animates(activity);
		if (state.open != was.open) {
			back.setEnabled(state.open);
			blockFocusWhenClosed();
			editor.setAside(state.open, animates);
			if (behavior != null) {
				behavior.setState(state.open
						? BottomSheetBehavior.STATE_EXPANDED
						: BottomSheetBehavior.STATE_HIDDEN);
			} else if (side != null) {
				side.setState(state.open
						? SideSheetBehavior.STATE_EXPANDED
						: SideSheetBehavior.STATE_HIDDEN);
			}
		}
		boolean runs = state.runs();
		pause.setEnabled(runs);
		int icon = state.paused ? R.drawable.ic_play_arrow : R.drawable.ic_pause;
		if (state.paused != was.paused && animates) {
			// Pause and Run cross over 100 ms.
			pause.animate().cancel();
			pause.animate().alpha(0f).setDuration(50).withEndAction(() -> {
				pause.setIconResource(icon);
				pause.animate().alpha(1f).setDuration(50);
			});
		} else if (state.paused != was.paused || was == state) {
			pause.animate().cancel();
			pause.setAlpha(1f);
			pause.setIconResource(icon);
		}
		CharSequence pauseName = activity.getText(state.paused
				? R.string.passes_play
				: R.string.passes_pause);
		pause.setContentDescription(pauseName);
		ViewCompat.setTooltipText(pause, pauseName);
		step.setEnabled(runs && state.paused);
		// Where Step is: only while paused, where it changes.
		frame.setVisibility(runs && state.paused ? View.VISIBLE : View.GONE);
		// Set even while hidden, a new text would lay the sheet out.
		if (runs && state.paused) {
			frame.setText(activity.getString(R.string.passes_frame, state.frame));
		}
		restart.setEnabled(runs);
		limit.setEnabled(runs);
		// A new text lays the sheet out again.
		int most = state.mostFrames();
		if (most != was.mostFrames() || was == state) {
			// Filled while the shader is throttled, outlined otherwise.
			limit.setChipBackgroundColor(ColorStateList.valueOf(most > 0
					? MaterialColors.getColor(limit,
							com.google.android.material.R.attr.colorSecondaryContainer)
					: Color.TRANSPARENT));
			limit.setText(most > 0
					? activity.getString(R.string.passes_limit, most)
					: activity.getString(R.string.passes_no_limit));
		}
		if (state.quality != was.quality || state.open && !was.open) {
			renderQuality();
		}
		// Nothing runs because the build failed: say so, with the way
		// to its errors.
		int errors = runs ? 0 : state.errors();
		notRunning.setVisibility(errors > 0 ? View.VISIBLE : View.GONE);
		if (errors > 0) {
			notRunning.setText(activity.getResources().getQuantityString(
					R.plurals.passes_not_running, errors, errors));
		}
		if (animates && (state.shown == null) != (was.shown == null)) {
			// The chip fades through to the other one.
			TransitionManager.beginDelayedTransition(
					(ViewGroup) shownChip.getParent(),
					new Fade().setDuration(150));
		}
		if (state.shown == null) {
			lined = false;
			// The next pass shown starts with the room for its name.
			nameRoom = 120 * activity.getResources().getDisplayMetrics().density;
		} else {
			renderShownChip();
			// The toolbar is laid out: no frame shows the wrong place.
			if (state.shown != was.shown) {
				fitShownChip();
			}
		}
		placeShown();
		int named = named(state);
		if (state.shown != was.shown || state.paused != was.paused ||
				named != named(was)) {
			ui.setPicture(state.shown != null, named, state.paused);
		}
		if (!state.open) {
			return;
		}
		State seen = listedState;
		listedState = state;
		if (!was.open || !state.times.equals(seen.times) ||
				runs != seen.runs() ||
				state.mostFrames() != seen.mostFrames()) {
			renderGpuTime();
		}
		// A build makes a new list, so that most frames compare nothing.
		boolean read = false;
		List<OpenProject.Used> used = files.reads();
		if (used != alsoFrom) {
			alsoFrom = used;
			var reads = AlsoReads.of(used, this::role);
			read = !reads.equals(alsoFiles);
			alsoFiles = reads;
		}
		boolean moved = !Objects.equals(state.shown, seen.shown) ||
				state.location != seen.location;
		boolean built = read || !state.passes.sameGraph(seen.passes) ||
				(moved && collapsed) ||
				lists(state.passes, false) != lists(seen.passes, false);
		boolean selected = moved || state.tapped != seen.tapped;
		// The row of a pass restored is as high as it gets once its first
		// facts are there.
		boolean whole = state.shown != null &&
				state.facts.containsKey(state.shown) &&
				!seen.facts.containsKey(state.shown);
		if ((selected || whole) && state.open) {
			// Before the transition, which starts from the old places.
			OneShotPreDrawListener.add(list, this::revealGrown);
		}
		if (built) {
			renderRows();
			renderFacts();
			renderAlso();
		} else if (selected) {
			// The selection moves and the shown row grows in place.
			if (animates && state.open) {
				TransitionManager.beginDelayedTransition(list,
						new AutoTransition().setDuration(200)
								.setInterpolator(new FastOutSlowInInterpolator()));
			}
			renderSelection();
			renderReads();
			renderFacts();
		} else if (!was.open || state.passes != seen.passes ||
				state.facts != seen.facts ||
				!state.times.equals(seen.times) ||
				state.mostFrames() != seen.mostFrames() ||
				state.paused != seen.paused ||
				state.problems != seen.problems || state.fit != seen.fit) {
			renderFacts();
		}
		var rows = state.passes.rows();
		for (int i = 0; i < rows.size() && i < list.getChildCount() &&
				(built || moved || state.pictures != seen.pictures); ++i) {
			var row = rows.get(i);
			View view = list.getChildAt(i);
			// The row's own picture is the one chosen.
			ImageView image = view.findViewById(R.id.pass_picture);
			Bitmap chosen = picture(row, state.chosen(row));
			if (chosen != null) {
				image.setImageBitmap(chosen);
			} else {
				image.setImageResource(R.drawable.picture_empty_frame);
			}
			ChipGroup more = view.findViewById(R.id.pass_outputs);
			for (int k = 0; k < more.getChildCount(); ++k) {
				OutputChips.picture(more, k, picture(row, k));
			}
		}
	}

	// The picture of the k-th out variable of the row, or of its only one;
	// null while there is none.
	@Nullable
	private Bitmap picture(@NonNull RunningPasses.Row row, int k) {
		return state.pictures.get(new PictureKey(row.file(),
				k < row.outputs().size() ? row.outputs().get(k).location() : 0));
	}

	// Whether the rows are listed: more than one, or one that reads more
	// than itself, has a size of its own, or has several outputs to see.
	static boolean lists(@NonNull RunningPasses passes, boolean reads) {
		var rows = passes.rows();
		return rows.size() > 1 || rows.size() == 1 &&
				(reads || rows.get(0).sizeLine().sized() ||
						!rows.get(0).outputs().isEmpty());
	}

	// "Quality 1080 × 2424   1/1": the render size the passes' sizes are
	// shares of, and the box of the quality.
	private void renderQuality() {
		var size = renderSize();
		renderText.setText(activity.getString(R.string.passes_size, size.width(),
				size.height()));
		int listed = listed(state.quality);
		String name = listed < 0 ? ShareRules.label(state.quality)
				: qualityNames[listed];
		// Filled while the picture is made smaller, as the limit's box
		// is while it holds frames back.
		quality.setChipBackgroundColor(ColorStateList.valueOf(state.quality < 1
				? MaterialColors.getColor(quality,
						com.google.android.material.R.attr.colorSecondaryContainer)
				: Color.TRANSPARENT));
		quality.setText(name);
		quality.setContentDescription(activity.getString(
				R.string.passes_quality_spoken, name, size.width(),
				size.height()));
	}

	// The picture at the quality chosen, as the engine sizes it.
	@NonNull
	private RenderPlan.Size renderSize() {
		View picture = activity.findViewById(R.id.preview);
		return RenderPlan.Size.project(Math.max(1, picture.getWidth()),
				Math.max(1, picture.getHeight()), state.quality,
				Integer.MAX_VALUE).value();
	}

	// "GPU time 13.1 of 16.7 ms": of all passes, and what the limit, or the
	// screen where that is slower, leaves for a frame.
	private void renderGpuTime() {
		gpuLine.setVisibility(state.runs() ? View.VISIBLE : View.GONE);
		var times = state.times;
		String text;
		String spoken;
		if (!times.available()) {
			text = spoken = activity.getString(R.string.passes_gpu_unavailable);
		} else {
			String of = PassFactLine.millis(frameNanos());
			String sum = PassFactLine.millis(Math.max(0, times.sum()));
			text = activity.getString(R.string.passes_gpu_of, sum, of);
			spoken = activity.getString(R.string.passes_gpu_of_spoken, sum,
					of);
		}
		boolean known = !times.available() ||
				times.sum() != PassTimes.UNKNOWN;
		// Its place is kept until it is known.
		say(gpuText, text);
		gpuText.setVisibility(known ? View.VISIBLE : View.INVISIBLE);
		String label = activity.getString(R.string.passes_gpu_label);
		gpuLine.setContentDescription(known ? label + ", " + spoken : label);
	}

	// What the limit, or the screen where that is slower, leaves a frame.
	private long frameNanos() {
		return PassFactLine.frameNanos(state.mostFrames(),
				ContextCompat.getDisplayOrDefault(activity).getRefreshRate());
	}

	// The passes as parts of the bar above them; null where this device
	// cannot tell. Before the first times there are none.
	@Nullable
	private FrameParts frameParts() {
		if (!state.times.available()) {
			return null;
		}
		var files = new ArrayList<ProjectPath>();
		var rows = state.passes.rows();
		var costs = new long[rows.size()];
		for (int r = 0; r < costs.length; ++r) {
			var row = rows.get(r);
			files.add(row.file());
			Long cost = row.kind() == RunningPasses.Kind.FIRST_FRAME ? null
					: state.times.costs().get(row.file());
			costs[r] = cost != null ? cost : 0;
		}
		return FrameParts.of(files, costs, frameNanos(), colors);
	}

	// A tap on the part of a row is one on the row, which may be out of
	// view, also when it is the one chosen already.
	private void showRow(int r) {
		var rows = state.passes.rows();
		if (r < rows.size() && rows.get(r).drawn()) {
			var row = rows.get(r);
			show(row.output() ? null : row.file(), true);
			OneShotPreDrawListener.add(list, this::revealGrown);
			list.invalidate();
		}
	}

	// The mark in front of the time, in the colour of the pass's part. No
	// grey on the blue of the row chosen: there it has the colour of its
	// text.
	private void markTime(@NonNull View row, int slot) {
		TextView time = row.findViewById(R.id.pass_time);
		var mark = (GradientDrawable) time.getCompoundDrawablesRelative()[0];
		if (slot == FrameParts.NONE) {
			if (mark != null) {
				time.setCompoundDrawablesRelative(null, null, null, null);
			}
			return;
		}
		if (mark == null) {
			float dp = activity.getResources().getDisplayMetrics().density;
			mark = new GradientDrawable();
			mark.setShape(GradientDrawable.OVAL);
			mark.setSize(Math.round(8 * dp), Math.round(8 * dp));
			time.setCompoundDrawablesRelativeWithIntrinsicBounds(mark, null,
					null, null);
		}
		mark.setColor(slot == FrameParts.SMALL && row.isActivated()
				? MaterialColors.getColor(time, com.google.android.material.R
						.attr.colorOnSecondaryContainer)
				: bar.color(slot));
	}

	// A text that stays is not set again, which would lay the sheet out each
	// time the times are told.
	private static void say(@NonNull TextView view, @Nullable String text) {
		if (!TextUtils.equals(text != null ? text : "", view.getText())) {
			view.setText(text);
		}
	}

	// What the pass costs a frame, under its size; returns how it is spoken,
	// or null while nothing is known. No time on a first frame, nor on any
	// row where this device cannot tell; a dash for a pass that was drawn
	// and that it cannot tell of.
	@Nullable
	private String renderTime(@NonNull View row, @NonNull ProjectPath file,
			boolean firstFrame) {
		TextView time = row.findViewById(R.id.pass_time);
		View size = row.findViewById(R.id.pass_size);
		boolean timed = state.times.available() && !firstFrame;
		float dp = activity.getResources().getDisplayMetrics().density;
		// The size makes room for it; alone it is level with the name.
		int gap = timed ? Math.round(4 * dp) : 0;
		size.setPadding(0, gap, 0, timed ? time.getLineHeight() + gap : 0);
		Long cost = state.times.costs().get(file);
		time.setVisibility(!timed ? View.GONE
				: cost != null ? View.VISIBLE : View.INVISIBLE);
		long nanos = cost != null ? cost : 0;
		boolean unknown = nanos == PassTimes.UNKNOWN;
		String text = unknown ? "\u2013" : PassFactLine.millis(nanos);
		say(time, unknown ? text
				: activity.getString(R.string.passes_time, text));
		row.findViewById(R.id.pass_end).setVisibility(
				timed || size.getVisibility() != View.GONE
						? View.VISIBLE : View.GONE);
		time.setTextColor(activity.getColorStateList(nanos > 0
				? R.color.pass_name : R.color.pass_line));
		return !timed || cost == null ? null
				: unknown ? activity.getString(R.string.passes_time_unknown)
				: nanos == 0 ? activity.getString(R.string.passes_time_none)
				: activity.getString(R.string.passes_time_spoken, text);
	}

	// The rows of what draws, and the rail beside them.
	private void renderRows() {
		var rows = state.passes.rows();
		boolean visible = lists(state.passes, !alsoFiles.isEmpty());
		bar.setVisibility(visible ? View.VISIBLE : View.GONE);
		scroll.setVisibility(visible ? View.VISIBLE : View.GONE);
		list.removeAllViews();
		if (!visible) {
			list.setRail(null);
			key.setVisibility(View.GONE);
			return;
		}
		var first = new boolean[rows.size()];
		var reads = new ArrayList<PassRail.Read>();
		for (int r = 0; r < rows.size(); ++r) {
			var row = rows.get(r);
			first[r] = row.kind() == RunningPasses.Kind.FIRST_FRAME;
			for (var read : row.reads()) {
				reads.add(new PassRail.Read(read.row(), r,
						read.kind() == RunningPasses.ReadKind.LAST_FRAME));
			}
		}
		int selected = state.selected();
		var rail = PassRail.layout(first, reads, selected);
		float dp = activity.getResources().getDisplayMetrics().density;
		var inflater = LayoutInflater.from(activity);
		boolean badged = false;
		boolean dashed = false;
		for (int r = 0; r < rows.size(); ++r) {
			var row = rows.get(r);
			View view = inflater.inflate(R.layout.row_pass, list, false);
			var params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
			params.setMarginStart(Math.round((rail.pictureLeft() - 8) * dp));
			((FileNameView) view.findViewById(R.id.pass_name)).setName(
					row.file().getFileName());
			view.findViewById(R.id.pass_runs).setVisibility(row.output()
					? View.VISIBLE
					: View.INVISIBLE);
			if (first[r]) {
				View picture = view.findViewById(R.id.pass_picture);
				int size = Math.round(PassRail.FIRST_PICTURE * dp);
				picture.getLayoutParams().width = size;
				picture.getLayoutParams().height = size;
			}
			((FittingLinearLayout) view.findViewById(R.id.pass_column))
					.setFits(PassesSheet::fitSize);
			ViewCompat.setAccessibilityDelegate(
					view.findViewById(R.id.pass_size),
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
			var file = row.file();
			// A pass with several pictures says each by its name in a line of
			// chips under its name, which a narrow row and a large font have
			// room for; the one chosen is filled and its picture is at the
			// row's left. A tap on one shows that one.
			ChipGroup more = view.findViewById(R.id.pass_outputs);
			if (row.outputs().size() > 1) {
				OutputChips.fill(more, row.outputs(), row.drawn()
						? output -> show(file, output.location(), true)
						: null);
			}
			more.setVisibility(more.getChildCount() > 0 ? View.VISIBLE
					: View.GONE);
			if (rail.collapsed() && r != selected && !rail.touches(r)) {
				// Its time stays strong: all rows may be pale.
				for (int id : new int[]{R.id.pass_picture, R.id.pass_name,
						R.id.pass_line, R.id.pass_size, R.id.pass_outputs,
						R.id.pass_runs}) {
					view.findViewById(id).setAlpha(.38f);
				}
			}
			if (row.drawn()) {
				var tapped = row.output() ? null : file;
				view.setOnClickListener(v -> show(tapped, true));
			}
			badged |= rail.badge(r);
			list.addView(view);
		}
		for (var line : rail.lines()) {
			dashed |= line.form() == PassRail.Form.LANE && line.read().last();
		}
		list.setRail(rail);
		collapsed = rail.collapsed();
		listed = rail.listed();
		renderSelection();
		renderReads();
		// Said only for what is on screen: the badge alone is a pass that
		// reads its own last frame.
		key.setVisibility(badged || dashed ? View.VISIBLE : View.GONE);
		key.setText(dashed ? R.string.passes_key : R.string.passes_key_badge);
		key.setCompoundDrawablesRelativeWithIntrinsicBounds(
				list.key(badged, dashed), null, null, null);
		key.setPaddingRelative(Math.round(rail.pictureLeft() * dp), 0, 0, 0);
	}

	// What the running shader also reads, under its passes, in the rows
	// of the drawer: a tap opens a file as its row in its folder does,
	// and what runs keeps running.
	private void renderAlso() {
		also.removeAllViews();
		if (scroll.getVisibility() != View.VISIBLE || alsoFiles.isEmpty()) {
			return;
		}
		var inflater = LayoutInflater.from(activity);
		View heading = inflater.inflate(R.layout.row_navigation_heading, also,
				false);
		TextView title = heading.findViewById(R.id.navigation_heading);
		title.setText(R.string.passes_also_reads);
		ViewCompat.setAccessibilityHeading(title, true);
		also.addView(heading);
		int shown = AlsoReads.shown(alsoFiles.size(), allAlso);
		for (var file : alsoFiles.subList(0, shown)) {
			String name = file.path().toString();
			View row = alsoRow(inflater, name, file.role());
			ImageView picture = row.findViewById(R.id.navigation_picture);
			picture.setImageResource(file.image()
					? R.drawable.ic_image
					: R.drawable.ic_code);
			// Read as one item: its file, what it is, and its role.
			String kind = activity.getString(file.image()
					? R.string.nav_kind_image
					: file.kind() == FileRole.Kind.INCLUDE
					? R.string.nav_kind_include
					: file.kind() == FileRole.Kind.VERTEX ||
					file.kind() == FileRole.Kind.SOUND
					? R.string.nav_kind_shader
					: R.string.nav_kind_file);
			row.setContentDescription(file.role() != null
					? TextUtils.join(", ", List.of(name, kind, file.role()))
					: TextUtils.join(", ", List.of(name, kind)));
			row.setOnClickListener(v -> {
				close();
				if (file.image()) {
					files.showImage(file.path());
				} else {
					files.open(file.path(), 0);
				}
			});
		}
		if (shown < alsoFiles.size()) {
			View row = alsoRow(inflater, null, null);
			((TextView) row.findViewById(R.id.navigation_name)).setText(
					activity.getString(R.string.passes_also_reads_all,
							alsoFiles.size()));
			row.findViewById(R.id.navigation_picture).setVisibility(
					View.INVISIBLE);
			// The rows above open a file, this one acts on the list.
			ViewCompat.setAccessibilityDelegate(row, Breadcrumbs.BUTTON);
			row.setOnClickListener(v -> {
				allAlso = true;
				renderAlso();
			});
		}
	}

	// A row as the drawer's, added: an icon beside the name, cut in its
	// middle, and its line when it has one.
	@NonNull
	private View alsoRow(@NonNull LayoutInflater inflater,
			@Nullable String name, @Nullable String line) {
		View row = inflater.inflate(R.layout.row_navigation, also, false);
		ImageView picture = row.findViewById(R.id.navigation_picture);
		picture.setScaleType(ImageView.ScaleType.CENTER);
		ImageViewCompat.setImageTintList(picture, activity.getColorStateList(
				R.color.navigation_row_mark));
		((FileNameView) row.findViewById(R.id.navigation_name)).setName(name);
		TextView detail = row.findViewById(R.id.navigation_detail);
		detail.setText(line);
		detail.setVisibility(line != null ? View.VISIBLE : View.GONE);
		if (line == null) {
			row.setMinimumHeight(activity.getResources()
					.getDimensionPixelSize(R.dimen.se_row_height));
			var place = (LinearLayout.LayoutParams) row.findViewById(
					R.id.navigation_tile).getLayoutParams();
			place.gravity = Gravity.CENTER_VERTICAL;
			place.topMargin = 0;
		}
		also.addView(row);
		return row;
	}

	@NonNull
	private String role(@NonNull FileRole.Kind kind, @NonNull String of) {
		return switch (kind) {
			case FIRST_FRAME -> activity.getString(R.string.nav_role_first_frame,
					of);
			case TEXTURE -> activity.getString(R.string.nav_role_texture, of);
			case SOUND -> activity.getString(R.string.nav_role_sound, of);
			case VERTEX -> activity.getString(R.string.nav_role_vertex, of);
			// An include: what runs and its passes are not listed.
			default -> activity.getString(R.string.nav_role_include, of);
		};
	}

	// What the selected row reads, as chips under it, where lines cannot
	// say it: the picture files the pass shown reads and starts from,
	// which are not rows; and when even its own lines need more than
	// four lanes, everything it starts from, reads, and is read by.
	private void renderReads() {
		var rows = state.passes.rows();
		int selected = state.selected();
		for (int r = 0; r < rows.size() && r < list.getChildCount(); ++r) {
			var row = rows.get(r);
			ViewGroup lines = list.getChildAt(r).findViewById(R.id.pass_reads);
			lines.removeAllViews();
			var starts = new ArrayList<Chip>();
			var reads = new ArrayList<Chip>();
			var readBy = new ArrayList<Chip>();
			boolean all = listed && r == selected;
			if (all || row.file().equals(state.shown)) {
				if (row.startsFrom() != null) {
					starts.add(chip(lines, row.startsFrom().getFileName(),
							R.drawable.ic_image));
				}
				for (var picture : row.pictures()) {
					reads.add(chip(lines, picture.getFileName(),
							R.drawable.ic_image));
				}
				// No file, so nothing to open: a word, not outlined as
				// the files are.
				for (var word : row.words()) {
					Chip read = chip(lines, activity.getString(
							HostDirective.SOUND.equals(word)
									? R.string.passes_sound
									: R.string.passes_microphone), 0);
					read.setChipStrokeWidth(0f);
					reads.add(read);
				}
			}
			if (all) {
				for (var read : row.reads()) {
					String name = rows.get(read.row()).file().getFileName();
					if (read.row() == r) {
						reads.add(chip(lines, activity.getString(
								R.string.passes_itself_last), R.drawable.ic_history));
					} else if (read.kind() == RunningPasses.ReadKind.FIRST_FRAME) {
						starts.add(chip(lines, name, 0));
					} else if (read.kind() == RunningPasses.ReadKind.LAST_FRAME) {
						reads.add(chip(lines, activity.getString(
								R.string.passes_last_chip, name), R.drawable.ic_history));
					} else {
						reads.add(chip(lines, name, 0));
					}
				}
				for (int o = 0; o < rows.size(); ++o) {
					for (var read : rows.get(o).reads()) {
						if (o != r && read.row() == r) {
							readBy.add(chip(lines, rows.get(o).file()
									.getFileName(), 0));
							break;
						}
					}
				}
			}
			line(lines, R.string.passes_starts_from, starts);
			line(lines, R.string.passes_reads, reads);
			line(lines, R.string.passes_read_by, readBy);
			lines.setVisibility(lines.getChildCount() > 0
					? View.VISIBLE
					: View.GONE);
		}
	}

	// A line of chips after its label, wrapped when it is long.
	private void line(@NonNull ViewGroup lines, int label,
			@NonNull List<Chip> chips) {
		if (chips.isEmpty()) {
			return;
		}
		var inflater = LayoutInflater.from(activity);
		ChipGroup group = (ChipGroup) inflater.inflate(R.layout.pass_reads_line,
				lines, false);
		TextView text = (TextView) inflater.inflate(R.layout.pass_reads_label,
				group, false);
		text.setText(label);
		group.addView(text);
		for (var chip : chips) {
			group.addView(chip);
		}
		// Added after the row took its state, which reaches only the
		// views there were: these take it now.
		group.setActivated(lines.isActivated());
		lines.addView(group);
	}

	@NonNull
	private Chip chip(@NonNull ViewGroup parent, @NonNull String text,
			int icon) {
		Chip chip = (Chip) LayoutInflater.from(activity).inflate(
				R.layout.chip_pass_read, parent, false);
		chip.setText(text);
		if (icon != 0) {
			chip.setChipIconResource(icon);
			chip.setChipIconVisible(true);
		}
		return chip;
	}

	// The selected row is filled, its name in medium weight.
	private void renderSelection() {
		int selected = state.selected();
		for (int r = 0; r < list.getChildCount(); ++r) {
			View view = list.getChildAt(r);
			view.setActivated(r == selected);
			((TextView) view.findViewById(R.id.pass_name)).setTypeface(
					r == selected
							? Typeface.create("sans-serif-medium", Typeface.NORMAL)
							: Typeface.DEFAULT);
			if (r < state.passes.rows().size()) {
				markOutput(view, state.passes.rows().get(r));
			}
		}
	}

	// Of a pass with several pictures, the chip of the one chosen is filled,
	// as the row shown is.
	private void markOutput(@NonNull View view,
			@NonNull RunningPasses.Row row) {
		OutputChips.choose(view.findViewById(R.id.pass_outputs),
				state.chosen(row));
	}

	// The name of the out variable of row chosen, null where it has no
	// several pictures.
	@Nullable
	private String shownName(@NonNull RunningPasses.Row row) {
		return row.outputs().size() < 2
				? null
				: row.outputs().get(state.chosen(row)).name();
	}

	// Scroll the row that grew into view whole: beside the code in
	// landscape its actions were below the edge.
	private void revealGrown() {
		var rows = state.passes.rows();
		int selected = state.selected();
		if (selected < 0 || selected >= list.getChildCount() ||
				!state.grown(rows.get(selected))) {
			return;
		}
		View row = list.getChildAt(selected);
		row.requestRectangleOnScreen(
				new Rect(0, 0, row.getWidth(), row.getHeight()),
				!animates(activity));
	}

	// What is said of each pass, from its facts: a second line only when
	// something is worth saying; its size stands at the row's end; the
	// pass grown has its facts and its actions too.
	private void renderFacts() {
		var rows = state.passes.rows();
		boolean changes = files.canAddInput();
		// Also where the one pass is not listed.
		addInput.setVisibility(PassFactLine.hasAddInputAtEnd(rows.size(),
				changes) ? View.VISIBLE : View.GONE);
		boolean creates = files.canAddPass();
		addPass.setVisibility(PassFactLine.hasAddInputAtEnd(rows.size(),
				creates) ? View.VISIBLE : View.GONE);
		if (!rows.isEmpty()) {
			addInput.setOnClickListener(v -> addInput(rows.get(0).file()));
			addPass.setOnClickListener(v -> addPass(rows.get(0).file()));
		}
		if (list.getChildCount() != rows.size()) {
			return;
		}
		var parts = frameParts();
		// Only a pass someone chose stands out, not the one that is shown
		// as long as nobody does.
		bar.setParts(parts, state.shown != null || state.tapped
				? state.selected() : -1);
		boolean writable = files.canResize();
		for (int r = 0; r < rows.size(); ++r) {
			var row = rows.get(r);
			View view = list.getChildAt(r);
			var facts = state.facts.get(row.file());
			var problem = state.problem(row, facts);
			String size = facts != null ? PassFactLine.size(facts, words) : null;
			String more;
			if (problem != null) {
				more = problem.severity() == ProjectDiagnostic.Severity.ERROR
						? words.error(problem.line())
						: words.warning(problem.line());
			} else if (row.kind() == RunningPasses.Kind.FIRST_FRAME) {
				more = activity.getString(R.string.passes_first_frame);
			} else {
				more = PassFactLine.worth(facts, row.draw(), row.pointSize(),
						row.steps(), words);
			}
			// Of a pass with several pictures, the line says which the facts
			// are of, by its name.
			if (problem == null) {
				String name = shownName(row);
				if (name != null) {
					more = more != null ? name + " \u00b7 " + more : name;
				}
			}
			TextView line = view.findViewById(R.id.pass_line);
			say(line, more);
			line.setVisibility(more != null ? View.VISIBLE : View.GONE);
			boolean error = problem != null &&
					problem.severity() == ProjectDiagnostic.Severity.ERROR;
			// Setting none again would lay it out again.
			if (problem != null || line.getCompoundDrawablesRelative()[0] != null) {
				line.setCompoundDrawablesRelativeWithIntrinsicBounds(
						problem == null ? 0
								: error ? R.drawable.ic_error_small
								: R.drawable.ic_warning_small, 0, 0, 0);
			}
			// A row kept over builds loses the red once its error is fixed.
			if (error) {
				line.setTextColor(MaterialColors.getColor(line,
						androidx.appcompat.R.attr.colorError));
			} else {
				line.setTextColor(activity.getColorStateList(R.color.pass_line));
			}
			boolean grown = state.grown(row);
			String shown = grown && facts != null
					? PassFactLine.shown(facts, state.paused, words)
					: null;
			TextView factsLine = view.findViewById(R.id.pass_facts);
			say(factsLine, shown);
			factsLine.setVisibility(shown != null ? View.VISIBLE : View.GONE);
			view.findViewById(R.id.pass_actions).setVisibility(grown
					? View.VISIBLE
					: View.GONE);
			Button open = view.findViewById(R.id.pass_open);
			int at = problem != null ? problem.line() : 0;
			say(open, error && at > 0
					? activity.getString(R.string.passes_open_line, at)
					: activity.getString(R.string.passes_open));
			var file = row.file();
			open.setOnClickListener(v -> {
				close();
				files.open(file, error ? at : 0);
			});
			View add = view.findViewById(R.id.pass_add_input);
			add.setVisibility(PassFactLine.hasAddInput(rows.size(), grown,
					changes) ? View.VISIBLE : View.GONE);
			add.setOnClickListener(v -> addInput(file));
			View pass = view.findViewById(R.id.pass_add_pass);
			pass.setVisibility(PassFactLine.hasAddPass(rows.size(),
					row.output(), creates) ? View.VISIBLE : View.GONE);
			pass.setOnClickListener(v -> addPass(file));
			renderSizeChip(view.findViewById(R.id.pass_size), row, size,
					PassFactLine.hasSizeChip(writable, error,
							row.kind() == RunningPasses.Kind.FIRST_FRAME));
			String time = renderTime(view, file,
					row.kind() == RunningPasses.Kind.FIRST_FRAME);
			markTime(view, parts != null ? parts.slots()[r] : FrameParts.NONE);
			boolean fitted = state.fit != null && state.fit.file().equals(file);
			Chip fit = view.findViewById(R.id.pass_fit);
			fit.setVisibility(!error && (fitted ||
					(facts != null && PassFactLine.outside(facts)))
					? View.VISIBLE
					: View.GONE);
			fit.setChecked(fitted);
			fit.setOnClickListener(v -> fit(fitted ? null : facts));
			view.setContentDescription(spoken(r, more, time, shown));
		}
	}

	private void addInput(@NonNull ProjectPath file) {
		close();
		files.addInput(file);
	}

	private void addPass(@NonNull ProjectPath file) {
		close();
		files.addPass(file);
	}

	// The size at the row's end, plain text with an arrow that opens the
	// menu of the sizes; spoken as "Size 1/4" with its pixels. Not offered
	// where the project cannot be changed, on an error or on a first frame.
	private void renderSizeChip(@NonNull TextView view,
			@NonNull RunningPasses.Row row, @Nullable String pixels,
			boolean offered) {
		view.setVisibility(offered ? View.VISIBLE : View.GONE);
		var line = row.sizeLine();
		String name = line.fixed()
				? activity.getString(R.string.passes_size_fixed)
				: activity.getString(R.string.passes_size_chip,
				PassFactLine.scale(line.scale(), line.of()));
		say(view, pixels != null ? pixels : name);
		// With the pass it is of and what it is, a menu button.
		String spoken = pixels != null
				? activity.getString(R.string.passes_size_chip_spoken, name,
				state.facts.get(row.file()).width(),
				state.facts.get(row.file()).height())
				: name;
		view.setContentDescription(row.file().getFileName() + ", " + spoken);
		view.setOnClickListener(v -> chooseSize(view, row));
	}

	// Put the size and the time below the name or beside it, as
	// PassFactLine.sizeBelow says; returns whether that changed anything.
	private static boolean fitSize(@NonNull FittingLinearLayout column) {
		View end = column.findViewById(R.id.pass_end);
		View size = column.findViewById(R.id.pass_size);
		View time = column.findViewById(R.id.pass_time);
		FileNameView name = column.findViewById(R.id.pass_name);
		ViewGroup header = column.findViewById(R.id.pass_header);
		String whole = name.getName();
		boolean sized = size.getVisibility() != View.GONE;
		if (whole == null || !sized && time.getVisibility() == View.GONE) {
			return false;
		}
		boolean below = end.getParent() == column;
		if (!below && end.getTag(R.id.pass_end) == null) {
			end.setTag(R.id.pass_end, end.getLayoutParams());
		}
		var beside = (LinearLayout.LayoutParams) end.getTag(R.id.pass_end);
		float own = end.getMeasuredWidth() + beside.getMarginStart();
		float room = name.getMeasuredWidth() + (below ? 0 : own);
		float needed = name.getPaint().measureText(whole) +
				name.getCompoundPaddingLeft() + name.getCompoundPaddingRight();
		boolean goesBelow = PassFactLine.sizeBelow(needed, room - own, room);
		boolean placed = placeTime(size, time, sized, goesBelow);
		if (goesBelow == below) {
			return placed;
		}
		if (below) {
			column.removeView(end);
			header.addView(end, 1, beside);
		} else {
			header.removeView(end);
			column.addView(end, 1,
					new LinearLayout.LayoutParams(beside.width, beside.height));
		}
		return true;
	}

	// The time ends with the digits of the size, before its arrow, and below
	// the name starts with them; alone it is in the middle of the line.
	private static boolean placeTime(@NonNull View size, @NonNull View time,
			boolean sized, boolean below) {
		var params = (FrameLayout.LayoutParams) time.getLayoutParams();
		int gravity = (below ? Gravity.START : Gravity.END) |
				(sized ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL);
		int margin = sized && !below
				? ((TextView) size).getCompoundPaddingEnd() : 0;
		if (params.gravity == gravity && params.getMarginEnd() == margin) {
			return false;
		}
		// Where the time is wider, the size still ends with those of the
		// other rows.
		var sizeParams = (FrameLayout.LayoutParams) size.getLayoutParams();
		sizeParams.gravity = below ? Gravity.START : Gravity.END;
		size.setLayoutParams(sizeParams);
		params.gravity = gravity;
		params.setMarginEnd(margin);
		time.setLayoutParams(params);
		return true;
	}

	private void typeSize(@NonNull RunningPasses.SizeLine line) {
		NumberDialog.show(activity.getSupportFragmentManager(), SIZE_FIELD,
				R.string.passes_size_title, R.string.number_size_label,
				line.fixed()
						? line.width() + "x" + line.height()
						: PassFactLine.scale(line.scale()),
				InputType.TYPE_CLASS_TEXT |
						InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
				new ShareRules.PassSize(line.file().toString(), state.quality,
						view.maxTextureSize(), line.of()));
	}

	// Write the size, or go to the line where that cannot be done.
	private void resize(@NonNull ProjectPath file, @NonNull String property) {
		files.resize(file, property, () -> {
			for (var row : state.passes.rows()) {
				if (row.sizeLine().file().equals(file)) {
					openSizeLine(row.sizeLine());
					return;
				}
			}
		});
	}

	// Go to the line that sets the size of a pass, or where one would
	// go when it has none. The completion of the directive lines offers
	// the scales 1, 0.5, 0.25 and 0.125 in that line's value.
	private void openSizeLine(@NonNull RunningPasses.SizeLine line) {
		close();
		files.open(line.file(), line.line());
	}

	// The sizes of a pass in a menu at its chip, each with the pixels it
	// makes: its own first when it is none of them. A choice writes the
	// line and the sheet stays, also a number or pixels typed after
	// Other….
	private void chooseSize(@NonNull View anchor,
			@NonNull RunningPasses.Row row) {
		var line = row.sizeLine();
		var render = renderSize();
		var menu = new PopupMenu(activity, anchor);
		var items = menu.getMenu();
		var scales = new ArrayList<Double>();
		if (line.fixed()) {
			scales.add(null);
		} else if (!PassFactLine.offers(line.scale())) {
			scales.add(line.scale());
		}
		for (double offered : PassFactLine.SCALES) {
			scales.add(offered);
		}
		int current = 0;
		for (int i = 0; i < scales.size(); ++i) {
			Double scale = scales.get(i);
			boolean is = scale == null || !line.fixed() &&
					scale == line.scale();
			current = is ? i : current;
			var size = scale == null
					? new RenderPlan.Size(line.width(), line.height())
					: RenderPlan.Target.share(scale, line.of()).size(render);
			items.add(1, i, i, scale == null
					? activity.getString(R.string.passes_size,
					size.width(), size.height())
					: activity.getString(R.string.passes_size_choice,
					PassFactLine.scale(scale, line.of()), size.width(),
					size.height()))
					.setChecked(is);
		}
		items.setGroupCheckable(1, true, true);
		items.add(Menu.NONE, scales.size(), scales.size(),
				R.string.number_other);
		int was = current;
		menu.setOnMenuItemClickListener(item -> {
			int chosen = item.getItemId();
			if (chosen == scales.size()) {
				typeSize(line);
			} else if (chosen != was) {
				resize(row.file(),
						PassLine.scaleProperty(scales.get(chosen)));
			}
			return true;
		});
		menu.show();
	}

	// A row as it is read out: its file, what it says, what it reads,
	// what reads it, and whether it is shown; facts are read when the
	// row is, never as they change.
	@NonNull
	private String spoken(int r, @Nullable String second,
			@Nullable String time, @Nullable String shown) {
		var rows = state.passes.rows();
		var row = rows.get(r);
		var text = new StringBuilder(row.file().getFileName());
		for (String part : new String[]{second, time, shown}) {
			if (part != null) {
				text.append(", ").append(part);
			}
		}
		var reads = new ArrayList<String>();
		for (var read : row.reads()) {
			String name = rows.get(read.row()).file().getFileName();
			reads.add(read.row() == r
					? activity.getString(R.string.passes_a11y_itself)
					: switch (read.kind()) {
						case THIS_FRAME -> name;
						case LAST_FRAME -> activity.getString(
								R.string.passes_a11y_last, name);
						case FIRST_FRAME -> activity.getString(
								R.string.passes_a11y_first, name);
					});
		}
		if (!reads.isEmpty()) {
			text.append(", ").append(activity.getString(
					R.string.passes_a11y_reads, TextUtils.join(", ", reads)));
		}
		var readers = new ArrayList<String>();
		for (int o = 0; o < rows.size(); ++o) {
			for (var read : rows.get(o).reads()) {
				String name = rows.get(o).file().getFileName();
				if (o != r && read.row() == r && !readers.contains(name)) {
					readers.add(name);
				}
			}
		}
		if (!readers.isEmpty()) {
			text.append(", ").append(activity.getString(
					R.string.passes_a11y_read_by, TextUtils.join(", ", readers)));
		}
		if (row.file().equals(state.shown)) {
			text.append(", ").append(activity.getString(
					R.string.passes_a11y_shown));
		}
		return text.toString();
	}

	// The facts as they are now: the engine may fill its own again.
	@NonNull
	private static PassFacts copy(@NonNull PassFacts f) {
		return new PassFacts(f.file(), f.drawn(), f.problems(), f.width(),
				f.height(), f.format(), f.sample(), clone(f.same()),
				clone(f.low()), clone(f.high()), f.nonFinite(), f.unchanged());
	}

	@Nullable
	private static float[] clone(@Nullable float[] values) {
		return values != null ? values.clone() : null;
	}

	@NonNull
	private static PassFactLine.Words words(@NonNull Context context) {
		return new PassFactLine.Words() {
			@Override
			public String error(int line) {
				return line > 0
						? context.getString(R.string.passes_error_line, line)
						: context.getString(R.string.passes_error);
			}

			@Override
			public String warning(int line) {
				return line > 0
						? context.getString(R.string.passes_warning_line, line)
						: context.getString(R.string.passes_warning);
			}

			@Override
			public String everyPixel(String values) {
				return context.getString(R.string.passes_every_pixel, values);
			}

			@Override
			public String values(String low, String high) {
				return context.getString(R.string.passes_values, low, high);
			}

			@Override
			public String nonFinite() {
				return context.getString(R.string.passes_non_finite);
			}

			@Override
			public String size(int width, int height) {
				return context.getString(R.string.passes_size, width, height);
			}

			@Override
			public String unchanged(long seconds) {
				return context.getString(R.string.passes_unchanged, seconds);
			}

			@Override
			public String runs(int steps) {
				return context.getResources().getQuantityString(
						R.plurals.passes_runs, steps, steps);
			}

			@Override
			public String points(int count) {
				return counted(R.plurals.passes_points, count);
			}

			@Override
			public String lines(int count) {
				return counted(R.plurals.passes_lines, count);
			}

			@Override
			public String triangles(int count) {
				return counted(R.plurals.passes_triangles, count);
			}

			@Override
			public String copies(String drawn, int copies) {
				return context.getString(R.string.passes_copies, drawn,
						java.text.NumberFormat.getIntegerInstance().format(
								copies));
			}

			@Override
			public String pointSize(String drawn, int size) {
				return context.getString(R.string.passes_point_size, drawn,
						size);
			}

			private String counted(int plural, int count) {
				return context.getResources().getQuantityString(plural,
						count, java.text.NumberFormat.getIntegerInstance()
								.format(count));
			}
		};
	}

	// The pass shown, named by its chip or, without room there, by the
	// line under the toolbar.
	private void placeShown() {
		String name = state.shown == null ? "" : state.shown.getFileName();
		ui.setShown(name, lined);
		ui.setChipSlot(!state.available
				? null
				: state.shown == null || lined ? qualityChip : shownChip,
				qualityChip, shownChip);
		if (lined) {
			String text = activity.getString(R.string.passes_showing,
					state.fit == null
							? name
							: activity.getString(R.string.passes_name_fit,
									name));
			FileNameView line = shownLine.findViewById(R.id.shown_line_text);
			if (!text.equals(line.getName())) {
				line.setName(text);
				// Told when it comes, and when it names another.
				ViewCompat.setAccessibilityPaneTitle(shownLine, text);
			}
		}
		shownLine.setVisibility(lined ? View.VISIBLE : View.GONE);
	}

	// The button goes below the words where both do not fit one line.
	private static boolean fitShownLine(@NonNull FittingLinearLayout line) {
		FileNameView text = line.findViewById(R.id.shown_line_text);
		String whole = text.getName();
		if (whole == null) {
			return false;
		}
		View button = line.findViewById(R.id.shown_line_output);
		var params = (LinearLayout.LayoutParams) text.getLayoutParams();
		float needs = text.getPaint().measureText(whole) +
				text.getCompoundPaddingLeft() +
				text.getCompoundPaddingRight() + 1 + params.leftMargin +
				params.rightMargin;
		var end = (LinearLayout.LayoutParams) button.getLayoutParams();
		boolean below = needs > line.getMeasuredWidth() -
				line.getPaddingLeft() - line.getPaddingRight() -
				button.getMeasuredWidth() - end.leftMargin - end.rightMargin;
		if (below == (line.getOrientation() == LinearLayout.VERTICAL)) {
			return false;
		}
		line.setOrientation(below
				? LinearLayout.VERTICAL
				: LinearLayout.HORIZONTAL);
		params.width = below ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
		params.weight = below ? 0 : 1;
		return true;
	}

	// The name of the pass shown, cut in the middle at 120 dp; a pause
	// mark before it while paused.
	private void renderShownChip() {
		String name = state.shown.getFileName();
		var paint = shownChip.getPaint();
		float most = nameRoom;
		String cut = NameCut.cut(name, t -> paint.measureText(t) <= most);
		shownChip.setText(state.fit != null
				? activity.getString(R.string.passes_name_fit, cut)
				: cut);
		shownCut = cut;
		shownChip.setContentDescription(activity.getString(
				R.string.passes_showing, name));
	}

	// Where the toolbar is crowded, things give way in this order: the
	// second line at its end; then the pass's name in the chip, in its
	// middle, down to three characters and its ending; then the chip, to
	// the line under the toolbar; only then the title, at its end. Room is
	// kept for a rate of three digits before the second line gives way;
	// what stands there longer, as "on change", a long name may cut into.
	// Whether the chip goes does not hang from what changes as one types:
	// not the rate shown, a notice or the unsaved mark. The mark does
	// count for how much of the name the chip shows.
	private void fitShownChip() {
		if (state.shown == null) {
			return;
		}
		String name = state.shown.getFileName();
		int most = ui.passChipRoom(name);
		if (most <= 0) {
			return;
		}
		float dp = activity.getResources().getDisplayMetrics().density;
		var paint = shownChip.getPaint();
		// Measured also while the line stands in its place.
		int any = View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED);
		shownChip.measure(any, any);
		// Everything of the chip but the name: padding, sign, ✕.
		float chrome = shownChip.getMeasuredWidth() -
				paint.measureText(shownCut);
		String whole = title.getName();
		float titleNeeds = whole == null ? 0 : title.getPaint()
				.measureText(whole) + title.getCompoundPaddingLeft() +
				title.getCompoundPaddingRight() + 1;
		float rateNeeds = subtitle.getPaint().measureText(
				"000 fps \u00b7 ") + 1;
		float room = most - Math.max(titleNeeds, rateNeeds) - chrome - 4 * dp;
		String least = NameCut.least(name);
		// Only the title's start kept, not even the least of the name fits.
		boolean without = most - Math.max(ui.titleLeast(), rateNeeds) -
				chrome - 4 * dp < paint.measureText(least);
		room = Math.max(paint.measureText(least), Math.min(120 * dp, room));
		if (without != lined) {
			lined = without;
			shownChip.post(this::placeShown);
		}
		if (Math.abs(room - nameRoom) > 1) {
			nameRoom = room;
			shownChip.post(() -> {
				if (state.shown != null) {
					renderShownChip();
				}
			});
		}
	}

	// The picture's pixels as the screen shows them, without alpha; a copy,
	// as the engine fills its pixels again for the next round.
	@NonNull
	private static int[] opaque(@NonNull PassPicture picture) {
		int[] argb = Arrays.copyOf(picture.argb(),
				picture.width() * picture.height());
		for (int i = 0; i < argb.length; ++i) {
			argb[i] |= 0xff000000;
		}
		return argb;
	}

	// Whether the system plays animations.
	private static boolean animates(@NonNull Context context) {
		return Settings.Global.getFloat(context.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
	}
}
