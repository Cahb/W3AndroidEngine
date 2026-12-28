package com.etheller.warsmash.desktop.server;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * The server's page and the interface under it: GET /api/state, POST /api/load, new, save, kick, restart, stop. All of
 * it asks for the password (any user name). A command also needs the header X-Server, which another site's page cannot
 * send in this one's name.
 */
final class ServerWeb {
	private static final int MOST_BODY = 4096;
	private static final long WRONG_PASSWORD_MS = 700;

	/** What the page can do; the texts it returns are shown to the user. */
	interface Control {
		String state() throws IOException;

		String command(String name, Map<String, String> values) throws IOException;
	}

	private final Control control;
	/** The user's name, a colon and the password, as browsers send them. */
	private final byte[] login;
	private final HttpServer server;

	ServerWeb(final int port, final String user, final String password, final Control control) throws IOException {
		this.control = control;
		this.login = (user + ":" + password).getBytes(StandardCharsets.UTF_8);
		this.server = HttpServer.create(new InetSocketAddress(port), 16);
		this.server.createContext("/", this::answer);
		this.server.setExecutor(Executors.newFixedThreadPool(4, task -> {
			final Thread thread = new Thread(task, "server-web");
			thread.setDaemon(true);
			return thread;
		}));
		this.server.start();
	}

	int port() {
		return this.server.getAddress().getPort();
	}

	void stop() {
		this.server.stop(0);
	}

	private void answer(final HttpExchange http) throws IOException {
		try (HttpExchange exchange = http) {
			try {
				if (!isAllowed(exchange.getRequestHeaders().getFirst("Authorization"))) {
					exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"Warcraft server\", charset=\"UTF-8\"");
					send(exchange, 401, "text/plain", "The login, please.");
					return;
				}
				final String path = exchange.getRequestURI().getPath();
				final String method = exchange.getRequestMethod();
				if ("GET".equals(method) && "/".equals(path)) {
					try (InputStream page = ServerWeb.class.getResourceAsStream("/server/page.html")) {
						send(exchange, 200, "text/html", new String(page.readAllBytes(), StandardCharsets.UTF_8));
					}
				}
				else if ("GET".equals(method) && "/api/state".equals(path)) {
					send(exchange, 200, "application/json", this.control.state());
				}
				else if ("POST".equals(method) && path.startsWith("/api/")) {
					if (exchange.getRequestHeaders().getFirst("X-Server") == null) {
						send(exchange, 403, "text/plain", "The header X-Server is missing.");
						return;
					}
					final byte[] body = exchange.getRequestBody().readNBytes(MOST_BODY);
					send(exchange, 200, "text/plain",
							this.control.command(path.substring(5), values(new String(body, StandardCharsets.UTF_8))));
				}
				else {
					send(exchange, 404, "text/plain", "There is no such thing here.");
				}
			}
			catch (final IllegalArgumentException e) {
				send(exchange, 400, "text/plain", String.valueOf(e.getMessage()));
			}
		}
	}

	private boolean isAllowed(final String header) {
		if ((header == null) || !header.startsWith("Basic ")) {
			return false;
		}
		String given = "";
		try {
			given = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
		}
		catch (final IllegalArgumentException e) {
			// not a password at all
		}
		final boolean right = MessageDigest.isEqual(this.login, given.getBytes(StandardCharsets.UTF_8));
		if (!right) {
			try {
				Thread.sleep(WRONG_PASSWORD_MS);
			}
			catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		return right;
	}

	static Map<String, String> values(final String body) {
		final Map<String, String> values = new HashMap<>();
		for (final String part : body.split("&")) {
			final int equals = part.indexOf('=');
			if (equals > 0) {
				values.put(URLDecoder.decode(part.substring(0, equals), StandardCharsets.UTF_8),
						URLDecoder.decode(part.substring(equals + 1), StandardCharsets.UTF_8));
			}
		}
		return values;
	}

	private static void send(final HttpExchange exchange, final int status, final String type, final String text)
			throws IOException {
		final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
		exchange.getResponseHeaders().set("Cache-Control", "no-store");
		exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
		exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
	}
}
