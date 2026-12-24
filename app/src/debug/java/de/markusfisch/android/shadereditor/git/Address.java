package de.markusfisch.android.shadereditor.git;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * An address of a repository as typed: github.com/a/b, https://…, or for a
 * key git@github.com:a/b and ssh://…. What repository names is the same for
 * every way to write an address over ssh, whatever its user.
 */
public record Address(String url, String host, String repository,
		boolean ssh) {
	public enum Problem { NOT_AN_ADDRESS, OTHER_SCHEME }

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
		int end = text.indexOf("://");
		boolean scp = end < 0 && SCP.matcher(text).matches();
		String scheme = scp ? "ssh" : end < 0 ? "https"
				: text.substring(0, end).toLowerCase(Locale.ROOT);
		boolean ssh = scheme.equals("ssh");
		if (!ssh && !scheme.equals("https")) {
			throw new Refused(Problem.OTHER_SCHEME);
		}
		text = text.substring(end < 0 ? 0 : end + 3);
		while (text.endsWith("/")) {
			text = text.substring(0, text.length() - 1);
		}
		URI uri;
		try {
			uri = new URI(scheme + "://" +
					(scp ? text.replaceFirst(":/*", "/") : text));
		} catch (URISyntaxException e) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		String authority = uri.getRawAuthority();
		String path = uri.getPath();
		if (authority == null || path == null || uri.getRawQuery() != null ||
				uri.getRawFragment() != null) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		int at = authority.lastIndexOf('@');
		// Not getHost(), which is null for a name in another script.
		String place = authority.substring(at + 1).toLowerCase(Locale.ROOT);
		String host = place.replaceFirst(":\\d+$", "");
		// Over ssh the key signs in, never a password.
		if (!HOST.matcher(host).matches() || folderOf(path).isEmpty() ||
				ssh && at >= 0 && authority.substring(0, at).contains(":")) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		return new Address(scp ? text
				: scheme + "://" + (ssh && at < 0 ? "git@" : "") + text, host,
				(ssh ? place.replaceFirst(":22$", "") : place) + bare(path),
				ssh);
	}

	/** The same repository of the same host, over ssh. */
	Address overSsh() throws Refused {
		return ssh ? this : of("git@" + host + ":" + path().substring(1));
	}

	/** The host by the name people know it by. */
	String forge() {
		return host.equals("github.com") ? "GitHub" : host;
	}

	/** Where a key is added: that page at GitHub, elsewhere the repository's. */
	String keyPage() {
		return "https://" + host + path() +
				(host.equals("github.com") ? "/settings/keys/new" : "");
	}

	String folder() {
		return folderOf(repository);
	}

	private String path() {
		return repository.substring(repository.indexOf('/'));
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
		if (SCP.matcher(text).matches() && !url.contains("://")) {
			text = text.replaceFirst(":/*", "/");
		} else if (!url.contains("://")) {
			return text;
		}
		// Without the name and password it may hold.
		int slash = text.indexOf('/');
		return text.substring(1 + text.lastIndexOf('@',
				slash < 0 ? text.length() : slash));
	}
}
