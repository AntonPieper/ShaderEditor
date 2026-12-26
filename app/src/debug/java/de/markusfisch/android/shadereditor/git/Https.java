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
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How this phone signs in for one operation over https: with what somebody
 * typed for it, or else what its host took before. It answers for that one
 * host only, over https only. JGit's own provider hands its token to whatever
 * host the first one redirects to; and JGit sends the header it signed in with
 * wherever it is sent on to, so no connection to another host gets one.
 */
@RequiresApi(26)
final class Https extends CredentialsProvider
		implements TransportConfigCallback, HttpConnectionFactory {
	// JGit takes the last of Basic, Digest and Negotiate that a host offers,
	// and Android has no Kerberos (org.ietf.jgss): choosing it ends the app.
	// It has no setting for this, so every connection it makes, signing in
	// from here or from a config, shows it no such offer.
	static {
		HttpConnectionFactory jgit = HttpTransport.getConnectionFactory();
		HttpTransport.setConnectionFactory(new HttpConnectionFactory() {
			@Override
			public HttpConnection create(URL url) throws IOException {
				return withoutKerberos(jgit.create(url));
			}

			@Override
			public HttpConnection create(URL url, Proxy proxy)
					throws IOException {
				return withoutKerberos(jgit.create(url, proxy));
			}
		});
	}

	final Address address;
	private final String origin;
	private final Login login;
	private final Logins logins;
	// A name the address holds, where no login is.
	private String name = "";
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
				origin.equals(given.origin);
		login = typed
				? new Login(origin, given.user, given.secret)
				: logins.of(origin);
	}

	/** For the repository at url; null where that is not over https. */
	static Https of(String url, Logins logins, Login given) {
		if (url == null || logins == null) {
			return null;
		}
		if (Login.originOf(url) == null) {
			return null;
		}
		try {
			// By the one name the host has: www.github.com only sends on.
			Address address = Address.of(url);
			Https https = new Https(address,
					Login.originOf(address.url()), logins, given);
			Login held = Address.takeOut(url).login();
			if (held != null && held.secret == null) {
				https.name = held.user;
			}
			return https;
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
		return guarded(url, HttpTransport.getConnectionFactory().create(url));
	}

	@Override
	public HttpConnection create(URL url, Proxy proxy) throws IOException {
		return guarded(url,
				HttpTransport.getConnectionFactory().create(url, proxy));
	}

	// What JGit would do to a connection whatever the provider says: it
	// sends the header it signed in with wherever it is sent on to, and
	// signs in with what a config holds in an address or a header; and a
	// config's http.sslVerify=false ends the check of certificates.
	private HttpConnection guarded(URL url, HttpConnection real) {
		boolean own = origin.equals(Login.originOf(url.toString()));
		return around(
				(proxy, method, args) -> {
					String name = method.getName();
					if (name.equals("setHostnameVerifier") ||
							name.equals("configure")) {
						return null;
					}
					if (!own && name.equals("setRequestProperty") &&
							("Authorization".equalsIgnoreCase(
									(String) args[0]) ||
									"Cookie".equalsIgnoreCase(
											(String) args[0]))) {
						elsewhere = true;
						return null;
					}
					return call(real, method, args);
				});
	}

	private static HttpConnection withoutKerberos(HttpConnection real) {
		return around((proxy, method, args) -> {
			Object result = call(real, method, args);
			return method.getName().equals("getHeaderFields")
					? withoutNegotiate((Map<?, ?>) result)
					: result;
		});
	}

	private static Map<Object, Object> withoutNegotiate(Map<?, ?> fields) {
		Map<Object, Object> kept = new LinkedHashMap<>(fields);
		for (Map.Entry<Object, Object> field : kept.entrySet()) {
			if ("WWW-Authenticate".equalsIgnoreCase((String) field.getKey())) {
				List<Object> offers = new ArrayList<>();
				for (Object offer : (List<?>) field.getValue()) {
					// The scheme as JGit reads it.
					if (!((String) offer).split(" ", 2)[0]
							.equalsIgnoreCase("Negotiate")) {
						offers.add(offer);
					}
				}
				field.setValue(offers);
			}
		}
		return kept;
	}

	private static HttpConnection around(InvocationHandler handler) {
		return (HttpConnection) java.lang.reflect.Proxy.newProxyInstance(
				HttpConnection.class.getClassLoader(),
				new Class<?>[]{HttpConnection.class}, handler);
	}

	private static Object call(HttpConnection real, Method method,
			Object[] args) throws Throwable {
		try {
			return method.invoke(real, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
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
		return login != null ? login.user : name;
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
