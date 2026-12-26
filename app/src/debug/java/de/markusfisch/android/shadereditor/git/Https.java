package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.TransportConfigCallback;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.HttpTransport;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.TransportHttp;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.http.HttpConnection;
import org.eclipse.jgit.transport.http.HttpConnectionFactory;

import java.io.IOException;
import java.net.Proxy;
import java.net.URL;

/**
 * How this phone signs in for one operation over https: with what somebody
 * typed for it, or else what its host took before. It answers for that one
 * host only, over https only. JGit's own provider hands its token to whatever
 * host the first one redirects to; and once JGit has signed in, it sends the
 * same header wherever it is sent on to, so from then on this opens no
 * connection to any other host.
 */
@RequiresApi(26)
final class Https extends CredentialsProvider
		implements TransportConfigCallback, HttpConnectionFactory {
	final Address address;
	private final String origin;
	private final Login login;
	private final Logins logins;
	/** Whether the login was typed for this, not kept before. */
	final boolean typed;
	/** Whether the login went to the host. */
	boolean sent;
	/** Whether another host asked for it, which gets nothing. */
	boolean elsewhere;

	private Https(Address address, String origin, Logins logins,
			Login given) {
		this.address = address;
		this.origin = origin;
		this.logins = logins;
		// Never what was typed for another host.
		typed = given != null && given.secret != null &&
				(given.origin == null || given.origin.equals(origin));
		login = typed
				? new Login(origin, given.user, given.secret)
				: logins.of(origin);
	}

	/** For the repository at url; null where that is not over https. */
	static Https of(String url, Logins logins, Login given) {
		if (url == null || logins == null) {
			return null;
		}
		String origin = Login.originOf(url);
		try {
			return origin != null
					? new Https(Address.of(url), origin, logins, given)
					: null;
		} catch (Address.Refused e) {
			return null;
		}
	}

	@Override
	public void configure(Transport transport) {
		if (transport instanceof TransportHttp http) {
			http.setHttpConnectionFactory(this);
		}
	}

	@Override
	public HttpConnection create(URL url) throws IOException {
		only(url);
		return HttpTransport.getConnectionFactory().create(url);
	}

	@Override
	public HttpConnection create(URL url, Proxy proxy) throws IOException {
		only(url);
		return HttpTransport.getConnectionFactory().create(url, proxy);
	}

	private void only(URL url) throws IOException {
		if (sent && !origin.equals(Login.originOf(url.toString()))) {
			elsewhere = true;
			throw new IOException("sent on to " + url.getHost() +
					", which gets no sign-in");
		}
	}

	/** Keep what was typed: the host has taken it. */
	void taken() {
		if (typed && sent) {
			logins.keep(login);
		}
	}

	/** Who was typed or kept, or "". */
	String user() {
		return login != null ? login.user : "";
	}

	@Override
	public boolean isInteractive() {
		return false;
	}

	@Override
	public boolean supports(CredentialItem... items) {
		for (CredentialItem item : items) {
			if (!(item instanceof CredentialItem.Username) &&
					!(item instanceof CredentialItem.Password)) {
				// Such as whether to go on where the certificate is wrong.
				return false;
			}
		}
		return true;
	}

	@Override
	public boolean get(URIish uri, CredentialItem... items) {
		if (!origin.equals(Login.originOf(uri))) {
			elsewhere = true;
			return false;
		}
		if (login == null || !supports(items)) {
			return false;
		}
		for (CredentialItem item : items) {
			if (item instanceof CredentialItem.Username name) {
				name.setValue(login.user);
			} else {
				((CredentialItem.Password) item)
						.setValue(login.secret.toCharArray());
				sent = true;
			}
		}
		return true;
	}
}
