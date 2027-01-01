package de.markusfisch.android.shadereditor.git;

import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;

import org.junit.rules.ExternalResource;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyPairGeneratorSpi;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.SignatureSpi;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.spec.AlgorithmParameterSpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import javax.crypto.KeyGeneratorSpi;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/** Android's key store, which Robolectric has none of, for one test. */
public final class FakeKeyStore extends ExternalResource {
	static final Map<String, KeyPair> KEYS = new ConcurrentHashMap<>();
	static final Map<String, SecretKey> SECRETS = new ConcurrentHashMap<>();
	// What the store throws instead of giving a key.
	static volatile UnrecoverableKeyException fault;
	// The store hangs until it is counted down.
	static volatile CountDownLatch hangs;
	static volatile boolean askedOnMain;
	// A key that no other provider signs with is invalidated for good.
	static volatile boolean gone;
	// One that cannot be deleted.
	static volatile String stuck;
	private static final String NAME = "AndroidKeyStore";

	@Override
	protected void before() {
		KEYS.clear();
		SECRETS.clear();
		stuck = null;
		fault = null;
		hangs = null;
		gone = false;
		askedOnMain = false;
		Security.addProvider(new Provider(NAME, 1, "for tests") {
			@Override
			public Service getService(String type, String algorithm) {
				boolean store = type.equals("KeyStore") &&
						algorithm.equals(NAME);
				boolean secret = type.equals("KeyGenerator") &&
						algorithm.equals("AES");
				boolean signs = type.equals("Signature") &&
						algorithm.equals("SHA256withECDSA");
				return !store && !secret && !signs && !(type.equals("KeyPairGenerator") &&
						algorithm.equals("EC")) ? null
						: new Service(this, type, algorithm, "", null, null) {
					@Override
					public Object newInstance(Object parameter) {
						return store ? new Store() : signs ? new Signer()
								: secret ? new SecretMaker() : new Maker();
					}
				};
			}
		});
	}

	@Override
	protected void after() {
		Security.removeProvider(NAME);
	}

	private static final class Maker extends KeyPairGeneratorSpi {
		private KeyGenParameterSpec spec;

		@Override
		public void initialize(int size, SecureRandom random) {
		}

		@Override
		public void initialize(AlgorithmParameterSpec spec,
				SecureRandom random) {
			this.spec = (KeyGenParameterSpec) spec;
		}

		@Override
		public KeyPair generateKeyPair() {
			for (Provider provider : Security.getProviders("KeyPairGenerator.EC")) {
				if (provider.getName().equals(NAME)) {
					continue;
				}
				try {
					KeyPairGenerator maker =
							KeyPairGenerator.getInstance("EC", provider);
					maker.initialize(spec.getAlgorithmParameterSpec());
					KeyPair pair = maker.generateKeyPair();
					KEYS.put(spec.getKeystoreAlias(), pair);
					return pair;
				} catch (java.security.NoSuchAlgorithmException |
						InvalidAlgorithmParameterException e) {
					throw new AssertionError(e);
				}
			}
			throw new AssertionError("no EC");
		}
	}

	// Asked last, for a key that the others do not take, and does not either.
	private static final class Signer extends SignatureSpi {
		@Override
		protected void engineInitSign(PrivateKey key)
				throws InvalidKeyException {
			throw gone ? new KeyPermanentlyInvalidatedException()
					: new InvalidKeyException();
		}

		@Override
		protected void engineInitVerify(PublicKey key)
				throws InvalidKeyException {
			throw new InvalidKeyException();
		}

		@Override
		protected void engineUpdate(byte b) {
		}

		@Override
		protected void engineUpdate(byte[] bytes, int start, int count) {
		}

		@Override
		protected byte[] engineSign() {
			return null;
		}

		@Override
		protected boolean engineVerify(byte[] signature) {
			return false;
		}

		@Override
		protected void engineSetParameter(String name, Object value) {
		}

		@Override
		protected Object engineGetParameter(String name) {
			return null;
		}
	}

	private static final class SecretMaker extends KeyGeneratorSpi {
		private KeyGenParameterSpec spec;

		@Override
		protected void engineInit(SecureRandom random) {
		}

		@Override
		protected void engineInit(AlgorithmParameterSpec spec,
				SecureRandom random) {
			this.spec = (KeyGenParameterSpec) spec;
		}

		@Override
		protected void engineInit(int size, SecureRandom random) {
		}

		@Override
		protected SecretKey engineGenerateKey() {
			byte[] bytes = new byte[32];
			new SecureRandom().nextBytes(bytes);
			SecretKey key = new SecretKeySpec(bytes, "AES");
			SECRETS.put(spec.getKeystoreAlias(), key);
			return key;
		}
	}

	private static final class Store extends KeyStoreSpi {
		@Override
		public Key engineGetKey(String alias, char[] password)
				throws UnrecoverableKeyException {
			if (SECRETS.containsKey(alias)) {
				return SECRETS.get(alias);
			}
			boolean main = Looper.myLooper() == Looper.getMainLooper();
			askedOnMain |= main;
			CountDownLatch until = hangs;
			if (until != null && !main) {
				try {
					until.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			}
			KeyPair pair = KEYS.get(alias);
			if (pair != null && fault != null) {
				throw fault;
			}
			return pair != null ? pair.getPrivate() : null;
		}

		@Override
		public Certificate engineGetCertificate(String alias) {
			if (!KEYS.containsKey(alias) ||
					KEYS.get(alias).getPublic() == null) {
				return null;
			}
			PublicKey key = KEYS.get(alias).getPublic();
			return new Certificate("fake") {
				@Override
				public byte[] getEncoded() {
					return new byte[0];
				}

				@Override
				public void verify(PublicKey by) {
				}

				@Override
				public void verify(PublicKey by, String provider) {
				}

				@Override
				public String toString() {
					return "fake";
				}

				@Override
				public PublicKey getPublicKey() {
					return key;
				}
			};
		}

		@Override
		public void engineLoad(InputStream in, char[] password) {
		}

		@Override
		public void engineStore(OutputStream out, char[] password) {
		}

		@Override
		public Certificate[] engineGetCertificateChain(String alias) {
			return null;
		}

		@Override
		public Date engineGetCreationDate(String alias) {
			return null;
		}

		@Override
		public void engineSetKeyEntry(String alias, Key key, char[] password,
				Certificate[] chain) {
		}

		@Override
		public void engineSetKeyEntry(String alias, byte[] key,
				Certificate[] chain) {
		}

		@Override
		public void engineSetCertificateEntry(String alias, Certificate one) {
		}

		@Override
		public void engineDeleteEntry(String alias) throws KeyStoreException {
			if (alias.equals(stuck)) {
				throw new KeyStoreException();
			}
			KEYS.remove(alias);
			SECRETS.remove(alias);
		}

		@Override
		public Enumeration<String> engineAliases() {
			List<String> aliases = new ArrayList<>(KEYS.keySet());
			aliases.addAll(SECRETS.keySet());
			return Collections.enumeration(aliases);
		}

		@Override
		public boolean engineContainsAlias(String alias) {
			return KEYS.containsKey(alias);
		}

		@Override
		public int engineSize() {
			return KEYS.size();
		}

		@Override
		public boolean engineIsKeyEntry(String alias) {
			return KEYS.containsKey(alias);
		}

		@Override
		public boolean engineIsCertificateEntry(String alias) {
			return false;
		}

		@Override
		public String engineGetCertificateAlias(Certificate certificate) {
			return null;
		}
	}
}
