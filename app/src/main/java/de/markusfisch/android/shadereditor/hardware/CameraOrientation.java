package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;

/**
 * A shader computes st = cameraAddent + uv * cameraOrientation, uv from 0
 * at the bottom left to 1 at the top right of the view, and st addresses
 * the camera buffer as the sensor delivers it, row zero first: the image
 * shows upright and unmirrored. The view's 0..1 covers the largest centred
 * part of the upright buffer that has the view's aspect ratio, as
 * ImageView's centerCrop does, so nothing is stretched.
 */
final class CameraOrientation {
	private CameraOrientation() {
	}

	// sensorDegrees turns the sensor image upright in the natural
	// orientation, clockwise; displayRotation is a Surface.ROTATION_*;
	// bufferWidth and bufferHeight are the buffer as the sensor delivers it,
	// viewWidth and viewHeight the picture the shader draws; matrix gets
	// the mat2 in column-major order.
	static void compute(
			int sensorDegrees,
			boolean front,
			int displayRotation,
			int bufferWidth,
			int bufferHeight,
			int viewWidth,
			int viewHeight,
			@NonNull float[] matrix,
			@NonNull float[] addent) {
		// The clockwise rotation that makes the buffer upright on this
		// display. A front lens looks the other way, so it sees the device
		// turn the other way round.
		int displayDegrees = displayRotation * 90;
		int degrees = front
				? sensorDegrees + displayDegrees
				: sensorDegrees - displayDegrees;
		int quarter = ((degrees / 90) % 4 + 4) % 4;
		int cos = quarter == 0 ? 1 : quarter == 2 ? -1 : 0;
		int sin = quarter == 1 ? 1 : quarter == 3 ? -1 : 0;
		// st = addent + (cos * u - sin * v, -sin * u - cos * v)
		float m0 = cos;
		float m1 = -sin;
		float m2 = -sin;
		float m3 = -cos;
		float a0 = (1 - cos + sin) * .5f;
		float a1 = (1 + sin + cos) * .5f;
		// The upright buffer's aspect, against the view's: the one that is
		// wider than the other is cut at both sides.
		boolean turned = (quarter & 1) == 1;
		double uprightWidth = turned ? bufferHeight : bufferWidth;
		double uprightHeight = turned ? bufferWidth : bufferHeight;
		double wider = viewWidth * uprightHeight - viewHeight * uprightWidth;
		float kx = 1f;
		float ky = 1f;
		if (wider < 0) {
			kx = (float) (viewWidth * uprightHeight / (viewHeight * uprightWidth));
		} else if (wider > 0) {
			ky = (float) (viewHeight * uprightWidth / (viewWidth * uprightHeight));
		}
		// uv covers the middle kx by ky of the upright 0..1.
		float cx = (1 - kx) * .5f;
		float cy = (1 - ky) * .5f;
		matrix[0] = m0 * kx;
		matrix[1] = m1 * ky;
		matrix[2] = m2 * kx;
		matrix[3] = m3 * ky;
		addent[0] = a0 + m0 * cx + m1 * cy;
		addent[1] = a1 + m2 * cx + m3 * cy;
	}
}