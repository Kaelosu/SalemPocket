package salempocket.core;

import java.util.List;

/**
 * Cliffs as the desktop draws them (haven.resutil.RidgeTile): on a ridge tile whose corners differ by at least the
 * tile's break height, the ground isn't one sloped square but steps: flat-ish pieces at the top and bottom heights,
 * with a rock wall model stood up between them, ends and corners included. This works out those pieces for one tile;
 * the caller turns them into ground triangles and wall meshes. Points are in GL space (x east, y north, z up), as the
 * desktop's map mesh has them.
 */
final class Ridges {
    private Ridges() {
    }

    /** The map around: corner heights, and what kind of tile is where. */
    interface Map {
        /** A tile corner's height. */
        int z(int tx, int ty);

        /** Whether the tile there is a ridge tile at all (has the cliff kind of ground). */
        boolean ridge(int tx, int ty);
    }

    /** What a tile becomes: ground pieces (polygons of points), and walls to stand up. */
    interface Out {
        void plane(float[][] poly);

        /** A wall model, stretched between the top edge (ul-ur) and the bottom (bl-br), `w` wide in the model. */
        void wall(float[] ul, float[] bl, float[] br, float[] ur, int kind, float w);
    }

    /** Wall kinds: the straight piece, the left-hand corner, the right-hand corner. */
    static final int WALL = 0, LCORN = 1, RCORN = 2;

    private static final int[] CWX = {0, 1, 1, 0}, CWY = {0, 0, 1, 1}, ECWX = {0, 1, 0, -1}, ECWY = {-1, 0, 1, 0};

    static float[] pt(Map m, int tx, int ty) {
        return new float[] {tx * World.TILE, -ty * World.TILE, m.z(tx, ty)};
    }

    private static float[] mid(float[] a, float[] b) {
        return new float[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
    }

    /** Which of the tile's edges (north, east, south, west) the ground breaks across. */
    static boolean[] breaks(Map m, int tx, int ty, int diff) {
        int z00 = m.z(tx, ty), z10 = m.z(tx + 1, ty), z01 = m.z(tx, ty + 1), z11 = m.z(tx + 1, ty + 1);
        return new boolean[] {Math.abs(z00 - z10) >= diff, Math.abs(z10 - z11) >= diff, Math.abs(z11 - z01) >= diff,
            Math.abs(z01 - z00) >= diff};
    }

    /** Lays a ridge tile with breaks; returns false if it has none (then it is ordinary ground). */
    static boolean lay(Map m, int tx, int ty, int diff, Out out) {
        boolean[] b = breaks(m, tx, ty, diff);
        int n = (b[0] ? 1 : 0) + (b[1] ? 1 : 0) + (b[2] ? 1 : 0) + (b[3] ? 1 : 0);
        if (n == 0)
            return false;
        if (n == 1) {
            for (int d = 0; d < 4; d++)
                if (b[d]) {
                    layend(m, tx, ty, d, out);
                    break;
                }
        } else if ((b[0] && b[2] && !b[1] && !b[3]) || (b[1] && b[3] && !b[0] && !b[2])) {
            layridge(m, tx, ty, b, out);
        } else {
            laycomplex(m, tx, ty, b, out);
        }
        return true;
    }

    private static float[] corner(Map m, int tx, int ty, int i) {
        i %= 4;
        return pt(m, tx + CWX[i], ty + CWY[i]);
    }

    /** A cliff that ends in this tile (only one edge breaks). */
    private static void layend(Map m, int tx, int ty, int dir, Out out) {
        float[] bl = corner(m, tx, ty, dir), br = corner(m, tx, ty, dir + 1), fr = corner(m, tx, ty, dir + 2), fl = corner(m, tx, ty, dir + 3);
        boolean cw = bl[2] > br[2];
        float[] bu = mid(bl, br), bb = mid(bl, br), fm = mid(fl, fr);
        if (cw) {
            bu[2] = bl[2];
            bb[2] = br[2];
            out.plane(new float[][] {fl, fm, bu, bl});
            out.plane(new float[][] {fm, fr, br, bb});
            out.wall(fm, fm, bb, bu, WALL, 11);
        } else {
            bu[2] = br[2];
            bb[2] = bl[2];
            out.plane(new float[][] {fl, fm, bb, bl});
            out.plane(new float[][] {fm, fr, br, bu});
            out.wall(bu, bb, fm, fm, WALL, 11);
        }
    }

    /** A straight cliff through the tile (two opposite edges break). */
    private static void layridge(Map m, int tx, int ty, boolean[] b, Out out) {
        int z00 = m.z(tx, ty), z10 = m.z(tx + 1, ty), z01 = m.z(tx, ty + 1);
        int dir = b[0] ? (z00 > z10 ? 0 : 2) : (z00 > z01 ? 1 : 3);
        boolean tb1 = m.ridge(tx + ECWX[dir], ty + ECWY[dir]);
        boolean tb2 = m.ridge(tx + ECWX[(dir + 2) % 4], ty + ECWY[(dir + 2) % 4]);
        if (tb1 && !tb2) {
            layend(m, tx, ty, dir, out);
            return;
        } else if (!tb1 && tb2) {
            layend(m, tx, ty, (dir + 2) % 4, out);
            return;
        }
        float[] ur = corner(m, tx, ty, dir), br = corner(m, tx, ty, dir + 1), bl = corner(m, tx, ty, dir + 2), ul = corner(m, tx, ty, dir + 3);
        float[] mlu = mid(ul, bl), mlb = mid(ul, bl), mru = mid(ur, br), mrb = mid(ur, br);
        mlu[2] = ul[2];
        mru[2] = ur[2];
        mlb[2] = bl[2];
        mrb[2] = br[2];
        out.plane(new float[][] {ul, mlu, mru, ur});
        out.plane(new float[][] {mlb, bl, br, mrb});
        out.wall(mlu, mlb, mrb, mru, WALL, 11);
    }

    private static void cornwall(Out out, float[] ul, float[] bl, float[] br, float[] ur, boolean cw) {
        out.wall(ul, bl, br, ur, cw ? LCORN : RCORN, 5.5f);
    }

    /** Cliffs meeting or turning in the tile. */
    private static void laycomplex(Map m, int tx, int ty, boolean[] b, Out out) {
        float[][] crn = {pt(m, tx, ty), pt(m, tx + 1, ty), pt(m, tx + 1, ty + 1), pt(m, tx, ty + 1)};
        int s;
        for (s = 0; true; s++)
            if (b[s]) {
                s = (s + 1) % 4;
                break;
            }
        float[][] ct = new float[4][], h1 = new float[4][], h2 = new float[4][];
        for (int i = s, n = 0; n < 4; i = (i + 1) % 4, n++) {
            if (!b[(i + 3) % 4]) {
                h1[i] = h2[(i + 3) % 4];
                h1[i][2] = (h1[i][2] + crn[i][2]) * 0.5f;
            } else {
                h1[i] = mid(crn[(i + 3) % 4], crn[i]);
                h1[i][2] = crn[i][2];
            }
            h2[i] = mid(crn[(i + 1) % 4], crn[i]);
            h2[i][2] = crn[i][2];
        }
        float[] cc = null;
        for (int i = s, n = 0; n < 4; i = (i + 1) % 4, n++) {
            if (cc == null) {
                cc = new float[] {(crn[0][0] + crn[1][0] + crn[2][0] + crn[3][0]) * 0.25f, (crn[0][1] + crn[1][1] + crn[2][1] + crn[3][1]) * 0.25f, 0};
                if (b[i])
                    cc[2] = crn[i][2];
                else
                    cc[2] = (h1[i][2] + h2[(i + 1) % 4][2]) * 0.5f;
            }
            ct[i] = cc;
            if (b[i])
                cc = null;
        }
        for (int i = s, n = 0; n < 4; i = (i + 1) % 4, n++) {
            if (b[i] && !m.ridge(tx + ECWX[i], ty + ECWY[i])) {
                h2[i][2] = (h2[i][2] + h1[(i + 1) % 4][2]) * 0.5f;
                h1[(i + 1) % 4] = h2[i];
            }
        }
        boolean cont = false;
        for (int i = s, n = 0; n < 4; i = (i + 1) % 4, n++) {
            if (cont) {
                cont = false;
            } else if (!b[i] && b[(i + 1) % 4] && b[(i + 3) % 4]) {
                out.plane(new float[][] {crn[i], h1[i], h2[(i + 1) % 4], crn[(i + 1) % 4]});
                cont = true;
                float[] pc = ct[(i + 3) % 4], c = ct[i];
                if (pc[2] > c[2])
                    cornwall(out, pc, c, h1[i], h2[(i + 3) % 4], true);
                else
                    cornwall(out, h1[i], h2[(i + 3) % 4], pc, c, false);
            } else {
                out.plane(new float[][] {crn[i], h1[i], ct[i], h2[i]});
                if (b[(i + 3) % 4]) {
                    float[] pc = ct[(i + 3) % 4], c = ct[i];
                    if (pc[2] > c[2])
                        cornwall(out, pc, c, h1[i], h2[(i + 3) % 4], true);
                    else
                        cornwall(out, h1[i], h2[(i + 3) % 4], pc, c, false);
                }
            }
        }
    }

    /**
     * Stands a wall model up between a top edge and a bottom edge, as the desktop's makewall: the model's x runs along
     * bl to br (w units of it), y is its depth, z (0 to 11) is stretched to the heights at each end; the texture repeats
     * once per 11 units of height. Appends to the arrays from `at` (vertices); returns the new count.
     */
    static int makewall(Model wall, float[] ul, float[] bl, float[] br, float[] ur, float w, float[] pos, float[] nrm, float[] uv, int at) {
        float hw = w / 2;
        double tx = br[0] - bl[0], ty = br[1] - bl[1];
        double len = Math.sqrt(tx * tx + ty * ty);
        if (len < 1e-6)
            return at;
        double lf = 1.0 / len;
        float xbx = (float) (tx * lf), xby = (float) (ty * lf);
        float lzof = (float) ((br[2] - bl[2]) * lf);
        float lzsf = (float) ((ur[2] - br[2] - ul[2] + bl[2]) * lf / 11.0);
        float lzs = (ul[2] - bl[2]) / 11f;
        float rzof = (float) ((bl[2] - br[2]) * lf);
        float rzsf = (float) ((ul[2] - bl[2] - ur[2] + br[2]) * lf / 11.0);
        float rzs = (ur[2] - br[2]) / 11f;
        float tys = (int) (((ul[2] - bl[2]) + 5) / 11);
        float tysf = (float) ((((int) (((ur[2] - br[2]) + 5) / 11)) - tys) * lf);
        float ybx = -xby, yby = xbx;
        for (int i = 0; i < wall.nv; i++) {
            float x = wall.pos[i * 3], y = wall.pos[i * 3 + 1], z = wall.pos[i * 3 + 2];
            int o = (at + i) * 3;
            pos[o] = x * xbx + y * ybx + bl[0];
            pos[o + 1] = x * xby + y * yby + bl[1];
            if (x < hw) {
                pos[o + 2] = lzof * x + (lzs + lzsf * x) * z + bl[2];
            } else {
                float X = w - x;
                pos[o + 2] = rzof * X + (rzs + rzsf * X) * z + br[2];
            }
            float nx = wall.nrm[i * 3], ny = wall.nrm[i * 3 + 1];
            nrm[o] = nx * xbx + ny * ybx;
            nrm[o + 1] = nx * xby + ny * yby;
            nrm[o + 2] = wall.nrm[i * 3 + 2];
            uv[(at + i) * 2] = wall.uv[i * 2];
            uv[(at + i) * 2 + 1] = (tys + tysf * x) * wall.uv[i * 2 + 1];
        }
        return at + wall.nv;
    }

    /** Triangulates a convex polygon as a fan; appends vertex indices to `idx`. */
    static void fan(List<Short> idx, int first, int n) {
        for (int k = 1; k + 1 < n; k++) {
            idx.add((short) first);
            idx.add((short) (first + k));
            idx.add((short) (first + k + 1));
        }
    }
}
