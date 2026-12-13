// ex2 rozwiazanie
// Bartlomiej Galek

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


public class RobotEscapeCoordinator implements Robots {
	private final int UNKNOWN = 0;
	private final int FREE = 1;
	private final int WALL = 2;
	private final int EXIT = 3;

	int rows;
	int cols;
	List<RobotController> controllers;
	List<Position> starts;

	final Object lock = new Object();
	int[][] map;
	int[][] owner;
	Position exit = null;
	RobotState[] robots;

	private class RobotState {
		int id;
		RobotController ctrl;
		Position pos;
		Position  target;
		MoveResult result;
		
		RobotState(int id, RobotController ctrl, Position pos) {
			this.id = id;
			this.ctrl = ctrl;
			this.pos = pos;
		}
	}

	public RobotEscapeCoordinator() {
	}

	@Override
	public void boardSize(int rows, int cols) {
		this.rows = rows;
		this.cols = cols;
	}

	@Override
	public void setRobotControllers(List<RobotController> robotControllers) {
		controllers = new ArrayList<>(robotControllers);
	}

	@Override
	public void initialPositions(List<Position> initialPositions) {
		starts = new ArrayList<>(initialPositions);
	}

	@Override
	public void moveRobotsToExit() {
		int n = controllers.size();
		map = new int[rows][cols];          
		owner = new int[rows][cols];
		for (int[] row : owner) {
			Arrays.fill(row, -1);           
		}
		exit = null;
		robots = new RobotState[n];

		for (int i = 0; i < n; i++) {
			Position start = starts.get(i);
			robots[i] = new RobotState(i, controllers.get(i), start);
			map[start.row()][start.col()] = FREE;
			owner[start.row()][start.col()] = i;
			controllers.get(i).setListener(new Listener(robots[i]));
		}

		List<Thread> threads = new ArrayList<>();
		for (RobotState r : robots) {
			threads.add(new Thread(() -> drive(r)));
		}
		for (Thread t : threads) {
			t.start();
		}
		for (Thread t : threads) {
			boolean joined = false;
			while (!joined) {
				try {
					t.join();
					joined = true;
				} catch (InterruptedException e) {
					// wait
				}
			}
		}
	}

	private void drive(RobotState r) {
		while (true) {
			Direction dir;
			synchronized (lock) {
				Position next = chooseMove(r);
				while (next == null) {
					await();
					next = chooseMove(r);
				}
				owner[next.row()][next.col()] = r.id;   
				r.target = next;
				r.result = null;
				dir = direction(r.pos, next);
			}

			r.ctrl.moveRobot(dir);                      

			synchronized (lock) {
				while (r.result == null) {
					await();
				}
				if (r.result == MoveResult.EXIT_FOUND) {
					return;                             
				}
			}
		}
	}


	private void await() {
		try {
			lock.wait();
		} catch (InterruptedException e) {

		}
	}


	private Position chooseMove(RobotState r) {
		if (exit != null) {
			int[][] dist = distancesFromExit();
			int d = dist[r.pos.row()][r.pos.col()];
			if (d != -1) {                          
				for (Direction dir : Direction.values()) {
					Position n = neighbor(r.pos, dir);
					if (n != null && dist[n.row()][n.col()] == d - 1 && owner[n.row()][n.col()] == -1) {
						return n;
					}
				}
				return null;                         
			}
		}

		Position[][] parent = new Position[rows][cols];   
		ArrayDeque<Position> queue = new ArrayDeque<>();
		parent[r.pos.row()][r.pos.col()] = r.pos;
		queue.add(r.pos);

		while (!queue.isEmpty()) {
			Position u = queue.poll();
			for (Direction d : Direction.values()) {
				Position v = neighbor(u, d);
				
				if (v == null || parent[v.row()][v.col()] != null || owner[v.row()][v.col()] != -1) {
					continue;
				}
				parent[v.row()][v.col()] = u;
				if (map[v.row()][v.col()] == UNKNOWN) {
					
					Position step = v;
					while (!parent[step.row()][step.col()].equals(r.pos)) {
						step = parent[step.row()][step.col()];
					}
					return step;
				}
				if (map[v.row()][v.col()] == FREE) {
					queue.add(v);
				}
			}
		}
		return null;
	}

	private int[][] distancesFromExit() {
		int[][] dist = new int[rows][cols];
		for (int[] row : dist) {
			Arrays.fill(row, -1);
		}
		ArrayDeque<Position> queue = new ArrayDeque<>();
		dist[exit.row()][exit.col()] = 0;
		queue.add(exit);
		while (!queue.isEmpty()) {
			Position u = queue.poll();
			for (Direction d : Direction.values()) {
				Position v = neighbor(u, d);
				if (v != null && dist[v.row()][v.col()] == -1 && map[v.row()][v.col()] == FREE) {
					dist[v.row()][v.col()] = dist[u.row()][u.col()] + 1;
					queue.add(v);
				}
			}
		}
		return dist;
	}

	private Position neighbor(Position p, Direction d) {
		int row = p.row();
		int col = p.col();
		switch (d) {
			case UP -> row--;
			case DOWN -> row++;
			case LEFT -> col--;
			case RIGHT -> col++;
		}
		if (row < 0 || row >= rows || col < 0 || col >= cols) {
			return null;
		}
		return new Position(row, col);
	}

	private Direction direction(Position from, Position to) {
		if (to.row() < from.row()) return Direction.UP;
		if (to.row() > from.row()) return Direction.DOWN;
		if (to.col() < from.col()) return Direction.LEFT;
		return Direction.RIGHT;
	}

	private class Listener implements RobotControllerListener {
		private final RobotState r;

		Listener(RobotState r) {
			this.r = r;
		}

		@Override
		public void moveDone(Position newPosition, MoveResult result) {
			synchronized (lock) {
				Position t = r.target;
				switch (result) {
					case SUCCESS -> {
						map[t.row()][t.col()] = FREE;
						owner[r.pos.row()][r.pos.col()] = -1;
						r.pos = t;
					}
					case FAILURE -> {
						map[t.row()][t.col()] = WALL;
						owner[t.row()][t.col()] = -1;
					}
					case EXIT_FOUND -> {
						map[t.row()][t.col()] = EXIT;
						exit = t;
						owner[t.row()][t.col()] = -1;
						owner[r.pos.row()][r.pos.col()] = -1;
						r.pos = null;
					}
				}
				r.target = null;
				r.result = result;
				lock.notifyAll();
			}
		}
	}
}
