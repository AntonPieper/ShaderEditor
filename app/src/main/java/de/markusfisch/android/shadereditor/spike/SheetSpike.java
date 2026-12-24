package de.markusfisch.android.shadereditor.spike;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ShaderViewManager;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * SPIKE, thrown away: the open shader's bar is a bottom sheet. Driven by
 * {@code am broadcast -a sheet.spike}, see onCommand().
 */
@SuppressLint("SetTextI18n")
public final class SheetSpike {
	// What the large picture is.
	enum Picture {
		// The bar's small still, stretched: nothing is captured or copied.
		NONE,
		// A still while it moves, a hole to the running surface once open.
		STILL,
		// A hole all the way; the small still fades in near the bar.
		HOLE,
		// Each frame of the engine copied into a TextureView.
		MIRROR,
		// A bitmap of 576 pixels' width, there before the finger comes,
		// grows; the running surface shows through once the sheet stands,
		// in 100 ms.
		KEPT,
		// The same, over the last fifth of the way.
		KEPTWAY
	}

	// What the shader does while the sheet moves.
	enum Pace {
		FULL, HALF, PAUSE
	}

	private static final int BAR_DP = 64;
	private static final int SMALL_DP = 50;
	private static Picture picture = Picture.STILL;
	private static Pace pace = Pace.PAUSE;
	// The still is 1/shrink of the picture's size.
	private static int shrink = 1;
	// Wait for "go" at the change from still to live, for screenshots.
	private static boolean step;

	private final AppCompatActivity activity;
	private final ShaderViewManager shaders;
	private final EditorFragment editor;
	private final Runnable showCode;
	private final ShaderView surface;
	private final ViewGroup mainLayout;
	private final CoordinatorLayout parent;
	private final FrameLayout sheet;
	private final View scrim;
	private final View spacer;
	private final View hole;
	private final ImageView still;
	private final TextureView mirrorView;
	private final TextView name;
	private final LinearLayout buttons;
	private final NestedScrollView rest;
	private final BottomSheetBehavior<View> behavior =
			new BottomSheetBehavior<>();
	private final float dp;
	private final Mirror mirror = new Mirror();
	private final FrameLog frames;
	private final Handler watcher;

	// Places in the sheet, in pixels: left, top, width, height.
	private final int[] big = new int[4];
	private int smallX;
	private int smallY;
	private float smallScale = 1f;
	private int top;
	private int bottom;
	private float p;
	private boolean moving;
	private long began;
	// The state the sheet rests in, or rested in last.
	private boolean open;
	private int layouts;
	private Runnable go;
	// GL thread: runs once this many more frames were drawn.
	private int glFramesLeft;
	private Runnable afterGlFrames;
	private volatile SurfaceTexture mirrorTo;

	private final OnBackPressedCallback back =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					set(false);
				}
			};

	public SheetSpike(AppCompatActivity activity, ShaderViewManager shaders,
			UIManager ui, EditorFragment editor, Consumer<String> opener,
			Runnable showCode) {
		this.showCode = showCode;
		this.activity = activity;
		this.shaders = shaders;
		this.editor = editor;
		surface = activity.findViewById(R.id.preview);
		mainLayout = activity.findViewById(R.id.main_layout);
		parent = activity.findViewById(R.id.main_coordinator);
		dp = activity.getResources().getDisplayMetrics().density;

		// The bar's room, given once.
		spacer = new View(activity);
		mainLayout.addView(spacer, new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, px(BAR_DP)));

		scrim = new View(activity);
		scrim.setBackgroundColor(Color.BLACK);
		scrim.setVisibility(View.INVISIBLE);
		parent.addView(scrim, new CoordinatorLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));

		sheet = new FrameLayout(activity);
		sheet.setId(View.generateViewId());
		sheet.setClickable(true);
		var ground = new GradientDrawable();
		ground.setColor(MaterialColors.getColor(sheet,
				com.google.android.material.R.attr.colorSurfaceContainer));
		float r = 20 * dp;
		ground.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
		sheet.setBackground(ground);
		// Above a Snackbar (6 dp), which lay on the bar and took the pull:
		// for the drag, ViewDragHelper goes by the order of the children.
		sheet.setElevation(8 * dp);
		parent.setOnHierarchyChangeListener(
				new ViewGroup.OnHierarchyChangeListener() {
			@Override
			public void onChildViewAdded(View in, View child) {
				if (child != sheet && sheet.getParent() == parent) {
					sheet.bringToFront();
				}
			}

			@Override
			public void onChildViewRemoved(View in, View child) {
			}
		});

		var clear = new Paint();
		clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
		hole = new View(activity) {
			@Override
			protected void onDraw(@NonNull Canvas canvas) {
				canvas.drawRoundRect(0, 0, getWidth(), getHeight(),
						r, r, clear);
			}
		};
		still = new ImageView(activity);
		still.setScaleType(ImageView.ScaleType.FIT_XY);
		still.setBackgroundColor(Color.DKGRAY);
		mirrorView = new TextureView(activity);
		mirrorView.setOpaque(true);
		mirrorView.setSurfaceTextureListener(new MirrorSurface());
		// Scaled with the picture, so it is small where that is small.
		for (View view : new View[]{hole, still, mirrorView}) {
			view.setPivotX(0);
			view.setPivotY(0);
			if (view != hole) {
				view.setClipToOutline(true);
				view.setOutlineProvider(new ViewOutlineProvider() {
					@Override
					public void getOutline(View of, Outline outline) {
						outline.setRoundRect(0, 0, of.getWidth(),
								of.getHeight(), r);
					}
				});
			}
			sheet.addView(view);
		}
		hole.setVisibility(View.INVISIBLE);
		mirrorView.setVisibility(View.INVISIBLE);

		name = new TextView(activity);
		name.setTextSize(16);
		name.setSingleLine(true);
		// As it changes, not as a pull begins: that would lay out in it.
		TextView title = activity.findViewById(R.id.toolbar_title);
		name.setText(title.getText());
		title.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			@Override
			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			@Override
			public void afterTextChanged(android.text.Editable text) {
				name.setText(text.toString());
			}
		});
		name.setPivotX(0);
		name.setPivotY(0);
		sheet.addView(name, new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));

		buttons = new LinearLayout(activity);
		buttons.setGravity(Gravity.CENTER_VERTICAL);
		var list = new Button(activity);
		list.setText("Shaders");
		DrawerLayout drawer = activity.findViewById(R.id.drawer_layout);
		list.setOnClickListener(v -> drawer.openDrawer(GravityCompat.START));
		buttons.addView(list);
		var full = new ImageButton(activity);
		full.setImageResource(R.drawable.ic_fullscreen);
		full.setBackground(null);
		full.setContentDescription("Full screen");
		full.setOnClickListener(v -> ui.fullScreen().start());
		buttons.addView(full, new LinearLayout.LayoutParams(px(48), px(48)));
		sheet.addView(buttons, new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT, px(BAR_DP),
				Gravity.TOP | Gravity.END));

		rest = new NestedScrollView(activity);
		var lines = new LinearLayout(activity);
		lines.setOrientation(LinearLayout.VERTICAL);
		var tiles = new LinearLayout(activity);
		for (int i = 0; i < 4; ++i) {
			var tile = new View(activity);
			var look = new GradientDrawable(
					GradientDrawable.Orientation.TL_BR, new int[]{
					Color.HSVToColor(new float[]{i * 70, .6f, .8f}),
					Color.HSVToColor(new float[]{i * 70 + 50, .7f, .3f})});
			look.setCornerRadius(12 * dp);
			tile.setBackground(look);
			var at = new LinearLayout.LayoutParams(0, px(100), 1);
			at.setMargins(px(4), px(8), px(4), px(8));
			tiles.addView(tile, at);
		}
		lines.addView(tiles);
		for (int i = 1; i <= 24; ++i) {
			var line = new TextView(activity);
			line.setText("Shader number " + i + "\nchanged on day " + i);
			line.setTextSize(14);
			line.setPadding(px(16), px(8), px(16), px(8));
			lines.addView(line);
		}
		rest.addView(lines);
		rest.setAlpha(0f);
		sheet.addView(rest);

		behavior.setGestureInsetBottomIgnored(true);
		behavior.setHideable(false);
		behavior.setPeekHeight(px(BAR_DP));
		var params = new CoordinatorLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT);
		params.setBehavior(behavior);
		parent.addView(sheet, params);

		sheet.setOnClickListener(v -> {
			if (!open && !moving) {
				set(true);
			}
		});
		sheet.addOnLayoutChangeListener((v, l, t, right, b, ol, ot, or, ob) -> {
			if (right - l != or - ol || b - t != ob - ot) {
				sheet.post(this::measurePlaces);
			}
		});
		parent.getViewTreeObserver().addOnGlobalLayoutListener(
				() -> ++layouts);
		ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
			var bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			boolean typing = insets.isVisible(WindowInsetsCompat.Type.ime());
			top = bars.top;
			bottom = bars.bottom;
			behavior.setPeekHeight(px(BAR_DP) + bottom);
			sheet.setVisibility(typing && !open ? View.GONE : View.VISIBLE);
			spacer.setVisibility(sheet.getVisibility());
			sheet.post(this::measurePlaces);
			return insets;
		});
		behavior.addBottomSheetCallback(
				new BottomSheetBehavior.BottomSheetCallback() {
			@Override
			public void onStateChanged(@NonNull View view, int state) {
				if (state == BottomSheetBehavior.STATE_DRAGGING ||
						state == BottomSheetBehavior.STATE_SETTLING) {
					begin();
				} else if (state == BottomSheetBehavior.STATE_EXPANDED ||
						state == BottomSheetBehavior.STATE_COLLAPSED) {
					rested(state == BottomSheetBehavior.STATE_EXPANDED);
				}
			}

			@Override
			public void onSlide(@NonNull View view, float offset) {
				place(Math.max(0, offset));
			}
		});
		activity.getOnBackPressedDispatcher().addCallback(activity, back);

		var thread = new HandlerThread("SheetSpike");
		thread.start();
		watcher = new Handler(thread.getLooper());
		frames = new FrameLog(activity, watcher);
		surface.afterFrame = this::afterFrame;

		var commands = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				onCommand(intent, opener);
			}
		};
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			// Not in the background: the finger must find the app.
			@Override
			public void onResume(@NonNull LifecycleOwner owner) {
				ContextCompat.registerReceiver(activity, commands,
						new IntentFilter("sheet.spike"),
						ContextCompat.RECEIVER_EXPORTED);
				if (!open) {
					capture(less(), null);
				}
			}

			@Override
			public void onPause(@NonNull LifecycleOwner owner) {
				activity.unregisterReceiver(commands);
			}

			@Override
			public void onDestroy(@NonNull LifecycleOwner owner) {
				surface.afterFrame = null;
				thread.quitSafely();
			}
		});
	}

	// Which command the lines answer.
	private static String id = "0";
	private static String opened = "";

	static void log(String line) {
		Log.i("SPIKE", id + " " + line);
	}

	// picture, pace, shrink, step: as above. open: a file of the library.
	// run: rounds of the five gestures, written as label. show: open, shut.
	// go: on from step.
	private void onCommand(Intent intent, Consumer<String> opener) {
		if (intent.hasExtra("id")) {
			id = intent.getStringExtra("id");
		}
		String word = intent.getStringExtra("picture");
		if (word != null) {
			picture = Picture.valueOf(word.toUpperCase(java.util.Locale.ROOT));
		}
		word = intent.getStringExtra("pace");
		if (word != null) {
			pace = Pace.valueOf(word.toUpperCase(java.util.Locale.ROOT));
		}
		shrink = intent.getIntExtra("shrink", shrink);
		step = intent.getBooleanExtra("step", false);
		word = intent.getStringExtra("open");
		if (word != null) {
			int before = shaders.given();
			boolean same = word.equals(opened);
			opened = word;
			opener.accept(word);
			drawn(before, same);
		}
		word = intent.getStringExtra("show");
		if (word != null) {
			set("open".equals(word));
		}
		if (intent.getBooleanExtra("go", false) && go != null) {
			Runnable next = go;
			go = null;
			next.run();
		}
		int rounds = intent.getIntExtra("run", 0);
		if (rounds > 0) {
			String label = intent.getStringExtra("label");
			new Finger(activity, this, frames).run(rounds,
					label != null ? label : picture + "-" + pace);
		}
		log("ok " + picture + " " + pace + " shrink " + shrink +
				" animations " + (android.os.Build.VERSION.SDK_INT < 26 ||
				ValueAnimator.areAnimatorsEnabled()));
	}

	// Once what was opened draws, and has for a while.
	private void drawn(int before, boolean same) {
		if (shaders.hasShaderSettled() && (same || shaders.given() != before)) {
			// A shader in a folder opens as its picture alone.
			showCode.run();
			afterGl(30, () -> capture(less(), () -> log("opened, code " +
					(editor.isCodeShown() ? "shown" : "HIDDEN"))));
		} else {
			afterFrames(1, () -> drawn(before, same));
		}
	}

	boolean rests() {
		return !moving;
	}

	boolean isOpen() {
		return open;
	}

	int layouts() {
		return layouts;
	}

	int barY() {
		return parent.getHeight() - bottom - px(BAR_DP) / 2;
	}

	private void set(boolean open) {
		behavior.setState(open
				? BottomSheetBehavior.STATE_EXPANDED
				: BottomSheetBehavior.STATE_COLLAPSED);
	}

	private int px(int dps) {
		return Math.round(dps * dp);
	}

	// The one layout: every size is the final one, the pull only moves and
	// scales.
	private void measurePlaces() {
		int width = sheet.getWidth();
		int height = sheet.getHeight();
		if (width == 0 || height == 0) {
			return;
		}
		boolean wide = width > height;
		int h = wide
				? height - top - bottom - px(16)
				: Math.min(width * 5 / 4, height * 55 / 100);
		int w = wide ? Math.min(h * 5 / 4, width * 45 / 100) : width;
		big[0] = 0;
		big[1] = top;
		big[2] = w;
		big[3] = h;
		smallScale = px(SMALL_DP) / (float) h;
		smallX = px(12);
		smallY = px(BAR_DP - SMALL_DP) / 2;
		for (View view : new View[]{hole, still, mirrorView}) {
			var at = (FrameLayout.LayoutParams) view.getLayoutParams();
			at.width = w;
			at.height = h;
			view.setLayoutParams(at);
		}
		var at = (FrameLayout.LayoutParams) rest.getLayoutParams();
		at.leftMargin = wide ? w : 0;
		at.topMargin = (wide ? top : top + h) + px(64);
		rest.setLayoutParams(at);
		place(p);
	}

	// Translation, scale and alpha only.
	private void place(float at) {
		p = at;
		boolean wide = sheet.getWidth() > sheet.getHeight();
		float scale = mix(smallScale, 1, p);
		float x = mix(smallX, big[0], p);
		float y = mix(smallY, big[1], p);
		for (View view : new View[]{hole, still, mirrorView}) {
			view.setTranslationX(x);
			view.setTranslationY(y);
			view.setScaleX(scale);
			view.setScaleY(scale);
		}
		float early = Math.min(1, p / .25f);
		float size = mix(1, 28 / 16f, p);
		float under = y + big[3] * scale + px(12);
		name.setScaleX(size);
		name.setScaleY(size);
		name.setTranslationX(mix(smallX + big[2] * smallScale + px(12),
				wide ? big[2] + px(16) : px(16), wide ? p : early));
		name.setTranslationY(mix((px(BAR_DP) - name.getHeight()) / 2f,
				wide ? big[1] + px(12) : under, wide ? p : early));
		fade(buttons, 1 - p / .2f);
		// Never invisible: only with a visible list in it does Material take
		// a flick whose first move is already above the bar.
		rest.setAlpha(Math.min(1, Math.max(0, (p - .4f) / .6f)));
		rest.setTranslationY((1 - p) * px(48));
		scrim.setVisibility(p > 0 ? View.VISIBLE : View.INVISIBLE);
		scrim.setAlpha(.7f * p);
		if (picture == Picture.KEPTWAY) {
			still.setAlpha(Math.min(1, (1 - p) / .2f));
		}
		if (picture == Picture.HOLE || picture == Picture.MIRROR ||
				picture == Picture.KEPTWAY) {
			// Bright as the sheet opens, dim behind the code when shut.
			shaders.limitPicture(Math.round(mix(ceiling(),
					PictureLimit.NONE, Math.min(1, p * 2))), false);
		}
		if (picture == Picture.HOLE) {
			still.setAlpha(Math.max(0, 1 - p / .25f));
		}
	}

	private static void fade(View view, float alpha) {
		alpha = Math.min(1, Math.max(0, alpha));
		view.setAlpha(alpha);
		view.setVisibility(alpha > 0 ? View.VISIBLE : View.INVISIBLE);
	}

	private static boolean kept() {
		return picture == Picture.KEPT || picture == Picture.KEPTWAY;
	}

	private int less() {
		return kept() ? 0 : 6;
	}

	private static float mix(float from, float to, float t) {
		return from + (to - from) * t;
	}

	private int ceiling() {
		return editor.isCodeShown()
				? ShaderEditorApp.preferences.getPictureCeiling()
				: PictureLimit.NONE;
	}

	private void begin() {
		if (moving) {
			return;
		}
		moving = true;
		// A change to live that still waits is of the pull before.
		afterGl(0, null);
		go = null;
		began = System.nanoTime();
		switch (pace) {
			case PAUSE -> shaders.setPaused(true);
			case HALF -> surface.setFrameRateLimit(30);
			default -> {
			}
		}
		switch (picture) {
			case STILL -> capture(shrink, () -> {
				if (moving) {
					hole.setVisibility(View.INVISIBLE);
					if (open) {
						// Not before the still covers the surface.
						afterFrames(2, () -> shaders.limitPicture(
								ceiling(), false));
					}
				}
			});
			case HOLE -> {
				hole.setVisibility(View.VISIBLE);
				still.setVisibility(View.VISIBLE);
			}
			case KEPT -> {
				hole.setVisibility(open ? View.VISIBLE : View.INVISIBLE);
				if (open) {
					still.setVisibility(View.VISIBLE);
					still.animate().alpha(1).setDuration(100)
							.withEndAction(() -> {
						if (moving) {
							hole.setVisibility(View.INVISIBLE);
							shaders.limitPicture(ceiling(), false);
						}
					});
				} else {
					still.animate().cancel();
					still.setAlpha(1f);
				}
			}
			case KEPTWAY -> {
				hole.setVisibility(View.VISIBLE);
				still.setVisibility(View.VISIBLE);
			}
			case MIRROR -> mirrorView.setVisibility(View.VISIBLE);
			default -> {
			}
		}
	}

	private void rested(boolean opened) {
		log("rested " + (opened ? "open" : "shut") + " after " +
				(System.nanoTime() - began) / 1000000L + " ms");
		moving = false;
		open = opened;
		back.setEnabled(opened);
		mainLayout.setImportantForAccessibility(opened
				? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
				: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
		place(opened ? 1 : 0);
		if (!opened) {
			hole.setVisibility(View.INVISIBLE);
			mirrorView.setVisibility(View.INVISIBLE);
			still.setVisibility(View.VISIBLE);
			still.setAlpha(1f);
			still.animate().cancel();
			shaders.limitPicture(ceiling(), false);
			run();
			if (kept()) {
				// For the next pull, as the app keeps it anyway.
				capture(0, null);
			}
			return;
		}
		if (picture == Picture.KEPT) {
			run();
			// Bright under the bitmap, which lies over all of it.
			shaders.limitPicture(PictureLimit.NONE, false);
			afterGl(3, () -> {
				hole.setVisibility(View.VISIBLE);
				still.animate().alpha(0).setDuration(100);
			});
			return;
		}
		if (picture != Picture.STILL) {
			run();
			return;
		}
		// The still lies over the surface. That becomes bright under it, and
		// once such a frame is on the screen for sure the still goes.
		shaders.limitPicture(PictureLimit.NONE, false);
		afterGl(3, () -> stepped("still", () -> {
			hole.setVisibility(View.VISIBLE);
			still.setVisibility(View.INVISIBLE);
			stepped("live", this::run);
		}));
	}

	private void stepped(String what, Runnable next) {
		if (step) {
			go = next;
			afterFrames(3, () -> log("at " + what));
		} else {
			next.run();
		}
	}

	// As it ran before the pull.
	private void run() {
		shaders.setPaused(false);
		surface.setFrameRateLimit(shaders.getFrameRateLimit());
	}

	// The part of the surface that lies under the open picture.
	private void capture(int less, Runnable then) {
		int width = surface.getWidth();
		int height = surface.getHeight();
		if (width == 0 || height == 0 || big[2] == 0) {
			sheet.postDelayed(() -> capture(less, then), 100);
			return;
		}
		float[] cut = {big[0] / (float) width,
				(height - big[1] - big[3]) / (float) height,
				big[2] / (float) width, big[3] / (float) height};
		long asked = System.nanoTime();
		int wide = less == 0 ? 576 : big[2] / less;
		int high = wide * big[3] / big[2];
		surface.getEngine().requestStill(wide, high, cut,
				bitmap -> sheet.post(() -> {
					frames.still(System.nanoTime() - asked);
					if (bitmap != null) {
						show(bitmap);
					}
					if (then != null) {
						then.run();
					}
				}));
	}

	private void show(Bitmap bitmap) {
		still.setImageBitmap(bitmap);
		if (picture != Picture.MIRROR || !open) {
			still.setVisibility(View.VISIBLE);
		}
	}

	private static void afterFrames(int count, Runnable then) {
		Choreographer.getInstance().postFrameCallback(now -> {
			if (count > 1) {
				afterFrames(count - 1, then);
			} else {
				then.run();
			}
		});
	}

	private void afterGl(int count, Runnable then) {
		synchronized (mirror) {
			glFramesLeft = count;
			afterGlFrames = then;
		}
		surface.requestRender();
	}

	// GL thread, before the frame is swapped.
	private void afterFrame() {
		frames.gl(System.nanoTime());
		SurfaceTexture to = mirrorTo;
		if (to != null && mirrorView.getVisibility() == View.VISIBLE) {
			mirror.copy(to, surface.getHeight(), big[0], big[1], big[2],
					big[3]);
		}
		synchronized (mirror) {
			if (afterGlFrames == null) {
				return;
			}
			if (--glFramesLeft > 0) {
				// Also while it is paused.
				surface.requestRender();
				return;
			}
			sheet.post(afterGlFrames);
			afterGlFrames = null;
		}
	}

	private final class MirrorSurface
			implements TextureView.SurfaceTextureListener {
		@Override
		public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture,
				int width, int height) {
			texture.setDefaultBufferSize(width, height);
			mirrorTo = texture;
			surface.requestRender();
		}

		@Override
		public void onSurfaceTextureSizeChanged(
				@NonNull SurfaceTexture texture, int width, int height) {
			texture.setDefaultBufferSize(width, height);
		}

		@Override
		public boolean onSurfaceTextureDestroyed(
				@NonNull SurfaceTexture texture) {
			mirrorTo = null;
			// Let go on the GL thread, which may be drawing into it.
			surface.queueEvent(texture::release);
			return false;
		}

		@Override
		public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {
		}
	}
}
