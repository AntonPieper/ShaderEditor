package de.markusfisch.android.shadereditor.preference;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.preference.PreferenceManager;

import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.receiver.LowPower;

public class Preferences {
	public static final String WALLPAPER_SHADER = "shader";
	public static final String SCREENSAVER_SHADER = "screensaver_shader";
	// Rows of the settings only: a snapshot says it.
	public static final String LOCK_SCREEN_SHADER = "lock_screen_shader";
	public static final String LOCK_SCREEN_TURN_ON = "lock_screen_turn_on";
	public static final String SAVE_BATTERY = "save_battery";
	public static final String SORT_BY_LAST_MODIFICATION = "sort_by_last_modification";
	static final String EXPLORE_ORDER = "explore_order";
	private static final String UNPACKED = "unpacked_zip";
	public static final String RUN_MODE = "run_mode";
	public static final String UPDATE_DELAY = "update_delay_ms";
	// Project mode's one setting for both of the above: the delay after
	// typing in milliseconds, or ONLY_WITH_RUN.
	public static final String RUN = "run_after";
	public static final String ONLY_WITH_RUN = "manual";
	public static final String TEXT_SIZE = "text_size";
	private static final String FIRST_STEPS_ROW = "first_steps_row";
	public static final String FONT = "font";
	public static final String FONT_LICENCES = "font_licences";
	public static final String USE_LIGATURES = "use_ligatures";
	public static final String PICTURE_BEHIND_CODE = "picture_behind_code";
	public static final String USE_DEVICE_COLOURS = "use_device_colours";
	public static final String TAB_WIDTH = "tab_width";
	public static final String SHOW_INSERT_TAB = "show_insert_tab";
	public static final String USE_TAB_FOR_INDENT = "use_tab_for_indent";
	public static final String EXPORT_TABS = "export_tabs";
	public static final String SAVE_ON_RUN = "save_on_run";
	public static final String DEFAULT_NEW_SHADER = "default_new_shader";
	public static final String AUTO_SAVE = "auto_save";
	public static final String IMPORT_FROM_DIRECTORY = "import_from_directory";
	public static final String EXPORT_TO_DIRECTORY = "export_to_directory";
	public static final String IMPORT_DATABASE = "import_database";
	public static final String EXPORT_DATABASE = "export_database";
	public static final String SHOW_LINE_NUMBERS = "show_line_numbers";
	public static final String RENDER_DOC_COMMENTS = "render_doc_comments";
	public static final String MOVE_DATABASE = "move_database";
	public static final String SHOW_EXTRA_KEYS = "show_extra_keys";
	public static final String AUTO_HIDE_EXTRA_KEYS = "auto_hide_extra_keys";
	public static final String HIDE_NATIVE_SUGGESTIONS = "hide_native_suggestions";
	public static final String LAST_OPENED_SHADER = "last_opened_shader";
	public static final String PENDING_CRASH_SHADER = "pending_crash_shader";
	public static final String PENDING_CRASH_FILE = "pending_crash_file";
	// When the last of the two was set, and by which process.
	public static final String PENDING_CRASH_SINCE = "pending_crash_since";
	public static final String PENDING_CRASH_PID = "pending_crash_pid";
	public static final String PENDING_CRASH_BUILD = "pending_crash_build";
	public static final String HELD_FILE = "held_file";
	public static final String OUT_OF_MEMORY_FILE = "out_of_memory_file";
	public static final String WEATHER_SERVER = "weather_server";
	public static final String OPEN_METEO = "https://api.open-meteo.com";
	private static final String CONTROLS_KEPT = "controls_kept";
	private static final String WEATHER_KNOWN = "weather_known";
	private static final String SOUND_KNOWN = "sound_known";
	private static final String FULL_SCREEN_BAR_CALLED =
			"full_screen_bar_called";
	private static final String FILM_END_KNOWN = "film_end_known";
	private static final String FILM_SLOW_KNOWN = "film_slow_known";

	private static final String WALLPAPER_RUNTIME = "wallpaper_runtime_";

	private static final int RUN_AUTO = 1;
	private static final int RUN_MANUALLY = 2;
	private static final int RUN_MANUALLY_EXTRA = 3;
	private static final int RUN_MANUALLY_EXTRA_NEW = 4;
	private static final Map<String, Integer> fontNameToResId = new HashMap<>();
	// When the running build was installed, noted with a crash marker.
	private long updatedAt;

	static {
		fontNameToResId.put("fira_code", R.font.fira_code);
		fontNameToResId.put("ibm_plex_mono", R.font.ibm_plex_mono);
		fontNameToResId.put("jetbrains_mono", R.font.jetbrains_mono);
		fontNameToResId.put("roboto_mono", R.font.roboto_mono);
		fontNameToResId.put("source_code_pro", R.font.source_code_pro);
	}

	private SharedPreferences preferences;
	private long wallpaperShaderId = 1;
	private boolean saveBattery = true;
	private boolean sortByLastModification = true;
	private int runMode = RUN_AUTO;
	private int updateDelay = 400;
	private int textSize = 12;
	private @NonNull Typeface font = Typeface.MONOSPACE;
	private boolean useLigatures = false;
	private int pictureCeiling = PictureLimit.BALANCED;
	private boolean useDeviceColours = false;
	private int tabWidth = 4;
	private boolean exportTabs = false;
	private boolean showInsertTab = true;
	private boolean useTabForIndent = true;
	private boolean saveOnRun = true;
	private boolean batteryLow = false;
	// Android's Battery Saver, kept by ShaderWallpaperService while it runs.
	private volatile boolean batterySaver = false;
	// Written by the battery receiver, read by shaders on the GL thread.
	private volatile boolean powerConnected = false;
	private long defaultNewShaderId = 0;
	private long lastOpenedShaderId = 0;
	private boolean autoSave = true;
	private boolean showLineNumbers = true;
	private boolean renderDocComments;
	private boolean showExtraKeys = true;
	private boolean autoHideExtraKeys = true;
	private boolean hideNativeSuggestions = true;
	private String defaultFont;
	private long pendingCrashShaderId = 0;
	private String pendingCrashFile = "";
	private String heldFile = "";
	private String outOfMemoryFile = "";

	public void init(Context context) {
		updatedAt = updatedAt(context);
		PreferenceManager.setDefaultValues(
				context,
				R.xml.preferences,
				false);

		preferences = PreferenceManager.getDefaultSharedPreferences(
				context);

		defaultFont = context.getString(R.string.default_font_value);

		moveDelay(preferences, "update_delay", UPDATE_DELAY);
		moveDelay(preferences, "run", RUN);
		if (context.getResources().getBoolean(R.bool.project_mode)) {
			readOldRun(preferences);
		}

		update(context);
	}

	// Until 2026-12 the delay was 1000 ms and written without a choice, so
	// that value gives way to today's; any other was chosen and stays. The
	// new key is never converted, so a 1000 chosen there stays too.
	static void moveDelay(@NonNull SharedPreferences stored,
			@NonNull String old, @NonNull String key) {
		String delay = stored.getString(old, null);
		if (delay != null) {
			stored.edit()
					.remove(old)
					.putString(key, "1000".equals(delay) ? "400" : delay)
					.apply();
		}
	}

	/**
	 * Write the Run of project mode, where there is none yet, from the run
	 * mode and the update delay: every mode but the first ran only with Run
	 * or in an activity of its own, which no file does. The settings screen
	 * has no default for it, so that it is written only here.
	 */
	static void readOldRun(@NonNull SharedPreferences stored) {
		if (stored.contains(RUN)) {
			return;
		}
		boolean byItself = String.valueOf(RUN_AUTO)
				.equals(stored.getString(RUN_MODE, String.valueOf(RUN_AUTO)));
		stored.edit()
				.putString(RUN, byItself
						? stored.getString(UPDATE_DELAY, "400")
						: ONLY_WITH_RUN)
				.apply();
	}

	public SharedPreferences getSharedPreferences() {
		return preferences;
	}

	public void update(Context context) {
		wallpaperShaderId = parseLong(
				preferences.getString(WALLPAPER_SHADER, null),
				wallpaperShaderId);
		saveBattery = preferences.getBoolean(
				SAVE_BATTERY,
				saveBattery);
		sortByLastModification = preferences.getBoolean(
				SORT_BY_LAST_MODIFICATION,
				sortByLastModification);
		boolean projectMode = context.getResources()
				.getBoolean(R.bool.project_mode);
		if (projectMode) {
			String run = preferences.getString(RUN, null);
			runMode = ONLY_WITH_RUN.equals(run) ? RUN_MANUALLY : RUN_AUTO;
			updateDelay = parseInt(run, 400);
		} else {
			runMode = parseInt(
					preferences.getString(RUN_MODE, null),
					runMode);
			updateDelay = parseInt(
					preferences.getString(UPDATE_DELAY, null),
					updateDelay);
		}
		textSize = parseInt(
				preferences.getString(TEXT_SIZE, null),
				textSize);
		font = loadFont(context, preferences.getString(FONT, defaultFont));
		useLigatures = preferences.getBoolean(
				USE_LIGATURES,
				useLigatures);
		pictureCeiling = parsePictureCeiling(
				preferences.getString(PICTURE_BEHIND_CODE, null),
				pictureCeiling);
		useDeviceColours = preferences.getBoolean(
				USE_DEVICE_COLOURS,
				useDeviceColours);
		tabWidth = parseInt(
				preferences.getString(TAB_WIDTH, null),
				tabWidth);
		// Settings of the release alone: project mode shares a text as it
		// is, and its Tab key types a tab (Escape, then Tab leaves).
		exportTabs = projectMode || preferences.getBoolean(
				EXPORT_TABS,
				exportTabs);
		showInsertTab = preferences.getBoolean(
				SHOW_INSERT_TAB,
				showInsertTab);
		useTabForIndent = projectMode || preferences.getBoolean(
				USE_TAB_FOR_INDENT,
				useTabForIndent);
		// Project mode always saves by itself.
		saveOnRun = projectMode || preferences.getBoolean(
				SAVE_ON_RUN,
				saveOnRun);
		autoSave = projectMode || preferences.getBoolean(
				AUTO_SAVE,
				autoSave);
		defaultNewShaderId = parseLong(
				preferences.getString(DEFAULT_NEW_SHADER, null),
				defaultNewShaderId);
		showLineNumbers = preferences.getBoolean(
				SHOW_LINE_NUMBERS,
				showLineNumbers);
		renderDocComments = preferences.getBoolean(
				RENDER_DOC_COMMENTS,
				projectMode);
		showExtraKeys = preferences.getBoolean(
				SHOW_EXTRA_KEYS,
				showExtraKeys);
		autoHideExtraKeys = preferences.getBoolean(
				AUTO_HIDE_EXTRA_KEYS,
				autoHideExtraKeys);
		hideNativeSuggestions = preferences.getBoolean(
				HIDE_NATIVE_SUGGESTIONS,
				hideNativeSuggestions);
		lastOpenedShaderId = preferences.getLong(
				LAST_OPENED_SHADER,
				lastOpenedShaderId);
		pendingCrashShaderId = preferences.getLong(
				PENDING_CRASH_SHADER,
				pendingCrashShaderId);
		pendingCrashFile = preferences.getString(
				PENDING_CRASH_FILE,
				pendingCrashFile);
		heldFile = preferences.getString(HELD_FILE, heldFile);
		outOfMemoryFile = preferences.getString(OUT_OF_MEMORY_FILE,
				outOfMemoryFile);
	}

	public boolean autoHideExtraKeys() {
		return autoHideExtraKeys;
	}

	public boolean hideNativeSuggestions() {
		return hideNativeSuggestions;
	}

	public long getPendingCrashShaderId() {
		return pendingCrashShaderId;
	}

	@SuppressLint("ApplySharedPref")
	public void setPendingCrashShaderId(long shaderId) {
		if (shaderId == pendingCrashShaderId) {
			return;
		}
		pendingCrashShaderId = shaderId;
		// The next shader may crash the app right away, before apply()
		// would have written the marker, or the cleared one.
		mark(preferences.edit()
				.putLong(PENDING_CRASH_SHADER, shaderId), shaderId != 0)
				.commit();
	}

	/** Return the file that was handed to the engine and drew no frame yet. */
	@NonNull
	public String getPendingCrashFile() {
		return pendingCrashFile;
	}

	// Written right away, as the marker of a shader is.
	@SuppressLint("ApplySharedPref")
	public void setPendingCrashFile(@NonNull String file) {
		pendingCrashFile = file;
		mark(preferences.edit()
				.putString(PENDING_CRASH_FILE, file), !file.isEmpty())
				.commit();
	}

	@NonNull
	private SharedPreferences.Editor mark(
			@NonNull SharedPreferences.Editor editor, boolean set) {
		return set
				? editor.putLong(PENDING_CRASH_SINCE,
						System.currentTimeMillis())
						.putInt(PENDING_CRASH_PID, Process.myPid())
						.putLong(PENDING_CRASH_BUILD, updatedAt)
				: editor;
	}

	/** When a crash marker was set last, 0 for one of an earlier build. */
	public long getPendingCrashSince() {
		return preferences.getLong(PENDING_CRASH_SINCE, 0);
	}

	/** The process that set it, 0 for one of an earlier build. */
	public int getPendingCrashPid() {
		return preferences.getInt(PENDING_CRASH_PID, 0);
	}

	/** The {@link #updatedAt} of the build that set it, else 0. */
	public long getPendingCrashBuild() {
		return preferences.getLong(PENDING_CRASH_BUILD, 0);
	}

	/**
	 * When the app was last installed or updated, 0 if not told. Only to
	 * be compared for being the same: the clock may have been wrong.
	 */
	public static long updatedAt(@NonNull Context context) {
		try {
			return context.getPackageManager().getPackageInfo(
					context.getPackageName(), 0).lastUpdateTime;
		} catch (PackageManager.NameNotFoundException e) {
			return 0;
		}
	}

	/** Return the file that does not run by itself, as the app ended on it. */
	@NonNull
	public String getHeldFile() {
		return heldFile;
	}

	public void setHeldFile(@NonNull String file) {
		heldFile = file;
		preferences.edit()
				.putString(HELD_FILE, file)
				.apply();
	}

	/** Return the file open when the app ended for lack of memory. */
	@NonNull
	public String getOutOfMemoryFile() {
		return outOfMemoryFile;
	}

	// Written right away: the app ends.
	@SuppressLint("ApplySharedPref")
	public void setOutOfMemoryFile(@NonNull String file) {
		outOfMemoryFile = file;
		preferences.edit()
				.putString(OUT_OF_MEMORY_FILE, file)
				.commit();
	}

	/**
	 * Return true the first time Done of a shader's controls kept a
	 * change, so that it says what stays once, and false ever after.
	 */
	public boolean firstKeptControls() {
		if (preferences.getBoolean(CONTROLS_KEPT, false)) {
			return false;
		}
		preferences.edit().putBoolean(CONTROLS_KEPT, true).apply();
		return true;
	}

	/** Whether somebody turned a sound on or off, or hid that offer. */
	public boolean isSoundKnown() {
		return preferences.getBoolean(SOUND_KNOWN, false);
	}

	public void setSoundKnown() {
		preferences.edit().putBoolean(SOUND_KNOWN, true).apply();
	}

	/** Whether Full screen's bar was ever called, so it was learned. */
	public boolean fullScreenBarCalled() {
		return preferences.getBoolean(FULL_SCREEN_BAR_CALLED, false);
	}

	public void setFullScreenBarCalled() {
		preferences.edit().putBoolean(FULL_SCREEN_BAR_CALLED, true).apply();
	}

	/** Whether it was ever said how a film ends. */
	public boolean isFilmEndKnown() {
		return preferences.getBoolean(FILM_END_KNOWN, false);
	}

	public void setFilmEndKnown() {
		preferences.edit().putBoolean(FILM_END_KNOWN, true).apply();
	}

	/** Whether it was ever said that it is slower here than in the film. */
	public boolean isFilmSlowKnown() {
		return preferences.getBoolean(FILM_SLOW_KNOWN, false);
	}

	public void setFilmSlowKnown() {
		preferences.edit().putBoolean(FILM_SLOW_KNOWN, true).apply();
	}

	private @NonNull Typeface loadFont(
			@NonNull Context context,
			@Nullable String fontName) {
		Typeface typeface = tryLoadFont(context, fontName);
		if (typeface != null) {
			return typeface;
		}

		// Reset to default font if the stored value is no longer available.
		if (preferences != null && defaultFont != null &&
				fontName != null && !fontName.equals(defaultFont)) {
			preferences.edit().putString(FONT, defaultFont).apply();
			Typeface fallback = tryLoadFont(context, defaultFont);
			if (fallback != null) {
				return fallback;
			}
		}

		// Absolute last resort: return the platform monospace font.
		return Typeface.MONOSPACE;
	}

	@Nullable
	private Typeface tryLoadFont(@NonNull Context context, @Nullable String fontName) {
		if (fontName == null || fontName.isEmpty()) {
			return null;
		}
		if ("monospace".equals(fontName)) {
			return Typeface.MONOSPACE;
		}
		Integer resId = fontNameToResId.get(fontName);
		if (resId == null) {
			return null;
		}
		return ResourcesCompat.getFont(context, resId);
	}

	public boolean saveBattery() {
		return saveBattery;
	}

	/** The order chosen in Explore, or null where none was. */
	@Nullable
	public Catalog.Order exploreOrder() {
		String order = preferences.getString(EXPLORE_ORDER, null);
		return order != null ? Catalog.Order.valueOf(order) : null;
	}

	public void setExploreOrder(@NonNull Catalog.Order order) {
		preferences.edit().putString(EXPLORE_ORDER, order.name()).apply();
	}

	public boolean sortByLastModification() {
		return sortByLastModification;
	}

	public boolean doesRunOnChange() {
		return runMode == RUN_AUTO;
	}

	public boolean doesRunInBackground() {
		return runMode != RUN_MANUALLY_EXTRA &&
				runMode != RUN_MANUALLY_EXTRA_NEW;
	}

	public boolean doesRunInNewTask() {
		return runMode == RUN_MANUALLY_EXTRA_NEW;
	}

	public int getUpdateDelay() {
		return updateDelay;
	}

	public int getTextSize() {
		return textSize;
	}

	@NonNull
	public Typeface getFont() {
		return font;
	}

	public boolean useLigatures() {
		return useLigatures;
	}

	// The brightest the picture may be behind code, of 255.
	public int getPictureCeiling() {
		return pictureCeiling;
	}

	// Whether the accent follows the device's colours, where it has them.
	public boolean useDeviceColours() {
		return useDeviceColours;
	}

	public int getTabWidth() {
		return tabWidth;
	}

	public boolean exportTabs() {
		return exportTabs;
	}

	public boolean doesShowInsertTab() {
		return showInsertTab;
	}

	public boolean useTabForIndent() {
		return useTabForIndent;
	}

	public boolean doesSaveOnRun() {
		return saveOnRun;
	}

	public long getWallpaperRuntimeNanos(long shaderId) {
		return preferences.getLong(WALLPAPER_RUNTIME + shaderId, 0);
	}

	public void setWallpaperRuntimeNanos(long shaderId, long nanos) {
		preferences.edit()
				.putLong(WALLPAPER_RUNTIME + shaderId, nanos)
				.apply();
	}

	public long getWallpaperShader() {
		return wallpaperShaderId;
	}

	public void setWallpaperShader(long id) {
		wallpaperShaderId = id;
		putString(WALLPAPER_SHADER, String.valueOf(wallpaperShaderId));
	}

	// 0 for the wallpaper's. Where the shaders are files, a snapshot says it.
	public long getScreensaverShader() {
		return parseLong(preferences.getString(SCREENSAVER_SHADER, null), 0);
	}

	public void setScreensaverShader(long id) {
		putString(SCREENSAVER_SHADER, String.valueOf(Math.max(0, id)));
	}

	public long getDefaultNewShader() {
		return defaultNewShaderId;
	}

	public void setDefaultNewShader(long id) {
		defaultNewShaderId = id;
		putString(DEFAULT_NEW_SHADER, String.valueOf(defaultNewShaderId));
	}

	public long getLastOpenedShader() {
		return lastOpenedShaderId;
	}

	public void setLastOpenedShader(long id) {
		lastOpenedShaderId = id;
		preferences.edit().putLong(LAST_OPENED_SHADER, id).apply();
	}


	public boolean isLowPowerMode() {
		return LowPower.applies(saveBattery, batteryLow, powerConnected,
				batterySaver);
	}

	public boolean isBatteryLow() {
		return batteryLow;
	}

	public void setBatteryLow(boolean isLow) {
		batteryLow = isLow;
	}

	public void setBatterySaver(boolean on) {
		batterySaver = on;
	}

	public boolean isPowerConnected() {
		return powerConnected;
	}

	public void setPowerConnected(boolean isConnected) {
		powerConnected = isConnected;
	}

	public boolean autoSave() {
		return autoSave;
	}

	public boolean showLineNumbers() {
		return showLineNumbers;
	}

	public boolean renderDocComments() {
		return renderDocComments;
	}

	// The shader a new install's database was made with, while it has no
	// file yet; else 0.
	public long getFirstStepsRow() {
		return preferences.getLong(FIRST_STEPS_ROW, 0);
	}

	public void setFirstStepsRow(long id) {
		preferences.edit().putLong(FIRST_STEPS_ROW, id).apply();
	}

	/**
	 * Return whether a start of the library moves the shaders of the
	 * database into files; else they are rows after its files.
	 */
	public boolean movesDatabase() {
		return movesDatabase(preferences);
	}

	static boolean movesDatabase(@NonNull SharedPreferences stored) {
		return stored.getBoolean(MOVE_DATABASE, true);
	}

	public boolean showExtraKeys() {
		return showExtraKeys;
	}

	public boolean toggleShowExtraKeys() {
		showExtraKeys = !showExtraKeys;
		preferences.edit().putBoolean(SHOW_EXTRA_KEYS, this.showExtraKeys).apply();
		return showExtraKeys;
	}

	// Any thread: asked for each forecast.
	@NonNull
	public String getWeatherServer() {
		String own = preferences.getString(WEATHER_SERVER, "").trim();
		return own.isEmpty() ? OPEN_METEO : own;
	}

	/** Whether somebody took or hid the offer to set a place. */
	public boolean isWeatherKnown() {
		return preferences.getBoolean(WEATHER_KNOWN, false);
	}

	public void setWeatherKnown() {
		preferences.edit().putBoolean(WEATHER_KNOWN, true).apply();
	}

	private void putString(String key, String value) {
		SharedPreferences.Editor editor = preferences.edit();
		editor.putString(key, value);
		editor.apply();
	}

	private static int parseInt(String s, int preset) {
		try {
			if (s != null && !s.isEmpty()) {
				return Integer.parseInt(s);
			}
		} catch (NumberFormatException e) {
			// Use preset.
		}

		return preset;
	}

	private static long parseLong(String s, long preset) {
		try {
			if (s != null && !s.isEmpty()) {
				return Long.parseLong(s);
			}
		} catch (NumberFormatException e) {
			// Use preset.
		}

		return preset;
	}

	private static int parsePictureCeiling(String s, int preset) {
		if (s == null) {
			return preset;
		}

		return switch (s) {
			case "dim" -> PictureLimit.DIM;
			case "balanced" -> PictureLimit.BALANCED;
			case "bright" -> PictureLimit.BRIGHT;
			default -> preset;
		};
	}

	/** The ZIP last unpacked, so that no later process asks for it again. */
	public void setUnpacked(@NonNull String id) {
		preferences.edit().putString(UNPACKED, id).apply();
	}

	public boolean wasUnpacked(@NonNull String id) {
		return id.equals(preferences.getString(UNPACKED, null));
	}
}
