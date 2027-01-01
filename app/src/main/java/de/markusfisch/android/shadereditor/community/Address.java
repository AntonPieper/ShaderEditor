package de.markusfisch.android.shadereditor.community;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Which addresses Community may use. An address the site's files give
 * for one of its own files is relative and has to stay inside the site;
 * one that points out of it has to be https, as a picture's of a page has.
 */
public final class Address {
	private Address() {
	}

	/**
	 * The address of a site as typed: https with a host, a path that
	 * ends in "/", and no user, query or fragment. Null if it is not.
	 */
	public static URI root(String typed) {
		URI uri = outside(typed == null ? null : typed.trim());
		if (uri == null || uri.getRawQuery() != null ||
				uri.getRawFragment() != null) {
			return null;
		}
		String path = uri.getRawPath();
		if (path == null || path.isEmpty()) {
			path = "/";
		} else if (!path.endsWith("/")) {
			path += "/";
		}
		return URI.create("https://" +
				uri.getRawAuthority().toLowerCase(Locale.ROOT) + path).normalize();
	}

	/**
	 * The address of a file of the site that a file of it names, or null
	 * if the name is not relative or leads out of the site.
	 */
	static URI inside(URI root, String relative) {
		if (relative == null || relative.isEmpty()) {
			return null;
		}
		URI uri;
		try {
			uri = new URI(relative);
		} catch (URISyntaxException e) {
			return null;
		}
		String path = uri.getRawPath();
		if (uri.isAbsolute() || uri.getRawAuthority() != null ||
				uri.getRawQuery() != null || uri.getRawFragment() != null ||
				path == null || path.isEmpty() || path.startsWith("/")) {
			return null;
		}
		URI resolved = root.resolve(uri).normalize();
		return isInside(root, resolved) ? resolved : null;
	}

	/** Whether target is https, on the host of root and below its path. */
	static boolean isInside(URI root, URI target) {
		String path = target.getPath();
		if (!"https".equals(target.getScheme()) || path == null ||
				target.getHost() == null || target.getRawUserInfo() != null ||
				!target.getHost().equalsIgnoreCase(root.getHost()) ||
				target.getPort() != root.getPort() ||
				!path.startsWith(root.getPath())) {
			return false;
		}
		for (String segment : path.split("/", -1)) {
			if (segment.equals("..") || segment.indexOf('\\') > -1) {
				return false;
			}
		}
		return true;
	}

	/** An address out of the site, which must be https; null if not. */
	public static URI outside(String address) {
		if (address == null) {
			return null;
		}
		try {
			URI uri = new URI(address);
			return "https".equalsIgnoreCase(uri.getScheme()) &&
					uri.getHost() != null && uri.getRawUserInfo() == null
					? uri : null;
		} catch (URISyntaxException e) {
			return null;
		}
	}
}
