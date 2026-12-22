package de.markusfisch.android.shadereditor.community;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The one place that decides whether a text is the address of a shader's
 * page on the site, and which shader. The text comes from strangers: a
 * link in a browser, a chat, a page that tries something. Only the exact
 * address the pages have is taken, <code>shaders/&lt;author&gt;/&lt;name&gt;/</code>
 * under the top of the site, https, no more: no user, port, query or
 * fragment, no other words around it, and an id of the form the build
 * makes (FORMAT.md). Whether the site knows the shader is not asked here.
 */
public final class ShaderLink {
	// What the build lets an author be called.
	private static final Pattern AUTHOR = Pattern.compile(
			"[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?");
	private static final int LONGEST = 2048;

	private ShaderLink() {
	}

	/**
	 * The id of the shader that text is the page of, or null for any
	 * other text.
	 *
	 * @param root the top of the site, as {@link Address#root} gives it
	 */
	public static String idOf(URI root, String text) {
		if (text == null || text.length() > LONGEST) {
			return null;
		}
		URI uri;
		try {
			uri = new URI(text.trim());
		} catch (URISyntaxException e) {
			return null;
		}
		String path = uri.getRawPath();
		String top = root.getRawPath() + "shaders/";
		if (!"https".equalsIgnoreCase(uri.getScheme()) ||
				uri.getHost() == null ||
				!uri.getHost().equalsIgnoreCase(root.getHost()) ||
				uri.getPort() != -1 || uri.getRawUserInfo() != null ||
				uri.getRawQuery() != null || uri.getRawFragment() != null ||
				path == null || !path.startsWith(top)) {
			return null;
		}
		String[] parts = path.substring(top.length()).split("/", -1);
		if (parts.length == 3 && parts[2].isEmpty()) {
			parts = new String[]{parts[0], parts[1]};
		}
		if (parts.length != 2) {
			return null;
		}
		String author = decoded(parts[0]);
		String name = unfolded(decoded(parts[1]));
		if (author == null || name == null ||
				!AUTHOR.matcher(author).matches() || name.isEmpty() ||
				name.startsWith(".") || !name.equals(name.strip()) ||
				name.indexOf('/') > -1 ||
				name.indexOf('\\') > -1) {
			return null;
		}
		String id = author + "/" + name;
		// No control or direction character, nothing cut or trimmed.
		return Index.clean(id, Index.ID).equals(id) ? id : null;
	}

	// The characters the escapes of part stand for, which must be UTF-8.
	private static String decoded(String part) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		for (int i = 0; i < part.length(); ) {
			int c = part.codePointAt(i);
			if (c == '%') {
				bytes.write(Integer.parseInt(part.substring(i + 1, i + 3),
						16));
				i += 3;
			} else {
				byte[] own = new String(Character.toChars(c))
						.getBytes(StandardCharsets.UTF_8);
				bytes.write(own, 0, own.length);
				i += Character.charCount(c);
			}
		}
		try {
			return StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
		} catch (CharacterCodingException e) {
			return null;
		}
	}

	// Name as the id has it, or null if a "~" is none of the pages': they
	// write % # ~ and the dot of a name that ends in .html so (format/
	// addresses.ts of the site).
	private static String unfolded(String name) {
		if (name == null) {
			return null;
		}
		StringBuilder id = new StringBuilder();
		for (int i = 0; i < name.length(); ++i) {
			char c = name.charAt(i);
			if (c != '~') {
				id.append(c);
				continue;
			}
			String character = switch (name.substring(i + 1,
					Math.min(i + 3, name.length()))) {
				case "25" -> "%";
				case "23" -> "#";
				case "7E" -> "~";
				case "2E" -> ".";
				default -> null;
			};
			if (character == null) {
				return null;
			}
			id.append(character);
			i += 2;
		}
		return id.toString();
	}
}
