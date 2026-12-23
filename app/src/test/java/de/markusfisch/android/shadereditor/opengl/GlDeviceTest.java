package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.legacy.CubemapAtlas;

public class GlDeviceTest {
	@Test
	public void acceptsSixSquareFaces() {
		assertEquals(1, CubemapAtlas.faceSize(2, 3));
		assertEquals(512, CubemapAtlas.faceSize(1024, 1536));
	}

	@Test
	public void rejectsWrongTextureTypeAndPartialFaces() {
		assertEquals(0, CubemapAtlas.faceSize(512, 512));
		assertEquals(0, CubemapAtlas.faceSize(1023, 1536));
		assertEquals(0, CubemapAtlas.faceSize(1024, 1535));
		assertEquals(0, CubemapAtlas.faceSize(1024, 1537));
		assertEquals(0, CubemapAtlas.faceSize(0, 0));
	}
}
