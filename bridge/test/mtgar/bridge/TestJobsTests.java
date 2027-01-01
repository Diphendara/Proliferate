// mtg-ar bridge. Copyright (C) 2027 Proliferate contributors. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * testJobs: "java bridge/Launcher.java test --jobs N" runs the tests in several processes side by side. Checked on the
 * Launcher itself (compiled into a temporary folder): --jobs is read and taken out of the test names; light, medium and
 * max fit this computer; the tests are split into shares that take about as long each, every test in exactly one; a run
 * without a console, or with test names and no --jobs, never asks; the project's test times are there; every test that
 * must run alone (LiveTests.ALONE) is a real test.
 */
final class TestJobsTests {
    private TestJobsTests() {}

    static void jobs() throws Exception {
        Path out = Files.createTempDirectory("launcher");
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, err, err, "-d", out.toString(), "-proc:none", "-nowarn",
                LiveTests.bridge.resolve("Launcher.java").toString());
        check(rc == 0, "Launcher.java compiles: " + err);
        try (URLClassLoader cl = new URLClassLoader(new java.net.URL[] { out.toUri().toURL() }, null)) {
            Class<?> l = cl.loadClass("Launcher");
            var bridge = l.getDeclaredField("bridge");
            bridge.setAccessible(true);
            bridge.set(null, LiveTests.bridge);
            var root = l.getDeclaredField("root");
            root.setAccessible(true);
            root.set(null, LiveTests.bridge.getParent());

            Method take = method(l, "takeJobs", List.class);
            List<String> args = new ArrayList<>(List.of("deckImport", "--jobs", "4", "seatRules"));
            check("4".equals(take.invoke(null, args)) && args.equals(List.of("deckImport", "seatRules")), "--jobs 4 is read and left out of the names: " + args);
            args = new ArrayList<>(List.of("--jobs=max"));
            check("max".equals(take.invoke(null, args)) && args.isEmpty(), "--jobs=max");
            args = new ArrayList<>(List.of("-j", "light", "x"));
            check("light".equals(take.invoke(null, args)) && args.equals(List.of("x")), "-j light");
            check(take.invoke(null, new ArrayList<>(List.of("deckImport"))) == null, "no --jobs: null");

            Method parse = method(l, "parseJobs", String.class, int[].class);
            int[] c = { 1, 4, 8 };
            Map<String, Integer> want = new HashMap<>(Map.of("light", 1, "medium", 4, "max", 8, "MAXIMUM", 8, " 3 ", 3, "100", 64));
            for (var e : want.entrySet()) check(e.getValue().equals(parse.invoke(null, e.getKey(), c)), e.getKey() + " -> " + e.getValue());
            for (String bad : new String[] { "0", "-2", "many", "", null }) check(parse.invoke(null, bad, c) == null, "\"" + bad + "\" is not a number of processes");

            int[] mine = (int[]) method(l, "jobChoices").invoke(null);
            int threads = Runtime.getRuntime().availableProcessors();
            check(mine[0] == 1 && mine[1] >= 1 && mine[1] <= mine[2] && mine[2] <= Math.max(1, threads / 2),
                    "light 1, medium <= max <= half the threads (" + threads + "): " + java.util.Arrays.toString(mine));

            Method split = method(l, "splitTests", List.class, Map.class, int.class);
            Map<String, Double> d = Map.of("a", 100.0, "b", 60.0, "c", 50.0, "d", 40.0, "e", 10.0);
            @SuppressWarnings("unchecked")
            List<List<String>> shares = (List<List<String>>) split.invoke(null, List.of("e", "d", "c", "b", "a", "new"), d, 2);
            List<String> every = new ArrayList<>();
            shares.forEach(every::addAll);
            check(shares.size() == 2 && every.size() == 6 && new HashSet<>(every).size() == 6, "every test in exactly one share: " + shares);
            double[] load = new double[2];
            for (int i = 0; i < 2; i++) for (String n : shares.get(i)) load[i] += d.getOrDefault(n, 50.0);   // "new" counts as typical (the median)
            check(Math.abs(load[0] - load[1]) <= 40, "the shares take about as long: " + load[0] + " s and " + load[1] + " s " + shares);
            check(shares.get(0).get(0).equals("a"), "the longest test goes first, so nothing long is left for the end: " + shares);

            Method choose = method(l, "chooseJobs", String.class, boolean.class);
            check((int) choose.invoke(null, "junk", true) == 1, "an unreadable --jobs: one process");
            check((int) choose.invoke(null, "3", false) == 3, "--jobs with test names");
            if (System.getenv("PROLIFERATE_TEST_JOBS") == null)
                check((int) choose.invoke(null, null, false) == 1, "test names without --jobs: one process, no question");
            if (System.getenv("PROLIFERATE_TEST_JOBS") == null && System.console() == null && !Files.exists(LiveTests.bridge.resolve("out/test-settings.properties")))
                check((int) choose.invoke(null, null, true) == 1, "a full run without a console (CI, a script) never asks: one process");

            @SuppressWarnings("unchecked")
            Map<String, Double> known = (Map<String, Double>) method(l, "readDurations").invoke(null);
            check(known.size() > 1000 && known.containsKey("commanderRandomGames"), "the project's test times are read: " + known.size());
            double est1 = (double) method(l, "estimateSeconds", Map.class, int.class, java.util.Properties.class).invoke(null, known, 1, new java.util.Properties());
            double est8 = (double) method(l, "estimateSeconds", Map.class, int.class, java.util.Properties.class).invoke(null, known, 8, new java.util.Properties());
            check(est8 < est1 / 3, "8 side by side is estimated well under a third of one after another: " + est8 + " s vs " + est1 + " s");

            // two runs at the same time: each its own folder, and the second never empties the first one's (in a temporary bridge folder)
            Path fake = Files.createTempDirectory("runs");
            bridge.set(null, fake);
            try {
                Class<?> rf = cl.loadClass("Launcher$RunFolder");
                Method takeFolder = method(rf, "take");
                var dirField = rf.getDeclaredField("dir");
                dirField.setAccessible(true);
                Path one = (Path) dirField.get(takeFolder.invoke(null));
                Files.writeString(one.resolve("in-use.txt"), "a test of the first run");
                Path two = (Path) dirField.get(takeFolder.invoke(null));
                check(!one.equals(two) && two.getFileName().toString().endsWith("-2"), "the second run gets a folder of its own: " + one + " / " + two);
                check(Files.exists(one.resolve("in-use.txt")), "and leaves the first run's files alone");
            } finally {
                bridge.set(null, LiveTests.bridge);
            }
        }

        // every test that must run alone is one LiveTests really runs
        StringBuilder sources = new StringBuilder();
        try (Stream<Path> s = Files.list(LiveTests.bridge.resolve("test/mtgar/bridge"))) {
            for (Path p : s.filter(p -> p.toString().endsWith(".java")).toList()) sources.append(Files.readString(p));
        }
        Set<String> missing = new HashSet<>();
        for (String n : LiveTests.ALONE) if (!sources.toString().matches("(?s).*(run|put)\\(\"" + n + "\".*")) missing.add(n);
        check(missing.isEmpty(), "every ALONE name is a test: not found " + missing);
    }

    /**
     * testJobsHang: a test process that hangs is stopped, and the run goes on (2027-01-01: a deadlock inside undoSeen held a
     * run side by side for an hour). A stand-in process writes one result, starts a second test and never ends it: the watch
     * stops it, keeps its thread dump and counts that test as failed. How long a process may be silent: 10 minutes, or three
     * times its slowest test. medium with too little memory for more than one process says so.
     */
    static void hang() throws Exception {
        Path out = Files.createTempDirectory("launcher");
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, err, err, "-d", out.toString(), "-proc:none", "-nowarn",
                LiveTests.bridge.resolve("Launcher.java").toString());
        check(rc == 0, "Launcher.java compiles: " + err);
        try (URLClassLoader cl = new URLClassLoader(new java.net.URL[] { out.toUri().toURL() }, null)) {
            Class<?> l = cl.loadClass("Launcher");
            var root = l.getDeclaredField("root");
            root.setAccessible(true);
            Path dir = Files.createTempDirectory("hung-process");
            root.set(null, dir.getParent());

            if (System.getenv("PROLIFERATE_TEST_STALL_MINUTES") == null) {
                Method stall = method(l, "stallMs", List.class, Map.class);
                check((long) stall.invoke(null, List.of("a", "b"), Map.of("a", 20.0, "b", 150.0)) == 600_000L, "quick tests: 10 minutes without a result");
                check((long) stall.invoke(null, List.of("a", "slow"), Map.of("a", 20.0, "slow", 400.0)) == 1_200_000L, "a slow test: three times its time");
            }

            // the stand-in: a result, then a test that never ends
            Path src = dir.resolve("Hangs.java");
            Files.writeString(src, "public class Hangs { public static void main(String[] a) throws Exception {"
                    + " System.out.println(\"PASS first (0.1 s)\"); System.out.println(\"START second\"); System.out.flush(); Thread.sleep(600_000); } }");
            Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), src.toString()).redirectErrorStream(true).start();
            try {
                Class<?> results = cl.loadClass("Launcher$TestResults");
                var rCons = results.getDeclaredConstructor(List.class, Map.class);
                rCons.setAccessible(true);
                Object r = rCons.newInstance(List.of("first", "second"), Map.of());
                Class<?> tp = cl.loadClass("Launcher$TestProcess");
                Method saw = method(tp, "saw", String.class), line = method(results, "line", String.class, String.class, Set.class);
                Object[] self = new Object[1];
                Thread reader = new Thread(() -> {
                    try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                        for (String s; (s = in.readLine()) != null; ) { saw.invoke(self[0], s); line.invoke(r, "p1", s, Set.of("first", "second")); }
                    } catch (Exception e) {
                        // the process was stopped
                    }
                });
                var tCons = tp.getDeclaredConstructor(String.class, Process.class, Thread.class);
                tCons.setAccessible(true);
                self[0] = tCons.newInstance("p1", p, reader);
                reader.setDaemon(true);
                reader.start();
                method(tp, "watch", Path.class, results, long.class).invoke(self[0], dir, r, 3000L);
                check(p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "the silent process is stopped");
                var status = results.getDeclaredField("status");
                status.setAccessible(true);
                var why = results.getDeclaredField("why");
                why.setAccessible(true);
                @SuppressWarnings("unchecked") Map<String, String> st = (Map<String, String>) status.get(r);
                @SuppressWarnings("unchecked") Map<String, String> wh = (Map<String, String>) why.get(r);
                check("PASS".equals(st.get("first")), "the test before it passed: " + st);
                check("FAIL".equals(st.get("second")) && wh.get("second").contains("no result"), "the test it hung in failed: " + st + " " + wh);
                Path dump = dir.resolve("stuck-threads.txt");
                if (Files.isRegularFile(Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase().contains("win") ? "jstack.exe" : "jstack")))
                    check(Files.isRegularFile(dump) && Files.readString(dump).contains("\"main\""), "its threads were kept: " + dump);
            } finally {
                p.destroyForcibly();
            }

            // medium that the memory made one process
            if (Runtime.getRuntime().availableProcessors() >= 6) {   // medium is 2 or more by the processor
                java.io.PrintStream was = System.out;
                java.io.ByteArrayOutputStream said = new java.io.ByteArrayOutputStream();
                System.setOut(new java.io.PrintStream(said, true));
                try {
                    method(l, "fewerForMemory", String.class, int.class).invoke(null, "medium", 1);
                    method(l, "fewerForMemory", String.class, int.class).invoke(null, "3", 1);
                } finally {
                    System.setOut(was);
                }
                String s = said.toString();
                check(s.contains("--jobs medium means 1 process now") && s.contains("GB of memory is free") && !s.contains("--jobs 3 means"),
                        "medium made one process by the memory says so, a number does not: " + s);
            }
        }
    }

    private static Method method(Class<?> c, String name, Class<?>... types) throws NoSuchMethodException {
        Method m = c.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }
}
