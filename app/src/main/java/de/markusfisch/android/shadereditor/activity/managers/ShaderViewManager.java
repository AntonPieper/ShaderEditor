package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.util.Consumer;
import androidx.core.util.Predicate;
import androidx.core.util.Supplier;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.ViewModelStoreOwner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.Fit;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.SongPlace;
import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.PassesSheet;
import de.markusfisch.android.shadereditor.widget.LastingEngine;
import de.markusfisch.android.shadereditor.widget.QualityChip;
import de.markusfisch.android.shadereditor.widget.ShaderView;
import de.markusfisch.android.shadereditor.widget.ShareRules;

public class ShaderViewManager implements PassesSheet.Engine,
		ProjectFileManager.Engine {
	// The tag of the chip's form that names the passes, toolbar_passes.
	private static final String PASSES_TAG = "passes";
	// A frame rate as the chip shows it.
	private static final Pattern FPS = Pattern.compile("(\\d+) fps");

	public interface Listener {
		void onFramesPerSecond(int fps);

		// Instead of a rate, where the picture rests between changes.
		void onDrawnOnChange();

		void onInfoLog(@NonNull List<ProjectDiagnostic> infoLog);

		// Full screen is on: say what only it has to.
		void onFullScreen();

		// How what runs wants the screen held, null for any way.
		void onOrientation(@Nullable HostDirective.Orientation orientation);

		// Nothing runs, so nothing reports: what was reported is gone,
		// and what comes next is not known.
		void onNothingReported();

		// Before onInfoLog: whether the picture is the last that worked
		// while infoLog is of a newer build that did not.
		void onLastPicture(boolean shown);

		void onQualityChanged(float quality);

		// The shader or plan set last drew its first frame, or will never
		// draw one. Invoked on the main thread.
		void onShaderSettled(boolean drew);

		// The newest build has neither drawn nor failed for BUILDING_MS,
		// or no longer is building; opened, of a shader just opened.
		default void onBuilding(boolean building, boolean opened) {
		}

		// Warnings for what runs that are read after its picture, beside
		// the info log and in place of those told before.
		default void onLateWarnings(
				@NonNull List<ProjectDiagnostic> warnings) {
		}

		// A Restart was made: whether undoRestart() takes it back.
		default void onRestarted(boolean undoable) {
		}

		// One was not made: see ShaderEngine.Listener#onRestartHeld().
		default void onRestartHeld() {
		}

		// Another shader takes over: what was reported is not told again.
		default void onOtherShader() {
		}

		// The engine is about to load source, which may crash the app
		// right away; null for a plan.
		void onShaderLoading(@Nullable String source);
	}

	/** Hears what sounds; on the main thread but for onSilenced. */
	public interface SoundListener {
		/** A shader is to run, equal for its edits, or none for null. */
		void onPlan(@Nullable Object picture);

		/** See {@link ShaderEngine.Listener#onSound}. */
		void onSound(boolean has);

		/** See {@link ShaderEngine.Listener#onSilenced}; any thread. */
		void onSilenced(@NonNull SoundPlayer.Loss why);
	}

	@NonNull
	private final ShaderView shaderView;
	@NonNull
	private final QualityChip qualitySpinner;
	@NonNull
	private final Listener listener;
	// Told whether a picture is being drawn, from the engine's frame
	// rate; on any thread.
	@Nullable
	private volatile DrawingListener drawing;
	@Nullable
	private Runnable leaving;
	// Told what draws now; on the GL thread.
	@Nullable
	private volatile Consumer<RunningPasses> passesListener;
	@Nullable
	private volatile Consumer<CharSequence> rateListener;
	// The rate as it is said, null for none.
	@Nullable
	private volatile CharSequence rateSaid;
	@Nullable
	private volatile SoundListener soundListener;
	@Nullable
	private Consumer<Set<String>> weatherListener;
	private boolean triesWeather;
	// Told that what runs begins anew; returns whether the Undo of the
	// Restart before is still offered.
	@Nullable
	private Supplier<Boolean> restarted;
	@NonNull
	// The listed qualities, then one's own if there is one.
	private final List<Float> qualityValues = new ArrayList<>();
	private final List<CharSequence> qualityNames = new ArrayList<>();
	private int listedQualities;
	private float quality = 1f;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final RestedErrors errors;
	// Until the first resume: what runs drew on the screen before.
	private boolean drew;
	// The request of the engine that settled last.
	private int settledRequest = -1;
	private int given;
	// A build quicker than this is not said to be one.
	static final long BUILDING_MS = 300;
	// Once said, it stands long enough to be read; and a picture that drew
	// tells its rate within RATE_MS, until then there is nothing to say.
	static final long SAID_MS = 600;
	static final long RATE_MS = 1000;
	private final Runnable say = this::say;
	private final Runnable ended = this::endBuild;

	// The word "Building": NONE; AWAITED until BUILDING_MS are over and it
	// can be said; SAID; ENDING, still said of a build that is over.
	private enum Word {
		NONE, AWAITED, SAID, ENDING
	}

	private Word word = Word.NONE;
	// The shader tapped that it is for, which the engine does not have
	// yet, or null when it is for the engine's newest request.
	@Nullable
	private ProjectFileManager.Opening tapped;
	private Predicate<ProjectPath> reading = path -> false;
	private long saidAt;
	// Between onResume() and onPause().
	private boolean resumed;
	private final Opened opened;
	// What the engine was given last, or null for a plan or nothing.
	@Nullable
	private String shaderSource;
	private int frameRateLimit;
	// Whether the run mode shows the picture behind the code, and
	// whether there is a picture to show.
	private boolean visible = true;
	private boolean picture = true;
	private Runnable onPicture = () -> {
	};
	private Consumer<CharSequence> onQuality = name -> {
	};
	private ArrayAdapter<CharSequence> adapter;
	@Nullable
	private CharSequence frameRate;
	// How many passes the chip names, 0 for the quality; and whether it
	// says "passes" or the number alone.
	private int passCount;
	private boolean passesLong;

	/** What a turn keeps, so that what was open before it is not opened. */
	public static final class Opened extends ViewModel {
		// The picture of the plan set last, and whether it is a new one
		// whose build was neither said nor ended.
		@Nullable
		private Object picture;
		private boolean untold;
	}

	public <A extends Activity & ViewModelStoreOwner> ShaderViewManager(
			@NonNull A activity,
			@NonNull ShaderView shaderView,
			@NonNull QualityChip qualitySpinner,
			@NonNull Listener listener) {
		this.shaderView = shaderView;
		drew = shaderView.lastIn(new ViewModelProvider(activity)
				.get(LastingEngine.class));
		this.qualitySpinner = qualitySpinner;
		this.listener = listener;
		errors = new RestedErrors(mainHandler, listener);
		opened = new ViewModelProvider(activity).get(Opened.class);

		initQualitySpinner(activity);
		initShaderView();
	}

	/** A new error waits for typing to rest: see RestedErrors. */
	public void setTyping(@NonNull RestedErrors.Typing typing) {
		errors.setTyping(typing);
	}

	/** Another shader is shown: what waits to be told is not of it. */
	public void forgetWaiting() {
		errors.forget();
	}

	// The GL thread follows the screen also while there is no picture,
	// so that one shown later draws.
	public void onPause() {
		resumed = false;
		if (visible) {
			if (leaving != null) {
				leaving.run();
			}
			shaderView.onPause();
		}
		// What the engine told before must not reach an activity that is
		// gone already, or count for the shader loaded on resume. The GL
		// thread is paused now and tells nothing more.
		mainHandler.removeCallbacksAndMessages(null);
		endBuild();
	}

	/** The app is left: the picture frees what it can make again. */
	public void onLeft() {
		shaderView.letGo();
	}

	/** Run leaving before a pause, while the last frame can be asked for. */
	public void setLeaving(@Nullable Runnable leaving) {
		this.leaving = leaving;
	}

	public void onResume() {
		// It tells again when it resumes; what drew before a turn is no
		// build to be waited for.
		settledRequest = drew ? shaderView.getEngine().requested() : -1;
		drew = false;
		resumed = true;
		if (visible) {
			listener.onShaderLoading(shaderSource);
			shaderView.onResume();
			await();
		}
	}

	public void setShader(@NonNull String text, float quality) {
		setQuality(quality);
		shaderSource = text;
		tellPlan(null);
		++given;
		listener.onShaderLoading(text);
		shaderView.setShader(text, quality);
		showPicture(true);
		await();
	}

	/** Return the source the engine was given last, null for a plan. */
	@Nullable
	public String getShaderSource() {
		return shaderSource;
	}

	/** Return the number of what was set to run last, at any quality. */
	public int given() {
		return given;
	}

	/** Return whether what was set last drew or will never draw. */
	public boolean hasShaderSettled() {
		return settledRequest == shaderView.getEngine().requested();
	}

	/**
	 * Run a prepared project at quality, a revision of picture, which is
	 * equal for the edits of what runs: if it fails, what is shown stays
	 * only when it is of the same picture, and goes otherwise. earlier,
	 * of drawn(), is shown then unless what is shown is of picture.
	 */
	public void setPlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @Nullable ShaderEngine.Drawn earlier) {
		setQuality(quality);
		shaderSource = null;
		tellPlan(picture);
		boolean counts = tapped != null;
		planned();
		++given;
		listener.onShaderLoading(null);
		shaderView.setPlan(preparation, quality, picture, earlier);
		showPicture(true);
		// A tapped one counts from the tap.
		if (!counts || word == Word.NONE) {
			await();
		}
	}

	/**
	 * Run a prepared project of a tuning session, a revision of the
	 * picture shown, which goes on from it: time and frame go on, and
	 * the previous frames of its passes when no pass changed its size
	 * or format. tunings are the uniforms that replaced tuned numbers of
	 * the text; heard, if not null, hears whether the build draws. The
	 * quality stays as it is.
	 */
	@Override
	public void continuePlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @NonNull List<Tuning> tunings,
			@Nullable Tuning.Listener heard) {
		planned();
		++given;
		shaderView.continuePlan(preparation, quality, picture, tunings,
				heard);
		// The one still read counts from its tap.
		if (tapped == null) {
			await();
		}
	}

	/**
	 * Map the pass of fit from its range to 0..1, the same for red,
	 * green and blue, while it is on the screen, and its small picture;
	 * null for none. A range across 0 puts 0 at grey.
	 */
	public void setFit(@Nullable Fit fit) {
		shaderView.setFit(fit);
	}

	/**
	 * Let watcher hear small pictures of the passes about four times a
	 * second, on the GL thread, or no one for null; nothing of it costs
	 * anything while no one watches.
	 */
	public void watchPasses(@Nullable ShaderEngine.PassWatcher watcher) {
		shaderView.watchPasses(watcher);
	}

	/**
	 * Draw at most limit frames a second, as fast as the screen for 0,
	 * as the shader's settings keep it. Main thread.
	 */
	public void setFrameRateLimit(int limit) {
		frameRateLimit = limit;
		shaderView.setFrameRateLimit(limit);
	}

	/**
	 * Pause the picture at the frame drawn last, or let it run on from
	 * there. Paused, nothing is drawn but what is asked for.
	 */
	public void setPaused(boolean paused) {
		shaderView.setPaused(paused);
	}

	/** See {@link ShaderView#setUnseen}. */
	public void setUnseen(boolean unseen) {
		shaderView.setUnseen(unseen);
	}

	/** See {@link ShaderView#yieldTo}. */
	void yieldTo(boolean moves) {
		shaderView.yieldTo(moves, rate);
	}

	/** While paused, draw the next frame; every pass advances together. */
	public void step() {
		shaderView.step();
	}

	/** Draw the first frames again, from time and frame 0, without a build. */
	public void restart() {
		restart(false);
	}

	/** The same where what was painted cannot be read, which is lost then. */
	void restartAnyway() {
		restart(true);
	}

	private void restart(boolean anyway) {
		shaderView.restart(restarted != null && restarted.get(), anyway);
	}

	/** What is done with what a shader keeps, on the GL thread. */
	interface KeptWork {
		void run() throws IOException;
	}

	// Writes what was drawn last of keep's shader, does work, and tells done
	// why not, or null, on the main thread. The engine draws what is then.
	void onKept(@NonNull Keep keep, @NonNull KeptWork work,
			@NonNull Consumer<IOException> done) {
		var main = new Handler(Looper.getMainLooper());
		shaderView.queueEvent(() -> {
			IOException problem = null;
			// Pictures asked for are of what draws until then.
			shaderView.getEngine().answerThumbnails();
			try {
				if (!shaderView.getEngine().keepNow(keep)) {
					throw new IOException("what runs cannot be read back");
				}
				work.run();
			} catch (IOException e) {
				problem = e;
			}
			IOException why = problem;
			main.post(() -> done.accept(why));
			shaderView.requestRender();
		});
	}

	// What keep=yes marks in the shader of keep that runs. Only from the work
	// of onKept().
	@NonNull
	Set<String> keptNames(@NonNull Keep keep) {
		return shaderView.getEngine().keptNames(keep);
	}

	// As above for what only wants it written, then runs then.
	void keepNow(@NonNull Keep keep, @NonNull Runnable then) {
		if (keep.isUsed()) {
			onKept(keep, keep::settle, problem -> then.run());
		} else {
			then.run();
		}
	}

	void setHeld(boolean held) {
		shaderView.setHeld(held);
	}

	// See ShaderEngine.preview(); done once it is asked of the engine.
	void preview(@NonNull Keep keep, @Nullable Map<String, byte[]> picture,
			@NonNull Runnable done, @NonNull Runnable ended) {
		var main = new Handler(Looper.getMainLooper());
		shaderView.queueEvent(() -> main.post(shaderView.getEngine().preview(
				keep, picture, () -> main.post(ended)) ? done : ended));
	}

	void endPreview() {
		shaderView.queueEvent(shaderView.getEngine()::endPreview);
	}

	void undoRestart() {
		shaderView.undoRestart();
	}

	void setRestartListener(@NonNull Supplier<Boolean> restarted) {
		this.restarted = restarted;
	}

	/**
	 * Show the pass of file full size instead of the output, or the
	 * output again for null. Nothing that runs changes; the library's
	 * picture stays of the output.
	 */
	@Override
	public void showPass(@Nullable ProjectPath file, int location) {
		shaderView.showPass(file, location);
	}

	public void askValue(@Nullable ValueAsk ask,
			@Nullable ShaderEngine.ValueListener listener) {
		shaderView.askValue(ask, listener);
	}

	@Override
	public void lookAtVertex(int index) {
		shaderView.lookAtVertex(index);
	}

	@Override
	public void pickVertex(float x, float y, float radiusX, float radiusY) {
		shaderView.pickVertex(x, y, radiusX, radiusY);
	}

	@Override
	public void setLookView(float scale, float x, float y) {
		shaderView.setLookView(scale, x, y);
	}

	@Override
	public void showPass(@Nullable ProjectPath file) {
		shaderView.showPass(file);
	}

	/** See {@link ShaderEngine#setAudible}. */
	public void setAudible(boolean audible) {
		shaderView.getEngine().setAudible(audible);
	}

	/** Take who is told which uniforms of the weather what runs reads. */
	void setWeatherListener(@NonNull Consumer<Set<String>> listener) {
		weatherListener = listener;
	}

	/** Whether what is drawn shows other weather than the one outside. */
	boolean triesWeather() {
		return triesWeather;
	}

	/** See {@link ShaderEngine#tryWeather}. */
	void tryWeather(@Nullable Weather.Now now) {
		triesWeather = now != null;
		shaderView.getEngine().tryWeather(now);
	}

	/** See {@link ShaderEngine#song}. */
	@Nullable
	SongPlace song() {
		return shaderView.getEngine().song();
	}

	/** See {@link ShaderEngine#playSongFrom}. */
	void playSongFrom(double micros) {
		shaderView.getEngine().playSongFrom(micros);
	}

	public void setSoundListener(@NonNull SoundListener listener) {
		soundListener = listener;
	}

	/**
	 * A shader tapped is read: it is said to be built from now on. Tapped
	 * again, it is the same opening.
	 */
	void awaitOpening(@NonNull ProjectFileManager.Opening opening) {
		if (!opening.equals(tapped)) {
			tapped = opening;
			opened.untold = true;
			await();
		}
	}

	/** Take whether the file at a path is asked for and not shown yet. */
	void setReading(@NonNull Predicate<ProjectPath> reading) {
		this.reading = reading;
	}

	// What the engine is given ends the record of the shader tapped,
	// but not while that is still read: it is of another file then.
	private void planned() {
		if (tapped != null && !reading.test(tapped.path())) {
			tapped = null;
		}
	}

	/** Return the shader tapped that the engine does not have yet. */
	@Nullable
	ProjectFileManager.Opening opening() {
		return tapped;
	}

	/** What was tapped is not given to the engine after all. */
	void endOpening() {
		if (tapped != null) {
			tapped = null;
			opened.untold = false;
			// Where nothing shows, no build is waited for either.
			if (!showsPicture() ||
					shaderView.getEngine().requested() == 0 ||
					hasShaderSettled()) {
				end(false);
			}
		}
	}

	// A newer tap or request: BUILDING_MS count from it, and one said
	// stays; the newer one's opening is said if it takes that long too.
	private void await() {
		mainHandler.removeCallbacks(ended);
		if (word == Word.NONE || word == Word.AWAITED) {
			word = Word.AWAITED;
			mainHandler.removeCallbacks(say);
			mainHandler.postDelayed(say, BUILDING_MS);
		} else {
			word = Word.SAID;
			if (opened.untold) {
				mainHandler.removeCallbacks(say);
				mainHandler.postDelayed(say, BUILDING_MS);
			}
		}
	}

	private void say() {
		if (resumed && (tapped != null ? visible : showsPicture() &&
				shaderView.getEngine().requested() > 0 &&
				!hasShaderSettled())) {
			if (word == Word.AWAITED) {
				saidAt = SystemClock.uptimeMillis();
			}
			word = Word.SAID;
			listener.onBuilding(true, opened.untold);
			opened.untold = false;
		}
	}

	// The one way out: a word that was said stands SAID_MS, and after a
	// picture that drew until its rate is told.
	private void end(boolean drew) {
		long hold = word == Word.SAID || word == Word.ENDING
				? Math.max(drew ? RATE_MS : 0,
				saidAt + SAID_MS - SystemClock.uptimeMillis()) : 0;
		if (hold > 0) {
			word = Word.ENDING;
			mainHandler.removeCallbacks(ended);
			mainHandler.postDelayed(ended, hold);
		} else {
			endBuild();
		}
	}

	private void rateTold() {
		if (word == Word.ENDING) {
			end(false);
		}
	}

	// The word goes at once, as where nobody can see it.
	private void endBuild() {
		mainHandler.removeCallbacks(say);
		mainHandler.removeCallbacks(ended);
		boolean said = word == Word.SAID || word == Word.ENDING;
		word = Word.NONE;
		if (said) {
			listener.onBuilding(false, false);
		}
	}

	private void tellPlan(@Nullable Object picture) {
		// None stays the one before: a turn waits for its file, and typing
		// may leave nothing to run for a while.
		if (picture != null && !picture.equals(opened.picture)) {
			opened.picture = picture;
			// Of one tapped, that was settled at the tap.
			if (tapped == null) {
				opened.untold = true;
			}
		}
		SoundListener told = soundListener;
		if (told != null) {
			told.onPlan(picture);
		}
	}

	/** See {@link ShaderEngine#setSpeed}. */
	@Override
	public void setSpeed(float speed) {
		shaderView.getEngine().setSpeed(speed);
	}

	/** Show the value tuning has now with the next frame. */
	@Override
	public void applyTuning() {
		shaderView.applyTuning();
	}

	@Nullable
	@Override
	public ShaderEngine.Drawn drawn(@NonNull Object picture) {
		return shaderView.getEngine().drawn(picture);
	}

	@Override
	public int language() {
		return shaderView.getEngine().language();
	}

	@Override
	public boolean reported(@Nullable Preparation preparation,
			@NonNull ProjectDiagnostic error) {
		return shaderView.getEngine().reported(preparation, error);
	}

	/**
	 * Show no picture until the next shader or plan is set, as when
	 * what is open runs nothing; the engine cannot clear its picture.
	 */
	/**
	 * Show no picture: nothing runs. What a build reported before is
	 * not of what is shown now, so the listener hears that no picture
	 * is the last that worked and that nothing reports; a report of why
	 * nothing runs may follow.
	 */
	public void showNothing() {
		shaderSource = null;
		tellPlan(null);
		showPicture(false);
		planned();
		if (tapped == null) {
			opened.untold = false;
			endBuild();
		}
		listener.onLastPicture(false);
		errors.forget();
		listener.onNothingReported();
	}

	public void setVisibility(boolean visible) {
		this.visible = visible;
		apply();
		if (!visible) {
			endBuild();
		} else if (tapped != null) {
			await();
		}
	}

	/** Whether a picture is on screen: the run mode shows it, and runs. */
	public boolean showsPicture() {
		return visible && picture;
	}

	/** Take what is told when a picture comes or goes. */
	public void setOnPictureListener(@NonNull Runnable onPicture) {
		this.onPicture = onPicture;
	}

	/** Tell the name of the quality, "1/2", now and whenever it changes. */
	void setOnQualityListener(@NonNull Consumer<CharSequence> onQuality) {
		this.onQuality = onQuality;
		tellQuality();
	}

	private void tellQuality() {
		int at = qualityValues.indexOf(quality);
		if (at >= 0) {
			onQuality.accept(qualityNames.get(at));
		}
	}

	private void showPicture(boolean picture) {
		if (this.picture != picture) {
			this.picture = picture;
			apply();
			onPicture.run();
		}
	}

	private void apply() {
		shaderView.setVisibility(visible && picture ? View.VISIBLE : View.GONE);
	}

	// The brightest the picture may be, of 255 (PictureLimit).
	public void limitPicture(int ceiling, boolean fade) {
		shaderView.getEngine().limitPicture(ceiling, fade);
	}

	/** The formats the picture's context draws into. */
	public Set<HostDirective.Format> drawnFormats() {
		return shaderView.getEngine().drawnFormats();
	}

	public void requestPicture(@NonNull Object picture,
			@NonNull Consumer<ShaderEngine.Screenshot> taken) {
		shaderView.requestPicture(picture, taken);
	}

	public void requestValues(@Nullable Object picture,
			@Nullable PassValues.Pass pass,
			@NonNull Consumer<PassValues> read) {
		shaderView.requestValues(picture, pass, read);
	}

	public void requestThumbnail(@NonNull ShaderEngine.ThumbnailCallback callback) {
		shaderView.getEngine().requestThumbnail(callback);
	}

	/** As above, of the pass of file, or of the output for null. */
	public void requestThumbnail(@Nullable ProjectPath file,
			@NonNull ShaderEngine.ThumbnailCallback callback) {
		shaderView.getEngine().requestThumbnail(file, callback);
	}

	/** Show the frame rate beside the quality, none when null. */
	public void setFrameRate(@Nullable CharSequence frameRate) {
		if (!TextUtils.equals(frameRate, this.frameRate)) {
			this.frameRate = frameRate;
			adapter.notifyDataSetChanged();
		}
	}

	/**
	 * Let the chip name count passes with the layers icon, in words when
	 * longForm and else as the number; the quality when count is 0.
	 */
	public void setPasses(int count, boolean longForm) {
		if (count != passCount || longForm != passesLong) {
			passCount = count;
			passesLong = longForm;
			adapter.notifyDataSetChanged();
		}
	}

	/** What the chip says without the rate: "4 passes", "Quality 1/2". */
	@NonNull
	public CharSequence chipLabel() {
		var res = qualitySpinner.getResources();
		int selected = qualitySpinner.getSelectedItemPosition();
		return passCount > 0
				? res.getQuantityString(R.plurals.passes_chip_count,
						passCount, passCount)
				: res.getString(R.string.a11y_quality, selected < 0
						? ""
						: adapter.getItem(selected));
	}

	/** What is chosen, without the word for it: "4 passes", "1/2". */
	@NonNull
	public CharSequence passesOrQuality() {
		int selected = qualitySpinner.getSelectedItemPosition();
		return passCount > 0
				? chipLabel()
				: selected < 0 ? "" : adapter.getItem(selected).toString();
	}

	/**
	 * Return the width of the quality chip with frameRate in it, or -1
	 * before it was laid out. It is measured with the widest quality, so
	 * that choosing another quality does not move the frame rate.
	 */
	public int chipWidth(@NonNull CharSequence frameRate) {
		if (!(qualitySpinner.getSelectedView() instanceof TextView chip)) {
			return -1;
		}
		float widest = 0;
		for (int i = adapter.getCount(); i-- > 0; ) {
			widest = Math.max(widest, chip.getPaint().measureText(
					chip.getContext().getString(R.string.frame_rate_quality,
							frameRate, adapter.getItem(i))));
		}
		// Not the selected view's own padding: it may be the other form.
		var res = chip.getResources();
		return Math.round(widest) +
				res.getDimensionPixelSize(R.dimen.quality_chip_padding_start) +
				res.getDimensionPixelSize(R.dimen.quality_chip_padding_end) +
				AppCompatResources.getDrawable(chip.getContext(),
						R.drawable.ic_arrow_drop_down).getIntrinsicWidth();
	}

	/**
	 * Choose quality as if it were chosen in the chip: the listener
	 * hears it and the shader is built again with it.
	 */
	public void chooseQuality(float quality) {
		int at = qualityAt(quality);
		if (at >= 0 && quality != this.quality) {
			// Not left to the spinner: a number of one's own takes the place
			// of the one before, so its selection may not change.
			qualitySpinner.setSelection(at);
			apply(quality);
		}
	}

	@Override
	public int maxTextureSize() {
		return shaderView.getEngine().maxTextureSize();
	}

	private void apply(float quality) {
		this.quality = quality;
		tellQuality();
		// It is loaded again, so it has to settle again.
		listener.onShaderLoading(shaderSource);
		listener.onQualityChanged(quality);
		shaderView.setQuality(quality);
		await();
	}

	// The entry of quality in the chip, made or changed for one that is
	// none of the listed; -1 for none that can be drawn.
	private int qualityAt(float quality) {
		int at = qualityValues.indexOf(quality);
		if (at >= 0 || !(quality > 0) || Float.isInfinite(quality) ||
				adapter == null) {
			return at;
		}
		if (qualityValues.size() > listedQualities) {
			qualityValues.remove(listedQualities);
			qualityNames.remove(listedQualities);
		}
		qualityValues.add(quality);
		qualityNames.add(ShareRules.label(quality));
		adapter.notifyDataSetChanged();
		return listedQualities;
	}

	/** The most frames a second drawn, 0 for as fast as the screen. */
	public int getFrameRateLimit() {
		return frameRateLimit;
	}

	/** The quality chosen. */
	public float getQuality() {
		return quality;
	}

	/** Run opener on a tap on the chip instead of its list; null for the list. */
	public void setChipOpener(@Nullable Runnable opener) {
		qualitySpinner.setOpener(opener);
	}

	/** The passes of the build that draws, or none; any thread. */
	@NonNull
	public RunningPasses passes() {
		return shaderView.getEngine().passes();
	}

	@Override
	public void setRateListener(@Nullable Consumer<CharSequence> listener) {
		rateListener = listener;
		if (listener != null) {
			listener.accept(rateSaid);
		}
	}

	private void tellRate(@Nullable CharSequence said) {
		rateSaid = said;
		Consumer<CharSequence> told = rateListener;
		if (told != null) {
			told.accept(said);
		}
	}

	/**
	 * Tell passes what draws from now on, on any thread, with none when
	 * nothing draws any more; none for null.
	 */
	@Override
	public void setPassesListener(@Nullable Consumer<RunningPasses> passes) {
		passesListener = passes;
	}

	public void setQuality(float quality) {
		int at = qualityAt(quality);
		if (at >= 0) {
			// Every run sets it; choosing the chosen one again would still
			// lay the toolbar out.
			if (qualitySpinner.getSelectedItemPosition() != at) {
				qualitySpinner.setSelection(at);
			}
			this.quality = quality;
			tellQuality();
		}
	}

	/** Hears whether a picture is being drawn. */
	public interface DrawingListener {
		/** On any thread. */
		void onDrawing(boolean drawing);
	}

	/**
	 * Tell drawing whether a picture is being drawn, as the engine
	 * reports its frame rate: frames come, or none does.
	 */
	public void setDrawingListener(@Nullable DrawingListener drawing) {
		this.drawing = drawing;
	}

	// As the engine told it last, 0 for none.
	private volatile int rate;

	private void initShaderView() {
		shaderView.getEngine().setListener(new ShaderEngine.Listener() {
			@Override
			public void onFramesPerSecond(int fps) {
				rate = fps;
				tellRate(fps > 0 ? fps + " fps" : null);
				listener.onFramesPerSecond(fps);
				// After the listener's own post of the rate.
				mainHandler.post(ShaderViewManager.this::rateTold);
				DrawingListener told = drawing;
				if (told != null) {
					told.onDrawing(fps > 0);
				}
			}

			@Override
			public void onDrawnOnChange() {
				rate = 0;
				tellRate(shaderView.getContext().getString(
						R.string.passes_on_change));
				listener.onDrawnOnChange();
				mainHandler.post(ShaderViewManager.this::rateTold);
				DrawingListener told = drawing;
				if (told != null) {
					told.onDrawing(true);
				}
			}

			@Override
			public void onLastPicture(boolean shown) {
				listener.onLastPicture(shown);
			}

			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> infoLog) {
				mainHandler.post(() -> errors.report(infoLog));
			}

			@Override
			public void onOrientation(
					@Nullable HostDirective.Orientation orientation) {
				listener.onOrientation(orientation);
			}

			@Override
			public void onRestarted(boolean undoable) {
				mainHandler.post(() -> listener.onRestarted(undoable));
			}

			@Override
			public void onRestartHeld() {
				mainHandler.post(listener::onRestartHeld);
			}

			@Override
			public void onPasses(@NonNull RunningPasses passes) {
				Consumer<RunningPasses> told = passesListener;
				if (told != null) {
					told.accept(passes);
				}
			}

			@Override
			public void onSound(boolean has) {
				SoundListener told = soundListener;
				if (told != null) {
					mainHandler.post(() -> told.onSound(has));
				}
			}

			@Override
			public void onWeather(@NonNull Set<String> names) {
				mainHandler.post(() -> {
					if (weatherListener != null) {
						weatherListener.accept(names);
					}
				});
			}

			@Override
			public void onSilenced(@NonNull SoundPlayer.Loss why) {
				SoundListener told = soundListener;
				if (told != null) {
					told.onSilenced(why);
				}
			}

			@Override
			public void onSettled(int request, boolean drew) {
				// A shader that was replaced in the meantime must not
				// count for the one that replaced it.
				mainHandler.post(() -> {
					settledRequest = request;
					if (hasShaderSettled()) {
						// Not of the one being read.
						if (tapped == null) {
							opened.untold = false;
							end(drew);
						}
						listener.onShaderSettled(drew);
					}
				});
			}
		});
	}

	// What the chip says while it opens the passes sheet: "Passes, 58
	// frames a second, quality 1/1".
	@NonNull
	private static String spoken(@NonNull Activity activity,
			@Nullable CharSequence frameRate, @Nullable CharSequence quality) {
		if (frameRate == null) {
			return activity.getString(R.string.passes_chip_quality, quality);
		}
		var fps = FPS.matcher(frameRate);
		CharSequence rate = fps.matches()
				? activity.getString(R.string.passes_chip_rate,
						Integer.parseInt(fps.group(1)))
				: frameRate;
		return activity.getString(R.string.passes_chip, rate, quality);
	}

	// "4 passes, 58 frames a second".
	@NonNull
	private static String spokenPasses(@NonNull Activity activity, int count,
			@Nullable CharSequence frameRate) {
		String passes = activity.getResources().getQuantityString(
				R.plurals.passes_chip_count, count, count);
		if (frameRate == null) {
			return passes;
		}
		var fps = FPS.matcher(frameRate);
		return activity.getString(R.string.passes_chip_named, passes,
				fps.matches()
						? activity.getString(R.string.passes_chip_rate,
								Integer.parseInt(fps.group(1)))
						: frameRate);
	}

	private void initQualitySpinner(@NonNull Activity activity) {
		String[] qualityStringValues =
				activity.getResources().getStringArray(R.array.quality_values);
		for (String value : qualityStringValues) {
			qualityValues.add(Float.parseFloat(value));
		}
		listedQualities = qualityValues.size();
		Collections.addAll(qualityNames, activity.getResources()
				.getTextArray(R.array.quality_names));

		// The frame rate stands before the quality chosen, when it is
		// not in the toolbar's second line.
		adapter = new ArrayAdapter<>(activity,
				R.layout.toolbar_quality,
				qualityNames) {
			@NonNull
			@Override
			public View getView(int position, @Nullable View convertView,
					@NonNull ViewGroup parent) {
				// A spinner's adapter has one view type: a view of the other
				// form is not reused.
				boolean names = passCount > 0;
				boolean namesAlready = convertView != null &&
						PASSES_TAG.equals(convertView.getTag());
				TextView view;
				if (names) {
					view = (TextView) (namesAlready
							? convertView
							: LayoutInflater.from(activity).inflate(
							R.layout.toolbar_passes, parent, false));
					view.setText(passesLong
							? activity.getResources().getQuantityString(
							R.plurals.passes_chip_count, passCount, passCount)
							: String.valueOf(passCount));
				} else {
					view = (TextView) super.getView(position,
							namesAlready ? null : convertView, parent);
					if (frameRate != null) {
						view.setText(activity.getString(
								R.string.frame_rate_quality, frameRate,
								getItem(position)));
					}
				}
				// The spinner builds every quality to measure the widest;
				// only the chosen one is what the chip shows. A list of
				// qualities alone is read as its number, without a name.
				if (position == qualitySpinner.getSelectedItemPosition()) {
					qualitySpinner.setContentDescription(passCount > 0
							? spokenPasses(activity, passCount, frameRate)
							: qualitySpinner.opens()
							? spoken(activity, frameRate, getItem(position))
							: activity.getString(R.string.a11y_quality,
							getItem(position)));
				}
				return view;
			}
		};
		adapter.setDropDownViewResource(
				android.R.layout.simple_spinner_dropdown_item);
		qualitySpinner.setAdapter(adapter);
		// The quality comes back from what is kept, not from a position,
		// which one of one's own may not have yet.
		qualitySpinner.setSaveEnabled(false);
		// The spinner tells its selection on the first layout, which
		// would be the first entry and not the quality in use.
		setQuality(quality);
		qualitySpinner.setOnItemSelectedListener(new Spinner.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view,
					int position, long id) {
				float chosen = qualityValues.get(position);
				if (chosen != quality) {
					apply(chosen);
				}
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) {
			}
		});
	}
}
