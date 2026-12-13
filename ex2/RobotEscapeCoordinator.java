import java.util.ArrayList;
import java.util.List;


public class RobotEscapeCoordinator implements Robots {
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
		// TODO
	}
}
