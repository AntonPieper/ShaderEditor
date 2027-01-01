package de.markusfisch.android.shadereditor.git;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import androidx.annotation.RequiresApi;

import com.jcraft.jsch.Identity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;

/**
 * This phone's one key for every host. The private half never leaves
 * Android's key store, which only signs with it; it goes with the app.
 */
@RequiresApi(26)
final class PhoneKey implements Identity {
	private static final String STORE = "AndroidKeyStore";
	static final String ALIAS = "ssh key";
	private static final String CURVE = "nistp256";
	private static final String TYPE = "ecdsa-sha2-" + CURVE;
	// An uncompressed point of the curve, which ends its encoded key.
	private static final int POINT = 65;

	/** Whether it was made just now, so that nobody can know it yet. */
	final boolean fresh;
	/** The key store did not sign when the host asked for it. */
	volatile boolean failed;
	private final PrivateKey secret;
	private final byte[] blob;

	private PhoneKey(PrivateKey secret, Certificate open, boolean fresh) {
		this.secret = secret;
		this.fresh = fresh;
		byte[] encoded = open.getPublicKey().getEncoded();
		blob = strings(ascii(TYPE), ascii(CURVE), Arrays.copyOfRange(encoded,
				encoded.length - POINT, encoded.length));
	}

	/** The key, made where there is none (any more). */
	static synchronized PhoneKey of()
			throws GeneralSecurityException, IOException {
		KeyStore store = store();
		try {
			PhoneKey key = in(store);
			if (key != null) {
				key.sign(new byte[0]);
				return key;
			}
		} catch (GeneralSecurityException | RuntimeException e) {
			Throwable gone = e;
			while (gone != null &&
					!(gone instanceof KeyPermanentlyInvalidatedException)) {
				gone = gone.getCause();
			}
			if (gone == null) {
				// It may pass, and another key is known to no host.
				throw e;
			}
		}
		KeyPairGenerator maker = KeyPairGenerator.getInstance(
				KeyProperties.KEY_ALGORITHM_EC, STORE);
		maker.initialize(new KeyGenParameterSpec.Builder(ALIAS,
				KeyProperties.PURPOSE_SIGN)
				.setAlgorithmParameterSpec(
						new ECGenParameterSpec("secp256r1"))
				.setDigests(KeyProperties.DIGEST_SHA256)
				.build());
		PrivateKey secret = maker.generateKeyPair().getPrivate();
		// Before there was one for all, each repository had its own.
		for (String alias : Collections.list(store.aliases())) {
			if (alias.startsWith("git ") && !alias.equals(Logins.ALIAS)) {
				try {
					store.deleteEntry(alias);
				} catch (KeyStoreException e) {
					// Nobody uses it any more.
				}
			}
		}
		return new PhoneKey(secret, store.getCertificate(ALIAS), true);
	}

	/** The key if there is one, else null. */
	static synchronized PhoneKey kept()
			throws GeneralSecurityException, IOException {
		return in(store());
	}

	/** Delete the key; another is made when one is needed. */
	static synchronized void delete()
			throws GeneralSecurityException, IOException {
		store().deleteEntry(ALIAS);
	}

	private static KeyStore store()
			throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		return store;
	}

	private static PhoneKey in(KeyStore store)
			throws GeneralSecurityException {
		PrivateKey secret = (PrivateKey) store.getKey(ALIAS, null);
		Certificate open = store.getCertificate(ALIAS);
		if (secret != null && open == null) {
			throw new KeyStoreException("no certificate");
		}
		return secret != null ? new PhoneKey(secret, open, false) : null;
	}

	/** As the hosts show it beside the key. */
	String fingerprint() {
		return HostKeys.fingerprintOf(
				Base64.getEncoder().encodeToString(blob));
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
			// Two numbers, each with one byte for its length, after four of
			// ASN.1: ssh writes the same numbers with a longer length.
			byte[] der = sign(data);
			int second = 4 + der[3];
			return strings(ascii(TYPE), strings(
					Arrays.copyOfRange(der, 4, second),
					Arrays.copyOfRange(der, second + 2, der.length)));
		} catch (GeneralSecurityException | RuntimeException e) {
			failed = true;
			throw new IllegalStateException(e);
		}
	}

	private byte[] sign(byte[] data) throws GeneralSecurityException {
		Signature signer = Signature.getInstance("SHA256withECDSA");
		signer.initSign(secret);
		signer.update(data);
		return signer.sign();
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
