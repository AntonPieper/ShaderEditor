package de.markusfisch.android.shadereditor.git;

import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.command.AbstractCommandSupport;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.transport.UploadPack;

import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Git over ssh for the bare repositories of a folder, by key only. */
final class SshGitServer implements AutoCloseable {
	/** The keys that may come in, as a forge takes them, less the comment. */
	final Set<String> allowed = ConcurrentHashMap.newKeySet();
	final KeyPair key;
	// The connection ends after this many bytes of an answer; never when 0.
	volatile int breakAfter;
	// The connection ends when a key is offered.
	volatile boolean endAtSignIn;
	private final SshServer server = SshServer.setUpDefaultServer();

	SshGitServer(File root, String algorithm, int port) throws Exception {
		KeyPairGenerator maker = KeyPairGenerator.getInstance(algorithm);
		maker.initialize(algorithm.equals("EC") ? 256 : 2048);
		key = maker.generateKeyPair();
		server.setHost("127.0.0.1");
		server.setPort(port);
		server.setKeyPairProvider(KeyPairProvider.wrap(key));
		server.setPublickeyAuthenticator((user, offered, session) -> {
			if (endAtSignIn) {
				session.close(true);
			}
			return !endAtSignIn &&
					allowed.contains(PublicKeyEntry.toString(offered));
		});
		server.setCommandFactory((channel, command) ->
				new AbstractCommandSupport(command, null) {
					@Override
					public void run() {
						try {
							onExit(serve(root));
						} catch (IOException e) {
							channel.getSession().close(true);
						}
					}

					private int serve(File root) throws IOException {
						String[] parts = getCommand().split("'");
						File folder = new File(root, parts[1]);
						if (!folder.isDirectory()) {
							getErrorStream().write("no such repository\n"
									.getBytes(StandardCharsets.US_ASCII));
							getErrorStream().flush();
							return 128;
						}
						try (Repository repository = new RepositoryBuilder()
								.setGitDir(folder).build()) {
							new UploadPack(repository).upload(getInputStream(),
									breaking(getOutputStream()), null);
						}
						return 0;
					}
				});
		server.start();
	}

	private OutputStream breaking(OutputStream out) {
		int most = breakAfter;
		return most == 0 ? out : new FilterOutputStream(out) {
			private int sent;

			@Override
			public void write(byte[] bytes, int start, int count)
					throws IOException {
				sent += count;
				if (sent > most) {
					throw new IOException("broken off");
				}
				out.write(bytes, start, count);
			}
		};
	}

	int port() {
		return server.getPort();
	}

	String url(String name) {
		return "ssh://git@127.0.0.1:" + port() + "/" + name;
	}

	/** As its owner does on the page of the repository. */
	void allow(PhoneKey phone) {
		allowed.add(phone.line().replace(" ShaderEditor", ""));
	}

	@Override
	public void close() throws IOException {
		server.stop(true);
	}
}
