package tv.cleartv.home;

import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Lets the remote control the player on a computer behind an HDMI input. The computer's helper
 * (pc/cleartv-remote.ps1) connects to this TV, so the computer opens no port. It listens only
 * while {@link Input} is on screen.
 *
 * One line each way per step, all with an HMAC-SHA256 over a key both sides know:
 * <pre>
 * TV: cleartv 1 NONCE_TV
 * PC: NONCE_PC mac("pc" both nonces)
 * TV: ok mac("tv" both nonces)
 * TV: NUMBER WORD mac("key" both nonces NUMBER WORD)      ... for each key, "ping" in between
 * </pre>
 * The nonces make every connection's codes its own, the number each line's: nothing recorded can
 * be played again. After its proof the PC only answers each line with a dot: when they stay away it
 * sleeps or is gone, and the keys go to the input again.
 */
final class PcRemote {
    static final int PORT = 47815;
    private static final int PROOF_MS = 3000, LINE_MAX = 160, PING_S = 10, SILENT_MS = 25_000;
    /** Connections looked after at once, the PC's own among them; more are turned away. */
    private static final int PEERS = 5;
    /** The screen before may still hold the port for a moment. */
    private static final long BIND_AGAIN_MS = 400;
    /** Holding a key repeats a jump at most this often. */
    private static final long REPEAT_MS = 250;

    private final byte[] key;
    private final ExecutorService accept = Executors.newSingleThreadExecutor();
    private final ExecutorService peers = new ThreadPoolExecutor(0, PEERS, 10, TimeUnit.SECONDS,
            new SynchronousQueue<>());
    /** Sockets that are open now, so that close() reaches the ones still shaking hands. */
    private final Set<Socket> open = Collections.synchronizedSet(new HashSet<>());
    /** Everything written to the PC goes through here, so lines and numbers stay in order. */
    private final ScheduledExecutorService write = Executors.newSingleThreadScheduledExecutor();
    private ServerSocket server;
    private volatile boolean closed;
    private volatile Link link;
    private long repeatedAt;
    /** Keys whose press went to the PC: their release goes the same way, whatever happened since. */
    private final Set<Integer> held = new HashSet<>();

    private static final class Link {
        final Socket socket;
        final OutputStream out;
        final String nonces;
        long number;

        Link(Socket socket, OutputStream out, String nonces) {
            this.socket = socket;
            this.out = out;
            this.nonces = nonces;
        }
    }

    /** Null when the key is missing or not 64 hex digits. */
    static PcRemote open(String hexKey) {
        if (hexKey == null || !hexKey.matches("[0-9a-fA-F]{64}")) {
            Log.w("cleartv", "pc remote: the key is missing or not 64 hex digits");
            return null;
        }
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) key[i] = (byte) Integer.parseInt(hexKey.substring(i * 2, i * 2 + 2), 16);
        PcRemote r = new PcRemote(key);
        r.accept.execute(r::serve);
        r.write.scheduleWithFixedDelay(() -> r.line("ping"), PING_S, PING_S, TimeUnit.SECONDS);
        return r;
    }

    private PcRemote(byte[] key) {
        this.key = key;
    }

    /** Whether the key went to the PC. Without one connected it is left to the input, as before. */
    boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_UP) return held.remove(code);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return held.contains(code);
        if (e.getRepeatCount() > 0 && !held.contains(code)) return false;
        String word = word(code);
        if (word == null || link == null && e.getRepeatCount() == 0) return false;
        held.add(code);
        if (e.getRepeatCount() > 0) {
            boolean jump = "back".equals(word) || "forward".equals(word)
                    || "rewind".equals(word) || "skip".equals(word);
            if (!jump || e.getEventTime() - repeatedAt < REPEAT_MS) return true;
        }
        repeatedAt = e.getEventTime();
        try {
            write.execute(() -> line(word));
        } catch (RejectedExecutionException ignored) {
            // closing
        }
        return true;
    }

    private static String word(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return "toggle";
            case KeyEvent.KEYCODE_MEDIA_PLAY: return "play";
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return "pause";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "back";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "forward";
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "rewind";
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "skip";
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                return "next";
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return "previous";
            default: return null;
        }
    }

    void close() {
        synchronized (this) {
            closed = true;
            quietly(server);
        }
        accept.shutdownNow();
        peers.shutdownNow();
        write.shutdownNow();
        link = null;
        synchronized (open) {
            for (Socket s : open) quietly(s);
        }
    }

    // ---- write thread ----

    private void line(String word) {
        Link l = link;
        if (l == null) return;
        long n = ++l.number;
        try {
            l.out.write((n + " " + word + " " + mac("key" + l.nonces + n + " " + word) + "\n")
                    .getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            drop(l);
        }
    }

    private void drop(Link l) {
        if (l == null) return;
        if (link == l) link = null;
        try {
            // Nothing unsent may reach a PC that wakes up later.
            l.socket.setSoLinger(true, 0);
        } catch (IOException ignored) {
            // closed already
        }
        quietly(l.socket);
    }

    // ---- accept and peer threads ----

    private void serve() {
        while (!closed) {
            ServerSocket s = null;
            try {
                s = new ServerSocket();
                synchronized (this) {
                    server = s;
                    if (closed) return;
                }
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(PORT), 4);
                while (!closed) {
                    Socket peer = s.accept();
                    try {
                        peers.execute(() -> greet(peer));
                    } catch (RejectedExecutionException e) {
                        quietly(peer);
                    }
                }
            } catch (IOException e) {
                if (!closed) Log.w("cleartv", "pc remote: " + e);
            } finally {
                quietly(s);
            }
            SystemClock.sleep(closed ? 0 : BIND_AGAIN_MS);
        }
    }

    private void greet(Socket s) {
        Link l = null;
        open.add(s);
        try {
            if (closed) return;
            InetAddress from = s.getInetAddress();
            if (!from.isSiteLocalAddress() && !from.isLinkLocalAddress()) return;
            s.setTcpNoDelay(true);
            byte[] raw = new byte[16];
            new SecureRandom().nextBytes(raw);
            String mine = hex(raw);
            OutputStream out = s.getOutputStream();
            out.write(("cleartv 1 " + mine + "\n").getBytes(StandardCharsets.US_ASCII));
            String[] proof = readLine(s).split(" ");
            if (proof.length != 2 || !proof[0].matches("[0-9a-f]{32}")) return;
            String nonces = mine + proof[0];
            if (!MessageDigest.isEqual(mac("pc" + nonces).getBytes(StandardCharsets.US_ASCII),
                    proof[1].getBytes(StandardCharsets.US_ASCII))) return;
            out.write(("ok " + mac("tv" + nonces) + "\n").getBytes(StandardCharsets.US_ASCII));
            l = new Link(s, out, nonces);
            final Link fresh = l;
            write.execute(() -> {
                if (link != null) drop(link);
                link = fresh;
                Log.i("cleartv", "pc remote connected");
            });
            s.setSoTimeout(SILENT_MS);
            InputStream in = s.getInputStream();
            byte[] dots = new byte[16];
            while (in.read(dots) > 0) {
                // still there
            }
        } catch (IOException | RejectedExecutionException e) {
            // turned away, silent or gone
        } finally {
            final Link done = l;
            if (done != null) {
                try {
                    write.execute(() -> drop(done));
                } catch (RejectedExecutionException ignored) {
                    // closing
                }
            }
            if (done == null || closed) quietly(s);
            open.remove(s);
        }
    }

    /** One short line, all of it within {@link #PROOF_MS}. */
    private static String readLine(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        StringBuilder b = new StringBuilder();
        long end = System.nanoTime() + PROOF_MS * 1_000_000L;
        while (b.length() < LINE_MAX) {
            long left = (end - System.nanoTime()) / 1_000_000L;
            if (left <= 0) throw new IOException("slow");
            s.setSoTimeout((int) left);
            int c = in.read();
            if (c < 0) throw new IOException("gone");
            if (c == '\n') return b.toString();
            if (c != '\r') b.append((char) c);
        }
        throw new IOException("long");
    }

    private String mac(String text) throws IOException {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return hex(m.doFinal(text.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    private static void quietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (IOException ignored) {
            // nothing left to do
        }
    }
}
