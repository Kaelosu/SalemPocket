/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 *  The pose maths follow the Salem client's Skeleton and PoseMorph, Copyright (C) 2009 Fredrik Tolf and Björn
 *  Johannessen.
 */
package salempocket.core;

import java.util.List;

/**
 * A skeleton's pose: every bone's place and turn, relative to its parent (local) and to the model (global). Starts
 * as the resting pose; animations add their movements on top, as the desktop client's pose modifiers do; then the
 * model's vertices are moved with the bones they hang from ({@link #skin}).
 */
public final class Pose {
    final Model skel;
    final int nb;
    public final float[][] lpos, lrot, gpos, grot;

    /** The resting pose of a skeleton. */
    public Pose(Model skel) {
        this.skel = skel;
        nb = skel.skel.length;
        lpos = new float[nb][3];
        lrot = new float[nb][4];
        gpos = new float[nb][3];
        grot = new float[nb][4];
        reset();
        build();
    }

    /** Whether it has played to its end (a once-only animation). */
    public static boolean done(Playing p) {
        return p.done;
    }

    /** A copy of the local pose (places and turns), to blend from. */
    public float[][][] snapshot() {
        float[][] p = new float[nb][], r = new float[nb][];
        for (int i = 0; i < nb; i++) {
            p[i] = lpos[i].clone();
            r[i] = lrot[i].clone();
        }
        return new float[][][] {p, r};
    }

    /** Blends the local pose toward an earlier one: `f` of the way (1 all of it), as the desktop eases between poses. */
    public void blend(float[][][] old, float f) {
        if (old == null || f <= 0)
            return;
        float[] q = new float[4];
        for (int i = 0; i < nb && i < old[0].length; i++) {
            for (int k = 0; k < 3; k++)
                lpos[i][k] = lpos[i][k] * (1 - f) + old[0][i][k] * f;
            slerp(q, lrot[i], old[1][i], f);
            System.arraycopy(q, 0, lrot[i], 0, 4);
        }
    }

    /** Back to the resting pose (locally; call {@link #build} after changes). */
    public void reset() {
        for (Model.Bone b : skel.skel) {
            System.arraycopy(b.pos, 0, lpos[b.idx], 0, 3);
            float s = (float) Math.sin(b.rang / 2);
            lrot[b.idx][0] = (float) Math.cos(b.rang / 2);
            lrot[b.idx][1] = b.rax[0] * s;
            lrot[b.idx][2] = b.rax[1] * s;
            lrot[b.idx][3] = b.rax[2] * s;
        }
    }

    /** Works out every bone's global place and turn from the local ones (parents come first). */
    public void build() {
        for (Model.Bone b : skel.skel) {
            int i = b.idx;
            if (b.parent < 0) {
                System.arraycopy(lpos[i], 0, gpos[i], 0, 3);
                System.arraycopy(lrot[i], 0, grot[i], 0, 4);
            } else {
                int p = b.parent;
                qqmul(grot[i], grot[p], lrot[i]);
                vqrot(gpos[i], lpos[i], grot[p]);
                gpos[i][0] += gpos[p][0];
                gpos[i][1] += gpos[p][1];
                gpos[i][2] += gpos[p][2];
            }
        }
    }

    /** Adds an animation at a time (seconds into it), as a pose modifier: moves added, turns multiplied in. */
    public void apply(Model.Anim a, float time) {
        if (time > a.len)
            time = a.len;
        float[] q = new float[4];
        for (Model.Track t : a.tracks) {
            int bi = skel.bone(t.bone);
            if (bi < 0 || t.frames.length == 0)
                continue;
            float[] tr = new float[3], rot = new float[4];
            if (t.frames.length == 1) {
                float[] f = t.frames[0];
                tr[0] = f[1];
                tr[1] = f[2];
                tr[2] = f[3];
                rot[0] = f[4];
                rot[1] = f[5];
                rot[2] = f[6];
                rot[3] = f[7];
            } else {
                int c = 0;
                while (c < t.frames.length - 1 && t.frames[c + 1][0] <= time)
                    c++;
                float[] cf = t.frames[c], nf = t.frames[(c + 1) % t.frames.length];
                float ct = cf[0], nt = c < t.frames.length - 1 ? nf[0] : a.len;
                float d = nt == ct ? 0 : (time - ct) / (nt - ct);
                d = Math.max(0, Math.min(1, d));
                for (int k = 0; k < 3; k++)
                    tr[k] = cf[1 + k] + (nf[1 + k] - cf[1 + k]) * d;
                slerp(rot, new float[] {cf[4], cf[5], cf[6], cf[7]}, new float[] {nf[4], nf[5], nf[6], nf[7]}, d);
            }
            lpos[bi][0] += tr[0];
            lpos[bi][1] += tr[1];
            lpos[bi][2] += tr[2];
            qqmul(q, lrot[bi], rot);
            System.arraycopy(q, 0, lrot[bi], 0, 4);
        }
    }

    /** A bone's matrix in this pose (where things held or worn at it go). */
    public float[] bone(int i) {
        float[] m = M4.quat(grot[i][0], grot[i][1], grot[i][2], grot[i][3]);
        m[12] = gpos[i][0];
        m[13] = gpos[i][1];
        m[14] = gpos[i][2];
        return m;
    }

    /** For each bone, the matrix taking a vertex from the resting pose to this one. */
    public float[][] offsets(Pose rest) {
        float[][] o = new float[nb][];
        float[] inv = new float[4], rot = new float[4], v = new float[3];
        for (int i = 0; i < nb; i++) {
            float[] bq = rest.grot[i];
            inv[0] = bq[0];
            inv[1] = -bq[1];
            inv[2] = -bq[2];
            inv[3] = -bq[3];
            qqmul(rot, grot[i], inv);
            vqrot(v, new float[] {-rest.gpos[i][0], -rest.gpos[i][1], -rest.gpos[i][2]}, rot);
            float[] m = M4.quat(rot[0], rot[1], rot[2], rot[3]);
            m[12] = gpos[i][0] + v[0];
            m[13] = gpos[i][1] + v[1];
            m[14] = gpos[i][2] + v[2];
            o[i] = m;
        }
        return o;
    }

    /**
     * Moves a model's vertices (and normals) with this pose, into `out` (made if null or the wrong size): each vertex
     * by its bones' offsets, weighted; whatever weight is left keeps it where it was.
     */
    public Model.Geom skin(Model m, Pose rest, Model.Geom out) {
        Model.Geom src = m.geom();
        if (out == null || out.nv != src.nv)
            out = new Model.Geom(src.nv, new float[src.nv * 3], new float[src.nv * 3], src.uv);
        if (m.bones == null) {
            System.arraycopy(src.pos, 0, out.pos, 0, src.pos.length);
            System.arraycopy(src.nrm, 0, out.nrm, 0, src.nrm.length);
            out.version++;
            return out;
        }
        float[][] offs = offsets(rest);
        int[] map = new int[m.bones.length];
        for (int i = 0; i < map.length; i++)
            map[i] = skel.bone(m.bones[i]);
        int apv = m.mba;
        float[] P = src.pos, N = src.nrm, OP = out.pos, ON = out.nrm;
        for (int v = 0; v < src.nv; v++) {
            float px = P[v * 3], py = P[v * 3 + 1], pz = P[v * 3 + 2];
            float nx = N[v * 3], ny = N[v * 3 + 1], nz = N[v * 3 + 2];
            float ax = 0, ay = 0, az = 0, bx = 0, by = 0, bz = 0, rw = 1;
            for (int k = 0; k < apv; k++) {
                int bi = m.boneIdx[v * apv + k];
                if (bi < 0)
                    break;
                int sb = map[bi];
                float w = m.boneW[v * apv + k];
                rw -= w;
                if (sb < 0) {
                    ax += px * w;
                    ay += py * w;
                    az += pz * w;
                    bx += nx * w;
                    by += ny * w;
                    bz += nz * w;
                    continue;
                }
                float[] x = offs[sb];
                ax += (x[0] * px + x[4] * py + x[8] * pz + x[12]) * w;
                ay += (x[1] * px + x[5] * py + x[9] * pz + x[13]) * w;
                az += (x[2] * px + x[6] * py + x[10] * pz + x[14]) * w;
                bx += (x[0] * nx + x[4] * ny + x[8] * nz) * w;
                by += (x[1] * nx + x[5] * ny + x[9] * nz) * w;
                bz += (x[2] * nx + x[6] * ny + x[10] * nz) * w;
            }
            OP[v * 3] = ax + px * rw;
            OP[v * 3 + 1] = ay + py * rw;
            OP[v * 3 + 2] = az + pz * rw;
            ON[v * 3] = bx + nx * rw;
            ON[v * 3 + 1] = by + ny * rw;
            ON[v * 3 + 2] = bz + nz * rw;
        }
        out.version++;
        return out;
    }

    /* ---------------------------------------------------------------- an animation playing */

    /** One animation as it plays: its time, and for back-and-forth ones which way it's going. */
    public static final class Playing {
        public final Model.Anim anim;
        public float time;
        boolean back, done;
        /** Plays in this mode instead of the animation's own (0 once), or -1. */
        public int mode = -1;

        public Playing(Model.Anim anim) {
            this.anim = anim;
        }

        /** Moves on by dt seconds (sped up or slowed to a walker's speed if the animation is made for one). */
        public void tick(float dt, double speed) {
            if (anim.nspeed > 0)
                dt *= speed / anim.nspeed;
            float nt = time + (back ? -dt : dt);
            float len = anim.len;
            switch (mode >= 0 ? mode : anim.mode) {
                case 1: /* loop */
                    nt = len > 0 ? nt % len : 0;
                    if (nt < 0)
                        nt += len;
                    break;
                case 0: /* once */
                    if (nt > len) {
                        nt = len;
                        done = true;
                    }
                    break;
                case 2: /* pong */
                    if (!back && nt > len) {
                        nt = len;
                        back = true;
                    } else if (back && nt < 0) {
                        nt = 0;
                        done = true;
                    }
                    break;
                default: /* pong-loop */
                    if (!back && nt > len) {
                        nt = len;
                        back = true;
                    } else if (back && nt < 0) {
                        nt = 0;
                        back = false;
                    }
                    break;
            }
            time = nt;
        }
    }

    /** Animations of a pose resource that its sprite data selects (all with id below zero, and those its bits name). */
    public static void select(Model poseRes, int mask, List<Playing> into) {
        for (Model.Anim a : poseRes.anims)
            if (a.id < 0 || (mask & (1 << a.id)) != 0)
                into.add(new Playing(a));
    }

    /* ---------------------------------------------------------------- quaternions (w, x, y, z) */

    static void qqmul(float[] d, float[] a, float[] b) {
        float aw = a[0], ax = a[1], ay = a[2], az = a[3], bw = b[0], bx = b[1], by = b[2], bz = b[3];
        d[0] = aw * bw - ax * bx - ay * by - az * bz;
        d[1] = aw * bx + ax * bw + ay * bz - az * by;
        d[2] = aw * by - ax * bz + ay * bw + az * bx;
        d[3] = aw * bz + ax * by - ay * bx + az * bw;
    }

    static void vqrot(float[] d, float[] v, float[] q) {
        float vx = v[0], vy = v[1], vz = v[2], qw = q[0], qx = q[1], qy = q[2], qz = q[3];
        d[0] = qw * qw * vx + 2 * qw * qy * vz - 2 * qw * qz * vy + qx * qx * vx + 2 * qx * qy * vy + 2 * qx * qz * vz - qz * qz * vx - qy * qy * vx;
        d[1] = 2 * qx * qy * vx + qy * qy * vy + 2 * qy * qz * vz + 2 * qw * qz * vx - qz * qz * vy + qw * qw * vy - 2 * qw * qx * vz - qx * qx * vy;
        d[2] = 2 * qx * qz * vx + 2 * qy * qz * vy + qz * qz * vz - 2 * qw * qy * vx - qy * qy * vz + 2 * qw * qx * vy - qx * qx * vz + qw * qw * vz;
    }

    static void slerp(float[] d, float[] a, float[] b, float t) {
        float bw = b[0], bx = b[1], by = b[2], bz = b[3];
        float cos = a[0] * bw + a[1] * bx + a[2] * by + a[3] * bz;
        if (cos < 0) {
            bw = -bw;
            bx = -bx;
            by = -by;
            bz = -bz;
            cos = -cos;
        }
        float d0, d1;
        if (cos > 0.9999f) {
            d0 = 1 - t;
            d1 = t;
        } else {
            float da = (float) Math.acos(Math.min(1, cos)), nf = 1 / (float) Math.sin(da);
            d0 = (float) Math.sin((1 - t) * da) * nf;
            d1 = (float) Math.sin(t * da) * nf;
        }
        d[0] = a[0] * d0 + bw * d1;
        d[1] = a[1] * d0 + bx * d1;
        d[2] = a[2] * d0 + by * d1;
        d[3] = a[3] * d0 + bz * d1;
    }
}
