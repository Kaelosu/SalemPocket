/*
 *  Salem Pocket core. Adapted from the Salem game client (haven.AuthClient, haven.SslHelper), Copyright (C) 2009
 *  Fredrik Tolf and Björn Johannessen, via DonnEssime's Custom-Salem.
 *  Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * The login (authentication) server: a TLS connection carrying length-prefixed messages. Log in with a password or
 * a saved token, then ask for the session cookie (to connect to the game) and, optionally, a token (so the next login
 * needs no password).
 *
 * The server's certificate is checked against the game's own certificates (authsrv.crt, shipped with the client):
 * the server's certificate must be one of them or be signed by one. Like the desktop client, it doesn't care that
 * those certificates are old.
 */
public final class Auth implements AutoCloseable {
    private final Socket sk;
    private final InputStream in;
    private final OutputStream out;

    /** Thrown when the server says no (wrong password, banned account, ...): its reason. */
    public static final class Refused extends IOException {
        public Refused(String why) {
            super(why);
        }
    }

    public Auth(String host, int port) throws IOException {
        this(host, port, defaultPins());
    }

    public Auth(String host, int port, List<X509Certificate> pins) throws IOException {
        SSLContext ctx;
        try {
            ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[] {new Pinned(pins)}, new SecureRandom());
        } catch (Exception e) {
            throw new IOException("TLS isn't available: " + e, e);
        }
        Socket plain = new Socket();
        plain.connect(new InetSocketAddress(host, port), 8000);
        plain.setSoTimeout(15000);
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(plain, host, port, true);
        s.startHandshake();
        sk = s;
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    static List<X509Certificate> defaultPins() throws IOException {
        try (InputStream is = Auth.class.getResourceAsStream("authsrv.crt")) {
            if (is == null)
                throw new IOException("authsrv.crt is missing from the app");
            return certs(is);
        }
    }

    public static List<X509Certificate> certs(InputStream is) throws IOException {
        try {
            Collection<? extends java.security.cert.Certificate> cs = CertificateFactory.getInstance("X.509").generateCertificates(is);
            List<X509Certificate> l = new ArrayList<X509Certificate>();
            for (java.security.cert.Certificate c : cs)
                l.add((X509Certificate) c);
            return l;
        } catch (CertificateException e) {
            throw new IOException("bad certificate: " + e, e);
        }
    }

    /** Accepts a server whose certificate is one of the pinned ones, or signed by one. */
    static final class Pinned implements X509TrustManager {
        private final List<X509Certificate> pins;

        Pinned(List<X509Certificate> pins) {
            this.pins = pins;
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length == 0)
                throw new CertificateException("the server sent no certificate");
            /* from the certificate the server proves it holds (the first), up its chain, to one of the game's */
            X509Certificate cur = chain[0];
            for (int i = 0; i < chain.length; i++) {
                for (X509Certificate p : pins) {
                    if (Arrays.equals(cur.getEncoded(), p.getEncoded()) || signedBy(cur, p))
                        return;
                }
                if (i + 1 < chain.length && signedBy(cur, chain[i + 1]))
                    cur = chain[i + 1];
                else
                    break;
            }
            throw new CertificateException("the login server's certificate isn't the game's");
        }

        private static boolean signedBy(X509Certificate c, X509Certificate issuer) {
            try {
                c.verify(issuer.getPublicKey());
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("no clients");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return pins.toArray(new X509Certificate[0]);
        }
    }

    /* ---------------------------------------------------------------- the conversation */

    private void send(Object... args) throws IOException {
        Msg m = new Msg(0);
        for (Object a : args) {
            if (a instanceof String)
                m.addstring((String) a);
            else if (a instanceof byte[])
                m.addbytes((byte[]) a);
            else
                throw new IllegalArgumentException("can't send a " + a.getClass());
        }
        if (m.blob.length > 65535)
            throw new IOException("message too long");
        byte[] buf = new byte[m.blob.length + 2];
        buf[0] = (byte) (m.blob.length >> 8);
        buf[1] = (byte) m.blob.length;
        System.arraycopy(m.blob, 0, buf, 2, m.blob.length);
        out.write(buf);
        out.flush();
    }

    private void readFully(byte[] b) throws IOException {
        for (int i = 0; i < b.length;) {
            int n = in.read(b, i, b.length - i);
            if (n < 0)
                throw new IOException("the login server closed the connection");
            i += n;
        }
    }

    private Msg receive() throws IOException {
        byte[] h = new byte[2];
        readFully(h);
        byte[] b = new byte[((h[0] & 0xff) << 8) | (h[1] & 0xff)];
        readFully(b);
        return new Msg(0, b);
    }

    Msg cmd(Object... args) throws IOException {
        send(args);
        return receive();
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String answer(Msg r) throws IOException {
        String st = r.string();
        if (st.equals("ok"))
            return r.string();
        if (st.equals("no"))
            throw new Refused(r.eom() ? "refused" : r.string());
        throw new IOException("unexpected answer '" + st + "' from the login server");
    }

    /** Logs in with a password (sent as its SHA-256, as the desktop client does); returns the account name. */
    public String password(String user, String password) throws IOException {
        byte[] h = sha256(password);
        try {
            return answer(cmd("pw", user, h));
        } finally {
            Arrays.fill(h, (byte) 0);
        }
    }

    /** Logs in with a token saved from an earlier login; returns the account name. */
    public String token(String account, byte[] token) throws IOException {
        return answer(cmd("token", account, token));
    }

    /** The cookie that lets this account into the game server (after a successful login). */
    public byte[] cookie() throws IOException {
        Msg r = cmd("cookie");
        String st = r.string();
        if (!st.equals("ok"))
            throw new IOException("no cookie: " + st);
        return r.bytes(32);
    }

    /** A token for logging in later without the password. */
    public byte[] newToken() throws IOException {
        Msg r = cmd("mktoken");
        String st = r.string();
        if (!st.equals("ok"))
            throw new IOException("no token: " + st);
        return r.bytes(32);
    }

    @Override
    public void close() {
        try {
            sk.close();
        } catch (IOException e) {
            /* closed */
        }
    }
}
