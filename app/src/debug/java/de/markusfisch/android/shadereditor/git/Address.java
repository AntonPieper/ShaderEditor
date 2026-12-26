package de.markusfisch.android.shadereditor.git;

import java.io.UnsupportedEncodingException;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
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

	// What only a token starts with.
	private static final String MARKED =
			"(?:ghp_|gho_|ghu_|github_pat_|glpat-)";
	// A name and password before a host: greedy, as either may hold an @.
	private static final Pattern IN_URL = Pattern.compile(
			"(?i)\\b((?:https?|git):?/{1,2}|(?!ssh:)[a-z]{2,8}:/{1,3})" +
			"([^/\\s]*)@");
	// The same before an address without a scheme, which is over https; and
	// not git@host:path, which ssh takes. No two ways to split it, so that a
	// long text of colons takes no longer.
	private static final Pattern BARE = Pattern.compile(
			"^\\s*()(?![a-zA-Z][a-zA-Z0-9+.-]*://)" +
					"([^/\\s@:]*:[^/\\s]*|[^/\\s@:]+(?=@[^/:\\s]+/)|" +
					"(?:[\\w-]{20,}|" + MARKED + "[^/\\s@:]*)" +
					"(?=@[^/:\\s]+:\\d+/))@");
	// A password before the host of an ssh:// address, which ssh takes none.
	private static final Pattern IN_SSH =
			Pattern.compile("(?i)\\b(ssh://[^/\\s@:]*):([^/\\s]*)@");
	private static final Pattern MARKED_ANYWHERE =
			Pattern.compile("(?i)" + MARKED);
	// A token where ssh takes its user, which is git.
	private static final Pattern SSH_USER = Pattern.compile(
			"(?i)^\\s*(?:ssh://(?=" + MARKED + ")|(?=" + MARKED +
					"[^/\\s@:]*@[^/:\\s]+:(?!\\d*(?:/|$))))" +
					"([^/\\s@:]*)@");
	private static final Pattern IN_QUERY = Pattern.compile(
			"(?i)[?&#](?:[a-z]+_)?token=([^&#\\s]*)");
	// Where a token is taken for one that stands alone, not a name.
	private static final Pattern TOKEN = Pattern.compile(
			MARKED + ".*|(?=.*\\d)[\\w-]{20,}");

	/** An address without what signs in, and that: null where none. */
	record Taken(String text, Login login) {
		@Override
		public String toString() {
			return text;
		}
	}

	/**
	 * As {@link #takeOut}, for what grows letter by letter: a token in a
	 * query may not be all there yet, so it waits for the whole address.
	 */
	static Taken takeOutTyped(String typed) {
		Matcher query = IN_QUERY.matcher(typed);
		return query.find() && query.end() == typed.length()
				? new Taken(typed, null) : takeOut(typed);
	}

	/** The host of an address that has gone on past it, or null. */
	static String hostTyped(String typed) {
		int scheme = typed.indexOf("://");
		return typed.indexOf('/', scheme < 0 ? 0 : scheme + 3) < 0
				? null : originOf(typed, 0);
	}

	/**
	 * What of an address may go to disk: nothing from where a token, or
	 * the password before a host still to come, may stand.
	 */
	static String toSave(String typed) {
		Matcher found = MARKED_ANYWHERE.matcher(typed);
		if (found.find()) {
			return typed.substring(0, found.start());
		}
		found = IN_QUERY.matcher(typed);
		if (found.find()) {
			return typed.substring(0, found.start(1));
		}
		int scheme = typed.indexOf("://");
		int from = scheme < 0 ? 0 : scheme + 3;
		String place = typed.substring(from).split("/", 2)[0];
		// Alone, or before a host, where it may be a name too: not saved.
		if (TOKEN.matcher(place.split("@", 2)[0]).matches()) {
			return typed.substring(0, from);
		}
		int colon = place.indexOf(':');
		return colon < 0 || place.contains("@") ||
				place.substring(colon + 1).matches("\\d*")
				? typed : typed.substring(0, from + colon + 1);
	}

	/** Take a name, password or token out of what was typed or pasted. */
	static Taken takeOut(String typed) {
		Matcher found = IN_QUERY.matcher(typed);
		if (found.find()) {
			String text = typed.substring(0, found.start()) +
					typed.substring(found.end());
			String value = decoded(found.group(1));
			return new Taken(text, value.isEmpty() ? null
					: new Login(originOf(text, 0), "git", value));
		}
		found = SSH_USER.matcher(typed);
		if (found.find()) {
			String text = typed.substring(0, found.start(1)) + "git" +
					typed.substring(found.end(1));
			return new Taken(text, new Login(
					originOf(text, found.start(1) + 4), "git",
					found.group(1)));
		}
		found = IN_URL.matcher(typed);
		if (!found.find()) {
			found = BARE.matcher(typed);
			if (!found.find()) {
				Matcher ssh = IN_SSH.matcher(typed);
				return new Taken(ssh.replaceFirst("$1@"), null);
			}
		}
		String text = typed.substring(0, found.end(1)) +
				typed.substring(found.end());
		String given = found.group(2);
		int colon = given.indexOf(':');
		String user = decoded(colon < 0 ? given : given.substring(0, colon));
		String secret = colon < 0 ? null : decoded(given.substring(colon + 1));
		if (secret != null && secret.isEmpty()) {
			secret = null;
		}
		// Codeberg writes its token where the name stands, and GitHub did
		// with x-oauth-basic for a password.
		if (user.matches(MARKED + ".*") ||
				(secret == null || secret.equals("x-oauth-basic")) &&
						TOKEN.matcher(user).matches()) {
			secret = user;
			user = "git";
		}
		return new Taken(text, given.isEmpty() ? null
				: new Login(originOf(text, found.end(1)), user, secret));
	}

	// The host that stands at from, whether the rest is an address or not:
	// what was typed is for it alone. Null where no host is there yet.
	private static String originOf(String text, int from) {
		if (from == 0) {
			int scheme = text.indexOf("://");
			from = scheme < 0 ? 0 : scheme + 3;
		}
		String rest = text.substring(from).trim();
		String host = rest.split("[/?#\\s]", 2)[0]
				.toLowerCase(Locale.ROOT);
		if (host.isEmpty()) {
			return null;
		}
		host = host.replaceFirst("^www\\.github\\.com(?=$|:)", GITHUB);
		String origin = Login.originOf("https://" + host + "/");
		return origin != null ? origin : "https://" + host;
	}

	private static String decoded(String text) {
		try {
			return URLDecoder.decode(text.replace("+", "%2B"), "UTF-8");
		} catch (UnsupportedEncodingException | IllegalArgumentException e) {
			return text;
		}
	}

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
		if (!ssh && host.equals("www." + GITHUB)) {
			// It only sends on, and a sign-in does not follow.
			host = GITHUB;
		}
		if (ssh && user == null) {
			user = "git";
		} else if (!ssh) {
			// A name or token in it signs in, and is nowhere written.
			user = null;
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

	/** Owner and name, as the host writes a repository. */
	String name() {
		return path.substring(1);
	}

	/**
	 * Where the host makes a token, filled in where it takes that, or null
	 * where the app knows of no page.
	 */
	String tokenPage() {
		if (gitHub()) {
			return "https://github.com/settings/personal-access-tokens/new" +
					"?name=ShaderEditor&target_name=" + name().split("/")[0] +
					"&expires_in=366&contents=write";
		}
		return switch (host) {
			case "gitlab.com" -> "https://gitlab.com/-/user_settings/" +
					"personal_access_tokens?name=ShaderEditor" +
					"&scopes=read_repository,write_repository";
			case "codeberg.org" ->
					"https://codeberg.org/user/settings/applications";
			default -> null;
		};
	}

	/** Where the tokens that are there are changed, or null. */
	String tokensPage() {
		return gitHub()
				? "https://github.com/settings/personal-access-tokens"
				: tokenPage();
	}

	/** The folder git clone would make for what is typed so far. */
	public static String folderOf(String typed) {
		String text = bare(typed.split("[?#]", 2)[0]);
		int cut = text.lastIndexOf('/');
		int colon = text.lastIndexOf(':');
		// Only git@host:path has its folder after a colon.
		if (colon > cut && !typed.contains("://") &&
				text.lastIndexOf('@', colon) >= 0) {
			cut = colon;
		}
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
