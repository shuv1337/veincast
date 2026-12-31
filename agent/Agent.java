package veincast;

import android.net.Credentials;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Looper;
import android.os.Process;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Runs on the device as the adb user and serves `veincast agent`, one request per connection. */
public final class Agent {
    private static final String SOCKET = "veincast-agent";
    private static final int IDLE_MS = 10 * 60 * 1000;
    private static final int MOST_ARGS = 32;
    private static final int MOST_BYTES = 1 << 20;

    private static final int DONE = 0;
    private static final int FAILED = 1;
    private static final int OTHER_VERSION = 2;

    static final class Trouble extends Exception {
        Trouble(String what) {
            super(what);
        }
    }

    private static volatile long lastUse = System.currentTimeMillis();
    private static volatile boolean busy;

    private final Host host;
    private final Commands phone;
    private final boolean tv;
    private Background background;
    private Commands behind;

    private Agent(Host host) throws IOException {
        this.host = host;
        tv = Launchers.isTv(
                Screen.call("pm", "has-feature", "android.software.leanback"),
                Screen.call("pm", "has-feature", "android.hardware.type.television"));
        phone = new Commands(new Screen(host, null), tv);
    }

    private byte[] run(String[] args) throws Exception {
        String command = args[2];
        boolean explicitReal = args[1].equals("1");
        if (Launchers.requiresRealDisplay(tv, explicitReal, command)) {
            throw new Trouble("Android TV requires --phone for its real display: virtual displays are unsupported");
        }
        if (explicitReal || command.equals("apps")) {
            return phone.run(args);
        }
        if (command.equals("close")) {
            if (background != null) {
                background.close();
            }
            background = null;
            behind = null;
            return new byte[0];
        }
        if (background == null) {
            if (!command.equals("open")) {
                throw new Trouble("nothing is open in the background: begin with open, or use --phone for the phone's own screen");
            }
            background = new Background(host);
            behind = new Commands(new Screen(host, background), false);
        }
        return behind.run(args);
    }

    public static void main(String[] args) throws Exception {
        String version = args[0];
        Looper.prepareMainLooper();
        Host host;
        LocalServerSocket server;
        try {
            host = new Host();
            server = new LocalServerSocket(SOCKET);
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
            return;
        }
        Thread idle = new Thread(Agent::leaveWhenIdle);
        idle.setDaemon(true);
        idle.start();
        Agent agent = new Agent(host);
        Thread main = new Thread(() -> serve(server, version, agent));
        main.start();
        Looper.loop();
    }

    private static void leaveWhenIdle() {
        while (busy || System.currentTimeMillis() - lastUse < IDLE_MS) {
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException e) {
                break;
            }
        }
        System.exit(0);
    }

    private static void serve(LocalServerSocket server, String version, Agent agent) {
        while (true) {
            try (LocalSocket peer = server.accept()) {
                // Any app can reach an abstract socket, but only adb may control the device.
                Credentials who = peer.getPeerCredentials();
                if (who.getUid() != Process.myUid() && who.getUid() != 0) {
                    continue;
                }
                peer.setSoTimeout(5000);
                busy = true;
                answer(peer, version, agent);
            } catch (IOException e) {
                // The client left.
            } finally {
                busy = false;
                lastUse = System.currentTimeMillis();
            }
        }
    }

    private static void answer(LocalSocket peer, String version, Agent agent) throws IOException {
        DataInputStream in = new DataInputStream(peer.getInputStream());
        DataOutputStream out = new DataOutputStream(peer.getOutputStream());
        String[] args = new String[count(in.readInt(), MOST_ARGS)];
        for (int i = 0; i < args.length; i++) {
            byte[] b = new byte[count(in.readInt(), MOST_BYTES)];
            in.readFully(b);
            args[i] = new String(b, StandardCharsets.UTF_8);
        }
        if (args.length < 3 || !args[0].equals(version)) {
            reply(out, OTHER_VERSION, new byte[0]);
            System.exit(0);
        }
        try {
            reply(out, DONE, agent.run(args));
        } catch (Trouble e) {
            reply(out, FAILED, e.getMessage().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            reply(out, FAILED, ("the agent failed: " + e).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static int count(int n, int most) throws IOException {
        if (n < 0 || n > most) {
            throw new IOException("bad length");
        }
        return n;
    }

    private static void reply(DataOutputStream out, int status, byte[] data) throws IOException {
        out.writeByte(status);
        out.writeInt(data.length);
        out.write(data);
        out.flush();
    }
}
