package veincast;

import java.util.Arrays;

final class LaunchersTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("check " + checks);
        checks++;
    }

    public static void main(String[] args) {
        check(Launchers.isTv("true\n", "false"));
        check(Launchers.isTv("false", "true"));
        check(!Launchers.isTv("false", "false"));
        check(!Launchers.isTv("error: true", ""));
        check(Arrays.equals(Launchers.categories(true), new String[] {Launchers.TV, Launchers.PHONE}));
        check(Arrays.equals(Launchers.categories(false), new String[] {Launchers.PHONE}));
        check(Launchers.resolve("com.tv.app", "priority=0\ncom.tv.app/.Main\n").equals("com.tv.app/.Main"));
        check(Launchers.resolve("com.tv", "com.tv.app/.Main").isEmpty());
        check(Launchers.resolve("com.tv", "No activity found").isEmpty());
        check(Launchers.resolve("com.tv", "com.tv/.Main trailing").isEmpty());
        check(Launchers.packages("com.b/.Home\ncom.a/.Main\nnot a/component",
                "com.b/.Other\ncom.tv/.Tv").equals("com.a\ncom.b\ncom.tv\n"));
        check(Launchers.packages("No activity found").isEmpty());
        for (String command : new String[] {"open", "snapshot", "key", "tap", "type", "swipe", "scroll", "wait", "screenshot"}) {
            check(Launchers.requiresRealDisplay(true, false, command));
            check(!Launchers.requiresRealDisplay(true, true, command));
            check(!Launchers.requiresRealDisplay(false, false, command));
        }
        check(!Launchers.requiresRealDisplay(true, false, "apps"));
        check(!Launchers.requiresRealDisplay(true, false, "close"));
        System.out.println(checks + " launcher and TV guard checks passed");
    }
}
