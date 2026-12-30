package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// The PNG of what was read off the screen.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ScreenPictureTest {
	@Test
	public void itStandsTheRightWayUpAndIsOpaque() {
		// As readPixels() gives it: R, G, B, A bytes, the bottom row first.
		var bytes = new byte[]{(byte) 255, 0, 0, 0, 0, 0, (byte) 255, 0};
		var rgba = new int[2];
		ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
				.get(rgba);
		byte[] png = ShaderRenderPipeline.encodeScreen(rgba, 1, 2);
		var picture = BitmapFactory.decodeByteArray(png, 0, png.length);
		assertEquals(Color.BLUE, picture.getPixel(0, 0));
		assertEquals(Color.RED, picture.getPixel(0, 1));
	}
}
