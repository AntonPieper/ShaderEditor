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
	// The mip levels a pass draws itself; 1 also where GL makes them.
	private int levels = 1;
	// The levels read from the next bind on, and those GL knows of: a
	// setting of the texture, so it is the same for whoever reads it.
	private int first;
	private int last;
	private int boundFirst;
	private int boundLast;
	// Whether its mipmaps are made, so a mipmap filter samples it.
	private boolean mipmaps;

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

	boolean hasMipmaps() {
		return mipmaps;
	}

	void setMipmaps(boolean mipmaps) {
		this.mipmaps = mipmaps;
	}

	void setLevels(int levels) {
		this.levels = levels;
		readLevels(0, levels - 1);
		boundFirst = first;
		boundLast = last;
	}

	// The first of them is lod 0 to who reads it.
	void readLevels(int first, int last) {
		this.first = first;
		this.last = last;
	}

	void readAllLevels() {
		readLevels(0, levels - 1);
	}

	int firstLevel() {
		return first;
	}

	int lastLevel() {
		return last;
	}

	// Whether GL is to be told of them, which the caller does.
	boolean takeLevels() {
		boolean changed = first != boundFirst || last != boundLast;
		boundFirst = first;
		boundLast = last;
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
	}
}
