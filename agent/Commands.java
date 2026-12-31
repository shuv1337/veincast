package veincast;

import android.graphics.Point;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.charset.StandardCharsets;

/** What `veincast agent` sends, after the version and the screen: the name of a command and its fixed list of values. */
final class Commands {
    private static final long QUIET_MS = 120;
    private static final long MOST_MS = 1000;
    private static final long STEADY_MS = 2000;
    private static final long REACTION_MS = 300;
    private static final long OPENING_MS = 1500;
    private static final long FIELD_MS = 2000;

    private final Screen screen;
    private final Snapshot snapshot;
    private final boolean tv;
    private long acted = -STEADY_MS;

    Commands(Screen screen, boolean tv) {
        this.screen = screen;
        this.tv = tv;
        this.snapshot = new Snapshot(screen);
    }

    byte[] run(String[] a) throws Exception {
        switch (a[2]) {
            case "snapshot":
                return text(look(yes(a[3]), yes(a[4])));
            case "screenshot":
                settle();
                return screen.screenshot(yes(a[3]));
            case "tap":
                tap(a[3], a[4], a[5], Long.parseLong(a[6]), Integer.parseInt(a[7]));
                break;
            case "type":
                type(a[3], a[4], yes(a[5]), yes(a[6]));
                break;
            case "key":
                screen.key(code(a[3]), tv);
                break;
            case "scroll":
                scroll(a[3], a[4]);
                break;
            case "swipe":
                float s = screen.scale();
                screen.swipe(Float.parseFloat(a[3]) / s, Float.parseFloat(a[4]) / s,
                        Float.parseFloat(a[5]) / s, Float.parseFloat(a[6]) / s, Long.parseLong(a[7]), false);
                break;
            case "open":
                open(a[3]);
                break;
            case "apps":
                return text(apps());
            case "wait":
                await(a[3], yes(a[4]), Long.parseLong(a[5]));
                return new byte[0];
            default:
                throw new Agent.Trouble("unknown command " + a[2]);
        }
        acted = SystemClock.uptimeMillis();
        if (!yes(a[a.length - 1])) {
            return new byte[0];
        }
        return text(look(false, false));
    }

    private String look(boolean all, boolean places) throws ReflectiveOperationException {
        settle();
        String seen = snapshot.take(all, places);
        // Lists fill row by row, with pauses that look like the end.
        long end = acted + STEADY_MS;
        while (SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(QUIET_MS);
            String next = snapshot.take(all, places);
            boolean same = next.equals(seen);
            seen = next;
            if (same && !snapshot.isUnfinished()) {
                break;
            }
        }
        return seen;
    }

    /** What an action opens takes a moment to report its first change. */
    private void settle() {
        SystemClock.sleep(Math.max(0, acted + REACTION_MS - SystemClock.uptimeMillis()));
        screen.settle(QUIET_MS, MOST_MS);
    }

    private static boolean yes(String s) {
        return s.equals("1");
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private void tap(String ref, String x, String y, long hold, int count) throws Exception {
        if (ref.isEmpty()) {
            float s = screen.scale();
            screen.tap(Float.parseFloat(x) / s, Float.parseFloat(y) / s, hold, count);
            return;
        }
        Rect r = place(snapshot.find(ref));
        screen.tap(r.exactCenterX(), r.exactCenterY(), hold, count);
    }

    private Rect place(AccessibilityNodeInfo n) throws Exception {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        Point size = screen.size();
        if (!r.intersect(0, 0, size.x, size.y)) {
            throw new Agent.Trouble("it is outside the screen: scroll, then take a new snapshot");
        }
        return r;
    }

    private void type(String ref, String text, boolean append, boolean enter) throws Exception {
        AccessibilityNodeInfo field;
        if (ref.isEmpty()) {
            field = screen.focus();
        } else {
            field = snapshot.find(ref);
            if (!field.isFocused()) {
                Rect r = place(field);
                screen.tap(r.exactCenterX(), r.exactCenterY(), 40, 1);
                // A search bar often opens the real field somewhere else.
                long end = SystemClock.uptimeMillis() + FIELD_MS;
                do {
                    SystemClock.sleep(50);
                    field = screen.focus();
                } while ((field == null || !field.isEditable()) && SystemClock.uptimeMillis() < end);
            }
        }
        if (field == null || !field.isEditable()) {
            screen.typeAsKeys(text);
        } else {
            String whole = text;
            if (append && field.getText() != null && !field.isShowingHintText()) {
                if (field.isPassword()) {
                    throw new Agent.Trouble("cannot append to a password: type all of it");
                }
                whole = field.getText() + text;
            }
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, whole);
            if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) {
                throw new Agent.Trouble("the field refused the text");
            }
        }
        if (enter) {
            if (field == null || !field.performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) {
                screen.key(KeyEvent.KEYCODE_ENTER);
            }
        }
    }

    private static int code(String name) throws Agent.Trouble {
        String n = name.toUpperCase().replace('-', '_');
        if (n.equals("RECENTS")) {
            return KeyEvent.KEYCODE_APP_SWITCH;
        }
        int code = KeyEvent.keyCodeFromString(n);
        if (code == KeyEvent.KEYCODE_UNKNOWN) {
            throw new Agent.Trouble("unknown key " + name + ": use a name of Android's KeyEvent, such as back or enter");
        }
        return code;
    }

    private void scroll(String direction, String ref) throws Exception {
        Point size = screen.size();
        Rect r = ref.isEmpty() ? new Rect(0, 0, size.x, size.y) : place(snapshot.find(ref));
        // Away from the edges, where the system has its own gestures.
        float x = r.exactCenterX();
        float y = r.exactCenterY();
        float w = r.width() * 0.3f;
        float h = r.height() * 0.3f;
        switch (direction) {
            case "down":
                screen.swipe(x, y + h, x, y - h, 250, true);
                break;
            case "up":
                screen.swipe(x, y - h, x, y + h, 250, true);
                break;
            case "right":
                screen.swipe(x + w, y, x - w, y, 250, true);
                break;
            case "left":
                screen.swipe(x - w, y, x + w, y, 250, true);
                break;
            default:
                throw new Agent.Trouble("scroll goes up, down, left or right");
        }
    }

    private void open(String what) throws Exception {
        String said;
        if (what.contains(":")) {
            said = Screen.call("am", "start", "-W", "--display", "" + screen.id, "-a", "android.intent.action.VIEW", "-d", what);
        } else {
            String activity = "";
            for (String category : Launchers.categories(tv)) {
                activity = Launchers.resolve(what, Screen.call("cmd", "package", "resolve-activity", "--brief",
                        "-a", "android.intent.action.MAIN", "-c", category, what));
                if (!activity.isEmpty()) {
                    break;
                }
            }
            if (activity.isEmpty()) {
                throw new Agent.Trouble("no app " + what + ": see veincast agent apps");
            }
            said = Screen.call("am", "start", "-W", "--display", "" + screen.id, "-n", activity);
        }
        if (said.contains("Error")) {
            throw new Agent.Trouble(said.replace('\n', ' '));
        }
        long end = SystemClock.uptimeMillis() + OPENING_MS;
        while (!what.contains(":") && !snapshot.isInFront(what)) {
            // It may open with a screen of another app, such as a login.
            if (SystemClock.uptimeMillis() > end) {
                break;
            }
            SystemClock.sleep(50);
        }
    }

    private String apps() throws Exception {
        String[] categories = Launchers.categories(tv);
        String[] results = new String[categories.length];
        for (int i = 0; i < categories.length; i++) {
            results[i] = Screen.call("cmd", "package", "query-activities", "--brief",
                    "-a", "android.intent.action.MAIN", "-c", categories[i]);
        }
        return Launchers.packages(results);
    }

    /** Without a text, until the screen is quiet. */
    private void await(String text, boolean gone, long timeout) throws Exception {
        if (text.isEmpty()) {
            if (!screen.settle(500, timeout)) {
                throw new Agent.Trouble("the screen still changes after " + timeout + " ms");
            }
            return;
        }
        long end = SystemClock.uptimeMillis() + timeout;
        while (snapshot.shows(text) == gone) {
            if (SystemClock.uptimeMillis() > end) {
                throw new Agent.Trouble("\"" + text + "\" is " + (gone ? "still" : "not") + " there after " + timeout + " ms");
            }
            SystemClock.sleep(100);
        }
    }
}
