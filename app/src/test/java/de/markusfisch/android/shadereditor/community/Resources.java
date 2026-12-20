package de.markusfisch.android.shadereditor.community;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Small copies of the files of the live site, in test resources. */
final class Resources {
	private Resources() {
	}

	static String text(String name) {
		return new String(bytes(name), StandardCharsets.UTF_8);
	}

	static byte[] bytes(String name) {
		try (InputStream in = Resources.class.getClassLoader()
				.getResourceAsStream("community/" + name)) {
			if (in == null) {
				throw new AssertionError("No resource " + name);
			}
			return in.readAllBytes();
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}
}
