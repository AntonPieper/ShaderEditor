package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

public class ReadBackTest {
	private boolean maps = true;
	private final FakeGlDevice device = new FakeGlDevice() {
		@Override
		ByteBuffer mapBuffer(int buffer, int size) {
			return maps ? super.mapBuffer(buffer, size) : null;
		}
	};
	private final ReadBack back = new ReadBack(device);

	private GlTexture2D texture(float... texels) {
		var texture = device.createTexture2D();
		texture.setSize(texels.length / 4, 1);
		device.texels.put(texture.getId(), texels);
		return texture;
	}

	private static ReadBack.Part part(GlTexture2D texture, Format format) {
		return new ReadBack.Part(texture, 0, 0, 0, texture.getWidth(), 1,
				format);
	}

	@Test
	public void partsLieOneBehindTheOther() {
		back.ask(List.of(part(texture(1, 0, 1, 0), Format.RGBA8),
				part(texture(1, 2, 3, 4), Format.R16F)));
		assertTrue(back.isThere());
		var bytes = back.map();
		assertNotNull(bytes);
		assertEquals(4 + 16, bytes.remaining());
		assertEquals(-1, bytes.get(0));
		assertEquals(4f, bytes.getFloat(4 + 12), 0f);
		assertTrue(back.done(true));
		assertEquals(0, back.underWay());
		assertTrue(device.readBuffers.isEmpty());
	}

	@Test
	public void nothingIsThereBeforeItsFencePasses() {
		assertFalse(back.isThere());
		device.fencesPass = false;
		assertNull(back.askPixel(texture(1, 2, 3, 4)));
		assertNull(back.takePixel());
		assertEquals(1, back.underWay());
		device.fencesPass = true;
		assertNotNull(back.takePixel());
		assertNull(back.takePixel());
		assertTrue(device.readBuffers.isEmpty());
	}

	@Test
	public void whatCannotBeMappedIsPassedOver() {
		back.askPixel(texture(1, 2, 3, 4));
		back.askPixel(texture(5, 6, 7, 8));
		maps = false;
		assertNull(back.takePixel());
		assertEquals(0, back.underWay());
		assertTrue(device.readBuffers.isEmpty());
	}

	// Android 6 cannot ask, so it waits, and has the same.
	@Test
	public void aPixelReadAtOnceIsTheSame() {
		var pixel = texture(1, 2, 3, 4);
		back.askPixel(pixel);
		var later = back.takePixel();
		device.copiesTexels = false;
		assertArrayEquals(later, back.askPixel(pixel));
		assertEquals(0, back.underWay());
	}
}
