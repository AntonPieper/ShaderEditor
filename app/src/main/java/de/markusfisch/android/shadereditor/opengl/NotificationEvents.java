package de.markusfisch.android.shadereditor.opengl;

import android.content.Context;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.service.NotificationList;
import de.markusfisch.android.shadereditor.service.NotificationService;

// The notifications that come and go, rows as a touch's: colour, ongoing,
// 4 * number + what, seconds (SPEC 3.2.1).
final class NotificationEvents
		implements ListSource, NotificationList.Listener {
	static final String WORD = ListWords.NOTIFICATIONS;
	static final UniformSource.Key<ListSource> KEY = NotificationEvents::new;

	private final Readings readings =
			new Readings(2, NotificationList.MOST, true);
	private final Readings.Snapshot snapshot = new Readings.Snapshot();
	private Context context;
	private UniformSources sources;

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		this.sources = sources;
		if (!host.hasNotifications()) {
			readings.setMissing(true);
			return;
		}
		context = host.context();
		// It asks for the access, and says where it is off.
		sources.start(SystemSources.Notifications.KEY);
		retry();
		NotificationList.add(this);
	}

	@Override
	public void stop() {
		NotificationList.remove(this);
	}

	@Override
	public void retry() {
		if (context != null) {
			readings.setMissing(
					NotificationService.isPermissionRequired(context));
		}
	}

	@Override
	public void update(long now) {
		readings.snapshot(snapshot);
	}

	// The number is a finger's place, and THERE, COMES and GOES are too.
	@Override
	public void row(int number, int what, int colour, boolean ongoing) {
		readings.add(number, what,
				new float[]{colour & 0xffffff, ongoing ? 1 : 0},
				System.nanoTime());
	}

	@Override
	public void changed() {
		retry();
		sources.changed();
	}

	@NonNull
	@Override
	public Readings readings() {
		return readings;
	}

	@NonNull
	@Override
	public Readings.Snapshot snapshot() {
		return snapshot;
	}
}
