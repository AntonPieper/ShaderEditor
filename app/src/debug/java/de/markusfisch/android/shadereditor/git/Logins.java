package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;


import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * What hosts took for signing in over https, one for each, encrypted with a
 * key of Android's key store that never leaves it. The file belongs where no
 * backup takes it. Where it cannot be read, as after the key store lost the
 * key, there is nothing: then it is asked again.
 */
final class Logins {
	private static final String STORE = "AndroidKeyStore";
	static final String ALIAS = "git sign-in";
	private static final String CIPHER = "AES/GCM/NoPadding";

	private final File file;

	Logins(File file) {
		this.file = file;
	}

	/** The store of the app, which no backup takes. */
	static Logins in(Context context) {
		return new Logins(new File(context.getNoBackupFilesDir(),
				"git-logins"));
	}

	/** All that are kept, in the order they came. */
	List<Login> all() {
		synchronized (Logins.class) {
			return new ArrayList<>(read().values());
		}
	}

	/** Sign out: the one for origin is kept no more. */
	void forget(String origin) {
		synchronized (Logins.class) {
			Map<String, Login> all = read();
			if (all.remove(origin) == null) {
				return;
			}
			try {
				write(all);
			} catch (IOException | GeneralSecurityException |
					RuntimeException e) {
				// Better none than one that was to go.
				file.delete();
			}
		}
	}

	/** The one kept for the host at origin, or null. */
	Login of(String origin) {
		synchronized (Logins.class) {
			return read().get(origin);
		}
	}

	/** Keep login for its host. Where that fails, it is asked again. */
	void keep(Login login) {
		synchronized (Logins.class) {
			Map<String, Login> all = read();
			all.put(login.origin, new Login(login.origin, login.user,
					login.secret, System.currentTimeMillis()));
			try {
				write(all);
			} catch (IOException | GeneralSecurityException |
					RuntimeException e) {
				// A key that no longer works: a new one takes its place.
				forgetKey();
				try {
					write(all);
				} catch (IOException | GeneralSecurityException |
						RuntimeException again) {
					file.delete();
				}
			}
		}
	}

	private Map<String, Login> read() {
		Map<String, Login> all = new LinkedHashMap<>();
		if (!file.isFile()) {
			return all;
		}
		try {
			byte[] bytes = new byte[(int) file.length()];
			try (DataInputStream in = new DataInputStream(
					new FileInputStream(file))) {
				in.readFully(bytes);
			}
			SecretKey key = key();
			if (key == null) {
				throw new GeneralSecurityException("no key");
			}
			Cipher cipher = Cipher.getInstance(CIPHER);
			int iv = bytes[0];
			cipher.init(Cipher.DECRYPT_MODE, key,
					new GCMParameterSpec(128, bytes, 1, iv));
			DataInputStream in = new DataInputStream(new ByteArrayInputStream(
					cipher.doFinal(bytes, 1 + iv, bytes.length - 1 - iv)));
			for (int i = in.readInt(); i > 0; --i) {
				Login login = new Login(in.readUTF(), in.readUTF(),
						in.readUTF(), in.readLong());
				all.put(login.origin, login);
			}
		} catch (IOException | GeneralSecurityException | RuntimeException e) {
			// Nobody can read it any more.
			file.delete();
			all.clear();
		}
		return all;
	}

	private void write(Map<String, Login> all)
			throws IOException, GeneralSecurityException {
		ByteArrayOutputStream plain = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(plain);
		out.writeInt(all.size());
		for (Login login : all.values()) {
			out.writeUTF(login.origin);
			out.writeUTF(login.user);
			out.writeUTF(login.secret);
			out.writeLong(login.since);
		}
		SecretKey key = key();
		if (key == null) {
			KeyGenerator maker = KeyGenerator.getInstance(
					KeyProperties.KEY_ALGORITHM_AES, STORE);
			maker.init(new KeyGenParameterSpec.Builder(ALIAS,
					KeyProperties.PURPOSE_ENCRYPT |
							KeyProperties.PURPOSE_DECRYPT)
					.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
					.setEncryptionPaddings(
							KeyProperties.ENCRYPTION_PADDING_NONE)
					.setKeySize(256)
					.build());
			key = maker.generateKey();
		}
		Cipher cipher = Cipher.getInstance(CIPHER);
		cipher.init(Cipher.ENCRYPT_MODE, key);
		byte[] iv = cipher.getIV();
		ByteArrayOutputStream sealed = new ByteArrayOutputStream();
		sealed.write(iv.length);
		sealed.write(iv);
		sealed.write(cipher.doFinal(plain.toByteArray()));
		File whole = new File(file.getPath() + ".new");
		file.getParentFile().mkdirs();
		try (FileOutputStream to = new FileOutputStream(whole)) {
			sealed.writeTo(to);
		}
		if (!whole.renameTo(file)) {
			throw new IOException("cannot write " + file.getName());
		}
	}

	private static KeyStore store()
			throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		return store;
	}

	private static SecretKey key()
			throws GeneralSecurityException, IOException {
		return (SecretKey) store().getKey(ALIAS, null);
	}

	private static void forgetKey() {
		try {
			store().deleteEntry(ALIAS);
		} catch (IOException | GeneralSecurityException | RuntimeException e) {
			// Then the next write fails as well.
		}
	}
}
