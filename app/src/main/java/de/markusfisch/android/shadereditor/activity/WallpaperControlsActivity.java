package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.LibraryLooks;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.StartedSnapshot;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.tuning.ControlValues;
import de.markusfisch.android.shadereditor.tuning.TunedPreparation;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * What Android opens as the settings of the wallpaper: the panel of its
 * shader's controls over a picture of the installed copy (SPEC 3.3 rule 7).
 * Done installs the copy with the values turned here, Back leaves it, and
 * the app's own values stay in both. Without controls, or without a copy,
 * the app's settings open in its place. A copy that is there is what the
 * service shows, whatever shader of the database is noted, also in
 * Android's preview while another app's wallpaper is still the active one.
 */
public class WallpaperControlsActivity extends AbstractSubsequentActivity
		implements ShaderView.AsWallpaper {
	private static final String TURNED = "turned";
	private static final String TURNED_OF = "turned_of";

	// The installed copy, its build and the controls of its picture; first:
	// the build that shows until they are uniforms.
	private record Installed(@Nullable WallpaperSnapshots.Snapshot snapshot,
			@Nullable Preparation author, @NonNull List<Control> controls,
			@Nullable Preparation first) {
	}

	private final ExecutorService builds =
			Executors.newSingleThreadExecutor();
	private final Adjusting.Host host = new Adjusting.Host() {
		@Override
		public void build(@NonNull Map<Control.Key, Control.Value> values,
				boolean open) {
			WallpaperControlsActivity.this.build(values, open);
		}

		@Override
		public boolean set(@NonNull Control.Key key,
				@NonNull Control.Value value) {
			since.put(key, value);
			if (uniforms == null || !uniforms.set(key, value)) {
				return false;
			}
			view.applyTuning();
			return true;
		}

		@Override
		public void setSpeed(float speed) {
			view.getEngine().setSpeed(speed);
		}

		@Override
		public void keep(@NonNull Adjusting.Shader shader,
				@NonNull List<Control> controls,
				@NonNull Map<Control.Key, Control.Value> values,
				@NonNull Runnable refused) {
			// Until Done, only here.
			turned = values;
		}
	};
	// What a finger set since a build was asked for.
	private final Map<Control.Key, Control.Value> since = new HashMap<>();
	private ShaderView view;
	private ControlPanel panel;
	// The copy the panel is of, once read, its build and its picture.
	@Nullable
	private WallpaperSnapshots.Snapshot shown;
	private final boolean ofLock = LiveWallpaper.picksLock();
	private Preparation author;
	private Object picture;
	@Nullable
	private Adjusting adjusting;
	@Nullable
	private ControlValues.Build uniforms;
	// What differs from the copy whose folder has this name.
	private Map<Control.Key, Control.Value> turned = Map.of();
	@Nullable
	private String turnedOf;
	private int asked;
	private boolean installing;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		if (!getResources().getBoolean(R.bool.project_mode)) {
			openSettings();
			finish();
			return;
		}
		setContentView(R.layout.activity_wallpaper_controls);
		SystemBarMetrics.initMainLayout(this, null);
		initToolbar(this);
		view = findViewById(R.id.preview);
		panel = findViewById(R.id.control_panel);
		panel.setCeiling(findViewById(R.id.content_frame));
		panel.setAuthorSaid(R.string.controls_before);
		if (state != null) {
			turnedOf = state.getString(TURNED_OF);
			turned = values(state.getBundle(TURNED));
		}
	}

	@Override
	protected void onStart() {
		super.onStart();
		view.onResume();
		// Another may have been chosen in the settings meanwhile.
		look();
	}

	@Override
	protected void onStop() {
		super.onStop();
		view.onPause();
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		if (panel != null) {
			// Before its window goes: a finger still on it lifts then, and
			// would have its value built.
			panel.close();
		}
		builds.shutdown();
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		if (adjusting != null) {
			// Also what a finger still moves.
			adjusting.rest();
		}
		Bundle values = new Bundle();
		for (Map.Entry<Control.Key, Control.Value> value : turned.entrySet()) {
			values.putDoubleArray(value.getKey().file() + "\n" +
					value.getKey().constant(), value.getValue().numbers());
		}
		state.putString(TURNED_OF, turnedOf);
		state.putBundle(TURNED, values);
	}

	@NonNull
	private static Map<Control.Key, Control.Value> values(@Nullable Bundle kept) {
		Map<Control.Key, Control.Value> values = new HashMap<>();
		if (kept != null) {
			for (String key : kept.keySet()) {
				int end = key.indexOf('\n');
				values.put(new Control.Key(ProjectPath.of(
						key.substring(0, end)), key.substring(end + 1)),
						Control.Value.of(kept.getDoubleArray(key)));
			}
		}
		return values;
	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		getMenuInflater().inflate(R.menu.activity_wallpaper_controls, menu);
		return true;
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		if (item.getItemId() == R.id.settings) {
			openSettings();
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	private void openSettings() {
		startActivity(new Intent(this, PreferencesActivity.class));
	}

	// What the preview shows that this was opened from.
	@NonNull
	private WallpaperSnapshots copies(@NonNull Projects projects) {
		return ofLock ? projects.lockScreen() : projects.wallpaper();
	}

	// Behind an install on its way, as of this screen before a turn.
	private void look() {
		WallpaperSnapshots.Snapshot before = shown;
		Map<Control.Key, Control.Value> values = turned;
		String of = turnedOf;
		Projects projects = new Projects(this);
		projects.onLibrary(library -> read(copies(projects).current(),
						before, values, of),
				problem -> new Installed(null, null, List.of(), null),
				this::show);
	}

	@NonNull
	private static Installed read(
			@Nullable WallpaperSnapshots.Snapshot snapshot,
			@Nullable WallpaperSnapshots.Snapshot before,
			@NonNull Map<Control.Key, Control.Value> values, @Nullable String of) {
		if (snapshot == null || before != null &&
				snapshot.folder().equals(before.folder())) {
			return new Installed(snapshot, null, List.of(), null);
		}
		Preparation author = Preparation.prepare(snapshot.files(),
				snapshot.entry(), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		return new Installed(snapshot, author, controls(snapshot, author),
				snapshot.folder().getName().equals(of)
						? ControlValues.prepare(author, snapshot.entry(),
								values, UniformTable.builtins())
						: author);
	}

	private void show(@NonNull Installed installed) {
		WallpaperSnapshots.Snapshot snapshot = installed.snapshot();
		if (isFinishing() || isDestroyed() || snapshot != null &&
				shown != null && snapshot.folder().equals(shown.folder())) {
			return;
		}
		List<Control> controls = installed.controls();
		if (controls.isEmpty()) {
			// Back from the settings it would only lead there again.
			if (shown == null) {
				openSettings();
			}
			finish();
			return;
		}
		if (shown != null) {
			panel.close();
		}
		String folder = snapshot.folder().getName();
		if (!folder.equals(turnedOf)) {
			turnedOf = folder;
			turned = Map.of();
		}
		shown = snapshot;
		author = installed.author();
		uniforms = null;
		name(snapshot);
		picture = StartedSnapshot.of(snapshot, author, null);
		if (picture == null) {
			picture = new Object();
		}
		view.setPlan(installed.first(), snapshot.quality(), picture, null);
		view.setFrameRateLimit(snapshot.frameRateLimit());
		adjusting = new Adjusting(host).runs(
				new Adjusting.Shader(folder, snapshot.entry()), controls,
				turned);
		float speed = snapshot.speed();
		for (Control control : controls) {
			if (control.kind() == Control.Kind.SPEED) {
				speed = (float) adjusting.value(control).number();
			}
		}
		view.getEngine().setSpeed(speed);
		adjusting.open();
		panel.open(adjusting, this::done);
	}

	// As the author's values, those the copy has: the speed is beside it.
	// None of its sound, which a wallpaper does not have, but its speed,
	// which is the picture's clock too (SPEC 3.3).
	@NonNull
	private static List<Control> controls(
			@NonNull WallpaperSnapshots.Snapshot snapshot,
			@NonNull Preparation author) {
		List<Control> controls = new ArrayList<>();
		RenderPlan plan = author.plan();
		if (plan == null) {
			return controls;
		}
		for (Control control : plan.controls()) {
			// A photo is chosen in the app: here it stays as it is.
			if (control.kind() == Control.Kind.PICTURE) {
				continue;
			}
			if (control.kind() == Control.Kind.SPEED ||
					isOfPicture(plan, control)) {
				controls.add(control.kind() == Control.Kind.SPEED
						? control.withAuthor(control.safe(
								Control.Value.of(snapshot.speed())).number())
						: control);
			}
		}
		return controls;
	}

	private static boolean isOfPicture(@NonNull RenderPlan plan,
			@NonNull Control control) {
		for (RenderPlan.Program program : plan.programs()) {
			if (TunedPreparation.reads(program, control.file())) {
				return true;
			}
		}
		return false;
	}

	// A main.frag is called as its folder is.
	private void name(@NonNull WallpaperSnapshots.Snapshot snapshot) {
		ProjectPath path = snapshot.origin() != null
				? snapshot.origin()
				: snapshot.entry();
		String folder = path.getFolder();
		String name = path.getFileName();
		if (name.equals(ProjectManifest.MAIN.toString())) {
			name = !folder.isEmpty()
					? folder.substring(folder.lastIndexOf('/') + 1)
					: snapshot.source() != null ? snapshot.source() : name;
		}
		setTitle(Naming.shown(name));
		ActionBar bar = getSupportActionBar();
		if (bar != null) {
			bar.setSubtitle(R.string.controls_wallpaper);
		}
	}

	private void build(@NonNull Map<Control.Key, Control.Value> values,
			boolean open) {
		int number = ++asked;
		since.clear();
		Preparation of = author;
		ProjectPath entry = shown.entry();
		builds.execute(() -> {
			ControlValues.Made made = ControlValues.prepare(of, entry, values,
					open, UniformTable.builtins());
			runOnUiThread(() -> {
				if (number != asked || isDestroyed()) {
					return;
				}
				uniforms = made.build();
				for (Map.Entry<Control.Key, Control.Value> value :
						since.entrySet()) {
					uniforms.set(value.getKey(), value.getValue());
				}
				view.continuePlan(made.preparation(), shown.quality(),
						picture, uniforms.tunings(), null);
			});
		});
	}

	private void done() {
		if (installing) {
			return;
		}
		if (!adjusting.anyChanged()) {
			finish();
			return;
		}
		installing = true;
		Projects projects = new Projects(this);
		projects.turnWallpaper(copies(projects), shown, turned,
				UniformTable.builtins(), problem -> {
			installing = false;
			if (problem == null) {
				LibraryLooks.showsInstalled(ofLock ? Copies.On.LOCK
						: Copies.On.HOME);
				finish();
			} else if (!isDestroyed()) {
				Message.show(this, getString(
						R.string.cannot_install_wallpaper,
						SaidWords.of(this, problem)));
				// Another may have been set meanwhile.
				look();
			}
		});
	}
}
