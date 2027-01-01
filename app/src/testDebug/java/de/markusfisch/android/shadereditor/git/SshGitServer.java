package de.markusfisch.android.shadereditor.git;

import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.command.AbstractCommandSupport;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.UploadPack;

import java.io.File;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Git over ssh for the bare repositories of a folder, by key only. */
final class SshGitServer implements AutoCloseable {
	/** The keys that may come in, as a forge takes them, less the comment. */
	final Set<String> allowed = ConcurrentHashMap.newKeySet();
	final KeyPair key;
	// The connection ends after this many bytes of an answer; never when 0.
	volatile int breakAfter;
	// The connection ends after this many bytes of a push; never when 0.
	volatile int breakPushAfter;
	// The connection ends when a push is stored, before it is answered.
	volatile boolean endAtReport;
	// What a push is refused with before it begins, as GitHub does; "" ends
	// the connection.
	volatile String refusal;
	// So many fetches lose the connection before anything is said.
	volatile int hangUps;
	// Runs before that, with what the phone sends.
	volatile Consumer<InputStream> atRefusal = in -> {
	};
	// Runs when a push has come, before it is stored; its answer refuses it.
	volatile Callable<String> atPush;
	// The connection ends when a key is offered.
	volatile boolean endAtSignIn;
	// Runs when a key is offered, while the phone waits for the answer.
	volatile Runnable atSignIn = () -> {
	};
	// What GitHub says of an account without write access.
	static final String READ_ONLY =
			"ERROR: Permission to anna/sky.git denied to bob.";
	// What is said where there is no such repository.
	volatile String none = "no such repository";
	private final SshServer server = SshServer.setUpDefaultServer();

	SshGitServer(File root, String algorithm, int port) throws Exception {
		KeyPairGenerator maker = KeyPairGenerator.getInstance(algorithm);
		if (!algorithm.equals("Ed25519")) {
			maker.initialize(algorithm.equals("EC") ? 256 : 2048);
		}
		key = maker.generateKeyPair();
		server.setHost("127.0.0.1");
		server.setPort(port);
		server.setKeyPairProvider(KeyPairProvider.wrap(key));
		server.setPublickeyAuthenticator((user, offered, session) -> {
			atSignIn.run();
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
							getErrorStream().write((none + "\n")
									.getBytes(StandardCharsets.US_ASCII));
							getErrorStream().flush();
							return 128;
						}
						boolean push = getCommand().startsWith(
								"git-receive-pack");
						if (!push && hangUps-- > 0) {
							throw new IOException("lost");
						}
						if (push && refusal != null) {
							atRefusal.accept(getInputStream());
							if (refusal.isEmpty()) {
								throw new IOException("broken off");
							}
							getErrorStream().write((refusal + "\n")
									.getBytes(StandardCharsets.US_ASCII));
							getErrorStream().flush();
							return 1;
						}
						try (Repository repository = new RepositoryBuilder()
								.setGitDir(folder).build()) {
							if (push) {
								receive(repository, getInputStream(),
										getOutputStream(), () -> channel
												.getSession().close(true));
								return 0;
							}
							new UploadPack(repository).upload(getInputStream(),
									breaking(getOutputStream()), null);
						}
						return 0;
					}
				});
		server.start();
	}

	private void receive(Repository repository, InputStream in,
			OutputStream out, Runnable hangUp) throws IOException {
		ReceivePack receive = new ReceivePack(repository);
		receive.setPreReceiveHook((pack, commands) -> {
			try {
				String no = atPush != null ? atPush.call() : null;
				if (no != null) {
					commands.forEach(command -> command.setResult(
							ReceiveCommand.Result.REJECTED_OTHER_REASON, no));
				}
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		int most = breakPushAfter;
		receive.receive(most == 0 ? in : new FilterInputStream(in) {
			private int came;

			@Override
			public int read(byte[] bytes, int start, int count)
					throws IOException {
				if (came > most) {
					hangUp.run();
					throw new IOException("broken off");
				}
				int read = super.read(bytes, start, Math.min(count, 1000));
				came += Math.max(0, read);
				return read;
			}
		}, endAtReport ? new FilterOutputStream(out) {
			@Override
			public void write(byte[] bytes, int start, int count)
					throws IOException {
				if (new String(bytes, start, count,
						StandardCharsets.ISO_8859_1).contains("unpack ok")) {
					hangUp.run();
					throw new IOException("broken off");
				}
				out.write(bytes, start, count);
			}
		} : out, null);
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
