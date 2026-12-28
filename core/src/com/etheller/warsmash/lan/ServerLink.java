package com.etheller.warsmash.lan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * LOCAL CHANGE: the line between the program that keeps a server up (desktop's DedicatedServer) and the game it runs.
 * The game reads one command a line from its standard input and answers with lines that begin with {@link #MARK}. When
 * the input ends, the other program is gone, and the game saves and ends too.
 */
public final class ServerLink {
	public static final String MARK = "@SERVER ";
	public static final String QUIT = "quit";
	/** Ends the match, saved first, and the players come back to the lobby that opens next. */
	public static final String TO_LOBBY = "lobby";
	private static final boolean ON = "1".equals(System.getProperty("warsmash.lan.control"));

	private ServerLink() {
	}

	static boolean isOn() {
		return ON;
	}

	/** Tells the other program something; without one it does nothing. */
	public static void tell(final String line) {
		if (ON) {
			synchronized (System.out) {
				System.out.println(MARK + line.replace('\n', ' ').replace('\r', ' '));
				System.out.flush();
			}
		}
	}

	/** Hears what a player types in a match, to whomever it is said. */
	interface MatchChat {
		void said(int playerIndex, String text);
	}

	private static volatile MatchChat matchChat;

	static void setMatchChat(final MatchChat listener) {
		matchChat = listener;
	}

	/** The match tells it of each line of chat, on the game's thread. */
	public static void said(final int playerIndex, final String text) {
		final MatchChat listener = matchChat;
		if (listener != null) {
			listener.said(playerIndex, text);
		}
	}

	/** Reads commands until the input ends; the commands are run by whoever is given. */
	static void listen(final Consumer<String> command) {
		if (!ON) {
			return;
		}
		final Thread thread = new Thread("server-link") {
			@Override
			public void run() {
				try (BufferedReader in = new BufferedReader(
						new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
					for (String line = in.readLine(); line != null; line = in.readLine()) {
						command.accept(line.trim());
					}
				}
				catch (final IOException e) {
					// as good as the end of the input
				}
				command.accept(QUIT);
			}
		};
		thread.setDaemon(true);
		thread.start();
	}
}
