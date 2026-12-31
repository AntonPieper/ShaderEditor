package de.markusfisch.android.shadereditor.hardware;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;

// What the camera says of each picture it took, found for the pictures that
// came into the texture by their time stamps, which Android makes the same
// in both. The camera tells on a thread of its own, before or after the
// picture is there.
final class Exposures extends CameraCaptureSession.CaptureCallback {
	// What was told and has no picture: a slow shader skips many, at 30 a
	// second those of 17 seconds.
	static final int MOST_TOLD = 512;
	// Pictures nothing was told of. After so many it will not come.
	static final int MOST_WAITING = 8;

	private record Told(long stamp, float seconds, float iso) {
	}

	private final ArrayDeque<Told> told = new ArrayDeque<>();
	private final ArrayDeque<Long> waiting = new ArrayDeque<>();

	@Override
	public void onCaptureCompleted(@NonNull CameraCaptureSession session,
			@NonNull CaptureRequest request,
			@NonNull TotalCaptureResult result) {
		Long stamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
		if (stamp != null) {
			tell(stamp, result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
					result.get(CaptureResult.SENSOR_SENSITIVITY),
					// Android 6 knows of no boost.
					Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
							? result.get(CaptureResult
									.CONTROL_POST_RAW_SENSITIVITY_BOOST)
							: null);
		}
	}

	// A camera may tell none of the three; boost is in hundredths.
	synchronized void tell(long stamp, @Nullable Long nanos,
			@Nullable Integer iso, @Nullable Integer boost) {
		if (told.size() == MOST_TOLD) {
			told.removeFirst();
		}
		told.addLast(new Told(stamp,
				nanos != null && nanos > 0 ? nanos / 1e9f : -1,
				iso == null || iso <= 0 ? -1
						: boost == null || boost <= 0 ? iso
						: iso * (boost / 100f)));
	}

	// A picture came into the texture.
	synchronized void picture(long stamp) {
		waiting.addLast(stamp);
	}

	// Gives rows one for each picture, in their order, -1 for what is not
	// known. last: no more is told. Returns how many still wait.
	synchronized int take(boolean last, @NonNull CameraListener.Rows rows) {
		while (!waiting.isEmpty()) {
			long stamp = waiting.getFirst();
			Told found = null;
			for (var one : told) {
				if (one.stamp == stamp) {
					found = one;
				}
			}
			// The camera tells in the order it took them.
			if (found == null && !last && waiting.size() <= MOST_WAITING &&
					(told.isEmpty() || told.getLast().stamp < stamp)) {
				break;
			}
			waiting.removeFirst();
			rows.row(stamp, found != null ? found.seconds : -1,
					found != null ? found.iso : -1);
		}
		return waiting.size();
	}
}
