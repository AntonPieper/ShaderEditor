package de.markusfisch.android.shadereditor.git;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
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
import java.util.zip.GZIPInputStream;

/**
 * Git's smart HTTP protocol, reading only, over the bare repositories of a
 * folder: http://…/name.git. (The JDK's HttpServer is not on the classpath
 * of Android unit tests.)
 */
final class GitServer implements AutoCloseable {
	private final File root;
	private final ServerSocket socket;
	// Of an answer with a pack, only this many bytes leave; all when 0.
	volatile int breakAfter;

	GitServer(File root) throws IOException {
		this.root = root;
		socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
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
		return "http://127.0.0.1:" + socket.getLocalPort() + "/" + name;
	}

	private void answer(Socket client) throws IOException {
		InputStream in = new BufferedInputStream(client.getInputStream());
		String[] request = line(in).split(" ");
		int length = 0;
		boolean chunked = false;
		boolean gzip = false;
		for (String header; !(header = line(in)).isEmpty(); ) {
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
		File folder = new File(root, path.substring(1, path.length() -
				(advertise ? "/info/refs" : "/git-upload-pack").length()));
		if (!folder.isDirectory()) {
			out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"
					.getBytes(StandardCharsets.US_ASCII));
			return;
		}
		ByteArrayOutputStream answer = new ByteArrayOutputStream();
		try (Repository repository = new RepositoryBuilder().setGitDir(folder)
				.build()) {
			UploadPack upload = new UploadPack(repository);
			upload.setBiDirectionalPipe(false);
			if (advertise) {
				org.eclipse.jgit.transport.PacketLineOut lines =
						new org.eclipse.jgit.transport.PacketLineOut(answer);
				lines.writeString("# service=git-upload-pack\n");
				lines.end();
				upload.sendAdvertisedRefs(
						new RefAdvertiser.PacketLineOutRefAdvertiser(lines));
			} else {
				InputStream sent = new ByteArrayInputStream(body);
				upload.upload(gzip ? new GZIPInputStream(sent) : sent,
						answer, null);
			}
		}
		byte[] bytes = answer.toByteArray();
		int send = !advertise && breakAfter > 0
				? Math.min(breakAfter, bytes.length)
				: bytes.length;
		out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/" +
				"x-git-upload-pack-" + (advertise ? "advertisement" : "result") +
				"\r\nConnection: close\r\n\r\n")
				.getBytes(StandardCharsets.US_ASCII));
		out.write(bytes, 0, send);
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
	}
}
