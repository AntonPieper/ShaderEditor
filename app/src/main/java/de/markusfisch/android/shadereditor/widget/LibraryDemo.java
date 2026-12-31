package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.PublishedLibrary;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/**
 * What a library does, before it is added: its demo runs, read only and
 * nowhere in the library of the person, and stops with the sheet. Its
 * picture stands until the first frame, and stays where the demo cannot run
 * here, is too slow, or asks for the camera, the microphone or the
 * notifications: nobody is asked for anything.
 */
@SuppressLint("ViewConstructor")
public final class LibraryDemo extends FrameLayout
		implements DefaultLifecycleObserver {
	// The folder of the app's assets with the demos of its libraries, one
	// folder each: a project, whose lib/ is the library itself. They lie
	// beside the libraries so that none of it is copied with one.
	@VisibleForTesting
	static final String DEMOS = "library-demos";
	private static final String MAIN = ProjectManifest.MAIN.toString();
	// Frames a second: enough to see, and the sheet stays smooth.
	private static final int LIMIT = 30;
	private static final long TOO_SLOW_MILLIS = 2000;
	private static final Pattern ASKS = Pattern.compile(
			"\\b(cameraBack|cameraFront|micAmplitude|" +
			"notificationCount|lastNotificationTime|notificationEvents|" +
			"notificationEventCount)\\b");
	private static final ExecutorService PREPARER =
			Executors.newSingleThreadExecutor();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final ProjectFiles files;
	private final ProjectPath entry;
	private final ImageView picture;
	@Nullable
	private ShaderView shader;
	@Nullable
	private TextView live;
	private boolean started;
	// Runs once it was too slow for as long as TOO_SLOW_MILLIS.
	private final Runnable tooSlow = this::stop;
	private boolean slow;

	private LibraryDemo(@NonNull Activity activity, @NonNull String name,
			@Nullable Bitmap bitmap, @NonNull ProjectFiles files,
			@NonNull ProjectPath entry) {
		super(activity);
		this.files = files;
		this.entry = entry;
		picture = new ImageView(activity);
		// The short side of either is the height, as it is where the demo
		// runs: what it shows stays in its place when it starts.
		picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
		picture.setImageBitmap(bitmap);
		picture.setContentDescription(
				activity.getString(R.string.library_demo, name));
		addView(picture, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.MATCH_PARENT));
	}

	/** The demo of a library the app brings, or null where it has none. */
	@Nullable
	public static LibraryDemo bundled(@NonNull Activity activity,
			@NonNull String name) {
		AssetManager assets = activity.getAssets();
		ProjectFiles files = bundledFiles(assets, name);
		if (!files.exists(ProjectPath.of(MAIN))) {
			return null;
		}
		return new LibraryDemo(activity, name, picture(assets, name), files,
				ProjectPath.of(MAIN));
	}

	/** The demo of a published library, or null where it has none. */
	@Nullable
	public static LibraryDemo published(@NonNull Activity activity,
			@NonNull PublishedLibrary published) {
		if (!published.library().demo() || published.source() == null) {
			return null;
		}
		String name = published.source().name();
		byte[] bytes = published.picture();
		return new LibraryDemo(activity, name, bytes == null ? null
				: BitmapFactory.decodeByteArray(bytes, 0, bytes.length),
				published.source().files(),
				ProjectPath.of(name + "/" + MAIN));
	}

	/** The picture of the demo of a bundled library, or null. */
	@Nullable
	public static Bitmap picture(@NonNull AssetManager assets,
			@NonNull String name) {
		try (InputStream in = assets.open(DEMOS + "/" + name +
				"/picture.webp")) {
			return BitmapFactory.decodeStream(in);
		} catch (IOException e) {
			return null;
		}
	}

	// The folder of the demo, with the library in its lib/; where it has
	// none here, the library's own folder and its main.frag.
	@VisibleForTesting
	@NonNull
	static ProjectFiles bundledFiles(@NonNull AssetManager assets,
			@NonNull String name) {
		ProjectFiles here = AssetProjectFiles.of(assets, DEMOS + "/" + name);
		ProjectFiles demo = here.exists(ProjectPath.of(MAIN)) ? here
				: AssetProjectFiles.of(assets,
						LibraryAdding.BUNDLED + "/" + name);
		ProjectFiles libraries = AssetProjectFiles.of(assets,
				LibraryAdding.BUNDLED);
		return path -> {
			String at = path.toString();
			return at.startsWith("lib/")
					? libraries.read(ProjectPath.of(at.substring(4)))
					: demo.read(path);
		};
	}

	// Whether running plan would ask for something, or be heard: one only
	// looks. A name in any code line counts, as a uniform is declared in more
	// ways than one.
	@VisibleForTesting
	static boolean asks(@NonNull RenderPlan plan) {
		if (plan.sound() != null) {
			return true;
		}
		for (RenderPlan.Pass pass : plan.passes()) {
			for (RenderPlan.Input input : pass.inputs()) {
				RenderPlan.Source source = input.source();
				if (HostDirective.MICROPHONE.equals(source.word()) ||
						HostDirective.UNPROCESSED.equals(source.word()) ||
						HostDirective.PLAYBACK.equals(source.word()) ||
						source.kind() == RenderPlan.Source.Kind.ENGINE &&
								input.uniform().startsWith("camera")) {
					return true;
				}
			}
		}
		for (RenderPlan.Program program : plan.allPrograms()) {
			if (ASKS.matcher(PreprocessorScan.code(String.join("\n",
					program.lines()))).find()) {
				return true;
			}
		}
		return false;
	}

	// Three to two, and no more than two fifths of the screen.
	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		int height = Math.min(width * 2 / 3, getResources()
				.getDisplayMetrics().heightPixels * 2 / 5);
		super.onMeasure(
				MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if (started) {
			return;
		}
		started = true;
		PREPARER.execute(() -> {
			Preparation preparation = Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, UniformTable.builtins());
			boolean runs = preparation.plan() != null &&
					!asks(preparation.plan());
			main.post(() -> {
				if (runs && isAttachedToWindow()) {
					run(preparation);
				}
			});
		});
	}

	@Override
	protected void onDetachedFromWindow() {
		stop();
		super.onDetachedFromWindow();
	}

	@Override
	public void onPause(@NonNull LifecycleOwner owner) {
		// It is measured anew when it goes on.
		rate(0);
		if (shader != null) {
			shader.onPause();
		}
	}

	@Override
	public void onResume(@NonNull LifecycleOwner owner) {
		if (shader != null) {
			shader.onResume();
		}
	}

	// A finger on the demo is the demo's, not the sheet's.
	@SuppressLint("ClickableViewAccessibility")
	@VisibleForTesting
	void run(@NonNull Preparation preparation) {
		ShaderView view = new ShaderView(getContext());
		view.setOnTouchListener((v, event) -> {
			if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
				v.getParent().requestDisallowInterceptTouchEvent(true);
			}
			return false;
		});
		view.setFrameRateLimit(LIMIT);
		view.getEngine().setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull java.util.List<ProjectDiagnostic> diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
				main.post(() -> {
					if (shader == view) {
						rate(fps);
					}
				});
			}

			@Override
			public void onSettled(int request, boolean drew) {
				boolean touch = view.getEngine().hearsTouch();
				main.post(() -> {
					if (!drew) {
						stop();
					} else if (shader != null) {
						picture.setVisibility(View.INVISIBLE);
						live(touch);
					}
				});
			}
		});
		shader = view;
		// Behind the picture, which goes once there is a frame.
		addView(view, 0);
		view.setPlan(preparation, 1f);
		lifecycle(true);
	}

	// Told only when it changes, and 0 where nothing draws. Under half the
	// limit for two seconds, a still picture says more.
	@VisibleForTesting
	void rate(int fps) {
		boolean slow = fps > 0 && fps < LIMIT / 2;
		if (slow != this.slow) {
			this.slow = slow;
			if (slow) {
				main.postDelayed(tooSlow, TOO_SLOW_MILLIS);
			} else {
				main.removeCallbacks(tooSlow);
			}
		}
	}

	// Says that what is seen runs, and where it reads a finger, that it
	// can be touched: else a moving picture looks like any other.
	@VisibleForTesting
	void live(boolean touch) {
		if (live != null) {
			return;
		}
		float dp = getResources().getDisplayMetrics().density;
		GradientDrawable back = new GradientDrawable();
		back.setColor(0xb0000000);
		back.setCornerRadius(12 * dp);
		live = new TextView(getContext());
		live.setText(touch ? R.string.library_demo_touch
				: R.string.library_demo_live);
		live.setTextColor(0xffffffff);
		live.setBackground(back);
		live.setPadding((int) (10 * dp), (int) (4 * dp), (int) (10 * dp),
				(int) (4 * dp));
		LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
		params.setMargins((int) (8 * dp), (int) (8 * dp), 0, 0);
		addView(live, params);
	}

	@VisibleForTesting
	boolean runs() {
		return shader != null;
	}

	// The picture stands again.
	private void stop() {
		main.removeCallbacks(tooSlow);
		if (shader == null) {
			return;
		}
		ShaderView view = shader;
		shader = null;
		picture.setVisibility(View.VISIBLE);
		removeView(live);
		live = null;
		lifecycle(false);
		view.onPause();
		if (view.getParent() == this && isAttachedToWindow()) {
			post(() -> removeView(view));
		}
	}

	private void lifecycle(boolean observe) {
		Context context = getContext();
		if (context instanceof LifecycleOwner owner) {
			if (observe) {
				owner.getLifecycle().addObserver(this);
			} else {
				owner.getLifecycle().removeObserver(this);
			}
		}
	}
}
