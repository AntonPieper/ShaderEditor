package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.UserInfo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * The one key each host is known by: GitHub's, and those somebody confirmed,
 * in a file as ssh writes it. Not JSch's own list: that takes a known host
 * with a key of another kind for a new one, and one on another port for the
 * same.
 */
@RequiresApi(26)
final class HostKeys implements HostKeyRepository {
	// From https://api.github.com/meta, 2026-12-24.
	private static final String GITHUB = " ecdsa-sha2-nistp256 " +
			"AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBEmKSENj" +
			"QEezOmxkZMy7opKgwFB9nkt5YRrYMjNuG5N87uRgg6CLrbo5wAdT/y6v0mKV" +
			"0U2w0WZ2YB/++Tpockg=";
	// GitHub's docs name the same keys for its port 443, not for www.
	private static final List<String> OWN =
			List.of("github.com" + GITHUB, "[ssh.github.com]:443" + GITHUB);

	private final File file;
	// The line of the host that was refused last.
	private String met;

	HostKeys(File file) {
		this.file = file;
	}

	private List<String> lines() throws IOException {
		List<String> lines = new ArrayList<>(OWN);
		if (file.isFile()) {
			lines.addAll(Files.readAllLines(file.toPath()));
		}
		return lines;
	}

	/** A host somebody chose to know, and its key's fingerprint. */
	record Known(String host, String fingerprint) {
	}

	/** Those that were trusted here; not the ones the app brings. */
	List<Known> known() {
		List<Known> known = new ArrayList<>();
		try {
			for (String line : lines()) {
				String[] parts = line.split(" ");
				// A line that is none hides no other.
				if (!OWN.contains(line) && parts.length == 3) {
					try {
						known.add(new Known(parts[0],
								fingerprintOf(parts[2])));
					} catch (IllegalArgumentException e) {
						// Not a key.
					}
				}
			}
		} catch (IOException e) {
			// Nothing to list; connecting says what is wrong.
		}
		return known;
	}

	/** Know host no more, as when its server has a new key. */
	void forget(String host) throws IOException {
		synchronized (HostKeys.class) {
			List<String> lines = lines();
			lines.removeAll(OWN);
			for (Iterator<String> i = lines.iterator(); i.hasNext(); ) {
				if (i.next().startsWith(host + " ")) {
					i.remove();
				}
			}
			write(lines);
		}
	}

	// The type and the key host is known by, or null.
	private String[] known(String host) {
		try {
			for (String line : lines()) {
				String[] parts = line.split(" ");
				if (parts[0].equals(host.toLowerCase(Locale.ROOT))) {
					return new String[]{parts[1], parts[2]};
				}
			}
			return null;
		} catch (IOException e) {
			// Never taken for a host that nobody knows yet.
			throw new IllegalStateException(e);
		}
	}

	@Override
	public int check(String host, byte[] key) {
		String sent = Base64.getEncoder().encodeToString(key);
		String[] known = known(host);
		if (known != null && known[1].equals(sent)) {
			return OK;
		}
		try {
			met = host.toLowerCase(Locale.ROOT) + " " +
					new HostKey(host, key).getType() + " " + sent;
		} catch (JSchException e) {
			throw new IllegalStateException(e);
		}
		return known == null ? NOT_INCLUDED : CHANGED;
	}

	/** The line of the host that was refused, or null. */
	String met() {
		return met;
	}

	/** As {@link #met()} gave it, in another process. */
	void met(String line) {
		met = line;
	}

	/** Know the host that was refused by the key it showed. */
	void trust() throws IOException {
		synchronized (HostKeys.class) {
			List<String> lines = lines();
			lines.removeAll(OWN);
			lines.add(met);
			write(lines);
		}
	}

	private void write(List<String> lines) throws IOException {
		file.getParentFile().mkdirs();
		Path whole = new File(file.getPath() + ".new").toPath();
		Files.write(whole, lines);
		Files.move(whole, file.toPath(), StandardCopyOption.ATOMIC_MOVE);
	}

	/** Of the key that was refused, as ssh and the forges write it. */
	String fingerprint() {
		return fingerprintOf(met.split(" ")[2]);
	}

	private static String fingerprintOf(String key) {
		try {
			return "SHA256:" + Base64.getEncoder().withoutPadding()
					.encodeToString(MessageDigest.getInstance("SHA-256")
							.digest(Base64.getDecoder().decode(key)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The kind of the key that was refused: a host may have one of each. */
	String kind() {
		return switch (met.split(" ")[1]) {
			case "ssh-ed25519" -> "ED25519";
			case "ssh-rsa" -> "RSA";
			default -> "ECDSA";
		};
	}

	// Asked for the kind of key to prefer: the one that is known.
	@Override
	public HostKey[] getHostKey(String host, String type) {
		String[] known = known(host);
		try {
			return known == null ? null : new HostKey[]{new HostKey(host,
					Base64.getDecoder().decode(known[1]))};
		} catch (JSchException e) {
			throw new IllegalStateException(e);
		}
	}

	// Asked for those that are revoked.
	@Override
	public HostKey[] getHostKey() {
		return null;
	}

	@Override
	public String getKnownHostsRepositoryID() {
		return file.getName();
	}

	@Override
	public void add(HostKey key, UserInfo info) {
		// Only trust() adds one.
	}

	@Override
	public void remove(String host, String type) {
	}

	@Override
	public void remove(String host, String type, byte[] key) {
	}
}
