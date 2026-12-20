package de.markusfisch.android.shadereditor.preference;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.hardware.SensorManager;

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
	public static final String SAVE_BATTERY = "save_battery";
	public static final String SORT_BY_LAST_MODIFICATION = "sort_by_last_modification";
	static final String DRAWER_PICTURES = "drawer_pictures";
	static final String EXPLORE_ORDER = "explore_order";
	public static final String RUN_MODE = "run_mode";
	public static final String UPDATE_DELAY = "update_delay";
	public static final String SENSOR_DELAY = "sensor_delay";
	public static final String TEXT_SIZE = "text_size";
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
	public static final String DISABLE_HIGHLIGHTING = "disable_highlighting";
	public static final String AUTO_SAVE = "auto_save";
	public static final String IMPORT_FROM_DIRECTORY = "import_from_directory";
	public static final String EXPORT_TO_DIRECTORY = "export_to_directory";
	public static final String IMPORT_DATABASE = "import_database";
	public static final String EXPORT_DATABASE = "export_database";
	public static final String SHOW_LINE_NUMBERS = "show_line_numbers";
	public static final String NEW_EDITOR = "new_editor";
	public static final String MOVE_DATABASE = "move_database";
	public static final String SHOW_EXTRA_KEYS = "show_extra_keys";
	public static final String AUTO_HIDE_EXTRA_KEYS = "auto_hide_extra_keys";
	public static final String HIDE_NATIVE_SUGGESTIONS = "hide_native_suggestions";
	public static final String LAST_OPENED_SHADER = "last_opened_shader";
	public static final String PENDING_CRASH_SHADER = "pending_crash_shader";
	public static final String PENDING_CRASH_FILE = "pending_crash_file";
	public static final String HELD_FILE = "held_file";

	private static final String WALLPAPER_RUNTIME = "wallpaper_runtime_";

	private static final int RUN_AUTO = 1;
	private static final int RUN_MANUALLY = 2;
	private static final int RUN_MANUALLY_EXTRA = 3;
	private static final int RUN_MANUALLY_EXTRA_NEW = 4;
	private static final Map<String, Integer> fontNameToResId = new HashMap<>();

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
	private int updateDelay = 1000;
	private int sensorDelay = SensorManager.SENSOR_DELAY_NORMAL;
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
	private boolean disableHighlighting = false;
	private boolean autoSave = true;
	private boolean showLineNumbers = true;
	private boolean newEditor = false;
	private boolean showExtraKeys = true;
	private boolean autoHideExtraKeys = true;
	private boolean hideNativeSuggestions = true;
	private String defaultFont;
	private long pendingCrashShaderId = 0;
	private String pendingCrashFile = "";
	private String heldFile = "";

	public void init(Context context) {
		PreferenceManager.setDefaultValues(
				context,
				R.xml.preferences,
				false);

		preferences = PreferenceManager.getDefaultSharedPreferences(
				context);

		defaultFont = context.getString(R.string.default_font_value);

		update(context);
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
		runMode = parseInt(
				preferences.getString(RUN_MODE, null),
				runMode);
		updateDelay = parseInt(
				preferences.getString(UPDATE_DELAY, null),
				updateDelay);
		sensorDelay = parseSensorDelay(
				preferences.getString(SENSOR_DELAY, null),
				sensorDelay);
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
		exportTabs = preferences.getBoolean(
				EXPORT_TABS,
				exportTabs);
		showInsertTab = preferences.getBoolean(
				SHOW_INSERT_TAB,
				showInsertTab);
		useTabForIndent = preferences.getBoolean(
				USE_TAB_FOR_INDENT,
				useTabForIndent);
		saveOnRun = preferences.getBoolean(
				SAVE_ON_RUN,
				saveOnRun);
		disableHighlighting = preferences.getBoolean(
				DISABLE_HIGHLIGHTING,
				disableHighlighting);
		autoSave = preferences.getBoolean(
				AUTO_SAVE,
				autoSave);
		defaultNewShaderId = parseLong(
				preferences.getString(DEFAULT_NEW_SHADER, null),
				defaultNewShaderId);
		showLineNumbers = preferences.getBoolean(
				SHOW_LINE_NUMBERS,
				showLineNumbers);
		newEditor = newEditor(
				context.getResources().getBoolean(R.bool.project_mode),
				preferences);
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
		preferences.edit()
				.putLong(PENDING_CRASH_SHADER, shaderId)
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
		preferences.edit()
				.putString(PENDING_CRASH_FILE, file)
				.commit();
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

	/** Whether the drawer shows pictures, as it does at first, or a list. */
	public boolean drawerPictures() {
		return drawerPictures(preferences);
	}

	static boolean drawerPictures(SharedPreferences preferences) {
		return preferences.getBoolean(DRAWER_PICTURES, true);
	}

	public void setDrawerPictures(boolean pictures) {
		setDrawerPictures(preferences, pictures);
	}

	static void setDrawerPictures(SharedPreferences preferences,
			boolean pictures) {
		preferences.edit().putBoolean(DRAWER_PICTURES, pictures).apply();
	}

	/** How the shaders of Explore are ordered, also after a start. */
	@NonNull
	public Catalog.Order exploreOrder() {
		return Catalog.Order.valueOf(preferences.getString(EXPLORE_ORDER,
				Catalog.Order.LIKES.name()));
	}

	public void setExploreOrder(@NonNull Catalog.Order order) {
		preferences.edit().putString(EXPLORE_ORDER, order.name()).apply();
	}

	public boolean sortByLastModification() {
		return sortByLastModification;
	}

	public void setSortByLastModification(boolean sort) {
		sortByLastModification = sort;
		preferences.edit().putBoolean(SORT_BY_LAST_MODIFICATION, sort).apply();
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

	public int getSensorDelay() {
		return sensorDelay;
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

	public boolean disableHighlighting() {
		return disableHighlighting;
	}

	public boolean autoSave() {
		return autoSave;
	}

	public boolean showLineNumbers() {
		return showLineNumbers;
	}

	public boolean useNewEditor() {
		return newEditor;
	}

	/**
	 * Return whether the new editor is used: always where the shaders
	 * are files, which open in it only, whatever stored says; else as
	 * the switch in Settings stored it.
	 */
	static boolean newEditor(boolean projectMode,
			@NonNull SharedPreferences stored) {
		return projectMode || stored.getBoolean(NEW_EDITOR, false);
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

	private static int parseSensorDelay(String s, int preset) {
		if (s == null) {
			return preset;
		}

		return switch (s) {
			case "Fastest" -> SensorManager.SENSOR_DELAY_FASTEST;
			case "Game" -> SensorManager.SENSOR_DELAY_GAME;
			case "Normal" -> SensorManager.SENSOR_DELAY_NORMAL;
			case "UI" -> SensorManager.SENSOR_DELAY_UI;
			default -> preset;
		};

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
}
