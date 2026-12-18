/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

/** 4 x 4 matrices as OpenGL keeps them (16 floats, column by column), and the few operations the 3D view needs. */
public final class M4 {
    private M4() {
    }

    public static float[] id() {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1;
        return m;
    }

    /** a x b. */
    public static float[] mul(float[] a, float[] b) {
        float[] r = new float[16];
        for (int c = 0; c < 4; c++)
            for (int rr = 0; rr < 4; rr++) {
                float s = 0;
                for (int k = 0; k < 4; k++)
                    s += a[k * 4 + rr] * b[c * 4 + k];
                r[c * 4 + rr] = s;
            }
        return r;
    }

    public static float[] xlate(float x, float y, float z) {
        float[] m = id();
        m[12] = x;
        m[13] = y;
        m[14] = z;
        return m;
    }

    public static float[] scale(float x, float y, float z) {
        float[] m = id();
        m[0] = x;
        m[5] = y;
        m[10] = z;
        return m;
    }

    /** A rotation by `a` radians around an axis (of length one). */
    public static float[] rot(float x, float y, float z, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a), C = 1 - c;
        float[] d = new float[16];
        d[15] = 1;
        d[0] = x * x * C + c;
        d[4] = y * x * C - z * s;
        d[8] = z * x * C + y * s;
        d[1] = x * y * C + z * s;
        d[5] = y * y * C + c;
        d[9] = z * y * C - x * s;
        d[2] = x * z * C - y * s;
        d[6] = y * z * C + x * s;
        d[10] = z * z * C + c;
        return d;
    }

    /** A rotation from a quaternion (w, x, y, z). */
    public static float[] quat(float w, float x, float y, float z) {
        float[] d = id();
        d[0] = 1 - 2 * (y * y + z * z);
        d[1] = 2 * (x * y + w * z);
        d[2] = 2 * (x * z - w * y);
        d[4] = 2 * (x * y - w * z);
        d[5] = 1 - 2 * (x * x + z * z);
        d[6] = 2 * (y * z + w * x);
        d[8] = 2 * (x * z + w * y);
        d[9] = 2 * (y * z - w * x);
        d[10] = 1 - 2 * (x * x + y * y);
        return d;
    }

    public static float[] ortho(float l, float r, float b, float t, float n, float f) {
        float[] d = new float[16];
        d[0] = 2 / (r - l);
        d[5] = 2 / (t - b);
        d[10] = -2 / (f - n);
        d[12] = -(r + l) / (r - l);
        d[13] = -(t + b) / (t - b);
        d[14] = -(f + n) / (f - n);
        d[15] = 1;
        return d;
    }

    /** m x (x, y, z, w). */
    public static float[] apply(float[] m, float x, float y, float z, float w) {
        return new float[] {m[0] * x + m[4] * y + m[8] * z + m[12] * w, m[1] * x + m[5] * y + m[9] * z + m[13] * w,
            m[2] * x + m[6] * y + m[10] * z + m[14] * w, m[3] * x + m[7] * y + m[11] * z + m[15] * w};
    }

    /** The inverse of a matrix (the general way), or null if it has none. */
    public static float[] invert(float[] m) {
        float[] inv = new float[16];
        inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
        inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
        inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
        inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
        inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
        inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
        inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
        inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
        inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
        inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
        inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
        inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];
        float det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
        if (det == 0)
            return null;
        for (int i = 0; i < 16; i++)
            inv[i] /= det;
        return inv;
    }
}
