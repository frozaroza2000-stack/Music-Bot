package bot;

import java.util.*;
import java.util.regex.Pattern;

/** Game rules only; the Discord side is in Extras. */
final class Minesweeper {
    private static final Pattern CELL = Pattern.compile("([A-L])(\\d{1,2})");

    final long owner, started = System.currentTimeMillis();
    final int size, mines;
    final boolean[] mine, open, flag;
    boolean over, won;
    private boolean placed;
    private long ended;

    Minesweeper(long owner, String difficulty) {
        this.owner = owner;
        size = switch (difficulty) { case "easy" -> 8; case "medium" -> 10; default -> 12; };
        mines = switch (difficulty) { case "easy" -> 10; case "medium" -> 18; default -> 30; };
        mine = new boolean[size * size];
        open = new boolean[size * size];
        flag = new boolean[size * size];
    }

    /** Applies one or more cells such as "A1 B3". Nothing changes if any of them is invalid. */
    void play(String input, boolean flagging) {
        List<Integer> cells = new ArrayList<>();
        for (String word : input.trim().toUpperCase(Locale.ROOT).split("[\\s,]+")) {
            var m = CELL.matcher(word);
            if (!m.matches()) throw new IllegalArgumentException("Use cells like A1 or B3.");
            int col = m.group(1).charAt(0) - 'A', row = Integer.parseInt(m.group(2)) - 1;
            if (col >= size || row < 0 || row >= size) throw new IllegalArgumentException(word + " is off the board.");
            cells.add(row * size + col);
        }
        for (int i : cells) {
            if (over) return;
            if (flagging) {
                if (!open[i]) flag[i] = !flag[i];
            } else if (!flag[i]) {
                if (!placed) place(i);
                if (mine[i]) finish(false);
                else {
                    reveal(i);
                    int opened = 0;
                    for (boolean o : open) if (o) opened++;
                    if (opened == size * size - mines) finish(true);
                }
            }
        }
    }

    /** Mines go down on the first open, never on or next to it. */
    private void place(int first) {
        List<Integer> spots = new ArrayList<>();
        var safe = neighbours(first);
        for (int i = 0; i < size * size; i++) if (i != first && !safe.contains(i)) spots.add(i);
        Collections.shuffle(spots);
        for (int i = 0; i < mines; i++) mine[spots.get(i)] = true;
        placed = true;
    }

    private List<Integer> neighbours(int i) {
        List<Integer> result = new ArrayList<>();
        for (int r = i / size - 1; r <= i / size + 1; r++) {
            for (int c = i % size - 1; c <= i % size + 1; c++) {
                if (r >= 0 && r < size && c >= 0 && c < size && r * size + c != i) result.add(r * size + c);
            }
        }
        return result;
    }

    int around(int i) { return (int) neighbours(i).stream().filter(n -> mine[n]).count(); }

    private void reveal(int start) {
        Deque<Integer> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            int i = todo.pop();
            if (open[i] || flag[i]) continue;
            open[i] = true;
            if (around(i) == 0) todo.addAll(neighbours(i));
        }
    }

    void finish(boolean win) {
        over = true;
        won = win;
        ended = System.currentTimeMillis();
    }

    int flags() {
        int n = 0;
        for (boolean f : flag) if (f) n++;
        return n;
    }

    double elapsed() { return ((over ? ended : System.currentTimeMillis()) - started) / 1000.0; }
}
