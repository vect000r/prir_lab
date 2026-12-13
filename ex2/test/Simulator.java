import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Symulator planszy do testowania RobotEscapeCoordinator (nie jest częścią rozwiązania).
 *
 * Sprawdza warunki z treści zadania:
 *  - zderzenia robotów (wejście na zajęte pole / dwa roboty do jednego pola / zamiana miejsc),
 *  - drugie uderzenie w tę samą ścianę (dowolnym robotem) oraz jednoczesne badanie tej samej ściany,
 *  - jeden wątek = jeden robot, zawsze ten sam wątek dla danego robota,
 *  - moveRobot przed zakończeniem moveDone dla tego samego robota / wywołanie z wnętrza moveDone,
 *  - jednoczesny ruch robotów, zużycie CPU (aktywne czekanie zamiast usypiania wątków),
 *  - zakończenie moveRobotsToExit dopiero gdy wszystkie roboty wyszły i wątki się zakończyły,
 *  - czas metod boardSize/setRobotControllers/initialPositions (< 0.1 s), czas moveDone,
 *  - limit czasu całego przebiegu.
 *
 * Użycie (z katalogu ex2, po ./build.sh):
 *   ./run.sh                          zestaw scenariuszy domyślnych
 *   ./run.sh --rows 21 --cols 41 --robots 6 --loops 0.1 --runs 20 --delay 1:5 --seed 7
 *   ./run.sh --board test/boards/corridor.txt --runs 10 --show
 *
 * Opcje: --rows --cols --robots --loops (0..1, ile ścian usunąć tworząc pętle) --open (pokój
 *   z losowymi przeszkodami zamiast labiryntu) --runs --delay MIN:MAX (ms, czas ruchu)
 *   --seed --timeout (s) --board plik --show (rysuj planszę) --quiet (pokazuj tylko przebiegi z błędami lub uwagami)
 *
 * Format pliku planszy: '#' ściana, '.' wolne, 'E' wyjście, 'R' robot.
 */
public class Simulator {

	// ---------------------------------------------------------------- konfiguracja

	static final class Config {
		String name = "custom";
		int rows = 21, cols = 41, robots = 4;
		double loops = 0.05;
		boolean open = false;
		int runs = 5;
		int delayMin = 1, delayMax = 3;
		long seed = 12345;
		int timeoutSec = 20;
		Path board;
		boolean show = false;
		boolean quiet = false;

		Config copy(String name) {
			Config c = new Config();
			c.name = name; c.rows = rows; c.cols = cols; c.robots = robots; c.loops = loops;
			c.open = open; c.runs = runs; c.delayMin = delayMin; c.delayMax = delayMax;
			c.seed = seed; c.timeoutSec = timeoutSec; c.board = board; c.show = show; c.quiet = quiet;
			return c;
		}

		String describe() {
			String where = board != null ? "plansza " + board
					: rows + "x" + cols + (open ? " pokój" : " labirynt") + ", pętle " + loops + ", roboty " + robots;
			return name + ": " + where + ", ruch " + delayMin + "-" + delayMax + " ms, przebiegi " + runs;
		}
	}

	public static void main(String[] args) throws Exception {
		Config base = new Config();
		boolean custom = false;
		for (int i = 0; i < args.length; i++) {
			String a = args[i];
			switch (a) {
				case "--rows" -> { base.rows = Integer.parseInt(args[++i]); custom = true; }
				case "--cols" -> { base.cols = Integer.parseInt(args[++i]); custom = true; }
				case "--robots" -> { base.robots = Integer.parseInt(args[++i]); custom = true; }
				case "--loops" -> { base.loops = Double.parseDouble(args[++i]); custom = true; }
				case "--open" -> { base.open = true; custom = true; }
				case "--board" -> { base.board = Path.of(args[++i]); custom = true; }
				case "--runs" -> base.runs = Integer.parseInt(args[++i]);
				case "--seed" -> base.seed = Long.parseLong(args[++i]);
				case "--timeout" -> base.timeoutSec = Integer.parseInt(args[++i]);
				case "--show" -> base.show = true;
				case "--quiet" -> base.quiet = true;
				case "--delay" -> {
					String[] p = args[++i].split(":");
					base.delayMin = Integer.parseInt(p[0]);
					base.delayMax = p.length > 1 ? Integer.parseInt(p[1]) : base.delayMin;
				}
				case "-h", "--help" -> {
					System.out.println("Zobacz komentarz na początku test/Simulator.java");
					return;
				}
				default -> throw new IllegalArgumentException("Nieznana opcja: " + a);
			}
		}

		List<Config> suite = new ArrayList<>();
		if (custom) {
			suite.add(base);
		} else {
			suite.add(scenario(base, "1 robot", 11, 11, 1, 0.0, false));
			suite.add(scenario(base, "labirynt bez pętli", 21, 41, 4, 0.0, false));
			suite.add(scenario(base, "labirynt z pętlami", 21, 41, 8, 0.1, false));
			suite.add(scenario(base, "parzyste wymiary", 20, 40, 6, 0.08, false));
			suite.add(scenario(base, "pokój, dużo robotów", 15, 15, 30, 0.0, true));
			Config fast = scenario(base, "duży, ruch natychmiastowy", 41, 81, 16, 0.05, false);
			fast.delayMin = 0; fast.delayMax = 0;
			suite.add(fast);
			Config slow = scenario(base, "wolne i nierówne roboty", 21, 21, 6, 0.1, false);
			slow.delayMin = 0; slow.delayMax = 15;
			suite.add(slow);
			for (String f : List.of("corridor.txt", "two_sides.txt", "dead_end.txt")) {
				Path p = Path.of("test", "boards", f);
				if (Files.exists(p)) {
					Config c = base.copy("plansza " + f);
					c.board = p;
					suite.add(c);
				}
			}
		}

		int failedRuns = 0, totalRuns = 0;
		for (Config c : suite) {
			System.out.println("=== " + c.describe());
			for (int run = 0; run < c.runs; run++) {
				long seed = c.seed + run;
				Board board = c.board != null ? Board.load(c.board) : Board.generate(new Random(seed), c);
				RunResult r = new Simulation(board, c, new Random(seed ^ 0x5DEECE66DL)).run();
				totalRuns++;
				if (!r.ok()) failedRuns++;
				if (!c.quiet || !r.ok() || !r.warnings.isEmpty()) {
					System.out.printf("  [%s] seed=%d  %s%n", r.ok() ? " OK " : "FAIL", seed, r.summary);
					for (String w : r.warnings) System.out.println("        uwaga: " + w);
					for (String e : r.errors) System.out.println("        BŁĄD:  " + e);
				}
				if (r.timedOut) {
					System.out.println("Przekroczony limit czasu - przerywam (wątki rozwiązania wiszą).");
					System.out.println(r.boardDump);
					System.exit(2);
				}
				if (c.show || !r.ok()) System.out.println(r.boardDump);
			}
		}
		System.out.printf("%nPODSUMOWANIE: %d/%d przebiegów bez błędów%n", totalRuns - failedRuns, totalRuns);
		System.exit(failedRuns == 0 ? 0 : 1);
	}

	static Config scenario(Config base, String name, int rows, int cols, int robots, double loops, boolean open) {
		Config c = base.copy(name);
		c.rows = rows; c.cols = cols; c.robots = robots; c.loops = loops; c.open = open; c.board = null;
		return c;
	}

	// ---------------------------------------------------------------- plansza

	static final class Board {
		final int rows, cols;
		final boolean[][] wall;
		Position exit;
		final List<Position> robots = new ArrayList<>();

		Board(int rows, int cols) {
			this.rows = rows;
			this.cols = cols;
			this.wall = new boolean[rows][cols];
		}

		static Board load(Path file) throws IOException {
			List<String> lines = new ArrayList<>();
			for (String l : Files.readAllLines(file)) {
				if (!l.isBlank() && !l.startsWith("//")) lines.add(l.stripTrailing());
			}
			int cols = lines.stream().mapToInt(String::length).max().orElse(0);
			Board b = new Board(lines.size(), cols);
			for (int r = 0; r < b.rows; r++) {
				for (int c = 0; c < cols; c++) {
					char ch = c < lines.get(r).length() ? lines.get(r).charAt(c) : '#';
					switch (ch) {
						case '#' -> b.wall[r][c] = true;
						case 'E' -> b.exit = new Position(r, c);
						case 'R' -> b.robots.add(new Position(r, c));
						case '.', ' ' -> { }
						default -> throw new IllegalArgumentException("Nieznany znak '" + ch + "' w " + file);
					}
				}
			}
			if (b.exit == null) throw new IllegalArgumentException("Brak wyjścia 'E' w " + file);
			b.validate();
			return b;
		}

		static Board generate(Random rnd, Config c) {
			if (c.rows < 5 || c.cols < 5) throw new IllegalArgumentException("Plansza musi mieć co najmniej 5x5");
			Board b = new Board(c.rows, c.cols);
			for (boolean[] row : b.wall) java.util.Arrays.fill(row, true);
			if (c.open) {
				for (int r = 1; r < c.rows - 1; r++)
					for (int col = 1; col < c.cols - 1; col++)
						b.wall[r][col] = rnd.nextDouble() < 0.15;
			} else {
				carveMaze(b, rnd);
				// pętle: usuwamy część ścian rozdzielających dwa wolne pola
				for (int r = 1; r < c.rows - 1; r++) {
					for (int col = 1; col < c.cols - 1; col++) {
						if (!b.wall[r][col]) continue;
						boolean horiz = !b.wall[r][col - 1] && !b.wall[r][col + 1];
						boolean vert = !b.wall[r - 1][col] && !b.wall[r + 1][col];
						if ((horiz ^ vert) && rnd.nextDouble() < c.loops) b.wall[r][col] = false;
					}
				}
			}
			List<Position> free = new ArrayList<>();
			for (int r = 1; r < c.rows - 1; r++)
				for (int col = 1; col < c.cols - 1; col++)
					if (!b.wall[r][col]) free.add(new Position(r, col));
			b.exit = free.get(rnd.nextInt(free.size()));
			// roboty tylko na polach, z których da się dojść do wyjścia
			boolean[][] reach = b.reachableFromExit();
			List<Position> candidates = new ArrayList<>();
			for (Position p : free)
				if (reach[p.row()][p.col()] && !p.equals(b.exit)) candidates.add(p);
			Collections.shuffle(candidates, rnd);
			int n = Math.min(c.robots, candidates.size());
			b.robots.addAll(candidates.subList(0, n));
			b.validate();
			return b;
		}

		/** Labirynt metodą DFS na polach o nieparzystych współrzędnych. */
		private static void carveMaze(Board b, Random rnd) {
			int maxR = (b.rows - 2) | 1, maxC = (b.cols - 2) | 1;
			if (maxR > b.rows - 2) maxR -= 2;
			if (maxC > b.cols - 2) maxC -= 2;
			ArrayDeque<int[]> stack = new ArrayDeque<>();
			b.wall[1][1] = false;
			stack.push(new int[]{1, 1});
			int[][] d = {{-2, 0}, {2, 0}, {0, -2}, {0, 2}};
			while (!stack.isEmpty()) {
				int[] cur = stack.peek();
				List<int[]> next = new ArrayList<>();
				for (int[] dd : d) {
					int r = cur[0] + dd[0], c = cur[1] + dd[1];
					if (r >= 1 && r <= maxR && c >= 1 && c <= maxC && b.wall[r][c]) next.add(new int[]{r, c});
				}
				if (next.isEmpty()) {
					stack.pop();
					continue;
				}
				int[] n = next.get(rnd.nextInt(next.size()));
				b.wall[(cur[0] + n[0]) / 2][(cur[1] + n[1]) / 2] = false;
				b.wall[n[0]][n[1]] = false;
				stack.push(n);
			}
		}

		boolean[][] reachableFromExit() {
			boolean[][] seen = new boolean[rows][cols];
			ArrayDeque<Position> q = new ArrayDeque<>();
			q.add(exit);
			seen[exit.row()][exit.col()] = true;
			while (!q.isEmpty()) {
				Position p = q.poll();
				for (Direction dir : Direction.values()) {
					Position n = step(p, dir);
					if (inside(n) && !wall[n.row()][n.col()] && !seen[n.row()][n.col()]) {
						seen[n.row()][n.col()] = true;
						q.add(n);
					}
				}
			}
			return seen;
		}

		void validate() {
			for (int r = 0; r < rows; r++)
				for (int c = 0; c < cols; c++)
					if ((r == 0 || c == 0 || r == rows - 1 || c == cols - 1) && !wall[r][c])
						throw new IllegalArgumentException("Brzeg planszy musi być ścianą (" + r + "," + c + ")");
			boolean[][] reach = reachableFromExit();
			for (Position p : robots) {
				if (wall[p.row()][p.col()] || p.equals(exit) || !reach[p.row()][p.col()])
					throw new IllegalArgumentException("Robot w złym miejscu: " + p);
			}
		}

		boolean inside(Position p) {
			return p.row() >= 0 && p.row() < rows && p.col() >= 0 && p.col() < cols;
		}
	}

	static Position step(Position p, Direction d) {
		return switch (d) {
			case UP -> new Position(p.row() - 1, p.col());
			case DOWN -> new Position(p.row() + 1, p.col());
			case LEFT -> new Position(p.row(), p.col() - 1);
			case RIGHT -> new Position(p.row(), p.col() + 1);
		};
	}

	// ---------------------------------------------------------------- przebieg

	record RunResult(List<String> errors, List<String> warnings, String summary, String boardDump, boolean timedOut) {
		boolean ok() { return errors.isEmpty() && !timedOut; }
	}

	static final class Simulation {
		final Board board;
		final Config cfg;
		final Random rnd;
		final Object lock = new Object();
		final int[][] occupant;      // robot stojący na polu, -1 gdy wolne
		final int[][] incoming;      // robot, który właśnie wchodzi na pole, -1 gdy nikt
		final boolean[][] wallHit;   // ściana już raz uderzona
		final SimRobot[] robots;
		final ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
		final ConcurrentLinkedQueue<String> warnings = new ConcurrentLinkedQueue<>();
		final Map<Thread, Integer> threadToRobot = new ConcurrentHashMap<>();
		final AtomicInteger moves = new AtomicInteger(), wallBumps = new AtomicInteger(), raceWaits = new AtomicInteger();
		int active, maxActive, remaining;
		volatile long maxMoveDoneNanos;
		ScheduledExecutorService pool;
		Thread runnerThread;
		final java.lang.management.ThreadMXBean threadMx = ManagementFactory.getThreadMXBean();
		volatile long runStart;

		Simulation(Board board, Config cfg, Random rnd) {
			this.board = board;
			this.cfg = cfg;
			this.rnd = rnd;
			occupant = new int[board.rows][board.cols];
			incoming = new int[board.rows][board.cols];
			wallHit = new boolean[board.rows][board.cols];
			for (int[] row : occupant) java.util.Arrays.fill(row, -1);
			for (int[] row : incoming) java.util.Arrays.fill(row, -1);
			robots = new SimRobot[board.robots.size()];
			for (int i = 0; i < robots.length; i++) {
				Position p = board.robots.get(i);
				robots[i] = new SimRobot(i, 100 + i, p);
				occupant[p.row()][p.col()] = i;
			}
			remaining = robots.length;
		}

		void error(String msg) {
			if (errors.size() < 20) errors.add(msg);
			else if (errors.size() == 20) errors.add("... (kolejne błędy pominięte)");
		}

		RunResult run() {
			pool = Executors.newScheduledThreadPool(Math.max(4, Math.min(robots.length, 32)), r -> {
				Thread t = new Thread(r, "sim-moveDone");
				t.setDaemon(true);
				return t;
			});
			var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

			Robots solution;
			try {
				solution = new RobotEscapeCoordinator();
			} catch (Throwable t) {
				error("Konstruktor rzucił wyjątek: " + t);
				return finish(0, 0, false);
			}

			List<RobotController> controllers = new ArrayList<>(List.of(robots));
			List<Position> starts = new ArrayList<>(board.robots);
			timed("boardSize", () -> solution.boardSize(board.rows, board.cols));
			timed("setRobotControllers", () -> solution.setRobotControllers(Collections.unmodifiableList(controllers)));
			timed("initialPositions", () -> solution.initialPositions(Collections.unmodifiableList(starts)));

			long cpu0 = os.getProcessCpuTime();
			long t0 = System.nanoTime();
			runStart = t0;
			Throwable[] thrown = new Throwable[1];
			runnerThread = new Thread(() -> {
				try {
					solution.moveRobotsToExit();
				} catch (Throwable t) {
					thrown[0] = t;
				}
			}, "sim-runner");
			runnerThread.setDaemon(true);
			runnerThread.start();
			boolean timedOut = false;
			try {
				runnerThread.join(cfg.timeoutSec * 1000L);
			} catch (InterruptedException ignored) {
			}
			if (runnerThread.isAlive()) {
				timedOut = true;
				error("moveRobotsToExit nie zakończyło się w " + cfg.timeoutSec + " s (zakleszczenie lub roboty nie mogą znaleźć wyjścia)");
			}
			long wall = System.nanoTime() - t0;
			long cpu = os.getProcessCpuTime() - cpu0;

			if (!timedOut) {
				if (thrown[0] != null) error("moveRobotsToExit rzuciło wyjątek: " + thrown[0]);
				afterRunChecks();
			}
			pool.shutdownNow();
			return finish(wall, cpu, timedOut);
		}

		void afterRunChecks() {
			synchronized (lock) {
				for (SimRobot r : robots) {
					if (!r.exited) error("moveRobotsToExit zakończyło się, a robot " + r.robotId + " nie wyszedł (pozycja " + r.pos + ")");
					if (r.owner != null && r.owner.isAlive())
						error("wątek sterujący robotem " + r.robotId + " nadal działa po zakończeniu moveRobotsToExit");
					if (r.owner == runnerThread)
						warnings.add("robot " + r.robotId + " sterowany wątkiem wywołującym moveRobotsToExit (treść: tyle nowych wątków ile robotów)");
				}
			}
			long distinct = threadToRobot.keySet().size();
			if (distinct != robots.length)
				error("liczba wątków sterujących (" + distinct + ") różna od liczby robotów (" + robots.length + ")");
			if (robots.length > 1 && maxActive < 2)
				warnings.add("nie wykryto jednoczesnego ruchu robotów (maks. 1 ruch naraz)");
			if (maxMoveDoneNanos > 50_000_000L)
				warnings.add(String.format("moveDone trwało do %.1f ms - wątek moveDone powinien kończyć się szybko", maxMoveDoneNanos / 1e6));
		}

		RunResult finish(long wallNanos, long cpuNanos, boolean timedOut) {
			double sec = wallNanos / 1e9;
			double cores = wallNanos > 0 ? (double) cpuNanos / wallNanos : 0;
			// zajętość CPU wątków sterujących: czas CPU wątku / czas jego pracy (do ostatniego moveRobot)
			double busySum = 0;
			int busyN = 0;
			for (SimRobot r : robots) {
				long life = r.timeAtLastMove - runStart;
				if (r.owner != null && life > 20_000_000L) {
					busySum += (double) r.cpuAtLastMove / life;
					busyN++;
				}
			}
			double busy = busyN > 0 ? busySum / busyN : 0;
			if (!timedOut && busy > 0.3)
				warnings.add(String.format("wątki sterujące zajmują średnio %.0f%% CPU - podejrzenie aktywnego czekania zamiast usypiania wątków", busy * 100));
			if (raceWaits.get() > 0)
				warnings.add(raceWaits.get() + "x moveRobot wywołane tuż po zwolnieniu blokady w moveDone, zanim moveDone zwróciło (zwykle niegroźne, ale ścisły tester mógłby to wykryć)");
			String summary = String.format("czas %.3f s, ruchy %d, uderzenia w ściany %d, maks. jednoczesnych ruchów %d, CPU proces %.2f rdz., wątki sterujące %.0f%%",
					sec, moves.get(), wallBumps.get(), maxActive, cores, busy * 100);
			return new RunResult(new ArrayList<>(errors), new ArrayList<>(warnings), summary, dump(), timedOut);
		}

		void timed(String name, Runnable r) {
			long t = System.nanoTime();
			try {
				r.run();
			} catch (Throwable e) {
				error(name + " rzuciło wyjątek: " + e);
			}
			long ms = (System.nanoTime() - t) / 1_000_000;
			if (ms >= 100) error(name + " trwało " + ms + " ms (limit 100 ms)");
		}

		String dump() {
			StringBuilder sb = new StringBuilder();
			synchronized (lock) {
				sb.append("        legenda: # ściana, x ściana uderzona, E wyjście, cyfra/litera robot, * robot w trakcie ruchu na pole\n");
				for (int r = 0; r < board.rows; r++) {
					sb.append("        ");
					for (int c = 0; c < board.cols; c++) {
						char ch;
						if (occupant[r][c] >= 0) ch = robotChar(occupant[r][c]);
						else if (incoming[r][c] >= 0) ch = '*';
						else if (board.exit.row() == r && board.exit.col() == c) ch = 'E';
						else if (board.wall[r][c]) ch = wallHit[r][c] ? 'x' : '#';
						else ch = '.';
						sb.append(ch);
					}
					sb.append('\n');
				}
			}
			return sb.toString();
		}

		static char robotChar(int i) {
			String s = "0123456789abcdefghijklmnopqrstuvwxyzABCDFGHIJKLMNOPQRSTUVWYZ";
			return i < s.length() ? s.charAt(i) : '@';
		}

		// ------------------------------------------------------------ kontroler robota

		final class SimRobot implements RobotController {
			final int index;
			final int robotId;
			Position pos;
			boolean exited;
			volatile RobotControllerListener listener;
			volatile Thread owner;
			volatile boolean pending;
			volatile boolean inMoveDone;
			volatile Thread moveDoneThread;
			volatile long cpuAtLastMove, timeAtLastMove;
			Position target;

			SimRobot(int index, int robotId, Position pos) {
				this.index = index;
				this.robotId = robotId;
				this.pos = pos;
			}

			@Override
			public int getRobotID() {
				return robotId;
			}

			@Override
			public void setListener(RobotControllerListener listener) {
				this.listener = listener;
			}

			@Override
			public void moveRobot(Direction direction) {
				Thread me = Thread.currentThread();
				if (direction == null) {
					error("robot " + robotId + ": moveRobot(null)");
					return;
				}
				if (listener == null) {
					error("robot " + robotId + ": moveRobot bez ustawionego listenera");
					return;
				}
				// wątki
				if (owner == null) owner = me;
				if (owner == me) {
					cpuAtLastMove = threadMx.getCurrentThreadCpuTime();
					timeAtLastMove = System.nanoTime();
				} else
					error("robot " + robotId + ": ruch zlecony przez inny wątek (" + me.getName() + ") niż wcześniej (" + owner.getName() + ")");
				Integer prev = threadToRobot.putIfAbsent(me, robotId);
				if (prev != null && prev != robotId)
					error("wątek " + me.getName() + " steruje dwoma robotami: " + prev + " i " + robotId);
				// moveDone musi się zakończyć przed kolejnym moveRobot
				if (pending) {
					if (inMoveDone && moveDoneThread == me) {
						error("robot " + robotId + ": moveRobot wywołane z wnętrza moveDone");
					} else {
						long deadline = System.nanoTime() + 20_000_000L;
						while (pending && System.nanoTime() < deadline) LockSupport.parkNanos(10_000);
						if (pending) error("robot " + robotId + ": moveRobot przed zakończeniem poprzedniego ruchu/moveDone");
						else raceWaits.incrementAndGet();
					}
				}

				boolean invalid = false;
				synchronized (lock) {
					if (exited) {
						error("robot " + robotId + ": moveRobot po wyjściu z labiryntu");
						return;
					}
					Position t = step(pos, direction);
					if (!board.inside(t)) {
						error("robot " + robotId + ": ruch poza planszę " + t);
						invalid = true;
					} else if (board.wall[t.row()][t.col()]) {
						if (wallHit[t.row()][t.col()])
							error("robot " + robotId + ": drugie uderzenie w ścianę " + t);
						if (incoming[t.row()][t.col()] >= 0)
							error("roboty " + robotChar(incoming[t.row()][t.col()]) + " i " + robotId + " jednocześnie badają ścianę " + t);
					} else {
						int occ = occupant[t.row()][t.col()];
						if (occ >= 0) {
							SimRobot o = robots[occ];
							boolean swap = o.target != null && o.target.equals(pos);
							error("robot " + robotId + ": " + (swap ? "zamiana miejsc" : "zderzenie") + " z robotem " + o.robotId + " na polu " + t);
							invalid = true;
						} else if (incoming[t.row()][t.col()] >= 0) {
							error("robot " + robotId + ": zderzenie - pole " + t + " jest właśnie zajmowane przez robota "
									+ robots[incoming[t.row()][t.col()]].robotId);
							invalid = true;
						}
					}
					pending = true;
					target = invalid ? null : t;
					if (!invalid && incoming[t.row()][t.col()] < 0) incoming[t.row()][t.col()] = index;
					active++;
					maxActive = Math.max(maxActive, active);
				}
				int delay = cfg.delayMin + (cfg.delayMax > cfg.delayMin ? rnd(cfg.delayMax - cfg.delayMin + 1) : 0);
				pool.schedule(this::complete, delay, TimeUnit.MILLISECONDS);
			}

			private void complete() {
				Position newPos;
				MoveResult result;
				synchronized (lock) {
					Position t = target;
					active--;
					moves.incrementAndGet();
					if (t == null) {
						result = MoveResult.FAILURE;   // ruch błędny (zgłoszony), robot stoi
					} else {
						if (incoming[t.row()][t.col()] == index) incoming[t.row()][t.col()] = -1;
						if (board.wall[t.row()][t.col()]) {
							wallHit[t.row()][t.col()] = true;
							wallBumps.incrementAndGet();
							result = MoveResult.FAILURE;
						} else if (t.equals(board.exit)) {
							occupant[pos.row()][pos.col()] = -1;
							exited = true;
							remaining--;
							result = MoveResult.EXIT_FOUND;
						} else {
							occupant[pos.row()][pos.col()] = -1;
							occupant[t.row()][t.col()] = index;
							pos = t;
							result = MoveResult.SUCCESS;
						}
					}
					target = null;
					newPos = exited ? null : pos;
				}
				moveDoneThread = Thread.currentThread();
				inMoveDone = true;
				long s = System.nanoTime();
				try {
					listener.moveDone(newPos, result);
				} catch (Throwable e) {
					error("moveDone rzuciło wyjątek: " + e);
				}
				long d = System.nanoTime() - s;
				if (d > maxMoveDoneNanos) maxMoveDoneNanos = d;
				inMoveDone = false;
				pending = false;
			}
		}

		int rnd(int bound) {
			synchronized (rnd) {
				return rnd.nextInt(bound);
			}
		}
	}
}
