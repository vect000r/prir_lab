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
			// TODO 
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
		// TODO 
	}
}
