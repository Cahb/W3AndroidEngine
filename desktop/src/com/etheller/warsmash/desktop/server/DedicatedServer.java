package com.etheller.warsmash.desktop.server;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.etheller.warsmash.lan.ServerLink;

/**
 * LOCAL CHANGE: keeps a server without a player up. Each match and its lobby run in a program of their own
 * (HeadlessLauncher), so that this one outlives its crashes and no match leaves anything behind for the next. What it
 * does is told to it from its web page, from the chat ("/maps", "/load 2", "/start") and through /api.
 *
 * Arguments: -ini as for the game, -maps folder with the maps, and -loadfile map to begin with (else one of Warcraft's),
 * -port (6112), -saves port (6130), -web port (6180, 0 for none), -autosave minutes (5), -name of the game, -save file
 * (goes on from this one). The page's login is admin and admin, or the environment's WEB_USER and WEB_PASSWORD.
 * Everything it keeps is in the folder it starts in.
 */
public final class DedicatedServer implements ServerWeb.Control {
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM HH:mm")
			.withZone(ZoneId.systemDefault());
	private static final int EVENTS = 300;
	private static final int MOST_SAID = 200;
	private static final int LISTED_IN_CHAT = 7;
	/** Warcraft's own, for up to twelve players: everybody has them. */
	private static final String[] FIRST_MAPS = { "(12)EmeraldGardens.w3x", "(12)IceCrown.w3m" };
	private static final long MAPS_READ_MS = 5000;
	/** A game that ends this soon without a match has not worked at all. */
	private static final long SOON_MS = 20000;
	private static final int TRIES = 3;
	private static final long QUIT_SECONDS = 25;

	private enum Phase {
		STARTING, LOBBY, MATCH, STOPPED
	}

	/** Somebody in the lobby or the match. */
	private static final class Seat {
		private final int slot;
		private final String state;
		private final String name;

		private Seat(final int slot, final String state, final String name) {
			this.slot = slot;
			this.state = state;
			this.name = name;
		}
	}

	private final Path home = new File("").getAbsoluteFile().toPath();
	private final Path share = this.home.resolve("share");
	private final Path keptSeats = this.share.resolve("kept-seats.txt");
	private final SaveShelf shelf;
	private final String ini;
	private final Path mapFolder;
	private final int port;
	private final int savesPort;
	private final int autosave;
	private final String gameName;

	private final Deque<String> events = new ArrayDeque<>();
	/** What was said to all: the time, who, and the words, three strings each. */
	private final Deque<String[]> chat = new ArrayDeque<>();
	private Phase phase = Phase.STARTING;
	/** The map's file below the folder of the maps, as "Download/Name.w3x". */
	private String map;
	private List<String> foundMaps = Collections.emptyList();
	private long mapsRead;
	/** What was asked for in the lobby and the game has not answered yet. */
	private String askedMap;
	private SaveShelf.Entry askedSave;
	/** The save to tell of in the lobby after a vote. */
	private boolean voted;
	/** Whether the match that goes back to the lobby was saved at its end. */
	private boolean savedAtEnd;
	private boolean backToLobby;
	/** The save this lobby or match goes on from, or null for a new match. */
	private SaveShelf.Entry from;
	/** The newest save of the running match. */
	private SaveShelf.Entry newest;
	private List<Seat> seats = Collections.emptyList();
	private int step;
	private boolean began;
	private boolean decided;
	/** Another match was asked for: the map and save fields above are its already. */
	private boolean switching;
	private boolean stopping;
	private Process game;
	private PrintWriter toGame;

	private DedicatedServer(final Map<String, String> options) throws IOException {
		this.ini = options.get("ini");
		final Path first = options.containsKey("loadfile")
				? new File(options.get("loadfile")).getAbsoluteFile().toPath() : null;
		this.mapFolder = options.containsKey("maps") ? new File(options.get("maps")).getAbsoluteFile().toPath()
				: first.getParent();
		this.map = first == null ? firstMap() : this.mapFolder.relativize(first).toString().replace('\\', '/');
		this.port = Integer.parseInt(options.getOrDefault("port", "6112"));
		this.savesPort = Integer.parseInt(options.getOrDefault("saves", "6130"));
		this.autosave = Integer.parseInt(options.getOrDefault("autosave", "5"));
		this.gameName = options.getOrDefault("name", "Warcraft server");
		Files.createDirectories(this.share);
		this.shelf = new SaveShelf(this.home.resolve("saves"));
		if (options.containsKey("save")) {
			final Path save = new File(options.get("save")).getAbsoluteFile().toPath();
			this.from = save.getParent().equals(this.home.resolve("saves"))
					? this.shelf.find(save.getFileName().toString().replaceFirst("\\.w3z$", ""))
					: this.shelf.add(save, Collections.emptyMap());
			checkUsable(this.from);
			this.map = mapOf(this.from);
		}
	}

	public static void main(final String[] args) throws Exception {
		final Map<String, String> options = new TreeMap<>();
		for (int i = 0; i < args.length; i++) {
			final String name = args[i].substring(1);
			options.put(name, args[++i]);
		}
		final DedicatedServer server = new DedicatedServer(options);
		final int webPort = Integer.parseInt(options.getOrDefault("web", "6180"));
		final List<String> addresses = addresses();
		final String address = addresses.get(0).replaceFirst(" .*", "");
		server.event("Players join at " + String.join(" or ", addresses) + (server.port == 6112 ? "" : ", port " + server.port));
		if (webPort != 0) {
			final String user = setting("WEB_USER");
			final String password = setting("WEB_PASSWORD");
			final ServerWeb web = new ServerWeb(webPort, user, password, server);
			System.out.println("      Page: http://" + address + ":" + web.port() + "   login: " + user
					+ (LOGIN.equals(password) ? " / " + password : ", with your password"));
		}
		Runtime.getRuntime().addShutdownHook(new Thread(server::endGame, "server-end"));
		server.run();
		System.exit(0);
	}

	private static final String LOGIN = "admin";

	private static String setting(final String name) {
		final String value = System.getenv(name);
		return (value == null) || value.isEmpty() ? LOGIN : value;
	}

	/**
	 * The addresses this computer can be reached at, private networks (VPN) included; not those of the bridges that
	 * containers and virtual machines have among themselves.
	 */
	private static List<String> addresses() throws IOException {
		final List<String> found = new ArrayList<>();
		for (final NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
			if (!network.isUp() || network.isLoopback() || network.getName().matches("(br-|docker|veth|virbr|vmnet).*")) {
				continue;
			}
			for (final InetAddress address : Collections.list(network.getInetAddresses())) {
				if ((address instanceof Inet4Address) && !address.isLinkLocalAddress()) {
					// the home network first, the others after it with their names
					if (address.isSiteLocalAddress() && !network.isPointToPoint()) {
						found.add(0, address.getHostAddress());
					}
					else {
						found.add(address.getHostAddress() + " (" + network.getName() + ")");
					}
				}
			}
		}
		if (found.isEmpty()) {
			found.add("127.0.0.1");
		}
		return found;
	}

	private String firstMap() throws IOException {
		final List<String> all = maps();
		for (final String wanted : FIRST_MAPS) {
			for (final String one : all) {
				if (fileName(one).equalsIgnoreCase(wanted)) {
					return one;
				}
			}
		}
		if (all.isEmpty()) {
			throw new IOException("There are no maps in " + this.mapFolder);
		}
		return all.get(0);
	}

	private static String fileName(final String mapPath) {
		return mapPath.substring(mapPath.lastIndexOf('/') + 1);
	}

	/** The map a save was made on; null when it is not here. Saves know only its file's name. */
	private String mapOf(final SaveShelf.Entry save) throws IOException {
		for (final String one : maps()) {
			if (fileName(one).equalsIgnoreCase(save.map)) {
				return one;
			}
		}
		return null;
	}

	private synchronized void event(final String text) {
		final String line = CLOCK.format(Instant.now()) + " " + text;
		System.out.println(line);
		this.events.addLast(line);
		if (this.events.size() > EVENTS) {
			this.events.removeFirst();
		}
	}

	private synchronized void chatted(final String name, final String text) {
		// without the colour codes a name or a line may have
		final String words = text.replaceAll("(?i)\\|c[0-9a-f]{8}|\\|r", "");
		this.chat.addLast(new String[] { CLOCK.format(Instant.now()), name.replaceAll("(?i)\\|c[0-9a-f]{8}|\\|r", ""), words });
		if (this.chat.size() > EVENTS) {
			this.chat.removeFirst();
		}
	}

	private void run() throws IOException, InterruptedException {
		int failures = 0;
		while (true) {
			final long start = System.currentTimeMillis();
			final Process running;
			synchronized (this) {
				if (this.stopping) {
					return;
				}
				this.switching = false;
				this.began = false;
				this.decided = false;
				this.newest = null;
				this.askedMap = null;
				this.backToLobby = false;
				this.step = 0;
				this.seats = Collections.emptyList();
				this.phase = Phase.STARTING;
				putOnShare(this.from);
				event("Opening the lobby: " + (this.from == null ? "new match, " + fileName(this.map) : "going on from " + label(this.from)));
				running = startGame();
			}
			try (BufferedReader lines = new BufferedReader(
					new InputStreamReader(running.getInputStream(), StandardCharsets.UTF_8));
					PrintWriter log = new PrintWriter(Files.newBufferedWriter(this.home.resolve("game.log")), true)) {
				for (String line = lines.readLine(); line != null; line = lines.readLine()) {
					log.println(line);
					heard(line);
				}
			}
			final int status = running.waitFor();
			synchronized (this) {
				this.game = null;
				this.toGame = null;
				this.seats = Collections.emptyList();
				if (this.stopping) {
					return;
				}
				keepLog();
				if (this.switching) {
					failures = 0;
				}
				else if (this.began) {
					failures = 0;
					goOnAfterMatch(status);
				}
				else {
					event("The game ended before a match (" + status + "), see game-before.log.");
					failures = (System.currentTimeMillis() - start) < SOON_MS ? failures + 1 : 1;
				}
				if (failures >= TRIES) {
					event("It does not start. Choose a match on the page to try again.");
					this.phase = Phase.STOPPED;
					while (!this.switching && !this.stopping) {
						wait();
					}
					failures = 0;
				}
			}
		}
	}

	private void goOnAfterMatch(final int status) {
		if (this.backToLobby) {
			event("Back to the lobby.");
			this.from = null;
			this.voted = true;
		}
		else if (this.decided || (status == 0)) {
			event(this.decided ? "The match is decided." : "Everybody has left.");
			this.from = null;
		}
		else {
			event("The match broke off (" + status + "), see game-before.log.");
			// the players will want it back: its newest save is chosen
			this.from = this.newest == null ? this.from : this.newest;
		}
	}

	private void keepLog() throws IOException {
		Files.move(this.home.resolve("game.log"), this.home.resolve("game-before.log"), StandardCopyOption.REPLACE_EXISTING);
	}

	private Process startGame() throws IOException {
		final List<String> command = new ArrayList<>();
		command.add(new File(System.getProperty("java.home"), "bin/java").getPath());
		command.add("-Xmx2g");
		command.add("-Djava.awt.headless=true");
		// what this program was given for the game goes on to it
		for (final String name : System.getProperties().stringPropertyNames()) {
			if (name.startsWith("warsmash.")) {
				command.add("-D" + name + "=" + System.getProperty(name));
			}
		}
		Collections.addAll(command, "-Dwarsmash.lan.control=1", "-Dwarsmash.lan.auto=1",
				"-Dwarsmash.lan.announce=" + System.getProperty("warsmash.lan.announce", "1"),
				"-Dwarsmash.lan.host=" + this.port, "-Dwarsmash.lan.role=referee", "-Dwarsmash.lan.name=Server",
				"-Dwarsmash.lan.game=" + this.gameName, "-Dwarsmash.lan.savesport=" + this.savesPort,
				"-Dwarsmash.lan.countdown=3000", "-Dwarsmash.autosave=" + this.autosave, "-Dwarsmash.autosave.share=" + this.share);
		if (Files.exists(this.keptSeats)) {
			command.add("-Dwarsmash.lan.keepseats=" + this.keptSeats);
		}
		if (this.from != null) {
			command.add("-Dwarsmash.lan.loadsave=" + this.share.resolve("start.w3z"));
		}
		Collections.addAll(command, "-cp", System.getProperty("java.class.path"),
				"com.etheller.warsmash.desktop.HeadlessLauncher", "-nolog", "-ini", this.ini, "-loadfile",
				this.mapFolder.resolve(this.map).toString(), "-steps", "2000000000");
		this.game = new ProcessBuilder(command).redirectErrorStream(true).start();
		this.toGame = new PrintWriter(new BufferedWriter(
				new OutputStreamWriter(this.game.getOutputStream(), StandardCharsets.UTF_8)), true);
		return this.game;
	}

	/** The saves the players fetch, and who sat where. */
	private void putOnShare(final SaveShelf.Entry save) throws IOException {
		Files.deleteIfExists(this.share.resolve("newest.w3z"));
		Files.deleteIfExists(this.share.resolve("resume.w3z"));
		final Path start = this.share.resolve("start.w3z");
		final Path who = this.share.resolve("seats.txt");
		if (save == null) {
			Files.deleteIfExists(start);
			Files.deleteIfExists(who);
			return;
		}
		final Path part = this.share.resolve("start.part");
		Files.copy(save.file, part, StandardCopyOption.REPLACE_EXISTING);
		Files.move(part, start, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		Files.write(who, save.seats.entrySet().stream().map(e -> e.getKey() + " " + e.getValue())
				.collect(Collectors.toList()));
	}

	private synchronized void heard(final String line) throws IOException {
		if (line.startsWith("LAN: hosting on port")) {
			this.phase = Phase.LOBBY;
			event("The lobby is open.");
			if (this.voted) {
				this.voted = false;
				// said again to nobody is no loss: /saves lists it too
				event(this.savedAtEnd ? "The match is saved, /load 1 goes on with it."
						: "The end of the match could not be saved; /saves lists the older saves.");
			}
		}
		if (!line.startsWith(ServerLink.MARK)) {
			return;
		}
		final String told = line.substring(ServerLink.MARK.length());
		final int space = told.indexOf(' ');
		final String rest = space < 0 ? "" : told.substring(space + 1);
		if (told.startsWith("lobby")) {
			final List<Seat> now = seats(told);
			tellChanges(now);
			this.seats = now;
		}
		else if (told.startsWith("match ")) {
			this.step = Integer.parseInt(told.split("\t", 2)[0].substring(6));
			this.seats = seats(told);
		}
		else if ("begins".equals(told)) {
			this.phase = Phase.MATCH;
			this.began = true;
			Files.copy(this.share.resolve("seats.txt"), this.keptSeats, StandardCopyOption.REPLACE_EXISTING);
			event("The match begins: " + names(this.seats));
		}
		else if (told.startsWith("saved ")) {
			final Map<Integer, String> who = new TreeMap<>();
			for (final String seat : Files.readAllLines(this.share.resolve("seats.txt"))) {
				who.put(Integer.parseInt(seat.substring(0, seat.indexOf(' '))), seat.substring(seat.indexOf(' ') + 1));
			}
			this.newest = this.shelf.add(this.share.resolve(rest.split(" ")[0]), who);
			this.savedAtEnd = true;
			event("Saved: " + label(this.newest));
		}
		else if ("used".equals(told) && (this.askedMap != null)) {
			this.map = this.askedMap;
			this.from = this.askedSave;
			this.askedMap = null;
			event("Chosen: " + (this.from == null ? "new match, " + fileName(this.map) : label(this.from)));
		}
		else if (told.startsWith("unused ")) {
			this.askedMap = null;
			event(rest);
			say(rest);
			putOnShare(this.from);
		}
		else if ("to lobby".equals(told)) {
			this.backToLobby = true;
			this.savedAtEnd = false;
		}
		else if (told.startsWith("over ")) {
			this.decided = "decided".equals(rest);
		}
		else if (told.startsWith("note ")) {
			event(rest);
		}
		else if (told.startsWith("chat ")) {
			final String[] said = rest.split("\t", 2);
			chatted(said[0], said.length > 1 ? said[1] : "");
		}
		else if (told.startsWith("ask ")) {
			asked(rest);
		}
	}

	private static List<Seat> seats(final String told) {
		final List<Seat> seats = new ArrayList<>();
		final String[] parts = told.split("\t");
		for (int i = 1; i < parts.length; i++) {
			final String[] seat = parts[i].split(" ", 3);
			seats.add(new Seat(Integer.parseInt(seat[0]), seat[1], seat.length > 2 ? seat[2] : ""));
		}
		return seats;
	}

	private void tellChanges(final List<Seat> now) {
		final List<String> before = this.seats.stream().map(s -> s.name).collect(Collectors.toList());
		for (final Seat seat : now) {
			if (!before.remove(seat.name)) {
				event(seat.name + " joined.");
			}
		}
		for (final String gone : before) {
			event(gone + " left the lobby.");
		}
	}

	private static String names(final List<Seat> seats) {
		return seats.stream().map(s -> s.name).collect(Collectors.joining(", "));
	}

	private static String duration(final int seconds) {
		return String.format("%d:%02d", seconds / 3600, (seconds / 60) % 60);
	}

	private static String label(final SaveShelf.Entry save) {
		return DAY.format(Instant.ofEpochMilli(save.time)) + ", " + duration(save.seconds) + " played"
				+ (save.seats.isEmpty() ? "" : ", " + save.players());
	}

	/** A player's question in the lobby's chat. A line each: nobody may say more than ten things in five seconds. */
	private void asked(final String text) throws IOException {
		final String[] words = text.trim().split("\\s+", 2);
		final String rest = words.length > 1 ? words[1] : "";
		try {
			switch (words[0]) {
			case "help":
				say("/ready /unready /start");
				say("/maps, /maps 2, /maps ice, /map 3");
				say("/saves, /load 2, /new");
				say("In a match: /lobby, a vote to come back");
				break;
			case "maps":
				listMaps(rest);
				break;
			case "map":
				if (rest.isEmpty()) {
					say("Map: " + fileName(this.map));
				}
				else {
					final String wanted = mapNamed(rest);
					if (wanted != null) {
						choose(null, wanted);
					}
				}
				break;
			case "saves": {
				final List<SaveShelf.Entry> saves = usable();
				if (saves.isEmpty()) {
					say("There are no saves yet.");
				}
				for (int i = 0; i < Math.min(saves.size(), LISTED_IN_CHAT); i++) {
					final SaveShelf.Entry e = saves.get(i);
					say((i + 1) + ") " + DAY.format(Instant.ofEpochMilli(e.time)) + " " + duration(e.seconds) + " " + e.map);
				}
				if (!saves.isEmpty()) {
					say("/load 1 to go on, /new for a new match");
				}
				break;
			}
			case "load": {
				final List<SaveShelf.Entry> saves = usable();
				final int number = rest.matches("\\d{1,4}") ? Integer.parseInt(rest) : 0;
				if ((number < 1) || (number > saves.size())) {
					say("No such save. /saves lists them.");
					break;
				}
				choose(saves.get(number - 1), mapOf(saves.get(number - 1)));
				break;
			}
			case "new":
				choose(null, this.map);
				break;
			default:
				say("Type /help");
			}
		}
		catch (final IllegalArgumentException e) {
			say(String.valueOf(e.getMessage()));
		}
	}

	private List<SaveShelf.Entry> usable() throws IOException {
		final List<SaveShelf.Entry> usable = new ArrayList<>();
		for (final SaveShelf.Entry save : this.shelf.list()) {
			if (save.readable && (mapOf(save) != null)) {
				usable.add(save);
			}
		}
		return usable;
	}

	/**
	 * The maps with those words in their names, or a page of all of them for a number; each with the number /map takes,
	 * which is the same whatever was searched for.
	 */
	private void listMaps(final String text) throws IOException {
		final boolean paged = text.matches("\\d{1,3}");
		final List<String> all = maps();
		final List<String> found = paged ? all : fitting(text);
		if (found.isEmpty()) {
			say("No map is called " + text + ".");
			return;
		}
		final int pages = ((found.size() - 1) / LISTED_IN_CHAT) + 1;
		final int page = paged ? Math.max(1, Math.min(pages, Integer.parseInt(text))) : 1;
		for (int i = (page - 1) * LISTED_IN_CHAT; i < Math.min(found.size(), page * LISTED_IN_CHAT); i++) {
			say((all.indexOf(found.get(i)) + 1) + ") " + fileName(found.get(i)));
		}
		if (pages == 1) {
			say("/map and a number to choose");
		}
		else if (paged || text.isEmpty()) {
			say("Page " + page + " of " + pages + (page < pages ? ", next: /maps " + (page + 1) : "") + ". Search: /maps ice");
		}
		else {
			say((found.size() - LISTED_IN_CHAT) + " more, give more of the name");
		}
	}

	private static String plain(final String text) {
		return text.toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
	}

	private List<String> fitting(final String text) throws IOException {
		return maps().stream().filter(m -> plain(fileName(m)).contains(plain(text))).collect(Collectors.toList());
	}

	/** The map of that number or name; null when several are called so, which are listed then. */
	private String mapNamed(final String text) throws IOException {
		final List<String> all = maps();
		if (text.matches("\\d{1,4}") && (Integer.parseInt(text) >= 1) && (Integer.parseInt(text) <= all.size())) {
			return all.get(Integer.parseInt(text) - 1);
		}
		final List<String> found = plain(text).isEmpty() ? Collections.emptyList() : fitting(text);
		if (found.isEmpty()) {
			throw new IllegalArgumentException("No map is called so. /maps lists them.");
		}
		if (found.size() > 1) {
			listMaps(text);
			return null;
		}
		return found.get(0);
	}

	private void say(final String text) {
		toGame("say " + text);
	}

	private void toGame(final String line) {
		if (this.toGame != null) {
			this.toGame.println(line);
		}
	}

	/** The maps below the folder, downloaded ones first, then by name; read again after a while. */
	private synchronized List<String> maps() throws IOException {
		final long now = System.currentTimeMillis();
		if ((now - this.mapsRead) > MAPS_READ_MS) {
			try (Stream<Path> files = Files.walk(this.mapFolder, 3)) {
				this.foundMaps = files.map(f -> this.mapFolder.relativize(f).toString().replace('\\', '/'))
						.filter(n -> n.toLowerCase().endsWith(".w3x") || n.toLowerCase().endsWith(".w3m"))
						.sorted(Comparator.comparing((String n) -> !n.toLowerCase().startsWith("download/"))
								.thenComparing(String.CASE_INSENSITIVE_ORDER))
						.collect(Collectors.toList());
			}
			this.mapsRead = now;
		}
		return this.foundMaps;
	}

	private void checkUsable(final SaveShelf.Entry save) throws IOException {
		if (save == null) {
			throw new IllegalArgumentException("There is no such save.");
		}
		if (!save.readable) {
			throw new IllegalArgumentException("This save cannot be read.");
		}
		if (mapOf(save) == null) {
			throw new IllegalArgumentException("Its map " + save.map + " is not in " + this.mapFolder);
		}
	}

	/** The next match. In an open lobby everybody stays; a running match is saved and ended, its players come back. */
	private void choose(final SaveShelf.Entry save, final String onMap) throws IOException {
		if (save != null) {
			checkUsable(save);
		}
		if ((onMap == null) || !maps().contains(onMap)) {
			throw new IllegalArgumentException("There is no map " + onMap);
		}
		if ((this.phase == Phase.LOBBY) && !this.switching) {
			putOnShare(save);
			this.askedMap = onMap;
			this.askedSave = save;
			toGame("use " + this.mapFolder.resolve(onMap) + "\t" + (save == null ? "" : this.share.resolve("start.w3z")));
			return;
		}
		this.from = save;
		this.map = onMap;
		this.switching = true;
		toGame(ServerLink.TO_LOBBY);
		notifyAll();
	}

	@Override
	public synchronized String command(final String name, final Map<String, String> values) throws IOException {
		switch (name) {
		case "load": {
			final SaveShelf.Entry save = this.shelf.find(values.getOrDefault("id", ""));
			checkUsable(save);
			choose(save, mapOf(save));
			return "Loading " + label(save);
		}
		case "new":
			choose(null, values.getOrDefault("map", this.map));
			return "New match.";
		case "start":
			if (this.phase != Phase.LOBBY) {
				throw new IllegalArgumentException("Only in the lobby.");
			}
			toGame("start");
			return "It starts if everybody is ready.";
		case "lobby":
			if (this.phase != Phase.MATCH) {
				throw new IllegalArgumentException("No match is running.");
			}
			toGame(ServerLink.TO_LOBBY);
			return "Saving, then back to the lobby.";
		case "save":
			if (this.phase != Phase.MATCH) {
				throw new IllegalArgumentException("No match is running.");
			}
			if (this.step == 0) {
				throw new IllegalArgumentException("The match is still loading.");
			}
			toGame("save");
			return "Saving.";
		case "say": {
			final String text = values.getOrDefault("text", "").replaceAll("\\p{Cntrl}", " ").trim();
			if (text.isEmpty()) {
				throw new IllegalArgumentException("Nothing to send.");
			}
			if (text.length() > MOST_SAID) {
				throw new IllegalArgumentException("At most " + MOST_SAID + " letters.");
			}
			if ((this.phase != Phase.LOBBY) && ((this.phase != Phase.MATCH) || (this.step == 0))) {
				throw new IllegalArgumentException("Nobody can read it now, the game is loading.");
			}
			say(text);
			chatted("Server", text);
			return "Sent.";
		}
		case "kick":
			if (this.phase != Phase.LOBBY) {
				throw new IllegalArgumentException("Only in the lobby.");
			}
			toGame("kick " + Integer.parseInt(values.getOrDefault("slot", "")));
			return "Kicked.";
		case "stop":
			event("Stopped from the page.");
			// answered first: this program ends with it
			new Thread(() -> System.exit(0), "server-stop").start();
			return "The server stops, a running match is saved.";
		default:
			throw new IllegalArgumentException("There is no command " + name);
		}
	}

	@Override
	public synchronized String state() throws IOException {
		final Json json = new Json().open('{').put("phase", this.phase.name().toLowerCase()).put("game", this.gameName)
				.put("map", this.map).put("mapName", fileName(this.map)).put("from", this.from == null ? "" : this.from.id)
				.put("fromLabel", this.from == null ? "" : label(this.from))
				.put("seconds", this.step / 20);
		json.name("players").open('[');
		for (final Seat seat : this.seats) {
			json.open('{').put("slot", seat.slot).put("name", seat.name).put("state", seat.state).close('}');
		}
		json.close(']').name("saves").open('[');
		for (final SaveShelf.Entry save : this.shelf.list()) {
			json.open('{').put("id", save.id).put("time", save.time).put("map", save.map).put("seconds", save.seconds)
					.put("players", save.players()).put("readable", save.readable).close('}');
		}
		json.close(']').name("maps").open('[');
		for (final String name : maps()) {
			json.value(name);
		}
		json.close(']').name("chat").open('[');
		for (final String[] line : this.chat) {
			json.open('{').put("time", line[0]).put("name", line[1]).put("text", line[2]).close('}');
		}
		json.close(']').name("events").open('[');
		for (final String line : this.events) {
			json.value(line);
		}
		return json.close(']').close('}').toString();
	}

	/** As this program ends: the game saves its match first. */
	private void endGame() {
		final Process running;
		synchronized (this) {
			this.stopping = true;
			running = this.game;
			toGame(ServerLink.QUIT);
			notifyAll();
		}
		if (running == null) {
			return;
		}
		try {
			// what it says until then, the last save, is still heard by the other thread
			if (!running.waitFor(QUIT_SECONDS, TimeUnit.SECONDS)) {
				running.destroy();
			}
			Thread.sleep(300);
		}
		catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
