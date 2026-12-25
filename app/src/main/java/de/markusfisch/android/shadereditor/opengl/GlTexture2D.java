package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.RenderPlan;

final class GlTexture2D implements GlTexture {
	private int id;
	private int width;
	private int height;
	// What its parameters were set to sample with last, or null.
	@Nullable
	private RenderPlan.Sampling sampling;
	// The mip levels GL reads of it, of those a pass drew.
	private int first;
	private int last;
	// Whether it holds whole numbers, which only a usampler2D reads.
	private boolean whole;
	// Counts what was drawn into it as the output of a pass.
	private int picture;
	// Whether its mipmaps are made, so a mipmap filter samples it.
	private boolean mipmaps;
	// The buffer that has what a rule file wrote, 0 for a picture. The
	// texture gets it only when somebody looks (GlDevice.showValues).
	private int values;

	GlTexture2D(int id) {
		this.id = id;
	}

	@Override
	public int getId() {
		return id;
	}

	@Override
	public int getTarget() {
		return GLES20.GL_TEXTURE_2D;
	}

	@Override
	public int getWidth() {
		return width;
	}

	@Override
	public int getHeight() {
		return height;
	}

	@Override
	public boolean isValid() {
		return id != 0;
	}

	@Nullable
	RenderPlan.Sampling sampling() {
		return sampling;
	}

	void setSampling(@Nullable RenderPlan.Sampling sampling) {
		this.sampling = sampling;
	}

	boolean isWhole() {
		return whole;
	}

	void setWhole(boolean whole) {
		this.whole = whole;
	}

	int values() {
		return values;
	}

	void setValues(int values) {
		this.values = values;
	}

	int picture() {
		return picture;
	}

	// It holds another picture from now on.
	void newPicture() {
		++picture;
	}

	// The largest level GL reads of it.
	int firstLevel() {
		return first;
	}

	boolean hasMipmaps() {
		return mipmaps;
	}

	void setMipmaps(boolean mipmaps) {
		this.mipmaps = mipmaps;
	}

	// Whether these are others than before, which GL is to be told.
	boolean setLevels(int first, int last) {
		boolean changed = this.first != first || this.last != last;
		this.first = first;
		this.last = last;
		return changed;
	}

	void setSize(int width, int height) {
		this.width = width;
		this.height = height;
	}

	@Override
	public void invalidate() {
		id = 0;
		width = 0;
		height = 0;
		sampling = null;
		mipmaps = false;
		values = 0;
	}
}
