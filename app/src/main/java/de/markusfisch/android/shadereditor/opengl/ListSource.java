package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ListWords;

// A source of a list other than the touches: what came, for each file to
// read at its own pace (SPEC 3.2.1).
interface ListSource extends UniformSource {
	@NonNull
	Readings readings();

	// How far this frame reads.
	@NonNull
	Readings.Snapshot snapshot();

	@NonNull
	static UniformSource.Key<ListSource> key(@NonNull String word) {
		return ListWords.NOTIFICATIONS.equals(word) ? NotificationEvents.KEY
				: ListWords.BATTERY.equals(word) ? BatteryReadings.KEY
				: ListWords.CAMERAS.contains(word)
				? new CameraExposures.Key(word)
				: new SensorList.Key(word);
	}
}
