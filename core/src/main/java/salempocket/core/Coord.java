/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

/** A pair of integers: a map position in game units (11 to a tile), a tile, or a grid. */
public final class Coord {
    public final int x, y;

    public Coord(int x, int y) {
        this.x = x;
        this.y = y;
    }

    public Coord add(Coord o) {
        return new Coord(x + o.x, y + o.y);
    }

    public Coord sub(Coord o) {
        return new Coord(x - o.x, y - o.y);
    }

    /** Integer division rounding towards minus infinity (so tile and grid numbers are right west and north of 0). */
    public Coord div(int d) {
        return new Coord(Math.floorDiv(x, d), Math.floorDiv(y, d));
    }

    public Coord mul(int m) {
        return new Coord(x * m, y * m);
    }

    public double dist(Coord o) {
        return Math.hypot(x - o.x, y - o.y);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Coord && ((Coord) o).x == x && ((Coord) o).y == y;
    }

    @Override
    public int hashCode() {
        return x * 31 + y;
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ")";
    }
}
