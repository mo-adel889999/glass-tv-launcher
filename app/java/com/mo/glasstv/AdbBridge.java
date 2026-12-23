package com.mo.glasstv;

import android.content.Context;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayDeque;

import javax.crypto.Cipher;

/**
 * Android 9 lets no app send keys to another app, so the phone remote's arrows and OK used to work only inside
 * Glass TV. This talks the ADB protocol to the box's own network debugging port (127.0.0.1:5555) with its own
 * RSA key and keeps one shell stream open running Injector, which injects keys into whatever app is in front.
 * The first connection makes the TV ask "Allow debugging?" once ("Always allow" remembers this key).
 */
final class AdbBridge {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final int LOCAL_ID = 7;
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    static volatile boolean ready;      // Injector is running and listening
    static volatile boolean waitingUser; // the TV is showing the "Allow debugging?" prompt
    private static volatile boolean starting;
    private static OutputStream out;
    private static int remoteId;
    private static boolean canWrite;
    private static final ArrayDeque<String> queue = new ArrayDeque<>();

    /** One ordered writer thread: callers (often the UI thread) may not touch the socket themselves. */
    private static final java.util.concurrent.ExecutorService writer = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Queue one Injector line ("k 22"); starts the bridge when needed. False if it is not up yet. */
    static boolean send(Context c, String line) {
        if (!ready) { start(c); return false; }
        synchronized (AdbBridge.class) { queue.add(line + "\n"); }
        writer.execute(() -> { synchronized (AdbBridge.class) { flush(); } });
        return true;
    }

    /**
     * Close an app the adhan could not pause away (am force-stop, as the shell user). Queued again a moment
     * later while the bridge is still connecting, so the first adhan after boot is covered too.
     */
    static boolean forceStop(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (send(c, "s " + pkg)) return true;
        Ui.main.postDelayed(() -> send(c, "s " + pkg), 2500);
        return false;
    }

    /** pm trim-caches, Android's own "free up space" for app caches. */
    static boolean trimCaches(Context c) {
        if (send(c, "c 1")) return true;
        Ui.main.postDelayed(() -> send(c, "c 1"), 2500);
        return false;
    }

    static void start(Context c) {
        if (ready || starting) return;
        starting = true;
        Context app = c.getApplicationContext();
        Thread t = new Thread(() -> {
            try { run(app); } catch (Exception e) { android.util.Log.w("GlassAdb", "bridge ended: " + e); }
            synchronized (AdbBridge.class) { ready = false; canWrite = false; out = null; queue.clear(); }
            starting = false;
            waitingUser = false;
        }, "adb-bridge");
        t.setDaemon(true);
        t.start();
    }

    private static void run(Context c) throws Exception {
        KeyPair kp = keys(c);
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", 5555), 2000);
            s.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(s.getInputStream());
            synchronized (AdbBridge.class) { out = s.getOutputStream(); }
            write(CNXN, 0x01000000, 256 * 1024, "host::glasstv\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false;
            String cmd = "shell:CLASSPATH=" + c.getPackageCodePath() + " exec app_process / " + Injector.class.getName() + "\0";
            while (true) {
                byte[] h = new byte[24];
                in.readFully(h);
                ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
                int command = b.getInt(), arg0 = b.getInt(), arg1 = b.getInt(), len = b.getInt();
                byte[] data = new byte[len];
                in.readFully(data);
                if (command == AUTH && arg0 == 1) { // token: sign it; if the key is unknown, offer the public key
                    if (!signed) { write(AUTH, 2, 0, sign(kp.getPrivate(), data)); signed = true; }
                    else { write(AUTH, 3, 0, publicKey((RSAPublicKey) kp.getPublic())); waitingUser = true; s.setSoTimeout(0); }
                } else if (command == CNXN) {
                    waitingUser = false;
                    write(OPEN, LOCAL_ID, 0, cmd.getBytes(StandardCharsets.UTF_8));
                } else if (command == OKAY) {
                    synchronized (AdbBridge.class) { remoteId = arg0; canWrite = true; flush(); }
                } else if (command == WRTE) {
                    write(OKAY, LOCAL_ID, arg0, new byte[0]);
                    if (new String(data, StandardCharsets.UTF_8).contains("ready")) ready = true;
                } else if (command == CLSE) {
                    return; // Injector ended; the next key starts it again
                }
            }
        }
    }

    /** ADB allows one WRTE in flight per stream: send the next line only after the previous OKAY. */
    private static void flush() {
        if (!canWrite || queue.isEmpty() || out == null) return;
        StringBuilder sb = new StringBuilder();
        while (!queue.isEmpty()) sb.append(queue.poll()); // batch whatever piled up into one write
        canWrite = false;
        try { write(WRTE, LOCAL_ID, remoteId, sb.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { ready = false; android.util.Log.w("GlassAdb", "write failed: " + e); }
    }

    private static void write(int cmd, int a0, int a1, byte[] data) throws Exception {
        int sum = 0;
        for (byte x : data) sum += x & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        synchronized (AdbBridge.class) {
            if (out == null) throw new java.io.IOException("closed");
            out.write(b.array());
            out.flush();
        }
    }

    private static byte[] sign(PrivateKey k, byte[] token) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, k); // private-key "encryption" with type-1 padding = an RSA signature over SHA1 DigestInfo
        byte[] msg = new byte[SHA1_PREFIX.length + token.length];
        System.arraycopy(SHA1_PREFIX, 0, msg, 0, SHA1_PREFIX.length);
        System.arraycopy(token, 0, msg, SHA1_PREFIX.length, token.length);
        return c.doFinal(msg);
    }

    /** The public key in adbd's own format (mincrypt RSAPublicKey, little endian), base64, plus a name. */
    private static byte[] publicKey(RSAPublicKey pub) {
        BigInteger n = pub.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(2048).modPow(BigInteger.valueOf(2), n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n0inv.intValue());
        for (int i = 0; i < 64; i++) b.putInt(n.shiftRight(32 * i).intValue());
        for (int i = 0; i < 64; i++) b.putInt(rr.shiftRight(32 * i).intValue());
        b.putInt(pub.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " Glass TV remote\0").getBytes(StandardCharsets.UTF_8);
    }

    /** One 2048-bit key per install, kept in the app's private files. */
    private static KeyPair keys(Context c) throws Exception {
        File priv = new File(c.getFilesDir(), "adbkey"), pub = new File(c.getFilesDir(), "adbkey.pub");
        KeyFactory f = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            try {
                return new KeyPair(f.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pub.toPath()))),
                        f.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(priv.toPath()))));
            } catch (Exception ignored) { }
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        try (FileOutputStream o = new FileOutputStream(priv)) { o.write(kp.getPrivate().getEncoded()); }
        try (FileOutputStream o = new FileOutputStream(pub)) { o.write(kp.getPublic().getEncoded()); }
        return kp;
    }
}
