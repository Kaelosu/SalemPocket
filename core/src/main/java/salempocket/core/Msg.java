/*
 *  Salem Pocket core. Adapted from the Haven & Hearth / Salem game client (haven.Message, haven.Utils),
 *  Copyright (C) 2009 Fredrik Tolf and Björn Johannessen, via DonnEssime's Custom-Salem.
 *  Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** One protocol message: a type and a little-endian byte blob, read and written in the game's encodings. */
public final class Msg {
    /* reliable message types (inside MSG_REL) */
    public static final int RMSG_NEWWDG = 0, RMSG_WDGMSG = 1, RMSG_DSTWDG = 2, RMSG_MAPIV = 3, RMSG_GLOBLOB = 4, RMSG_PAGINAE = 5,
        RMSG_RESID = 6, RMSG_PARTY = 7, RMSG_SFX = 8, RMSG_CATTR = 9, RMSG_MUSIC = 10, RMSG_TILES = 11, RMSG_BUFF = 12, RMSG_SESSKEY = 13;
    /* typed-list element tags */
    public static final int T_END = 0, T_INT = 1, T_STR = 2, T_COORD = 3, T_UINT8 = 4, T_UINT16 = 5, T_COLOR = 6, T_TTOL = 8, T_INT8 = 9,
        T_INT16 = 10, T_NIL = 12, T_BYTES = 14, T_FLOAT32 = 15, T_FLOAT64 = 16;

    public int type;
    public byte[] blob;
    public int off;
    /* reliable sending: sequence number, when last sent, how often */
    int seq, retx;
    long last;

    public Msg(int type) {
        this.type = type;
        this.blob = new byte[0];
    }

    public Msg(int type, byte[] blob) {
        this.type = type;
        this.blob = blob;
    }

    public Msg(int type, byte[] src, int offset, int len) {
        this.type = type;
        this.blob = new byte[len];
        System.arraycopy(src, offset, blob, 0, len);
    }

    public Msg derive(int type, int len) {
        int o = off;
        off += len;
        return new Msg(type, blob, o, len);
    }

    /* ---------------------------------------------------------------- writing */

    private int wlen;

    private void grow(int n) {
        int need = blob.length + n;
        byte[] nb = new byte[need];
        System.arraycopy(blob, 0, nb, 0, blob.length);
        blob = nb;
    }

    public Msg addbytes(byte[] src, int o, int len) {
        int at = blob.length;
        grow(len);
        System.arraycopy(src, o, blob, at, len);
        return this;
    }

    public Msg addbytes(byte[] src) {
        return addbytes(src, 0, src.length);
    }

    public Msg adduint8(int v) {
        return addbytes(new byte[] {(byte) v});
    }

    public Msg adduint16(int v) {
        return addbytes(new byte[] {(byte) v, (byte) (v >> 8)});
    }

    public Msg addint32(int v) {
        return addbytes(new byte[] {(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)});
    }

    public Msg adduint32(long v) {
        return addint32((int) v);
    }

    public Msg addstring(String s) {
        addbytes(s.getBytes(StandardCharsets.UTF_8));
        return adduint8(0);
    }

    public Msg addcoord(Coord c) {
        addint32(c.x);
        return addint32(c.y);
    }

    /** A typed list, as widget messages and session arguments are sent. */
    public Msg addlist(Object... args) {
        for (Object o : args) {
            if (o == null) {
                adduint8(T_NIL);
            } else if (o instanceof Integer) {
                adduint8(T_INT);
                addint32((Integer) o);
            } else if (o instanceof Long) {
                adduint8(T_INT);
                addint32((int) (long) (Long) o);
            } else if (o instanceof String) {
                adduint8(T_STR);
                addstring((String) o);
            } else if (o instanceof Coord) {
                adduint8(T_COORD);
                addcoord((Coord) o);
            } else if (o instanceof byte[]) {
                byte[] b = (byte[]) o;
                adduint8(T_BYTES);
                if (b.length < 128) {
                    adduint8(b.length);
                } else {
                    adduint8(0x80);
                    addint32(b.length);
                }
                addbytes(b);
            } else if (o instanceof Object[]) {
                adduint8(T_TTOL);
                addlist((Object[]) o);
                adduint8(T_END);
            } else {
                throw new IllegalArgumentException("Cannot encode a " + o.getClass() + " in a typed list");
            }
        }
        return this;
    }

    /* ---------------------------------------------------------------- reading */

    public boolean eom() {
        return off >= blob.length;
    }

    public int int8() {
        return blob[off++];
    }

    public int uint8() {
        return blob[off++] & 0xff;
    }

    public int uint16() {
        int v = (blob[off] & 0xff) | ((blob[off + 1] & 0xff) << 8);
        off += 2;
        return v;
    }

    public int int16() {
        return (short) uint16();
    }

    public long uint32() {
        long v = (blob[off] & 0xffL) | ((blob[off + 1] & 0xffL) << 8) | ((blob[off + 2] & 0xffL) << 16) | ((blob[off + 3] & 0xffL) << 24);
        off += 4;
        return v;
    }

    public int int32() {
        return (int) uint32();
    }

    public long int64() {
        long v = 0;
        for (int i = 0; i < 8; i++)
            v |= (blob[off + i] & 0xffL) << (i * 8);
        off += 8;
        return v;
    }

    public float float32() {
        return Float.intBitsToFloat(int32());
    }

    public double float64() {
        return Double.longBitsToDouble(int64());
    }

    public String string() {
        int i = off;
        while (blob[i] != 0)
            i++;
        String s = new String(blob, off, i - off, StandardCharsets.UTF_8);
        off = i + 1;
        return s;
    }

    public byte[] bytes(int n) {
        byte[] r = new byte[n];
        System.arraycopy(blob, off, r, 0, n);
        off += n;
        return r;
    }

    public byte[] bytes() {
        return bytes(blob.length - off);
    }

    public Coord coord() {
        return new Coord(int32(), int32());
    }

    /** A colour as 0xAARRGGBB. */
    public int color() {
        int r = uint8(), g = uint8(), b = uint8(), a = uint8();
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public Object[] list() {
        ArrayList<Object> ret = new ArrayList<Object>();
        loop:
        while (off < blob.length) {
            int t = uint8();
            switch (t) {
                case T_END: break loop;
                case T_INT: ret.add(int32()); break;
                case T_STR: ret.add(string()); break;
                case T_COORD: ret.add(coord()); break;
                case T_UINT8: ret.add(uint8()); break;
                case T_UINT16: ret.add(uint16()); break;
                case T_INT8: ret.add(int8()); break;
                case T_INT16: ret.add(int16()); break;
                case T_COLOR: ret.add(color()); break;
                case T_TTOL: ret.add(list()); break;
                case T_NIL: ret.add(null); break;
                case T_BYTES: {
                    int len = uint8();
                    if ((len & 128) != 0)
                        len = int32();
                    ret.add(bytes(len));
                    break;
                }
                case T_FLOAT32: ret.add(float32()); break;
                case T_FLOAT64: ret.add(float64()); break;
                default: throw new IllegalStateException("Unknown type " + t + " in a typed list");
            }
        }
        return ret.toArray();
    }

    /** The rest (or len bytes) of the message, zlib-inflated. */
    public Msg inflate(int len) {
        Msg ret = new Msg(0);
        Inflater z = new Inflater();
        z.setInput(blob, off, len);
        byte[] buf = new byte[16384];
        try {
            while (true) {
                int n = z.inflate(buf);
                if (n == 0) {
                    if (!z.finished())
                        throw new IllegalStateException("Unterminated zlib blob");
                    break;
                }
                ret.addbytes(buf, 0, n);
            }
        } catch (DataFormatException e) {
            throw new IllegalStateException("Malformed zlib blob", e);
        } finally {
            z.end();
        }
        off += len;
        return ret;
    }

    public Msg inflate() {
        return inflate(blob.length - off);
    }
}
