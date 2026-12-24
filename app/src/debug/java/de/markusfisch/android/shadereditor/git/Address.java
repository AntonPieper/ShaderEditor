package de.markusfisch.android.shadereditor.git;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An address of a repository as typed: github.com/a/b, https://…, or for a
 * key git@github.com:a/b and ssh://…. What repository names is the same for
 * every way to write an address over ssh, so that it has one key; it names
 * the user too, whose folder a path may start in, but not at GitHub, where
 * all are git and the case does not count.
 */
public record Address(String url, String host, String path,
		String repository, boolean ssh) {
	public enum Problem { NOT_AN_ADDRESS, OTHER_SCHEME }

	// user@host:path, as ssh takes it.
	private static final Pattern SCP = Pattern.compile("[^/:]+@[^/:]+:.*");
	private static final Pattern HOST =
			Pattern.compile("[a-z0-9-]+(\\.[a-z0-9-]+)+");
	private static final String GITHUB = "github.com";
	// ssh. is for networks that let only port 443 through.
	private static final Set<String> GITHUBS =
			Set.of(GITHUB, "www." + GITHUB, "ssh." + GITHUB);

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
		String user = at < 0 ? null : authority.substring(0, at);
		// Not getHost(), which is null for a name in another script.
		String place = authority.substring(at + 1);
		int colon = place.lastIndexOf(':');
		String port = colon < 0 ? "" : place.substring(colon);
		String host = ascii(place.substring(0, place.length() -
				port.length()));
		// Over ssh the key signs in, never a password.
		if (!HOST.matcher(host).matches() || !port.matches("(:\\d+)?") ||
				folderOf(path).isEmpty() ||
				ssh && user != null && user.contains(":")) {
			throw new Refused(Problem.NOT_AN_ADDRESS);
		}
		if (ssh && user == null) {
			user = "git";
		}
		path = bare(path);
		return new Address((scp ? "" : scheme + "://") +
				(user != null ? user + "@" : "") + host +
				(scp ? text.substring(text.indexOf(':'))
						: port + text.substring(authority.length())),
				host, path, GITHUBS.contains(host)
				? GITHUB + path.toLowerCase(Locale.ROOT)
				: (ssh ? user + "@" + host + port.replaceFirst("^:22$", "")
						: "git@" + host) + path, ssh);
	}

	// In letters that look like no others: a name in another script as the
	// network has it, xn--….
	private static String ascii(String host) {
		try {
			return IDN.toASCII(host).toLowerCase(Locale.ROOT);
		} catch (IllegalArgumentException e) {
			return host;
		}
	}

	/** The same repository of the same host, over ssh. */
	Address overSsh() throws Refused {
		return ssh ? this : of("git@" + known() + ":" + path.substring(1));
	}

	// The host by the one name it is known by.
	private String known() {
		return GITHUBS.contains(host) ? GITHUB : host;
	}

	boolean gitHub() {
		return known().equals(GITHUB);
	}

	/** The host by the name people know it by. */
	String forge() {
		return gitHub() ? "GitHub" : host;
	}

	/** Where a key is added: that page at GitHub, elsewhere the repository's. */
	String keyPage() {
		return keysPage() + (gitHub() ? "/new" : "");
	}

	/** Where the keys that are there are listed and removed. */
	String keysPage() {
		return "https://" + known() + path +
				(gitHub() ? "/settings/keys" : "");
	}

	String folder() {
		return folderOf(path);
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
		String place = text.substring(0, slash < 0 ? text.length() : slash);
		int at = place.lastIndexOf('@');
		int colon = place.indexOf(':', at + 1);
		String host = place.substring(at + 1, colon < 0 ? place.length()
				: colon);
		return ascii(host) + text.substring(at + 1 + host.length());
	}
}
