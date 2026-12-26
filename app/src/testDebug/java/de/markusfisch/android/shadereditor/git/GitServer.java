package de.markusfisch.android.shadereditor.git;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser;
import org.eclipse.jgit.transport.UploadPack;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

import javax.net.ServerSocketFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Git's smart HTTP protocol over the bare repositories of a folder:
 * http://…/name.git, or https:// with a certificate of its own that this
 * JVM trusts while the server runs. (The JDK's HttpServer is not on the
 * classpath of Android unit tests.) A test that runs it over TLS turns
 * Robolectric's Conscrypt off, whose handshake fails on a Linux JVM.
 */
final class GitServer implements AutoCloseable {
	private final File root;
	private final ServerSocket socket;
	// Of an answer with a pack, only this many bytes leave; all when 0.
	volatile int breakAfter;
	// What a password may do: "rw", "r" or "none". Empty: nobody is asked.
	final Map<String, String> tokens = new ConcurrentHashMap<>();
	// The sign-ins it offers where it asks for one.
	volatile String[] offers = {"Basic realm=\"GitHub\""};
	// Where requests are sent on to: at once, or once signed in.
	volatile String sendOn;
	volatile boolean sendOnSignedIn;
	// Only what is posted is sent on.
	volatile boolean sendOnPosts;
	/** The passwords that came, one for each request that had one. */
	final List<String> came =
			Collections.synchronizedList(new ArrayList<>());
	private final boolean tls;
	private SSLSocketFactory before;

	GitServer(File root) throws IOException {
		this(root, false);
	}

	GitServer(File root, boolean tls) throws IOException {
		this.root = root;
		this.tls = tls;
		ServerSocketFactory factory = ServerSocketFactory.getDefault();
		if (tls) {
			try {
				factory = secure().getServerSocketFactory();
			} catch (GeneralSecurityException | InterruptedException e) {
				throw new IOException(e);
			}
		}
		socket = factory.createServerSocket(0, 50,
				InetAddress.getLoopbackAddress());
		Thread accept = new Thread(() -> {
			while (!socket.isClosed()) {
				try (Socket client = socket.accept()) {
					answer(client);
				} catch (IOException e) {
					// The client went away, or the server closed.
				}
			}
		});
		accept.setDaemon(true);
		accept.start();
	}

	String url(String name) {
		return (tls ? "https" : "http") + "://127.0.0.1:" +
				socket.getLocalPort() + "/" + name;
	}

	// The certificate of this run, one for all servers.
	private static KeyStore made;

	private static synchronized KeyStore certificate() throws IOException,
			GeneralSecurityException, InterruptedException {
		if (made != null) {
			return made;
		}
		File store = File.createTempFile("tls", ".p12");
		store.delete();
		char[] password = "testtest".toCharArray();
		Process keytool = new ProcessBuilder(
				System.getProperty("java.home") + "/bin/keytool",
				"-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1",
				"-alias", "t", "-dname", "CN=test", "-ext",
				"SAN=ip:127.0.0.1,dns:localhost", "-validity", "2",
				"-storetype", "PKCS12", "-keystore", store.getPath(),
				"-storepass", "testtest").redirectErrorStream(true)
				.start();
		// What it says, or it may wait for room to say more.
		keytool.getInputStream().readAllBytes();
		if (keytool.waitFor() != 0) {
			throw new IOException("keytool failed");
		}
		KeyStore keys = KeyStore.getInstance("PKCS12");
		try (InputStream in = new java.io.FileInputStream(store)) {
			keys.load(in, password);
		}
		store.delete();
		made = keys;
		return keys;
	}

	// Which this JVM then trusts.
	private SSLContext secure() throws IOException, GeneralSecurityException,
			InterruptedException {
		KeyStore keys = certificate();
		char[] password = "testtest".toCharArray();
		KeyManagerFactory own = KeyManagerFactory.getInstance(
				KeyManagerFactory.getDefaultAlgorithm());
		own.init(keys, password);
		KeyStore trusted = KeyStore.getInstance("PKCS12");
		trusted.load(null);
		Certificate certificate = keys.getCertificate("t");
		trusted.setCertificateEntry("t", certificate);
		TrustManagerFactory trust = TrustManagerFactory.getInstance(
				TrustManagerFactory.getDefaultAlgorithm());
		trust.init(trusted);
		SSLContext client = SSLContext.getInstance("TLS");
		client.init(null, trust.getTrustManagers(), null);
		before = HttpsURLConnection.getDefaultSSLSocketFactory();
		HttpsURLConnection.setDefaultSSLSocketFactory(
				client.getSocketFactory());
		SSLContext server = SSLContext.getInstance("TLS");
		server.init(own.getKeyManagers(), null, null);
		return server;
	}

	private void answer(Socket client) throws IOException {
		InputStream in = new BufferedInputStream(client.getInputStream());
		String[] request = line(in).split(" ");
		int length = 0;
		boolean chunked = false;
		boolean gzip = false;
		String password = null;
		for (String header; !(header = line(in)).isEmpty(); ) {
			if (header.startsWith("Authorization: Basic ")) {
				String both = new String(Base64.getDecoder().decode(
						header.substring(21)), StandardCharsets.UTF_8);
				password = both.substring(both.indexOf(':') + 1);
				came.add(password);
			}
			String lower = header.toLowerCase(java.util.Locale.ROOT);
			if (lower.startsWith("content-length:")) {
				length = Integer.parseInt(lower.substring(15).trim());
			}
			chunked |= lower.startsWith("transfer-encoding:") &&
					lower.contains("chunked");
			gzip |= lower.startsWith("content-encoding:") &&
					lower.contains("gzip");
		}
		byte[] body = chunked ? chunks(in) : in.readNBytes(length);
		OutputStream out = client.getOutputStream();
		String path = request[1].split("\\?")[0];
		boolean advertise = path.endsWith("/info/refs");
		boolean writes = request[1].endsWith("git-receive-pack");
		String may = password != null ? tokens.get(password) : null;
		if (sendOn != null && (!sendOnSignedIn || may != null) &&
				(!sendOnPosts || request[0].equals("POST"))) {
			answer(out, "302 Found\r\nLocation: " + sendOn + request[1]);
			return;
		}
		if (!tokens.isEmpty() && may == null) {
			StringBuilder refusal = new StringBuilder("401 Unauthorized");
			for (String offer : offers) {
				refusal.append("\r\nWWW-Authenticate: ").append(offer);
			}
			answer(out, refusal.toString());
			return;
		}
		File folder = new File(root, path.substring(1, path.length() -
				(advertise ? "/info/refs" : writes ? "/git-receive-pack"
						: "/git-upload-pack").length()));
		if (!folder.isDirectory() || "none".equals(may)) {
			answer(out, "404 Not Found");
			return;
		}
		if (writes && "r".equals(may)) {
			answer(out, "403 Forbidden");
			return;
		}
		String service = writes ? "git-receive-pack" : "git-upload-pack";
		ByteArrayOutputStream answer = new ByteArrayOutputStream();
		try (Repository repository = new RepositoryBuilder().setGitDir(folder)
				.build()) {
			UploadPack upload = new UploadPack(repository);
			upload.setBiDirectionalPipe(false);
			ReceivePack receive = new ReceivePack(repository);
			receive.setBiDirectionalPipe(false);
			InputStream sent = new ByteArrayInputStream(body);
			InputStream plain = gzip ? new GZIPInputStream(sent) : sent;
			if (advertise) {
				PacketLineOut lines = new PacketLineOut(answer);
				lines.writeString("# service=" + service + "\n");
				lines.end();
				RefAdvertiser to =
						new RefAdvertiser.PacketLineOutRefAdvertiser(lines);
				if (writes) {
					receive.sendAdvertisedRefs(to);
				} else {
					upload.sendAdvertisedRefs(to);
				}
			} else if (writes) {
				receive.receive(plain, answer, null);
			} else {
				upload.upload(plain, answer, null);
			}
		} catch (org.eclipse.jgit.transport.ServiceMayNotContinueException |
				org.eclipse.jgit.errors.PackProtocolException e) {
			throw new IOException(e);
		}
		byte[] bytes = answer.toByteArray();
		int send = !advertise && breakAfter > 0
				? Math.min(breakAfter, bytes.length)
				: bytes.length;
		out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/" +
				"x-" + service + "-" + (advertise ? "advertisement" : "result") +
				"\r\nConnection: close\r\n\r\n")
				.getBytes(StandardCharsets.US_ASCII));
		out.write(bytes, 0, send);
		out.flush();
	}

	private static void answer(OutputStream out, String status)
			throws IOException {
		out.write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\n" +
				"Connection: close\r\n\r\n")
				.getBytes(StandardCharsets.US_ASCII));
		out.flush();
	}

	private static byte[] chunks(InputStream in) throws IOException {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		for (int size; (size = Integer.parseInt(line(in).trim(), 16)) > 0; ) {
			body.write(in.readNBytes(size));
			line(in);
		}
		line(in);
		return body.toByteArray();
	}

	private static String line(InputStream in) throws IOException {
		StringBuilder line = new StringBuilder();
		for (int c; (c = in.read()) >= 0 && c != '\n'; ) {
			if (c != '\r') {
				line.append((char) c);
			}
		}
		return line.toString();
	}

	@Override
	public void close() throws IOException {
		socket.close();
		if (before != null) {
			HttpsURLConnection.setDefaultSSLSocketFactory(before);
		}
	}
}
