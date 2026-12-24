package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchChangedHostKeyException;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.JSchUnknownHostKeyException;
import com.jcraft.jsch.Logger;
import com.jcraft.jsch.Session;

import org.eclipse.jgit.api.TransportConfigCallback;
import org.eclipse.jgit.transport.JschConfigSessionFactory;
import org.eclipse.jgit.transport.OpenSshConfig;
import org.eclipse.jgit.transport.SshTransport;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.util.FS;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;

/** How this phone signs in to one repository over ssh: with its key only. */
@RequiresApi(26)
final class Ssh extends JschConfigSessionFactory
		implements TransportConfigCallback {
	final Address address;
	final PhoneKey key;
	final HostKeys hosts;
	// The connection broke while signing in.
	private volatile boolean lost;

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
			Ssh ssh = new Ssh(address, PhoneKey.of(address.repository()));
			if (ssh.key.fresh) {
				throw new Repo.Failure(Repo.Problem.KEY_NEW, null, ssh);
			}
			return ssh;
		} catch (GeneralSecurityException | IOException |
				RuntimeException e) {
			throw new Repo.Failure(Repo.Problem.OTHER, e);
		}
	}

	/** What the key or the host is at fault for in e, or null. */
	Repo.Problem problem(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof JSchUnknownHostKeyException) {
				return Repo.Problem.HOST_UNKNOWN;
			} else if (cause instanceof JSchChangedHostKeyException) {
				return Repo.Problem.HOST_CHANGED;
			} else if (cause instanceof JSchException &&
					String.valueOf(cause.getMessage())
							.startsWith("Auth fail")) {
				return lost ? Repo.Problem.BROKEN : Repo.Problem.KEY_UNKNOWN;
			}
		}
		return null;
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
	}
}
