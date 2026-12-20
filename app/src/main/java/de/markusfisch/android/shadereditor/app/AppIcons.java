package de.markusfisch.android.shadereditor.app;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The icons the app can have, read from the manifest: every
 * activity-alias with the meta-data below is one, in the order of the
 * manifest, and exactly one is enabled, so there is one icon on the home
 * screen and in the app list. An icon is one more alias there and its
 * layers; nothing here lists them. An alias that was released stays,
 * because a phone that has it chosen would have no entry without it.
 */
public final class AppIcons {
	public static final String NAME = "de.markusfisch.android.shadereditor.ICON_NAME";

	/** One of the icons, as the launcher shows it. */
	public record Icon(@NonNull ComponentName component,
			@NonNull String name,
			@NonNull Drawable drawable,
			boolean chosen) {
	}

	private AppIcons() {
	}

	@NonNull
	public static List<Icon> list(@NonNull Context context) {
		PackageManager pm = context.getPackageManager();
		List<ActivityInfo> aliases = aliases(context);
		// The first enabled one counts; the default (the first) when none.
		int chosen = 0;
		for (int i = aliases.size(); i-- > 0; ) {
			if (enabled(pm, context, aliases.get(i))) {
				chosen = i;
			}
		}
		var icons = new ArrayList<Icon>();
		for (int i = 0; i < aliases.size(); ++i) {
			ActivityInfo info = aliases.get(i);
			icons.add(new Icon(
					new ComponentName(context.getPackageName(), info.name),
					context.getString(info.metaData.getInt(NAME)),
					info.loadIcon(pm),
					i == chosen));
		}
		return icons;
	}

	@Nullable
	public static String chosenName(@NonNull Context context) {
		for (Icon icon : list(context)) {
			if (icon.chosen()) {
				return icon.name();
			}
		}
		return null;
	}

	/**
	 * Makes target the only entry. It is enabled first, so the app is
	 * never without one; from Android 13 it is one change the launcher
	 * sees. A process that dies in between leaves two, and the next
	 * choice removes the extra.
	 */
	public static void choose(@NonNull Context context,
			@NonNull ComponentName target) {
		var names = new ArrayList<String>();
		for (ActivityInfo info : aliases(context)) {
			names.add(info.name);
		}
		Map<String, Boolean> settings = settings(names, target.getClassName());
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			applyTogether(context, settings);
			return;
		}
		PackageManager pm = context.getPackageManager();
		for (Map.Entry<String, Boolean> setting : settings.entrySet()) {
			pm.setComponentEnabledSetting(
					new ComponentName(context.getPackageName(),
							setting.getKey()),
					state(setting.getValue()),
					PackageManager.DONT_KILL_APP);
		}
	}

	@RequiresApi(Build.VERSION_CODES.TIRAMISU)
	private static void applyTogether(@NonNull Context context,
			@NonNull Map<String, Boolean> settings) {
		var batch = new ArrayList<PackageManager.ComponentEnabledSetting>();
		for (Map.Entry<String, Boolean> setting : settings.entrySet()) {
			batch.add(new PackageManager.ComponentEnabledSetting(
					new ComponentName(context.getPackageName(),
							setting.getKey()),
					state(setting.getValue()),
					PackageManager.DONT_KILL_APP));
		}
		context.getPackageManager().setComponentEnabledSettings(batch);
	}

	private static int state(boolean enabled) {
		return enabled
				? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
				: PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
	}

	/** In the order to apply them: the target on, then every other off. */
	@NonNull
	static Map<String, Boolean> settings(@NonNull List<String> names,
			@NonNull String target) {
		var settings = new LinkedHashMap<String, Boolean>();
		settings.put(target, true);
		for (String name : names) {
			if (!name.equals(target)) {
				settings.put(name, false);
			}
		}
		return settings;
	}

	private static boolean enabled(PackageManager pm, Context context,
			ActivityInfo info) {
		int state = pm.getComponentEnabledSetting(
				new ComponentName(context.getPackageName(), info.name));
		return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
				(state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
						info.enabled);
	}

	@NonNull
	@SuppressLint("InlinedApi")
	@SuppressWarnings("deprecation")
	private static List<ActivityInfo> aliases(@NonNull Context context) {
		var aliases = new ArrayList<ActivityInfo>();
		try {
			var info = context.getPackageManager().getPackageInfo(
					context.getPackageName(),
					PackageManager.GET_ACTIVITIES |
							PackageManager.GET_META_DATA |
							PackageManager.MATCH_DISABLED_COMPONENTS);
			if (info.activities != null) {
				for (ActivityInfo activity : info.activities) {
					if (activity.metaData != null &&
							activity.metaData.containsKey(NAME)) {
						aliases.add(activity);
					}
				}
			}
		} catch (PackageManager.NameNotFoundException e) {
			// The app is not installed, which it is not running from.
		}
		return aliases;
	}
}
