package dev.autobuilder;

import java.util.*;

/** A* trên lưới khối. Không phụ thuộc Minecraft để test riêng được. */
public final class Pathfinder {
    public interface Grid {
        boolean passable(int x, int y, int z);   // cơ thể đi qua được
        boolean solid(int x, int y, int z);      // đứng lên được
        boolean placeable(int x, int y, int z);  // được phép đặt khối tạm
        default boolean danger(int x, int y, int z) { return false; }
    }
    public record Pos(int x, int y, int z) {
        Pos add(int dx, int dy, int dz) { return new Pos(x + dx, y + dy, z + dz); }
    }
    public enum Type { WALK, JUMP, DROP, BRIDGE, PILLAR }
    /** to = vị trí chân sau bước; place = ô cần đặt khối tạm (hoặc null). */
    public record Step(Pos to, Type type, Pos place) {}
    public interface Goal { boolean reached(Pos feet); }

    private record Node(Pos pos, Node parent, Step step, double g, double f, int used) {}
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Trả về null nếu không tới được; danh sách rỗng nếu đã ở đích. */
    public static List<Step> find(Grid grid, Pos start, Goal goal, Pos hint, int budget, int maxNodes) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::f));
        Map<Pos, Double> best = new HashMap<>();
        open.add(new Node(start, null, null, 0, 0, 0));
        best.put(start, 0.0);
        int visited = 0;
        while (!open.isEmpty() && visited++ < maxNodes) {
            Node n = open.poll();
            if (n.g > best.get(n.pos)) continue;
            if (goal.reached(n.pos)) {
                LinkedList<Step> path = new LinkedList<>();
                for (Node c = n; c.step != null; c = c.parent) path.addFirst(c.step);
                return path;
            }
            for (Step s : moves(grid, n.pos, budget - n.used)) {
                double cost = switch (s.type) {
                    case WALK -> 1;
                    case JUMP -> 2;
                    case DROP -> 1 + (n.pos.y - s.to.y);
                    case BRIDGE -> 6;
                    case PILLAR -> 8;
                };
                double g = n.g + cost;
                if (g >= best.getOrDefault(s.to, Double.MAX_VALUE)) continue;
                best.put(s.to, g);
                double h = Math.abs(s.to.x - hint.x) + Math.abs(s.to.y - hint.y) + Math.abs(s.to.z - hint.z);
                open.add(new Node(s.to, n, s, g, g + h, n.used + (s.place == null ? 0 : 1)));
            }
        }
        return null;
    }

    private static boolean body(Grid g, Pos p) {
        return g.passable(p.x, p.y, p.z) && g.passable(p.x, p.y + 1, p.z) && !g.danger(p.x, p.y, p.z);
    }

    private static List<Step> moves(Grid g, Pos p, int blocksLeft) {
        List<Step> out = new ArrayList<>(10);
        boolean headroom = g.passable(p.x, p.y + 2, p.z);
        for (int[] d : DIRS) {
            Pos n = p.add(d[0], 0, d[1]);
            if (body(g, n)) {
                if (g.solid(n.x, n.y - 1, n.z)) {
                    out.add(new Step(n, Type.WALK, null));
                } else {
                    for (int k = 1; k <= 3; k++) {
                        if (!g.passable(n.x, n.y - k, n.z) || g.danger(n.x, n.y - k, n.z)) break;
                        if (g.solid(n.x, n.y - k - 1, n.z)) {
                            out.add(new Step(n.add(0, -k, 0), Type.DROP, null));
                            break;
                        }
                    }
                    if (blocksLeft > 0 && g.placeable(n.x, n.y - 1, n.z))
                        out.add(new Step(n, Type.BRIDGE, n.add(0, -1, 0)));
                }
            }
            Pos up = n.add(0, 1, 0);
            if (headroom && body(g, up) && g.solid(n.x, n.y, n.z)) out.add(new Step(up, Type.JUMP, null));
        }
        if (blocksLeft > 0 && headroom && g.placeable(p.x, p.y, p.z))
            out.add(new Step(p.add(0, 1, 0), Type.PILLAR, p));
        return out;
    }
}
