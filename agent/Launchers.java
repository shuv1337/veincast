package veincast;

import java.util.SortedSet;
import java.util.TreeSet;

/** Parses Android package manager output without assuming which device is attached. */
final class Launchers {
    static final String PHONE = "android.intent.category.LAUNCHER";
    static final String TV = "android.intent.category.LEANBACK_LAUNCHER";

    private Launchers() {}

    static boolean isTv(String leanback, String television) {
        return leanback.trim().equals("true") || television.trim().equals("true");
    }

    static String[] categories(boolean tv) {
        return tv ? new String[] {TV, PHONE} : new String[] {PHONE};
    }

    /** Reject arbitrary output, even if a diagnostic mentions a slash. */
    static String component(String line) {
        String c = line.trim();
        return c.matches("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+") ? c : "";
    }

    static String resolve(String pkg, String output) {
        for (String line : output.split("\n")) {
            String c = component(line);
            if (c.startsWith(pkg + "/")) {
                return c;
            }
        }
        return "";
    }

    static String packages(String... results) {
        SortedSet<String> names = new TreeSet<>();
        for (String result : results) {
            for (String line : result.split("\n")) {
                String c = component(line);
                if (!c.isEmpty()) {
                    names.add(c.substring(0, c.indexOf('/')));
                }
            }
        }
        return names.isEmpty() ? "" : String.join("\n", names) + "\n";
    }

    static boolean requiresRealDisplay(boolean tv, boolean explicitReal, String command) {
        return tv && !explicitReal && !command.equals("apps") && !command.equals("close");
    }
}
