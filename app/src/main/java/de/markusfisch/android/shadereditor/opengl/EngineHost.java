package de.markusfisch.android.shadereditor.opengl;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LifecycleOwner;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.hardware.CameraListener;
import de.markusfisch.android.shadereditor.hardware.Loudspeaker;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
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

	// The samples a second of the microphone and of a shader's sound.
	default int soundRate() {
		return Loudspeaker.rate(context());
	}

	// False when this host cannot ask.
	boolean onNotificationAccessNeeded();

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
