package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

final class FrameInputs {
	static final int MAX_POINTERS = 10;

	final float[] pointers = new float[MAX_POINTERS * 3];
	float time;
	float runtime;
	// On the clock of the wall; the timeDelta of a shader is that much
	// of it at the speed of the clock, which time has been counted with.
	float timeDelta;
	float speed = 1f;
	// How much of the real time since the frame before time went on by, see
	// FilmClock.
	float pace = 1f;
	float frameRate;
	int frame;
	float fTimeMax;
	int surfaceWidth;
	int surfaceHeight;
	float width;
	float height;
	// Of the whole picture, whatever size the pass that reads it has.
	float screenWidth;
	float screenHeight;
	float touchX;
	float touchY;
	float touchStartX;
	float touchStartY;
	// Whether a touch began since the frame before.
	boolean touchBegan;
	float mouseX;
	float mouseY;
	// The last lifted of these left since the frame before: they are here
	// once more.
	int pointerCount;
	int lifted;
	// Whether a finger is still down.
	boolean down;
	float offsetX;
	float offsetY;
	float startRandom;
	// How many touches had begun when it was filled.
	int touches;
	// Of a sound the first of the block, of a picture the one heard now.
	int soundPosition;
	// The mip level of its target a pass draws.
	int level;
	// Where the window of a world is, and how far it went since the frame
	// before, in pixels of the pass.
	int originX;
	int originY;
	int movedX;
	int movedY;
	// What fingers did, up to placed; see Readings.
	Readings places;
	final Readings.Snapshot placed = new Readings.Snapshot();
	// The paused frame that is drawn again, which has the rows it had.
	boolean again;
	// The first run of a pass in this frame, which alone gets rows, and
	// whether it draws on reset only, before the frame.
	boolean first = true;
	boolean begins;
	// Whether a list had rows since this was cleared, drawn or only looked
	// at: the next one has not.
	boolean listed;
	// Which write of the builtins this is, so that the two uniforms of a
	// list are worked out together.
	long write;

	// Appends fingers, x and y as shares of the picture and size, as far
	// as there is room.
	void add(@NonNull float[] fingers) {
		for (int i = 0; i < fingers.length && pointerCount < MAX_POINTERS;
				i += 3, ++pointerCount) {
			pointers[pointerCount * 3] = fingers[i] * width;
			pointers[pointerCount * 3 + 1] = fingers[i + 1] * height;
			pointers[pointerCount * 3 + 2] = fingers[i + 2];
		}
	}

	// Takes a frame of the project render size as a pass of this size
	// sees it: its resolution, with pixel positions scaled to it.
	void scale(@NonNull FrameInputs project, int width, int height) {
		float sx = project.width > 0 ? width / project.width : 1;
		float sy = project.height > 0 ? height / project.height : 1;
		time = project.time;
		runtime = project.runtime;
		timeDelta = project.timeDelta;
		speed = project.speed;
		pace = project.pace;
		frameRate = project.frameRate;
		frame = project.frame;
		fTimeMax = project.fTimeMax;
		surfaceWidth = project.surfaceWidth;
		surfaceHeight = project.surfaceHeight;
		this.width = width;
		this.height = height;
		screenWidth = project.screenWidth;
		screenHeight = project.screenHeight;
		touchX = project.touchX * sx;
		touchY = project.touchY * sy;
		touchStartX = project.touchStartX * sx;
		touchStartY = project.touchStartY * sy;
		touchBegan = project.touchBegan;
		mouseX = project.mouseX;
		mouseY = project.mouseY;
		pointerCount = project.pointerCount;
		lifted = project.lifted;
		down = project.down;
		for (int i = 0, end = pointerCount * 3; i < end; i += 3) {
			pointers[i] = project.pointers[i] * sx;
			pointers[i + 1] = project.pointers[i + 1] * sy;
			pointers[i + 2] = project.pointers[i + 2];
		}
		offsetX = project.offsetX;
		offsetY = project.offsetY;
		startRandom = project.startRandom;
		soundPosition = project.soundPosition;
		places = project.places;
		if (places != null) {
			placed.set(project.placed);
		}
	}
}
