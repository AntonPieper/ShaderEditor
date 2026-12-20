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
import java.util.List;

/**
 * The icons the app can have, read from the manifest: every
 * activity-alias that names itself with the meta-data below is one, in
 * the order of the manifest. An icon is added by an alias there and its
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
		var icons = new ArrayList<Icon>();
		List<AppIconChoice.Entry> entries = entries(context);
		for (ActivityInfo info : aliases(context)) {
			String component = info.name;
			icons.add(new Icon(
					new ComponentName(context.getPackageName(), component),
					context.getString(info.metaData.getInt(NAME)),
					info.loadIcon(pm),
					component.equals(AppIconChoice.chosen(entries))));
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

	public static void choose(@NonNull Context context,
			@NonNull ComponentName target) {
		apply(context, AppIconChoice.choose(entries(context),
				target.getClassName()));
	}

	/**
	 * Called when the process starts: a process that died while the
	 * icon changed left two entries, or a removed alias none.
	 */
	public static void repair(@NonNull Context context) {
		apply(context, AppIconChoice.repair(entries(context)));
	}

	@NonNull
	private static List<AppIconChoice.Entry> entries(@NonNull Context context) {
		PackageManager pm = context.getPackageManager();
		var entries = new ArrayList<AppIconChoice.Entry>();
		for (ActivityInfo info : aliases(context)) {
			int state = pm.getComponentEnabledSetting(new ComponentName(
					context.getPackageName(), info.name));
			entries.add(new AppIconChoice.Entry(info.name,
					state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
							(state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
									info.enabled)));
		}
		return entries;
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

	private static void apply(@NonNull Context context,
			@NonNull List<AppIconChoice.Change> changes) {
		if (changes.isEmpty()) {
			return;
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			applyTogether(context, changes);
			return;
		}
		PackageManager pm = context.getPackageManager();
		for (AppIconChoice.Change change : changes) {
			pm.setComponentEnabledSetting(
					new ComponentName(context.getPackageName(),
							change.component()),
					state(change),
					PackageManager.DONT_KILL_APP);
		}
	}

	// One change for the launcher to see, so it takes the icon along.
	@RequiresApi(Build.VERSION_CODES.TIRAMISU)
	private static void applyTogether(@NonNull Context context,
			@NonNull List<AppIconChoice.Change> changes) {
		var settings = new ArrayList<PackageManager.ComponentEnabledSetting>();
		for (AppIconChoice.Change change : changes) {
			settings.add(new PackageManager.ComponentEnabledSetting(
					new ComponentName(context.getPackageName(),
							change.component()),
					state(change),
					PackageManager.DONT_KILL_APP));
		}
		context.getPackageManager().setComponentEnabledSettings(settings);
	}

	private static int state(@NonNull AppIconChoice.Change change) {
		return change.enabled()
				? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
				: PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
	}
}
