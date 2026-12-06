package de.markusfisch.android.shadereditor.project.shadertoy;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The id of a shader on ShaderToy, read from a link to its page, such
 * as https://www.shadertoy.com/view/4cVSRw, or to its embedded view,
 * or given as it is.
 */
public final class ShaderToyLink {
	// The page of a shader; what follows the id is not part of it.
	private static final Pattern PAGE = Pattern.compile(
			"(?i)(?<![\\w.])(?:https?://)?(?:www\\.)?shadertoy\\.com/" +
					"(?:view|embed)/([a-z0-9]{1,16})(?![a-z0-9])");
	private static final Pattern REST = Pattern.compile("(?:[/?#]\\S*)?");
	// An id alone, as ShaderToy makes them.
	private static final Pattern ID = Pattern.compile("[A-Za-z0-9]{6}");

	private ShaderToyLink() {
	}

	/**
	 * The id of what a user typed: a link to the page of a shader or
	 * an id alone. Null for anything else.
	 */
	public static String id(String text) {
		String typed = text.trim();
		if (ID.matcher(typed).matches()) {
			return typed;
		}
		Matcher page = PAGE.matcher(typed);
		return page.lookingAt() && REST.matcher(typed)
				.region(page.end(), typed.length()).matches()
				? page.group(1)
				: null;
	}

	/**
	 * The id of the shader whose page text, shared by another app,
	 * links to; null when it does not, or when it is code, which may
	 * name its page in a comment: code has braces or semicolons, a
	 * shared link has none.
	 */
	public static String shared(String text) {
		if (text.indexOf('{') > -1 || text.indexOf(';') > -1) {
			return null;
		}
		Matcher page = PAGE.matcher(text);
		return page.find() ? page.group(1) : null;
	}

	/** The address of the page of the shader with id. */
	public static String page(String id) {
		return "https://www.shadertoy.com/view/" + id;
	}
}
