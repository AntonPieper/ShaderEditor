package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

interface UniformOutput {
	void setInt(int value);

	void setIvec2(int x, int y);

	void setFloat(float value);

	void setVec2(float x, float y);

	void setVec3(float x, float y, float z);

	void setVec4(float x, float y, float z, float w);

	void setVec3Array(@NonNull float[] values, int count);

	void setVec4Array(@NonNull float[] values, int count);

	// What a list of readings gives into this: what a frame draws, which it
	// takes; what a frame would draw; or what the frame drew last.
	enum Lists {
		TAKE, LOOK, LAST
	}

	default Lists lists() {
		return Lists.TAKE;
	}

	// Column by column.
	void setMat2(@NonNull float[] values);

	// Column by column.
	void setMat3(@NonNull float[] values);
}
