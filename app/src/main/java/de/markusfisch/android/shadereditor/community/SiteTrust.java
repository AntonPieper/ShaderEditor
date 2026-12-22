package de.markusfisch.android.shadereditor.community;

import android.content.res.Resources;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.Collections;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import de.markusfisch.android.shadereditor.R;

/**
 * What the site's connections trust: Android's own anchors and ISRG Root
 * X1, which the site's certificates end at and Android has only from
 * 7.1.1. Built the way Android describes for an unknown authority, once,
 * on the first connection.
 */
public final class SiteTrust {
	private final Resources resources;
	private SSLSocketFactory factory;

	public SiteTrust(Resources resources) {
		this.resources = resources;
	}

	synchronized SSLSocketFactory factory() throws SSLException {
		if (factory == null) {
			try (InputStream x1 = resources.openRawResource(
					R.raw.isrg_root_x1)) {
				KeyStore system = KeyStore.getInstance("AndroidCAStore");
				system.load(null);
				SSLContext context = SSLContext.getInstance("TLS");
				context.init(null, new X509TrustManager[]{
						trustManager(anchors(system, x1))}, null);
				factory = context.getSocketFactory();
			} catch (IOException | GeneralSecurityException e) {
				throw new SSLException("no trust anchors", e);
			}
		}
		return factory;
	}

	// The system's anchors of store, without those a user added (which
	// apps from Android 7 do not trust either), and the certificate in x1.
	static KeyStore anchors(KeyStore store, InputStream x1)
			throws IOException, GeneralSecurityException {
		KeyStore anchors = KeyStore.getInstance(KeyStore.getDefaultType());
		anchors.load(null, null);
		for (String alias : Collections.list(store.aliases())) {
			if (alias.startsWith("system:")) {
				anchors.setCertificateEntry(alias, store.getCertificate(alias));
			}
		}
		anchors.setCertificateEntry("isrg-root-x1",
				CertificateFactory.getInstance("X.509").generateCertificate(x1));
		return anchors;
	}

	static X509TrustManager trustManager(KeyStore anchors)
			throws GeneralSecurityException {
		TrustManagerFactory tmf = TrustManagerFactory.getInstance(
				TrustManagerFactory.getDefaultAlgorithm());
		tmf.init(anchors);
		return (X509TrustManager) tmf.getTrustManagers()[0];
	}
}
