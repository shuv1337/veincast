package veincast;

import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** One display and its input. Points are in the pixels of a screenshot, see `scale`. */
final class Screen {
    private static final int LONGEST_SIDE = 1560;
    private static final int STEP_MS = 8;

    final Host host;
    final int id;
    /** None for the phone's own screen. */
    private final Background background;

    Screen(Host host, Background background) {
        this.host = host;
        this.background = background;
        id = background == null ? 0 : background.id;
    }

    private Display display() throws ReflectiveOperationException {
        return host.display(id);
    }

    boolean isPhone() {
        return background == null;
    }

    List<AccessibilityWindowInfo> windows() {
        return host.windows(id);
    }

    boolean settle(long quiet, long most) {
        return host.settle(id, quiet, most);
    }

    /** What has the focus for text on this display. */
    AccessibilityNodeInfo focus() {
        for (AccessibilityWindowInfo w : windows()) {
            AccessibilityNodeInfo root = w.isFocused() || !isPhone() ? w.getRoot() : null;
            AccessibilityNodeInfo found = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (found != null) {
                return found;
            }
        }
        return isPhone() ? host.ui.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) : null;
    }

    Point size() throws ReflectiveOperationException {
        Point p = new Point();
        display().getRealSize(p);
        return p;
    }

    boolean isOn() throws ReflectiveOperationException {
        return display().getState() == Display.STATE_ON;
    }

    /** What to multiply a place on the screen with, so that a vision model gets a screenshot unscaled. */
    float scale() throws ReflectiveOperationException {
        Point p = size();
        return Math.min(1f, (float) LONGEST_SIDE / Math.max(p.x, p.y));
    }

    byte[] screenshot(boolean full) throws ReflectiveOperationException, Agent.Trouble {
        Bitmap shot = isPhone() ? host.ui.takeScreenshot() : background.picture();
        if (shot == null) {
            throw new Agent.Trouble("the device refused the screenshot");
        }
        Bitmap plain = shot.copy(Bitmap.Config.ARGB_8888, false);
        float scale = full ? 1f : scale();
        if (scale < 1f) {
            plain = Bitmap.createScaledBitmap(
                    plain, Math.round(plain.getWidth() * scale), Math.round(plain.getHeight() * scale), true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 19);
        plain.compress(Bitmap.CompressFormat.JPEG, 90, out);
        return out.toByteArray();
    }

    void tap(float x, float y, long hold, int count) throws Agent.Trouble {
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                SystemClock.sleep(80);
            }
            long start = SystemClock.uptimeMillis();
            touch(start, MotionEvent.ACTION_DOWN, x, y);
            SystemClock.sleep(hold);
            touch(start, MotionEvent.ACTION_UP, x, y);
        }
    }

    /** With `rest`, the finger stops before it lifts, so that nothing is flung. */
    void swipe(float x1, float y1, float x2, float y2, long ms, boolean rest) throws Agent.Trouble {
        long start = SystemClock.uptimeMillis();
        touch(start, MotionEvent.ACTION_DOWN, x1, y1);
        long steps = Math.max(1, ms / STEP_MS);
        for (long i = 1; i <= steps; i++) {
            SystemClock.sleep(Math.max(0, start + i * STEP_MS - SystemClock.uptimeMillis()));
            float part = (float) i / steps;
            touch(start, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * part, y1 + (y2 - y1) * part);
        }
        if (rest) {
            SystemClock.sleep(120);
            touch(start, MotionEvent.ACTION_MOVE, x2, y2);
        }
        touch(start, MotionEvent.ACTION_UP, x2, y2);
    }

    private void touch(long start, int action, float x, float y) throws Agent.Trouble {
        MotionEvent e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        send(e);
        e.recycle();
    }

    void key(int code) throws Agent.Trouble {
        key(code, false);
    }

    void key(int code, boolean tv) throws Agent.Trouble {
        int source = tv && code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER
                ? InputDevice.SOURCE_DPAD : InputDevice.SOURCE_KEYBOARD;
        long start = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            send(new KeyEvent(start, SystemClock.uptimeMillis(), action, code, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source));
        }
    }

    void typeAsKeys(String text) throws Agent.Trouble {
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
        if (events == null) {
            throw new Agent.Trouble("no text field has the focus, and keys cannot write this text: tap a field first");
        }
        for (KeyEvent e : events) {
            send(KeyEvent.changeTimeRepeat(e, SystemClock.uptimeMillis(), 0));
        }
    }

    private void send(InputEvent e) throws Agent.Trouble {
        if (!isPhone()) {
            try {
                InputEvent.class.getMethod("setDisplayId", int.class).invoke(e, id);
            } catch (ReflectiveOperationException x) {
                throw new Agent.Trouble("this device takes no input for a background screen: use --phone");
            }
        }
        if (!host.ui.injectInputEvent(e, true)) {
            throw new Agent.Trouble("the device refused the input: is the screen on?");
        }
    }

    /** Runs a program of the device without a shell, so nothing in `command` needs quotes. */
    static String call(String... command) throws IOException {
        java.lang.Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        p.getOutputStream().close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = p.getInputStream().read(b)) > 0; ) {
            out.write(b, 0, n);
        }
        return out.toString("UTF-8").trim();
    }
}
