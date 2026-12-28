package com.etheller.warsmash.lan;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

import com.etheller.warsmash.util.Log;

/**
 * LOCAL CHANGE: the saves a server without a player hands to those who join: the one the match goes on from, and the
 * newest of the running match for a player who comes back. The START message's header says that there is such a server,
 * at which port, and what the first save's SHA-256 is.
 */
final class LanSaves {
	static final int START = 1;
	static final int NEWEST = 2;
	private static final int MARK = 0x53415645;
	private static final int BASE = 8 + 8 + 4;
	private static final int HASH = 32;
	private static final int MOST_BYTES = 256 << 20;
	private static final int TIMEOUT_MS = 10000;

	private LanSaves() {
	}

	/** Serves the two saves of a folder until the program ends; returns the port. */
	static int serve(final Path folder, final int port) throws IOException {
		final ServerSocket server = new ServerSocket(port);
		final Thread thread = new Thread("lan-saves") {
			@Override
			public void run() {
				while (true) {
					try {
						final Socket socket = server.accept();
						final Thread answer = new Thread(() -> answer(socket, folder), "lan-saves-answer");
						answer.setDaemon(true);
						answer.start();
					}
					catch (final IOException e) {
						Log.warn("SERVER: a save was asked for and not sent: " + e);
					}
				}
			}
		};
		thread.setDaemon(true);
		thread.start();
		return server.getLocalPort();
	}

	private static void answer(final Socket socket, final Path folder) {
		try (Socket s = socket) {
			s.setSoTimeout(TIMEOUT_MS);
			final int which = new DataInputStream(s.getInputStream()).readInt();
			final Path file = folder.resolve(which == START ? "start.w3z" : "newest.w3z");
			final byte[] bytes = Files.exists(file) ? Files.readAllBytes(file) : new byte[0];
			final DataOutputStream out = new DataOutputStream(s.getOutputStream());
			out.writeInt(bytes.length);
			out.write(sha256(bytes));
			out.write(bytes);
			out.flush();
		}
		catch (final IOException e) {
			Log.warn("SERVER: a save was not sent: " + e);
		}
	}

	/** The header of a match of this server. */
	static byte[] header(final byte[] base, final int port, final File start) throws IOException {
		return ByteBuffer.allocate(BASE + 4 + 4 + HASH).put(base).putInt(MARK).putInt(port)
				.put(start == null ? new byte[HASH] : sha256(Files.readAllBytes(start.toPath()))).array();
	}

	static boolean served(final byte[] header) {
		return (header.length == (BASE + 4 + 4 + HASH)) && (ByteBuffer.wrap(header).getInt(BASE) == MARK);
	}

	/** The save the match goes on from, from this machine if it has it already; null when it began anew. */
	static File start(final byte[] header, final String host) throws IOException {
		final byte[] hash = Arrays.copyOfRange(header, BASE + 8, header.length);
		if (Arrays.equals(hash, new byte[HASH])) {
			return null;
		}
		final File kept = new File("LanSaves", String.format("%016x.w3z", ByteBuffer.wrap(hash).getLong()));
		if (kept.isFile() && Arrays.equals(hash, sha256(Files.readAllBytes(kept.toPath())))) {
			return kept;
		}
		final byte[] bytes = fetch(host, ByteBuffer.wrap(header).getInt(BASE + 4), START);
		if (!Arrays.equals(hash, sha256(bytes))) {
			throw new IOException("the save of the server is not the one this match goes on from");
		}
		return keep(bytes, kept);
	}

	/** The newest save of the running match, or null when there is none to have: then all of it is played again. */
	static File newest(final byte[] header, final String host) {
		try {
			final byte[] bytes = fetch(host, ByteBuffer.wrap(header).getInt(BASE + 4), NEWEST);
			return bytes.length == 0 ? null : keep(bytes, new File("LanSaves", "newest.w3z"));
		}
		catch (final IOException e) {
			Log.warn("LAN: no newer save from the server: " + e);
			return null;
		}
	}

	private static byte[] fetch(final String host, final int port, final int which) throws IOException {
		try (Socket s = new Socket()) {
			s.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
			s.setSoTimeout(TIMEOUT_MS);
			new DataOutputStream(s.getOutputStream()).writeInt(which);
			final DataInputStream in = new DataInputStream(s.getInputStream());
			final int length = in.readInt();
			if ((length < 0) || (length > MOST_BYTES)) {
				throw new IOException("a save of " + length + " bytes");
			}
			final byte[] hash = new byte[HASH];
			in.readFully(hash);
			final byte[] bytes = new byte[length];
			in.readFully(bytes);
			if (!Arrays.equals(hash, sha256(bytes))) {
				throw new IOException("the save arrived broken");
			}
			Log.warn("LAN: got a save of " + length + " bytes from the server");
			return bytes;
		}
	}

	private static File keep(final byte[] bytes, final File file) throws IOException {
		file.getParentFile().mkdirs();
		final Path part = new File(file.getPath() + ".part").toPath();
		Files.write(part, bytes);
		Files.move(part, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
		return file;
	}

	private static byte[] sha256(final byte[] bytes) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(bytes);
		}
		catch (final NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
