package de.markusfisch.android.shadereditor.opengl;

import android.content.Context;
import android.media.AudioManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LifecycleOwner;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.hardware.CameraListener;
import de.markusfisch.android.shadereditor.hardware.Loudspeaker;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.PlaybackCapture;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;

public interface EngineHost {
	@NonNull
	Context context();

	// Asks the user for a missing permission, once while the app runs,
	// and calls granted or denied on the main thread with the answer;
	// denied when the user was asked before. After denied, it calls
	// granted when it sees the permission granted later, as when the
	// user comes back from the settings. Returns false when it is
	// missing and this host cannot ask, such as a service without UI.
	boolean onPermissionNeeded(@NonNull String permission,
			@NonNull Runnable granted, @NonNull Runnable denied);

	// The microphone a shader reads: the device's, unless a test says other.
	@NonNull
	default MicInputListener.Opener microphone() {
		return MicInputListener.device(context());
	}

	// What the phone plays, read where hasPlayback().
	@NonNull
	default MicInputListener.Opener playback() {
		return new PlaybackCapture(context());
	}

	// False where a shader hears silence instead, permission or not.
	default boolean hasMicrophone() {
		return true;
	}

	// Whether listener hears from here what it is to hear, and not from
	// microphone() or playback().
	default boolean feeds(@NonNull MicInputListener listener) {
		return false;
	}

	// False on a host that has no such source, as a web page.
	default boolean hasPlayback() {
		return true;
	}

	// Whether the media volume is 0, where playback() gives silence.
	default boolean isMediaSilent() {
		var audio = (AudioManager) context().getSystemService(
				Context.AUDIO_SERVICE);
		return audio != null &&
				audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
	}

	// Whether an app plays music, heard or not.
	default boolean isMusicActive() {
		var audio = (AudioManager) context().getSystemService(
				Context.AUDIO_SERVICE);
		return audio != null && audio.isMusicActive();
	}

	// As onPermissionNeeded for RECORD_AUDIO, which Android asks for to
	// read what the phone plays: the person is told why first.
	default boolean onPlaybackPermissionNeeded(@NonNull Runnable granted,
			@NonNull Runnable denied) {
		return onPermissionNeeded(android.Manifest.permission.RECORD_AUDIO,
				granted, denied);
	}

	// The camera a shader reads, unless a test says other.
	@NonNull
	default CameraListener camera(int textureId, int facing, int width,
			int height, int deviceRotation) {
		return new CameraListener(textureId, facing, width, height,
				deviceRotation, context());
	}

	// What a shader's sound is heard through, at soundRate().
	@NonNull
	default SoundPlayer.Opener speaker() {
		return new Loudspeaker(context());
	}

	@NonNull
	default Song.Opener songs() {
		return SongDecoder::open;
	}

	// The samples a second of the microphone and of a shader's sound.
	default int soundRate() {
		return Loudspeaker.rate(context());
	}

	// False when this host cannot ask.
	boolean onNotificationAccessNeeded();

	// False where there are no notifications to list, as on a web page.
	default boolean hasNotifications() {
		return true;
	}

	// False where there is no battery to read, as on a web page.
	default boolean hasBattery() {
		return true;
	}

	@NonNull
	default Weather weather() {
		return Weather.NONE;
	}

	@Nullable
	LifecycleOwner cameraOwner();

	// How wide the picture a shader leaves is, see ThumbnailCut.
	default int thumbnailWidth() {
		return ThumbnailCut.WIDTH;
	}

	// Encodes the pictures taken of a running shader, off the GL thread.
	@NonNull
	default Executor thumbnailEncoder() {
		return Runnable::run;
	}

	// How the screen is turned, a Surface.ROTATION_*.
	default int screenTurn() {
		return 0;
	}

	// What lies over the picture, in pixels of its surface from the left,
	// bottom, right and top edge; all 0 where a host tells nothing.
	@NonNull
	default int[] covered() {
		return new int[4];
	}

	// Calls changed on the main thread when covered() is other than it was,
	// until what returns runs. Any thread.
	@NonNull
	default Runnable watchCovered(@NonNull Runnable changed) {
		return () -> {
		};
	}

	// Whether the picture is drawn as a live wallpaper.
	default boolean isWallpaper() {
		return false;
	}

	// The frames nanoTime() makes a second, 0 where they are to be counted.
	default float clockRate() {
		return 0;
	}

	// What startRandom is from the next start on.
	default float startRandom() {
		return (float) Math.random();
	}

	// The frames the screen shows a second.
	default float refreshRate() {
		return 60f;
	}

	@NonNull
	default SensorRegistry sensors() {
		return SensorRegistry.of(context());
	}

	// Any thread: the clock frames are timed by.
	default long nanoTime() {
		return System.nanoTime();
	}

	@NonNull
	default WallClock wallClock() {
		return System::currentTimeMillis;
	}
}
