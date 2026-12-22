package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.CertPathValidator;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.net.ssl.X509TrustManager;

public class SiteTrustTest {
	// The day the chain of the site was copied: its certificates were
	// valid then, whatever the day the test runs.
	private static final Date COPIED = new Date(1_797_811_200_000L);

	private X509TrustManager trust;

	@Before
	public void setUp() throws Exception {
		List<X509Certificate> unknown = chain("unknown-chain.pem");
		// A phone's store: one anchor of the system, one a user added.
		KeyStore phone = KeyStore.getInstance(KeyStore.getDefaultType());
		phone.load(null, null);
		phone.setCertificateEntry("system:root",
				chain("system-root.pem").get(0));
		phone.setCertificateEntry("user:unknown", unknown.get(1));
		try (InputStream x1 = new FileInputStream(
				"src/main/res/raw/isrg_root_x1.pem")) {
			trust = SiteTrust.trustManager(SiteTrust.anchors(phone, x1));
		}
	}

	@Test
	public void trustsTheSystemsAnchorsAndIsrgRootX1Only() throws Exception {
		Set<String> names = new HashSet<>();
		for (X509Certificate anchor : trust.getAcceptedIssuers()) {
			names.add(anchor.getSubjectX500Principal().getName());
		}
		assertEquals(Set.of("CN=System Root",
				"CN=ISRG Root X1,O=Internet Security Research Group,C=US"),
				names);
	}

	@Test
	public void theSitesChainEndsAtAnAnchor() throws Exception {
		Set<TrustAnchor> anchors = new HashSet<>();
		for (X509Certificate anchor : trust.getAcceptedIssuers()) {
			anchors.add(new TrustAnchor(anchor, null));
		}
		PKIXParameters parameters = new PKIXParameters(anchors);
		parameters.setRevocationEnabled(false);
		parameters.setDate(COPIED);
		CertPathValidator.getInstance("PKIX").validate(
				CertificateFactory.getInstance("X.509").generateCertPath(
						chain("site-chain.pem")), parameters);
	}

	@Test
	public void refusesAChainToAnUnknownRoot() throws Exception {
		X509Certificate[] unknown = chain("unknown-chain.pem")
				.toArray(new X509Certificate[0]);
		assertThrows(CertificateException.class,
				() -> trust.checkServerTrusted(unknown, "ECDHE_RSA"));
		assertTrue(Arrays.stream(trust.getAcceptedIssuers()).noneMatch(
				a -> a.equals(unknown[1])));
	}

	private static List<X509Certificate> chain(String name) throws Exception {
		return CertificateFactory.getInstance("X.509").generateCertificates(
				new ByteArrayInputStream(Resources.bytes(name))).stream()
				.map(c -> (X509Certificate) c).toList();
	}
}
