package de.markusfisch.android.shadereditor.git;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/** An address of a repository as typed: github.com/a/b or https://… */
public record Address(String url, String host, String folder) {
	public enum Problem { NOT_AN_ADDRESS, NOT_HTTPS }

	// user@host:path, as ssh takes it.
	private static final Pattern SCP = Pattern.compile("[^/:]+@[^/:]+:.*");
	private static final Pattern HOST =
			Pattern.compile("[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+");

	public static final class Refused extends Exception {
		public final Problem problem;

		Refused(Problem problem) {
			this.problem = problem;
		}
	}

	public static Address of(String typed) throws Refused {
		String text = typed.trim();
		int scheme = text.indexOf("://");
		if (scheme >= 0
				? !text.substring(0, scheme).equalsIgnoreCase("https")
				: SCP.matcher(text).matches()) {
			throw new Refused(Problem.NOT_HTTPS);
		}
		text = "https://" + text.substring(scheme < 0 ? 0 : scheme + 3);
		while (text.endsWith("/")) {
			text = text.substring(0, text.length() - 1);
		}
		URI uri;
		try {
			uri = new URI(text);
		} catch (URISyntaxException e) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		String authority = uri.getRawAuthority();
		String path = uri.getPath();
		if (authority == null || path == null || uri.getRawQuery() != null ||
				uri.getRawFragment() != null) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		// Not getHost(), which is null for a name in another script.
		String host = authority.substring(authority.indexOf('@') + 1)
				.replaceFirst(":\\d+$", "").toLowerCase(Locale.ROOT);
		String folder = folderOf(path);
		if (!HOST.matcher(host).matches() || folder.isEmpty()) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		return new Address(text, host, folder);
	}

	/** The folder git clone would make for what is typed so far. */
	public static String folderOf(String typed) {
		String text = bare(typed);
		int cut = Math.max(text.lastIndexOf('/'), text.lastIndexOf(':'));
		// A host alone names no folder yet.
		return cut < 0 ? "" : text.substring(cut + 1);
	}

	// Without the scheme, closing slashes and the .git of a repository.
	private static String bare(String address) {
		String text = address.trim();
		int scheme = text.indexOf("://");
		text = text.substring(scheme < 0 ? 0 : scheme + 3);
		while (text.endsWith("/")) {
			text = text.substring(0, text.length() - 1);
		}
		if (text.endsWith("/.git")) {
			return text.substring(0, text.length() - 5);
		}
		return text.endsWith(".git")
				? text.substring(0, text.length() - 4)
				: text;
	}

	/** An address as the line under the path shows it. */
	public static String shown(String url) {
		String text = bare(url);
		if (!url.contains("://")) {
			return text;
		}
		// Without the name and password it may hold.
		int slash = text.indexOf('/');
		return text.substring(1 + text.lastIndexOf('@',
				slash < 0 ? text.length() : slash));
	}
}
