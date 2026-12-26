package de.markusfisch.android.shadereditor.git;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.annotation.RequiresApi;

import com.jcraft.jsch.Identity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/**
 * This phone's key for one repository. The private half never leaves
 * Android's key store, which only signs with it; it goes with the app.
 */
@RequiresApi(26)
final class PhoneKey implements Identity {
	private static final String STORE = "AndroidKeyStore";
	private static final String CURVE = "nistp256";
	private static final String TYPE = "ecdsa-sha2-" + CURVE;
	// An uncompressed point of the curve, which ends its encoded key.
	private static final int POINT = 65;

	/** Whether it was made just now, so that nobody can know it yet. */
	final boolean fresh;
	private final PrivateKey secret;
	private final byte[] blob;

	private PhoneKey(PrivateKey secret, Certificate open, boolean fresh) {
		this.secret = secret;
		this.fresh = fresh;
		byte[] encoded = open.getPublicKey().getEncoded();
		blob = strings(ascii(TYPE), ascii(CURVE), Arrays.copyOfRange(encoded,
				encoded.length - POINT, encoded.length));
	}

	/** The key of repository, made where there is none (any more). */
	static synchronized PhoneKey of(String repository)
			throws GeneralSecurityException, IOException {
		String alias = "git " + repository;
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		PrivateKey secret = null;
		try {
			secret = (PrivateKey) store.getKey(alias, null);
		} catch (UnrecoverableKeyException e) {
			// Lost with what protected it: a new one takes its place.
		}
		boolean fresh = secret == null;
		if (fresh) {
			KeyPairGenerator maker = KeyPairGenerator.getInstance(
					KeyProperties.KEY_ALGORITHM_EC, STORE);
			maker.initialize(new KeyGenParameterSpec.Builder(alias,
					KeyProperties.PURPOSE_SIGN)
					.setAlgorithmParameterSpec(
							new ECGenParameterSpec("secp256r1"))
					.setDigests(KeyProperties.DIGEST_SHA256)
					.build());
			secret = maker.generateKeyPair().getPrivate();
		}
		return new PhoneKey(secret, store.getCertificate(alias), fresh);
	}

	/** The repositories this device has a key for, from A to Z. */
	static List<String> repositories()
			throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		List<String> repositories = new ArrayList<>();
		for (String alias : Collections.list(store.aliases())) {
			// The key of the sign-ins starts alike.
			if (alias.startsWith("git ") && !alias.equals(Logins.ALIAS)) {
				repositories.add(alias.substring("git ".length()));
			}
		}
		Collections.sort(repositories);
		return repositories;
	}

	/** Delete the key of repository; another is made when one is needed. */
	static synchronized void delete(String repository)
			throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		store.deleteEntry("git " + repository);
	}

	/** The public half, as a forge takes it. */
	String line() {
		return TYPE + " " + Base64.getEncoder().encodeToString(blob) +
				" ShaderEditor";
	}

	@Override
	public byte[] getPublicKeyBlob() {
		return blob;
	}

	@Override
	public byte[] getSignature(byte[] data) {
		try {
			Signature signer = Signature.getInstance("SHA256withECDSA");
			signer.initSign(secret);
			signer.update(data);
			// Two numbers, each with one byte for its length, after four of
			// ASN.1: ssh writes the same numbers with a longer length.
			byte[] der = signer.sign();
			int second = 4 + der[3];
			return strings(ascii(TYPE), strings(
					Arrays.copyOfRange(der, 4, second),
					Arrays.copyOfRange(der, second + 2, der.length)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	// Each with its length before it, as ssh writes them.
	private static byte[] strings(byte[]... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			for (int shift = 24; shift >= 0; shift -= 8) {
				out.write(part.length >> shift);
			}
			out.write(part, 0, part.length);
		}
		return out.toByteArray();
	}

	private static byte[] ascii(String text) {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

	@Override
	public String getAlgName() {
		return TYPE;
	}

	@Override
	public String getName() {
		return "this phone";
	}

	@Override
	public boolean setPassphrase(byte[] passphrase) {
		return true;
	}

	@Override
	public boolean isEncrypted() {
		return false;
	}

	@Override
	public void clear() {
		// The key store holds the secret.
	}
}
