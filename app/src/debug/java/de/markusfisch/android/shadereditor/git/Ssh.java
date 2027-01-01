package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchAlgoNegoFailException;
import com.jcraft.jsch.JSchChangedHostKeyException;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.JSchUnknownHostKeyException;
import com.jcraft.jsch.Logger;
import com.jcraft.jsch.Session;

import org.eclipse.jgit.api.TransportConfigCallback;
import org.eclipse.jgit.transport.JschConfigSessionFactory;
import org.eclipse.jgit.transport.OpenSshConfig;
import org.eclipse.jgit.transport.RemoteSession;
import org.eclipse.jgit.transport.SshTransport;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.QuotedString;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.regex.Pattern;

/** How this phone signs in over ssh: with its key only. */
@RequiresApi(26)
final class Ssh extends JschConfigSessionFactory
		implements TransportConfigCallback {
	final Address address;
	final PhoneKey key;
	final HostKeys hosts;
	// What hosts say where they have no such repository for the key: GitHub
	// and GitLab, Forgejo, and Git itself behind a plain sshd.
	private static final Pattern NO_REPOSITORY = Pattern.compile(
			"(?i)not found|not be found|cannot find|does not exist|no such|" +
					"not authorized to read|not appear to be a git repository");

	// The connection broke while signing in.
	private volatile boolean lost;
	// The last one asked for.
	private Session signedIn;

	private Ssh(Address address, PhoneKey key) {
		this.address = address;
		this.key = key;
		hosts = new HostKeys(new File(FS.DETECTED.userHome(), "known_hosts"));
	}

	/**
	 * For the repository at url; null where that is not over ssh. A key that
	 * had to be made fails at once: nobody knows it yet.
	 */
	static Ssh of(String url) throws Repo.Failure {
		Address address;
		try {
			address = url != null ? Address.of(url) : null;
		} catch (Address.Refused e) {
			address = null;
		}
		if (address == null || !address.ssh()) {
			return null;
		}
		try {
			Ssh ssh = new Ssh(address, PhoneKey.of());
			if (ssh.key.fresh) {
				throw new Repo.Failure(Repo.Problem.KEY_NEW, null, ssh);
			}
			return ssh;
		} catch (GeneralSecurityException | IOException |
				RuntimeException e) {
			throw new Repo.Failure(Repo.Problem.NO_KEY_STORE, e);
		}
	}

	/** What the key or the host is at fault for in e, or null. */
	Repo.Problem problem(Throwable e) {
		if (key.failed) {
			return Repo.Problem.NO_KEY_STORE;
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof JSchUnknownHostKeyException) {
				return Repo.Problem.HOST_UNKNOWN;
			} else if (cause instanceof JSchChangedHostKeyException) {
				return Repo.Problem.HOST_CHANGED;
			} else if (cause instanceof JSchAlgoNegoFailException refused &&
					onlyEd25519(refused)) {
				return Repo.Problem.HOST_ED25519;
			} else if (cause instanceof JSchException &&
					String.valueOf(cause.getMessage())
							.startsWith("Auth fail")) {
				return lost ? Repo.Problem.BROKEN : Repo.Problem.KEY_UNKNOWN;
			}
		}
		return null;
	}

	// JSch checks such a key with Java 15 or BouncyCastle, and Android
	// reads neither JSch's classes for the one nor has the app the other.
	private static boolean onlyEd25519(JSchAlgoNegoFailException e) {
		if (!"server_host_key".equals(e.getAlgorithmName())) {
			return false;
		}
		for (String kind : e.getServerProposal().split(",")) {
			if (!kind.startsWith("ssh-ed25519")) {
				return false;
			}
		}
		return true;
	}

	/**
	 * What the host says to service, Git's command for a push or a fetch, at
	 * this repository, "" where it says nothing. JGit does not tell where the host ends the command at once.
	 * Nothing is pushed.
	 */
	String refusal(String service, int seconds) throws IOException {
		int millis = seconds * 1000;
		RemoteSession session = null;
		try {
			URIish uri = new URIish(address.url());
			session = getSession(uri, null, FS.DETECTED, millis);
			signedIn.setTimeout(millis);
			String path = uri.getPath();
			ChannelExec command = (ChannelExec) signedIn.openChannel("exec");
			command.setCommand(service + " " +
					QuotedString.BOURNE.quote(uri.getScheme() != null &&
							path.startsWith("/~") ? path.substring(1) : path));
			command.setOutputStream(new ByteArrayOutputStream());
			InputStream says = command.getExtInputStream();
			// Not setInputStream(): JSch copies from that on a thread, and
			// fails where the host ends the command before that starts.
			OutputStream in = command.getOutputStream();
			command.connect(millis);
			try (in) {
				// To Git: that was all.
				in.write("0000".getBytes(StandardCharsets.US_ASCII));
			} catch (IOException e) {
				// It has ended already; what it said is still there.
			}
			ByteArrayOutputStream words = new ByteArrayOutputStream();
			byte[] part = new byte[1024];
			// Ends with the command or the connection.
			for (int read; (read = says.read(part)) >= 0; ) {
				words.write(part, 0, read);
			}
			return reason(new String(words.toByteArray(),
					StandardCharsets.UTF_8));
		} catch (JSchException | URISyntaxException e) {
			throw new IOException(e);
		} finally {
			if (session != null) {
				session.disconnect();
			}
		}
	}

	/**
	 * Whether words, as refusal() gives them, are against the key or its
	 * account, not that there is no such repository for it.
	 */
	static boolean objects(String words) {
		return !words.isEmpty() && !NO_REPOSITORY.matcher(words).find();
	}

	// The line that gives the reason: forges mark it, some amid others.
	private static String reason(String words) {
		String mark = "ERROR: ";
		String first = "";
		for (String line : words.split("\\R")) {
			int at = line.indexOf(mark);
			if (at >= 0) {
				return line.substring(at + mark.length()).trim();
			} else if (first.isEmpty()) {
				first = line.trim();
			}
		}
		return first;
	}

	@Override
	public void configure(Transport transport) {
		if (transport instanceof SshTransport ssh) {
			ssh.setSshSessionFactory(this);
		}
	}

	@Override
	protected JSch createDefaultJSch(FS fs) throws JSchException {
		JSch jsch = new JSch();
		// The one place that tells a connection lost while signing in from
		// a key that is refused: both end in "Auth fail".
		jsch.setInstanceLogger(new Logger() {
			@Override
			public boolean isEnabled(int level) {
				return level == WARN;
			}

			@Override
			public void log(int level, String message) {
			}

			@Override
			public void log(int level, String message, Throwable cause) {
				lost |= cause instanceof IOException;
			}
		});
		jsch.setHostKeyRepository(hosts);
		jsch.addIdentity(key, null);
		return jsch;
	}

	@Override
	protected void configure(OpenSshConfig.Host host, Session session) {
		session.setConfig("PreferredAuthentications", "publickey");
		signedIn = session;
	}
}
