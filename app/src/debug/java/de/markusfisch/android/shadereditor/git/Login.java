package de.markusfisch.android.shadereditor.git;

import org.eclipse.jgit.transport.URIish;

import java.net.IDN;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * A name and a password or token for one host: what somebody typed, or what
 * the host took before. A class and not a record, so that no text of it ever
 * holds the secret.
 */
final class Login {
	/** As {@link #originOf} writes a host, or null where not known yet. */
	final String origin;
	final String user;
	/** Null where only a name was given. */
	final String secret;
	/** When it was kept, or 0. */
	final long since;

	Login(String origin, String user, String secret) {
		this(origin, user, secret, 0);
	}

	Login(String origin, String user, String secret, long since) {
		this.origin = origin;
		this.user = user;
		this.secret = secret;
		this.since = since;
	}

	/** Scheme, name and port of an https address; null for any other. */
	static String originOf(String url) {
		try {
			return originOf(new URIish(url));
		} catch (URISyntaxException e) {
			return null;
		}
	}

	static String originOf(URIish uri) {
		if (!"https".equalsIgnoreCase(uri.getScheme()) ||
				uri.getHost() == null) {
			return null;
		}
		String host;
		try {
			host = IDN.toASCII(uri.getHost());
		} catch (IllegalArgumentException e) {
			host = uri.getHost();
		}
		int port = uri.getPort();
		return "https://" + host.toLowerCase(Locale.ROOT) +
				(port < 0 || port == 443 ? "" : ":" + port);
	}
}
