// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * One launcher that works the same on Windows, Mac and Linux. It needs only a JDK (17+) and Git.
 * Run it from the mtg-ar folder (the one that contains bridge/ and engine/):
 *
 *   java bridge/Launcher.java check     what's installed, what's missing
 *   java bridge/Launcher.java setup     one time: download Maven, get Forge (pinned commit), build it
 *   java bridge/Launcher.java test      compile the bridge and run all the Java tests
 *   java bridge/Launcher.java live  [flags]   play: e.g.  live --seat1 ws --port 7777
 *   java bridge/Launcher.java client [flags]  test client: e.g. client --url ws://localhost:7777/ --interactive true
 *   java bridge/Launcher.java decks           list the Commander precons Forge ships (use them with --deck1 "Mutant Menace")
 *   java bridge/Launcher.java check-decks     check every precon: all cards known to Forge, legal Commander deck
 *   java bridge/Launcher.java tester          deck tester web page (http://localhost:7778/tester), see tester.bat
 *   java bridge/Launcher.java app             the desktop app (http://127.0.0.1:7778/app/ in an app window), see app.bat
 *   java bridge/Launcher.java test-deck --deck elves.txt --games 20 [--opponents 3 --opp1 random:UG ...]
 *                                            the deck tester without the page (results in results/)
 *   java bridge/Launcher.java check-my-decks  check the deck lists in my-decks/ (unknown cards, legality)
 *   java bridge/Launcher.java card-list       only the list of our own card files (setup writes it too), for the card updates
 *   java bridge/Launcher.java update-cards [--check-only | --rollback | --status]
 *                                            card scripts new/changed in Forge's GitHub (Card-Forge/forge master):
 *                                            download, check against this engine, install (backup + undo)
 *
 * (Java 17 can run a single .java file directly, so there is nothing to compile for this file.)
 */
public class Launcher {
    // The exact Forge version this bridge was built and tested against.
    static final String FORGE_URL = "https://github.com/Card-Forge/forge.git";
    static final String FORGE_COMMIT = "59f88f8f8e79f15e79fb993e5833ef74e2a562d0";
    static final String MAVEN_VERSION = "3.9.9";
    static final String MAVEN_URL = "https://archive.apache.org/dist/maven/maven-3/" + MAVEN_VERSION
            + "/binaries/apache-maven-" + MAVEN_VERSION + "-bin.zip";
    static final boolean WINDOWS = System.getProperty("os.name").toLowerCase().contains("win");

    static Path root, bridge, forge, tools;

    public static void main(String[] args) throws Exception {
        findRoot();
        String command = args.length == 0 ? "help" : args[0];
        List<String> rest = new ArrayList<>(List.of(args).subList(Math.min(1, args.length), args.length));
        int code = switch (command) {
            case "check" -> check();
            case "setup" -> setup();
            case "patches-fingerprint" -> { System.out.println(patchesFingerprint(root)); yield 0; }   // 0.3.3: tools/package-app.ps1
            case "packed-check" -> packedCheck(cardPatches(), forge.resolve("forge-run/res"));   // 0.3.3: both packaging scripts
            case "pack-cards" -> packCards() == null ? 1 : 0;   // 0.3.3: only the packing (setup and the first start do it too)
            case "card-list" -> writeCardList() ? 0 : 1;   // 0.3.3: only the list of our own card files (setup and packing write it too)
            case "build" -> buildBridge() ? 0 : 1;
            case "test" -> test(rest);
            case "live" -> live(rest);
            case "client" -> client(rest);
            case "decks" -> forgeTool("mtgar.bridge.LiveGame", List.of("--list-decks"));
            case "check-decks" -> forgeTool("mtgar.bridge.DeckCheck", rest.isEmpty() ? List.of("--all") : rest);
            case "tester" -> forgeTool("mtgar.bridge.TesterServer", withFolders(rest,
                    "--page", root.resolve("bridge/web/tester.html").toString()));
            case "app" -> app(rest);
            case "test-deck" -> forgeTool("mtgar.bridge.DeckTester", withFolders(rest));
            case "check-my-decks" -> forgeTool("mtgar.bridge.DeckImport",
                    rest.isEmpty() ? List.of(root.resolve("my-decks").toString()) : absolute(rest));
            case "update-cards" -> updateCards(rest);
            default -> {
                System.out.println("Usage: java bridge/Launcher.java check | setup | build | test [--jobs N|light|medium|max] [names] | live [flags] | client [flags]"
                        + " | decks | check-decks [deck names] | tester | app | test-deck [flags] | check-my-decks [files]"
                        + " | update-cards [--check-only | --rollback | --status]");
                yield command.equals("help") ? 0 : 2;
            }
        };
        System.exit(code);
    }

    /** The mtg-ar folder is the current folder (or its parent, if you are inside bridge/). */
    static void findRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.exists(cwd.resolve("bridge/Launcher.java"))) root = cwd;
        else if (Files.exists(cwd.resolve("Launcher.java")) && Files.isDirectory(cwd.resolve("src"))) root = cwd.getParent();
        else {
            System.out.println("Please run this from the mtg-ar folder (the one with bridge\\ and engine\\ inside).");
            System.exit(2);
        }
        bridge = root.resolve("bridge");
        forge = root.resolve("engine/forge");
        tools = root.resolve("tools");
    }

    // ------------------------------------------------------------------ check

    static int check() throws Exception {
        boolean ok = true;
        String version = System.getProperty("java.version");
        boolean javaOk = Runtime.version().feature() >= 17 && ToolProvider.getSystemJavaCompiler() != null;
        System.out.println((javaOk ? "OK      " : "PROBLEM ") + "Java " + version + " at " + System.getProperty("java.home")
                + (javaOk ? "" : "  -> install Temurin JDK 17 (a JDK, not just a JRE)"));
        ok &= javaOk;
        boolean gitOk = run(List.of("git", "--version"), root, true) == 0;
        System.out.println((gitOk ? "OK      " : "PROBLEM ") + "Git" + (gitOk ? "" : "  -> install Git for Windows"));
        ok &= gitOk;
        System.out.println((Files.exists(mavenCommand()) ? "OK      " : "later   ") + "Maven " + MAVEN_VERSION
                + (Files.exists(mavenCommand()) ? " in tools" : " (setup downloads it)"));
        String commit = Files.exists(forge.resolve(".git")) ? capture(List.of("git", "rev-parse", "HEAD"), forge) : null;
        // R15 coordinator: a Forge folder copied without its .git (source present, no history) is fine as it is
        boolean copied = commit == null && Files.exists(forge.resolve("pom.xml"));
        System.out.println((FORGE_COMMIT.equals(commit) || copied ? "OK      " : "later   ") + "Forge source "
                + (copied ? "present (a copy without git history)"
                : commit == null ? "not downloaded yet (setup does it)" : "at " + commit
                + (FORGE_COMMIT.equals(commit) ? "" : "  (expected " + FORGE_COMMIT + ")")));
        Path jar = forgeJar();
        System.out.println((jar != null ? "OK      " : "later   ") + "Forge built" + (jar != null ? ": " + root.relativize(jar) : " (setup builds it)"));
        return ok ? 0 : 1;
    }

    // ------------------------------------------------------------------ setup

    static int setup() throws Exception {
        if (check() != 0) {
            System.out.println("\nFix the PROBLEM lines above first, then run setup again.");
            return 1;
        }
        // 1. Maven (the build tool Forge uses), downloaded into tools/
        if (!Files.exists(mavenCommand())) {
            System.out.println("\n== Downloading Maven " + MAVEN_VERSION + " ...");
            Files.createDirectories(tools);
            Path zip = tools.resolve("maven.zip");
            HttpResponse<Path> r = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
                    .send(HttpRequest.newBuilder(URI.create(MAVEN_URL)).build(), HttpResponse.BodyHandlers.ofFile(zip));
            if (r.statusCode() != 200) throw new IOException("Maven download failed: HTTP " + r.statusCode());
            unzip(zip, tools);
            Files.delete(zip);
            mavenCommand().toFile().setExecutable(true);
        }
        // 2. Forge source code at the pinned commit (only that commit, so the download stays small)
        // R15 coordinator: only download when there is no Forge source at all. A folder copied without .git (pom.xml
        // present) used to trigger a download whose checkout then failed over the existing files.
        if (!Files.exists(forge.resolve(".git")) && !Files.exists(forge.resolve("pom.xml"))) {
            System.out.println("\n== Downloading Forge (commit " + FORGE_COMMIT.substring(0, 8) + ", a few hundred MB) ...");
            Files.createDirectories(forge);
            if (git("init", "-q") != 0 || git("remote", "add", "origin", FORGE_URL) != 0
                    || git("fetch", "--depth", "1", "origin", FORGE_COMMIT) != 0
                    || git("-c", "advice.detachedHead=false", "checkout", "-q", "FETCH_HEAD") != 0) {
                System.out.println("Downloading Forge failed (see the message above). Delete engine\\forge and try again.");
                return 1;
            }
        } else if (Files.exists(forge.resolve(".git"))) {
            String commit = capture(List.of("git", "rev-parse", "HEAD"), forge);
            if (!FORGE_COMMIT.equals(commit)) System.out.println("WARNING: engine/forge is at " + commit + ", not the tested " + FORGE_COMMIT);
        }
        // R15 release (D17): Proliferate's changes to Forge (engine/patches: AI fixes, card scripts), copied over the
        // checkout exactly as the release workflow does. Files already up to date are left alone; when something changed,
        // Forge is rebuilt and the cards are packed again.
        int[] patched = applyEnginePatches();
        if (patched == null) return 1;
        if (patched[1] > 0 || !wrongRecords(cardPatches(), forge.resolve("forge-run/res")).isEmpty()) {
            Files.deleteIfExists(forge.resolve("forge-run/PACKED_FROM.txt"));   // a card script changed, or cardsync.json is about other cards: pack again
        }
        // 3. Build Forge (first time takes several minutes: Maven downloads Forge's libraries)
        // 0.3.3 (hunt: the packages would ship a Forge jar from before the engine patches): the jar's fingerprint of the patch
        // sources (written at each build, checked by tools/package-app.ps1) must match today's; otherwise build again
        String fingerprint = patchesFingerprint(root);
        Path stored = forge.resolve("forge-gui-desktop/target/proliferate-patches.sha256");
        // second line: the jar's own SHA-256 (an older jar put back beside this file passed)
        List<String> built = Files.isRegularFile(stored) ? Files.readAllLines(stored) : List.of();
        boolean stale = built.size() < 2 || !fingerprint.equals(built.get(0).trim()) || forgeJar() == null || !sha256(forgeJar()).equals(built.get(1).trim());
        if (forgeJar() == null || patched[0] > 0 || stale) {
            System.out.println("\n== Building Forge (first time: 3-15 minutes) ...");
            List<String> mvn = new ArrayList<>();
            if (WINDOWS) mvn.addAll(List.of("cmd", "/c"));
            mvn.addAll(List.of(mavenCommand().toString(), "-B", "-q", "-pl", "forge-gui-desktop", "-am", "-DskipTests", "package"));
            if (run(mvn, forge, false) != 0 || forgeJar() == null) {
                System.out.println("The Forge build failed (see the messages above).");
                return 1;
            }
            Files.writeString(stored, fingerprint + "\n" + sha256(forgeJar()) + "\n");
        }
        System.out.println("\n== Building the bridge ...");
        if (!buildBridge()) return 1;
        // 4. Pack the card files into two zips so every start opens a handful of files instead of ~35,000
        if (packCards() == null) return 1;
        if (!writeCardList()) System.out.println("The packed cards don't match engine/patches (java bridge/Launcher.java packed-check lists them).");
        System.out.println("\nSETUP DONE. Next: java bridge/Launcher.java test");
        return 0;
    }

    /**
     * 0.3.3: a fingerprint of the Java patch sources (engine/patches/**\/*.java): SHA-256 over "relative/path\n<sha-256 of the
     * file>\n" for each file in path order. tools/package-app.ps1 computes the same and refuses a jar built without them.
     */
    static String patchesFingerprint(Path root) throws IOException {
        Path patches = root.resolve("engine/patches");
        List<Path> files;
        try (Stream<Path> s = Files.walk(patches)) {
            files = s.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".java")).sorted(
                    java.util.Comparator.comparing(f -> patches.relativize(f).toString().replace('\\', '/'))).collect(java.util.stream.Collectors.toList());
        }
        if (Files.isRegularFile(root.resolve("engine/FixedOrder.java"))) files.add(root.resolve("engine/FixedOrder.java"));   // 0.3.8
        StringBuilder all = new StringBuilder();
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            for (Path f : files) all.append(patches.relativize(f).toString().replace('\\', '/')).append('\n')
                    .append(java.util.HexFormat.of().formatHex(md.digest(Files.readAllBytes(f)))).append('\n');
            return java.util.HexFormat.of().formatHex(md.digest(all.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * 0.3.3: do the card files a package copies (forge-run/res) hold today's engine/patches? A card script changed after the last
     * "setup" is only in engine/patches: the package would ship the old card, and nothing else notices. Lists what differs, 1 then.
     */
    static int packedCheck(Path patches, Path packed) throws IOException {
        if (!Files.isDirectory(patches)) return 0;
        int files;
        try (Stream<Path> s = Files.walk(patches)) { files = (int) s.filter(Files::isRegularFile).count(); }
        List<String> old = oldCards(patches, packed);
        for (String o : old) System.out.println("   not today's: " + o);
        System.out.println(old.isEmpty() ? "The packed card files hold all " + files + " patched files."
                : old.size() + " of " + files + " patched card files are old in " + packed + ". Run: java bridge/Launcher.java setup (it packs them again).");
        Path list = packed.resolve(CARD_LIST);
        boolean listed = Files.isRegularFile(list) && Files.readString(list).equals(cardList(patches));
        System.out.println(listed ? "The list of our own card files is there (res/" + CARD_LIST + ")."
                : "res/" + CARD_LIST + (Files.exists(list) ? " is not today's" : " is missing") + ": card updates would replace the cards Proliferate repaired. Run: java bridge/Launcher.java setup.");
        List<String> unknown = noEarlierVersion(patches);
        if (!unknown.isEmpty()) System.out.println("No earlier version of these is in " + root.relativize(cardsBefore()) + ": " + String.join(", ", unknown)
                + ". A player's older copy would pass for one changed by hand and stay. Add \"path sha\" (git's hash of the shipped text), or \"# new: path\" if no other text was ever shipped.");
        boolean record = Files.isRegularFile(packed.resolve(CARD_RECORD));
        if (!record) System.out.println("res/" + CARD_RECORD + " is missing: unzipped over an older version, that one's would stay and hold back Forge's updates. Run: java bridge/Launcher.java setup.");
        List<String> records = wrongRecords(patches, packed);
        if (!records.isEmpty()) System.out.println("res/cardsync.json names " + records.size() + " files a card update installed that are not in these cards (" + records.get(0)
                + " ...): players would not get Forge's updates of them. Run: java bridge/Launcher.java setup.");
        return old.isEmpty() && listed && unknown.isEmpty() && record && records.isEmpty() ? 0 : 1;
    }

    /**
     * 0.3.3: files cardsync.json says a card update installed, but packed holds another version or none: CardSync takes such a card for
     * one changed by hand and keeps it. Ours don't matter (CardSync goes by the list). Same bytes, as CardSync compares them.
     */
    static List<String> wrongRecords(Path patches, Path packed) throws IOException {
        List<String> wrong = new ArrayList<>();
        Path record = packed.resolve(CARD_RECORD);
        if (!Files.isRegularFile(record)) return wrong;
        java.util.Map<String, java.util.zip.ZipFile> zips = new java.util.HashMap<>();
        try {
            for (String top : List.of("cardsfolder", "tokenscripts")) {
                Path z = packed.resolve(top + "/cardsfolder.zip");
                if (Files.isRegularFile(z)) zips.put(top, new java.util.zip.ZipFile(z.toFile()));
            }
            // "path": {"sha": "...", "upstream": ...}: only what an update installed (the "kept" ones have no upstream)
            var m = java.util.regex.Pattern.compile("\"((?:cardsfolder|tokenscripts|editions)/[^\"]+)\"\\s*:\\s*\\{\\s*\"sha\"\\s*:\\s*\"([0-9a-f]{40})\"\\s*,\\s*\"upstream\"")
                    .matcher(Files.readString(record));
            while (m.find()) {
                String rel = m.group(1), top = rel.substring(0, rel.indexOf('/'));
                if (Files.isRegularFile(patches.resolve(rel))) continue;
                byte[] have = null;
                if (top.equals("editions")) have = Files.isRegularFile(packed.resolve(rel)) ? Files.readAllBytes(packed.resolve(rel)) : null;
                else {
                    java.util.zip.ZipFile zip = zips.get(top);
                    ZipEntry e = zip == null ? null : zip.getEntry(rel.substring(top.length() + 1));
                    if (e != null) try (InputStream in = zip.getInputStream(e)) { have = in.readAllBytes(); }
                }
                if (have == null || !blobSha(have).equals(m.group(2))) wrong.add(rel);
            }
        } finally {
            for (java.util.zip.ZipFile z : zips.values()) z.close();
        }
        return wrong;
    }

    /** The files of engine/patches/forge-gui/res that packed (forge-run/res) does not hold as they are today. */
    static List<String> oldCards(Path patches, Path packed) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(patches)) { files = s.filter(Files::isRegularFile).sorted().toList(); }
        List<String> old = new ArrayList<>();
        java.util.Map<String, java.util.zip.ZipFile> zips = new java.util.HashMap<>();
        try {
            for (Path f : files) {
                String rel = patches.relativize(f).toString().replace('\\', '/'), top = rel.substring(0, Math.max(0, rel.indexOf('/')));
                byte[] have = null;
                if (rel.endsWith(".txt") && (top.equals("cardsfolder") || top.equals("tokenscripts"))) {   // these two are packed (packCards)
                    Path z = packed.resolve(top + "/cardsfolder.zip");
                    if (!zips.containsKey(top)) zips.put(top, Files.isRegularFile(z) ? new java.util.zip.ZipFile(z.toFile()) : null);
                    java.util.zip.ZipFile zip = zips.get(top);
                    ZipEntry e = zip == null ? null : zip.getEntry(rel.substring(top.length() + 1));
                    if (e != null) try (InputStream in = zip.getInputStream(e)) { have = in.readAllBytes(); }
                } else if (Files.isRegularFile(packed.resolve(rel))) have = Files.readAllBytes(packed.resolve(rel));
                if (have == null || !sameText(have, Files.readAllBytes(f))) old.add(rel + (have == null ? " (missing)" : ""));
            }
        } finally {
            for (java.util.zip.ZipFile z : zips.values()) if (z != null) z.close();
        }
        return old;
    }

    // 0.3.3: the list of our own card, token and edition files, for the card updates (CardSync / OurCards in the bridge)
    static final String CARD_LIST = "proliferate-cards.json";
    /** What card updates installed here. A package has one that says "nothing" (packedRecord): unzipped over an older version it replaces that one's. */
    static final String CARD_RECORD = "cardsync.json";
    static final String FRESH = "{\"packed\": true";

    /**
     * The record of freshly packed cards: no card update installed anything. It names the cards Forge's list has that this engine can't
     * use (tools/release/cards-newer-engine.txt, "path|name|why" lines), as the last update's failures are named: the first notice
     * leaves them out, and Settings knows why. Only for the engine that list was made with ("# engine <commit>").
     */
    static String packedRecord() throws IOException {
        Path f = root.resolve("tools/release/cards-newer-engine.txt");
        List<String> lines = Files.isRegularFile(f) ? Files.readAllLines(f) : List.of(), failed = new ArrayList<>();
        if (lines.contains("# engine " + FORGE_COMMIT)) for (String line : lines) {
            String[] p = line.split("\\|", 3);
            if (line.startsWith("#") || p.length < 3) continue;
            failed.add("{\"name\": " + json(p[1]) + ", \"file\": " + json(p[0]) + ", \"error\": " + json(p[2]) + ", \"newerEngine\": true, \"isNew\": false}");
        }
        return FRESH + ", \"files\": {}, \"lastUpdate\": {\"failed\": [" + String.join(",\n", failed) + "]}}\n";
    }

    static Path cardPatches() { return root.resolve("engine/patches/forge-gui/res"); }
    /** "path sha" lines: earlier versions of those files that were shipped (Forge's original, or an older repair). */
    static Path cardsBefore() { return root.resolve("tools/release/card-files-before.txt"); }

    /** The files card updates handle: cards and tokens in any folder, editions only directly in editions/ (as CardSync). */
    static boolean cardFile(String rel) {
        return rel.endsWith(".txt") && (rel.startsWith("cardsfolder/") || rel.startsWith("tokenscripts/") || rel.startsWith("editions/") && rel.indexOf('/', 9) < 0);
    }

    /** cardsBefore() read: path -> hashes. */
    static java.util.TreeMap<String, java.util.TreeSet<String>> earlierHashes() throws IOException {
        java.util.TreeMap<String, java.util.TreeSet<String>> before = new java.util.TreeMap<>();
        if (Files.isRegularFile(cardsBefore())) for (String line : Files.readAllLines(cardsBefore())) {
            int at = line.lastIndexOf(' ');
            if (!line.startsWith("#") && at > 0) before.computeIfAbsent(line.substring(0, at), k -> new java.util.TreeSet<>()).add(line.substring(at + 1).trim());
        }
        return before;
    }

    /** The files of ours without an earlier hash in cardsBefore() and without a "# new: path" line there. */
    static List<String> noEarlierVersion(Path patches) throws IOException {
        java.util.TreeMap<String, java.util.TreeSet<String>> before = earlierHashes();
        List<String> notes = Files.isRegularFile(cardsBefore()) ? Files.readAllLines(cardsBefore()).stream().map(String::strip).toList() : List.of();
        List<String> none = new ArrayList<>();
        for (var e : ownCardFiles(patches).entrySet()) {
            String sha = blobSha(Files.readString(e.getValue()).replace("\r\n", "\n"));
            if (before.getOrDefault(e.getKey(), new java.util.TreeSet<>()).stream().allMatch(sha::equals) && !notes.contains("# new: " + e.getKey())) none.add(e.getKey());
        }
        return none;
    }

    static java.util.TreeMap<String, Path> ownCardFiles(Path patches) throws IOException {
        java.util.TreeMap<String, Path> files = new java.util.TreeMap<>();
        if (Files.isDirectory(patches)) try (Stream<Path> s = Files.walk(patches)) {
            for (Path f : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                String rel = patches.relativize(f).toString().replace('\\', '/');
                if (cardFile(rel)) files.put(rel, f);
            }
        }
        return files;
    }

    /** The list's text, always the same for the same files: path, git's blob hash, earlier hashes and the text (LF line ends). */
    static String cardList(Path patches) throws IOException {
        java.util.TreeMap<String, java.util.TreeSet<String>> before = earlierHashes();
        StringBuilder sb = new StringBuilder("{\"version\": 1, \"files\": {");
        String comma = "\n";
        for (var e : ownCardFiles(patches).entrySet()) {
            String text = Files.readString(e.getValue()).replace("\r\n", "\n"), sha = blobSha(text);   // readString: fails on a file that isn't UTF-8
            java.util.TreeSet<String> old = before.getOrDefault(e.getKey(), new java.util.TreeSet<>());
            old.remove(sha);
            sb.append(comma).append(json(e.getKey())).append(": {\"sha\": \"").append(sha).append("\", \"before\": [")
                    .append(String.join(", ", old.stream().map(Launcher::json).toList())).append("], \"text\": ").append(json(text)).append('}');
            comma = ",\n";
        }
        return sb.append("\n}}\n").toString();
    }

    /** Writes the list beside the packed cards, if those are today's; else no list (packed-check then stops a package). And the record, if there is none. */
    static boolean writeCardList() throws IOException {
        Path packed = forge.resolve("forge-run/res"), list = packed.resolve(CARD_LIST);
        if (!Files.isDirectory(cardPatches()) || !Files.isDirectory(packed)) return false;
        Path record = packed.resolve(CARD_RECORD);
        String have = Files.exists(record) ? Files.readString(record) : "{}", fresh = packedRecord();
        if (!have.equals(fresh) && (have.isBlank() || have.strip().equals("{}") || have.startsWith(FRESH))) Files.writeString(record, fresh);   // never over an update's
        if (!oldCards(cardPatches(), packed).isEmpty()) {
            Files.deleteIfExists(list);
            return false;
        }
        String text = cardList(cardPatches());
        if (!Files.isRegularFile(list) || !Files.readString(list).equals(text)) {
            Path tmp = Files.writeString(list.resolveSibling(CARD_LIST + "." + ProcessHandle.current().pid() + ".tmp"), text);   // builds share this folder: never half a list
            try { Files.move(tmp, list, StandardCopyOption.REPLACE_EXISTING); } finally { Files.deleteIfExists(tmp); }   // no stray half in a package
        }
        return true;
    }

    /** Git's hash of a text file. */
    static String blobSha(String text) throws IOException { return blobSha(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }

    static String blobSha(byte[] b) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            md.update(("blob " + b.length + "\0").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            return java.util.HexFormat.of().formatHex(md.digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c < ' ') sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    /** setup is about to replace a card file: its version goes into cardsBefore() (a tracked file: commit it), once. */
    static void rememberBefore(String rel, Path old, Path now) throws IOException {
        if (!rel.startsWith("forge-gui/res/") || !cardFile(rel.substring(14)) || !Files.isRegularFile(old)
                || sameText(Files.readAllBytes(old), Files.readAllBytes(now))) return;
        String line = rel.substring(14) + " " + blobSha(new String(Files.readAllBytes(old), java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n"));
        String have = Files.isRegularFile(cardsBefore()) ? Files.readString(cardsBefore()) : "";
        if (have.lines().anyMatch(line::equals)) return;
        Files.createDirectories(cardsBefore().getParent());
        Files.writeString(cardsBefore(), have + (have.isEmpty() || have.endsWith("\n") ? "" : "\n") + line + "\n");
        System.out.println("   " + root.relativize(cardsBefore()) + ": added " + line + " (commit it)");
    }

    private static boolean sameText(byte[] a, byte[] b) {   // a checkout may turn LF into CRLF
        java.nio.charset.Charset c = java.nio.charset.StandardCharsets.ISO_8859_1;
        return new String(a, c).replace("\r", "").equals(new String(b, c).replace("\r", ""));
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * R15 release (D17): copies engine/patches/** (except its README.md) over engine/forge, like the release workflow's
     * "Apply Proliferate's engine patches" step. Returns {Java files changed, card scripts or other files changed}, or
     * null when a file could not be copied.
     */
    static int[] applyEnginePatches() {
        Path patches = root.resolve("engine/patches"), ordered = root.resolve("engine/ordered-patches");
        int[] changed = {0, 0};
        if (!Files.isDirectory(patches)) return changed;
        try {   // 0.3.8: as they are after engine/FixedOrder.java, or each setup would take them all for changed
            deleteTree(ordered);
            try (Stream<Path> s = Files.walk(patches)) {
                for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    Path to = ordered.resolve(patches.relativize(p).toString());
                    Files.createDirectories(to.getParent());
                    Files.copy(p, to);
                }
            }
            if (fixedOrder(ordered) != 0) return null;
        } catch (Exception e) {
            System.out.println("Applying engine/patches failed: " + e);
            return null;
        }
        try (Stream<Path> s = Files.walk(patches)) {
            for (Path from : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                Path rel = patches.relativize(from), p = rel.toString().endsWith(".java") ? ordered.resolve(rel.toString()) : from;
                if (rel.getNameCount() == 1 && rel.toString().equalsIgnoreCase("README.md")) continue;
                Path to = forge.resolve(rel.toString());
                if (Files.isRegularFile(to) && java.util.Arrays.equals(Files.readAllBytes(to), Files.readAllBytes(p))) continue;
                rememberBefore(rel.toString().replace('\\', '/'), to, p);   // 0.3.3
                Files.createDirectories(to.getParent());
                Files.copy(p, to, StandardCopyOption.REPLACE_EXISTING);
                changed[rel.toString().endsWith(".java") ? 0 : 1]++;
            }
            deleteTree(ordered);
            if (fixedOrder(forge) != 0) return null;   // Forge's own files (none twice)
        } catch (Exception e) {
            System.out.println("Applying engine/patches failed: " + e);
            return null;
        }
        if (changed[0] + changed[1] > 0) System.out.println("\n== Applied engine/patches: " + changed[0] + " Java file(s), "
                + changed[1] + " other file(s) (Proliferate's AI fixes and card scripts)");
        return changed;
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) { for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p); }
    }

    private static int fixedOrder(Path tree) throws Exception {
        return run(List.of(Path.of(System.getProperty("java.home"), "bin", WINDOWS ? "java.exe" : "java").toString(), root.resolve("engine/FixedOrder.java").toString(), tree.toString()), root, false);
    }

    static int git(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git", "-c", "core.longpaths=true"));
        cmd.addAll(List.of(args));
        return run(cmd, forge, false);
    }

    static Path mavenCommand() {
        return tools.resolve("apache-maven-" + MAVEN_VERSION).resolve("bin").resolve(WINDOWS ? "mvn.cmd" : "mvn");
    }

    static Path forgeJar() throws IOException {
        Path target = forge.resolve("forge-gui-desktop/target");
        if (!Files.isDirectory(target)) return null;
        try (Stream<Path> s = Files.list(target)) {
            return s.filter(p -> p.getFileName().toString().endsWith("-jar-with-dependencies.jar")).findFirst().orElse(null);
        }
    }

    static void unzip(Path zip, Path into) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                Path out = into.resolve(e.getName()).normalize();
                if (!out.startsWith(into)) continue;   // ignore odd paths
                if (e.isDirectory()) Files.createDirectories(out);
                else {
                    Files.createDirectories(out.getParent());
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    // ------------------------------------------------------------------ build / test / play

    /**
     * Where the bridge is compiled to: bridge/build, or PROLIFERATE_BUILD_DIR when set (R14: parallel QA runs each get
     * their own folder, so one run's compile never swaps classes under another run's tests).
     */
    static Path buildDir() {
        String d = System.getenv("PROLIFERATE_BUILD_DIR");
        return d == null || d.isBlank() ? bridge.resolve("build") : Path.of(d).toAbsolutePath();
    }

    /** Compile bridge/src and bridge/test into bridge/build (a few seconds). */
    static boolean buildBridge() throws Exception {
        Path jar = forgeJar();
        if (jar == null) {
            System.out.println("Forge is not built yet. Run: java bridge/Launcher.java setup");
            return false;
        }
        // a test build with its own folder holds engine patches compiled ahead of the jar: a class they add is only there
        String cp = (System.getenv("PROLIFERATE_BUILD_DIR") == null ? "" : buildDir() + java.io.File.pathSeparator) + jar;
        List<String> args = new ArrayList<>(List.of("-d", buildDir().toString(), "-cp", cp,
                "-encoding", "UTF-8", "-nowarn"));
        for (String dir : List.of("src", "test")) {
            if (!Files.isDirectory(bridge.resolve(dir))) continue;
            try (Stream<Path> s = Files.walk(bridge.resolve(dir))) {
                s.filter(p -> p.toString().endsWith(".java")).forEach(p -> args.add(p.toString()));
            }
        }
        Files.createDirectories(buildDir());
        Files.createDirectories(bridge.resolve("out"));
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        boolean ok = javac.run(null, null, null, args.toArray(new String[0])) == 0;
        if (!ok) System.out.println("Compiling the bridge failed (see above).");
        return ok;
    }

    /** "test [--jobs N|light|medium|max] [names]": in one process, or in several side by side (see testSideBySide). */
    static int test(List<String> args) throws Exception {
        List<String> names = new ArrayList<>(args);
        String given = takeJobs(names);
        int jobs = chooseJobs(given, names.isEmpty());
        return jobs <= 1 ? testOneProcess(names) : testSideBySide(names, jobs);
    }

    /** Every test named (none = all of them) in one process, one after another, its output straight to the console. */
    static int testOneProcess(List<String> names) throws Exception {
        if (!buildBridge()) return 1;
        // one Forge log per build folder, so parallel runs do not write over each other
        Path log = bridge.resolve(buildDir().equals(bridge.resolve("build")) ? "out/test-live-forge.log"
                : "out/test-live-forge-" + buildDir().getFileName() + ".log");
        List<String> cmd = javaCommand("mtgar.bridge.LiveTests");
        cmd.add(bridge.toString());
        cmd.addAll(names);
        System.out.println("Running tests (Forge's own messages go to " + root.relativize(log) + ") ...");
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(forgeCwd().toFile());
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(log.toFile());
        return pb.start().waitFor();
    }

    // ------------------------------------------------------------------ tests side by side

    /*
     * One process runs the tests one after another: a full run takes about two hours. They can also run in several
     * processes at once ("jobs"), each with its own temporary folder, app data folder and Forge log. How many:
     *   --jobs N | light | medium | max      on the command line (with test names too)
     *   PROLIFERATE_TEST_JOBS=...            the same, from the environment
     *   bridge/out/test-settings.properties  the answer a person saved when asked (jobs=light|medium|max|N)
     * With none of them, a full run started by a person in a terminal asks how much of the computer to use; a run on CI,
     * from a script or without a console never asks and uses one process, as always. Named tests without --jobs: one process.
     * Side by side, the tests are split by how long each one takes (bridge/out/test-durations.txt, else the project's
     * bridge/test/test-durations.txt), so the processes end at about the same time. LiveTests.ALONE tests run at the end with
     * nothing beside them. A test that fails, or was never reached because its process ended, runs once more at the end,
     * alone: one that passes then only fails with the computer busy, and the summary says so.
     */

    /**
     * Memory for one test process: a full run with 8 side by side (2027-01-01) used 1.4 GB per process on average, some tests
     * up to 4.5 GB (the 4 GB heap), and with 7 or 8 the computer's free memory got too low for the person using it: 2.2 GB
     * each of the memory free at the start, with 3 GB left for everything else (5 or 6 processes on a 32 GB PC with ~18 GB
     * already in use).
     */
    static final long RAM_PER_JOB_MB = 2200, RAM_KEPT_MB = 3072;

    static Path testSettingsFile() { return bridge.resolve("out/test-settings.properties"); }

    static Path testDurationsFile() { return bridge.resolve("out/test-durations.txt"); }

    /** Takes "--jobs X" (or "-j X", "--jobs=X") out of the arguments and returns X; null when there is none. */
    static String takeJobs(List<String> args) {
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if (a.startsWith("--jobs=")) { args.remove(i); return a.substring("--jobs=".length()); }
            if (a.equals("--jobs") || a.equals("-j")) {
                args.remove(i);
                return i < args.size() ? args.remove(i) : "";
            }
        }
        return null;
    }

    /**
     * Light, medium and maximum for this computer: 1 process; half the maximum; as many as the computer holds. A test
     * process keeps about a thread and a half busy (games, the AI, servers; 8 processes on 16 threads kept them all at
     * 95-100%), so the maximum is half the threads, or what the memory free right now holds (RAM_PER_JOB_MB each, with
     * RAM_KEPT_MB left for the programs already open), whichever is less.
     */
    static int[] jobChoices() {
        int byCpu = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
        long ram = freeRamMb();
        int byRam = ram <= 0 ? byCpu : (int) Math.max(1, (ram - RAM_KEPT_MB) / RAM_PER_JOB_MB);
        int max = Math.max(1, Math.min(byCpu, byRam));
        return new int[] { 1, Math.max(1, (max + 1) / 2), max };
    }

    static long totalRamMb() { return ramMb(true); }

    /** The memory programs can still have now (on Windows, free plus the cache it gives back), 0 when unknown. */
    static long freeRamMb() { return ramMb(false); }

    static long ramMb(boolean total) {
        try {
            if (java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
                return (total ? os.getTotalMemorySize() : os.getFreeMemorySize()) / (1024 * 1024);
        } catch (Throwable e) { /* a JVM without it: the threads decide */ }
        return 0;
    }

    /** "light", "medium", "max" or a number -> how many processes; null when it is none of them. */
    static Integer parseJobs(String v, int[] choices) {
        if (v == null) return null;
        String s = v.trim().toLowerCase(java.util.Locale.ROOT);
        switch (s) {
            case "light": return choices[0];
            case "medium": return choices[1];
            case "max": case "maximum": return choices[2];
            default:
                try {
                    int n = Integer.parseInt(s);
                    return n >= 1 ? Math.min(n, 64) : null;
                } catch (NumberFormatException e) {
                    return null;
                }
        }
    }

    /** How many test processes: --jobs, the environment, the saved answer, the question, or 1 (see above). */
    static int chooseJobs(String given, boolean fullRun) throws IOException {
        int[] c = jobChoices();
        if (given != null) {
            Integer n = parseJobs(given, c);
            if (n != null) { fewerForMemory(given, n); return n; }
            System.out.println("--jobs takes a number, light, medium or max (not \"" + given + "\"): the tests run in one process.");
            return 1;
        }
        Integer env = parseJobs(System.getenv("PROLIFERATE_TEST_JOBS"), c);
        if (env != null) { fewerForMemory(System.getenv("PROLIFERATE_TEST_JOBS"), env); return env; }
        if (!fullRun) return 1;
        java.util.Properties settings = readProperties(testSettingsFile());
        Integer saved = parseJobs(settings.getProperty("jobs"), c);
        if (saved != null) {
            System.out.println("Tests: " + settings.getProperty("jobs") + " (" + saved + " at a time), the choice saved in "
                    + root.relativize(testSettingsFile()) + ". Another time: --jobs light|medium|max|N; delete that file to be asked again.");
            fewerForMemory(settings.getProperty("jobs"), saved);
            return saved;
        }
        if (System.console() == null || System.getenv("CI") != null || System.getenv("GITHUB_ACTIONS") != null) return 1;
        return askJobs(c, settings);
    }

    /**
     * medium and max follow the memory free right now (jobChoices): with little free they quietly meant one process, and the
     * run took as long as without --jobs. Says so when the memory made them fewer than the processor allows.
     */
    static void fewerForMemory(String word, int n) {
        String w = word == null ? "" : word.trim().toLowerCase(java.util.Locale.ROOT);
        int byCpu = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
        int want = w.equals("medium") ? Math.max(1, (byCpu + 1) / 2) : w.equals("max") || w.equals("maximum") ? byCpu : 0;
        if (n >= want) return;
        System.out.println("--jobs " + w + " means " + n + (n == 1 ? " process" : " processes") + " now, not " + want + ": only "
                + String.format(java.util.Locale.ROOT, "%.1f", freeRamMb() / 1024.0) + " GB of memory is free (each process needs about "
                + String.format(java.util.Locale.ROOT, "%.1f", RAM_PER_JOB_MB / 1024.0) + " GB, and "
                + String.format(java.util.Locale.ROOT, "%.0f", RAM_KEPT_MB / 1024.0) + " GB stay for the rest). Close some programs, or give a number (--jobs "
                + want + ") to run more anyway.");
    }

    /** The question, for a person at a terminal. */
    static int askJobs(int[] c, java.util.Properties settings) throws IOException {
        java.util.Map<String, Double> d = readDurations();
        String[] word = { "light", "medium", "max" };
        String[] label = { "Light  ", "Medium ", "Maximum" };
        String[] about = { "the computer stays free for other work", "the computer stays usable, a little slower", "the computer is busy until they end" };
        List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < 3; i++) if (i == 0 || c[i] != c[i - 1]) shown.add(i);
        long ram = totalRamMb(), free = freeRamMb();
        System.out.println();
        System.out.println("How much of this computer should the tests use? (" + Runtime.getRuntime().availableProcessors() + " threads"
                + (ram > 0 ? ", " + Math.round(ram / 1024.0) + " GB of memory, " + Math.round(free / 1024.0) + " GB free now" : "") + ")");
        for (int k = 0; k < shown.size(); k++) {
            int i = shown.get(k);
            String est = d.isEmpty() ? "" : "about " + duration(estimateSeconds(d, c[i], settings));
            System.out.printf("  %d) %s  %2d at a time   %-16s %s%n", k + 1, label[i], c[i], est, about[i]);
        }
        int def = shown.size() >= 2 ? 2 : 1;
        System.out.print("Choose 1-" + shown.size() + " [" + def + "]: ");
        String a = System.console().readLine();
        int k = def;
        if (a != null && !a.isBlank()) {
            try { k = Integer.parseInt(a.trim()); } catch (NumberFormatException e) { k = def; }
            if (k < 1 || k > shown.size()) k = def;
        }
        int i = shown.get(k - 1);
        System.out.print("Remember this choice for next time? [y/N]: ");
        String r = System.console().readLine();
        if (r != null && r.trim().toLowerCase(java.util.Locale.ROOT).startsWith("y")) {
            settings.setProperty("jobs", word[i]);
            writeProperties(testSettingsFile(), settings, "How many test processes run side by side (java bridge/Launcher.java test). jobs = light | medium | max | a number. Delete this file to be asked again.");
            System.out.println("Saved in " + root.relativize(testSettingsFile()) + ".");
        }
        return c[i];
    }

    /** The full run's time with this many processes: the longest share times how much slower each test runs beside others. */
    static double estimateSeconds(java.util.Map<String, Double> d, int jobs, java.util.Properties settings) {
        double total = d.values().stream().mapToDouble(Double::doubleValue).sum();
        if (jobs <= 1) return total + 30;
        double longest = 0;
        for (double load : shareLoads(new ArrayList<>(d.keySet()), d, jobs)) longest = Math.max(longest, load);
        return longest * slowdown(jobs, settings) + 180;   // + the list, the tests that run alone and the second tries
    }

    /** How much slower a test runs with jobs-1 other test processes beside it: measured by the last run with as many, or a guess. */
    static double slowdown(int jobs, java.util.Properties settings) {
        try {
            double s = Double.parseDouble(settings.getProperty("slowdown." + jobs, ""));
            if (s > 0.3 && s < 20) return s;
        } catch (NumberFormatException e) { /* not measured yet */ }
        return 1 + 0.07 * (jobs - 1);   // 8 side by side on 16 threads: 1.49 (2027-01-01)
    }

    static String duration(double seconds) {
        long s = Math.round(seconds), h = s / 3600, m = (s % 3600) / 60;
        return h > 0 ? h + " h " + m + " min" : m > 0 ? m + " min" : s + " s";
    }

    /** Seconds per test in one process alone: this computer's file, else the project's. */
    static java.util.Map<String, Double> readDurations() throws IOException {
        java.util.Map<String, Double> d = new java.util.HashMap<>();
        for (Path f : List.of(bridge.resolve("test/test-durations.txt"), testDurationsFile())) {   // the later file wins
            if (!Files.isRegularFile(f)) continue;
            for (String line : Files.readAllLines(f)) {
                String[] p = line.trim().split("\\s+");
                if (p.length != 2 || p[0].startsWith("#")) continue;
                try { d.put(p[1], Double.parseDouble(p[0])); } catch (NumberFormatException e) { /* a broken line */ }
            }
        }
        return d;
    }

    static void writeDurations(java.util.Map<String, Double> d) throws IOException {
        StringBuilder b = new StringBuilder("# Seconds each test takes in one process alone, on this computer (java bridge/Launcher.java test --jobs N\n"
                + "# splits the tests by them). Written by every run side by side; delete it to start again from bridge/test/test-durations.txt.\n");
        d.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue(), x.getValue()))
                .forEach(e -> b.append(String.format(java.util.Locale.ROOT, "%.3f %s%n", e.getValue(), e.getKey())));
        Files.createDirectories(testDurationsFile().getParent());
        Files.writeString(testDurationsFile(), b.toString());
    }

    /** Splits the tests into shares that take about as long each: the longest test first, each into the share with the least so far. */
    static List<List<String>> splitTests(List<String> names, java.util.Map<String, Double> d, int jobs) {
        List<List<String>> shares = new ArrayList<>();
        for (int i = 0; i < jobs; i++) shares.add(new ArrayList<>());
        double[] load = new double[jobs];
        double unknown = typical(d);
        List<String> byTime = new ArrayList<>(names);
        byTime.sort((x, y) -> Double.compare(d.getOrDefault(y, unknown), d.getOrDefault(x, unknown)));
        for (String n : byTime) {
            int min = 0;
            for (int i = 1; i < jobs; i++) if (load[i] < load[min]) min = i;
            shares.get(min).add(n);
            load[min] += d.getOrDefault(n, unknown);
        }
        return shares;
    }

    static double[] shareLoads(List<String> names, java.util.Map<String, Double> d, int jobs) {
        double[] load = new double[jobs];
        double unknown = typical(d);
        int i = 0;
        for (List<String> share : splitTests(names, d, jobs)) {
            for (String n : share) load[i] += d.getOrDefault(n, unknown);
            i++;
        }
        return load;
    }

    /** A test with no time known yet counts as a typical one (the median), 5 s with nothing known. */
    static double typical(java.util.Map<String, Double> d) {
        if (d.isEmpty()) return 5;
        double[] v = d.values().stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return Math.max(0.5, v[v.length / 2]);
    }

    /**
     * The results of the test processes of one step, from their PASS / FAIL / SKIP lines. For a person at a terminal, one
     * progress bar that updates in place (by the time the finished tests were expected to take, since the long ones go
     * first), with each failure written above it; elsewhere (CI, a script, output to a file) a line per test, as always.
     */
    static final class TestResults {
        final java.util.Map<String, String> status = new java.util.LinkedHashMap<>();
        final java.util.Map<String, Double> seconds = new java.util.HashMap<>();
        final java.util.Map<String, String> why = new java.util.HashMap<>();
        final java.util.Map<String, String> where = new java.util.HashMap<>();
        final int total;
        final java.util.Map<String, Double> expected;
        final double unknown, expectedTotal;
        final long started = System.currentTimeMillis();
        double expectedDone;
        int fails;
        boolean drawn;

        /** The step now under way, for lines that other threads write (see say). */
        static volatile TestResults current;

        TestResults(List<String> names, java.util.Map<String, Double> expected) {
            this.total = names.size();
            this.expected = expected;
            this.unknown = typical(expected);
            this.expectedTotal = names.stream().mapToDouble(n -> expected.getOrDefault(n, unknown)).sum();
            current = this;
        }

        /** A bar for a person at a terminal; PROLIFERATE_TEST_BAR=1 or 0 forces it on or off (a terminal Java does not see as one, such as Git Bash). */
        static boolean bar() {
            String force = System.getenv("PROLIFERATE_TEST_BAR");
            if (force != null && !force.isBlank()) return !force.trim().equals("0");
            return System.console() != null && System.getenv("CI") == null && System.getenv("GITHUB_ACTIONS") == null;
        }

        synchronized void line(String label, String line, java.util.Set<String> mine) {
            String kind = line.startsWith("PASS ") ? "PASS" : line.startsWith("FAIL ") ? "FAIL" : line.startsWith("SKIP ") ? "SKIP" : null;
            if (kind == null) return;
            String rest = line.substring(5);
            String name = rest.split("[ :]", 2)[0];
            if (!mine.contains(name) || status.containsKey(name)) return;   // a line that only looks like a result
            status.put(name, kind);
            where.put(name, label);
            expectedDone += expected.getOrDefault(name, unknown);
            if (kind.equals("PASS")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(([0-9.]+) s\\)\\s*$").matcher(rest);
                if (m.find()) seconds.put(name, Double.parseDouble(m.group(1)));
            } else {
                why.put(name, rest.substring(name.length()).replaceFirst("^:\\s*", ""));
                if (kind.equals("FAIL")) fails++;
            }
            String more = kind.equals("PASS") ? (seconds.containsKey(name) ? " (" + seconds.get(name) + " s)" : "")
                    : ": " + cut(why.get(name), 140);
            String text = String.format("[%4d/%d] %s %s%s   %s", status.size(), total, kind, name, more, label);
            if (!bar()) { System.out.println(text); return; }
            if (kind.equals("FAIL")) above(text);
            else draw();
        }

        /** The test a process hung in (TestProcess.watch): failed, so the run tries it once more alone. */
        synchronized void hung(String label, String name, String reason) {
            if (status.containsKey(name)) return;
            status.put(name, "FAIL");
            where.put(name, label);
            why.put(name, reason);
            fails++;
            expectedDone += expected.getOrDefault(name, unknown);
        }

        /** Writes a line above the bar (or plainly when there is none). */
        synchronized void above(String text) {
            if (drawn) System.out.print("\r" + " ".repeat(79) + "\r");
            System.out.println(text);
            drawn = false;
            if (bar()) draw();
        }

        /** [##########----------]  47%   671/1438 tests   FAIL 2   12 min 30 s   about 14 min left */
        synchronized void draw() {
            double f = expectedTotal > 0 ? Math.min(1, expectedDone / expectedTotal) : status.size() / (double) Math.max(1, total);
            int w = 24, full = (int) Math.round(f * w);
            double gone = (System.currentTimeMillis() - started) / 1000.0;
            String left = status.size() == total ? "done" : f < 0.03 ? "working out the time left..." : "about " + duration(gone * (1 - f) / f) + " left";
            String s = String.format("[%s%s] %3d%%  %5d/%d tests  FAIL %d  %s  %s", "#".repeat(full), "-".repeat(w - full), Math.round(f * 100),
                    status.size(), total, fails, clock(gone), left);
            System.out.print("\r" + s + " ".repeat(Math.max(0, 79 - s.length())));
            System.out.flush();
            drawn = true;
        }

        /** Keeps the clock on the bar moving while long tests run; ends with the bar's line. */
        Thread ticker() {
            Thread t = new Thread(() -> {
                try {
                    while (!Thread.currentThread().isInterrupted()) { Thread.sleep(1000); synchronized (this) { if (status.size() < total) draw(); } }
                } catch (InterruptedException e) { /* the step ended */ }
            }, "tests-progress");
            t.setDaemon(true);
            if (bar()) t.start();
            return t;
        }

        synchronized void end(Thread ticker) {
            ticker.interrupt();
            if (drawn) { draw(); System.out.println(); drawn = false; }
            if (current == this) current = null;
        }

        static String clock(double seconds) {
            long s = Math.round(seconds);
            return String.format("%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
        }

        /** A line from any thread: above the bar when there is one. */
        static void say(String text) {
            TestResults r = current;
            if (r != null) r.above(text); else System.out.println(text);
        }

        synchronized List<String> with(String kind) {
            List<String> out = new ArrayList<>();
            status.forEach((n, k) -> { if (k.equals(kind)) out.add(n); });
            return out;
        }
    }

    static String cut(String s, int n) { return s == null ? "" : s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    /**
     * The folder of a run side by side, emptied at its start: bridge/out/test-run (test-run-NAME with PROLIFERATE_BUILD_DIR),
     * held with a lock on a file beside it for as long as the run lasts. A second run at the same time gets test-run-2, -3...
     * instead of emptying the folder the first one's tests are using.
     */
    static final class RunFolder {
        final Path dir;
        final java.nio.channels.FileChannel channel;
        final java.nio.channels.FileLock lock;
        static RunFolder held;

        RunFolder(Path dir, java.nio.channels.FileChannel channel, java.nio.channels.FileLock lock) { this.dir = dir; this.channel = channel; this.lock = lock; }

        static RunFolder take() throws IOException {
            String base = buildDir().equals(bridge.resolve("build")) ? "test-run" : "test-run-" + buildDir().getFileName();
            Path out = bridge.resolve("out");
            Files.createDirectories(out);
            for (int i = 1; i <= 9; i++) {
                String name = i == 1 ? base : base + "-" + i;
                java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(out.resolve(name + ".lock"),
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
                java.nio.channels.FileLock lock;
                try { lock = ch.tryLock(); } catch (java.nio.channels.OverlappingFileLockException e) { lock = null; }
                if (lock == null) { ch.close(); continue; }   // another run has it
                Path dir = out.resolve(name);
                clearTree(dir);
                Files.createDirectories(dir);
                held = new RunFolder(dir, ch, lock);   // kept reachable: the lock holds until this process ends
                return held;
            }
            return null;
        }
    }

    /** One test process: its own folder (tmp, data, Forge's log, its whole output in tests.log). */
    static final class TestProcess {
        final String label;
        final Process process;
        final Thread reader;
        /** When it last wrote a result, and the test it is in now (its "START name" line; null between tests). */
        volatile long lastResult = System.currentTimeMillis();
        volatile String running;

        TestProcess(String label, Process process, Thread reader) { this.label = label; this.process = process; this.reader = reader; }

        void waitFor() throws InterruptedException { process.waitFor(); reader.join(); }

        /** Reads one line of its output: the watch (below) needs to know when it last got somewhere, and where it is. */
        void saw(String line) {
            if (line.startsWith("START ")) running = line.substring(6).trim();
            else if (line.startsWith("PASS ") || line.startsWith("FAIL ") || line.startsWith("SKIP ")) { lastResult = System.currentTimeMillis(); running = null; }
        }

        /**
         * A process that writes no result for stallMs hangs (2027-01-01: a deadlock inside one test held a whole run for an
         * hour, and the run waited for it for good). It is stopped, with a thread dump first, and its test counts as failed;
         * the run goes on, and runs once more alone every test it did not reach.
         */
        void watch(Path dir, TestResults results, long stallMs) {
            if (stallMs <= 0) return;
            Thread w = new Thread(() -> {
                try {
                    while (process.isAlive()) {
                        Thread.sleep(5000);
                        if (!process.isAlive() || System.currentTimeMillis() - lastResult < stallMs) continue;
                        String test = running;
                        Path dump = dir.resolve("stuck-threads.txt");
                        boolean dumped = threadDump(process.pid(), dump);
                        process.descendants().forEach(ProcessHandle::destroyForcibly);
                        process.destroyForcibly();
                        String minutes = duration(stallMs / 1000.0);
                        if (test != null) results.hung(label, test, "no result for " + minutes + ", the process was stopped"
                                + (dumped ? " (its threads: " + root.relativize(dump) + ")" : ""));
                        TestResults.say("-- " + label + " wrote no result for " + minutes + (test == null ? "" : ", in " + test)
                                + ": stopped" + (dumped ? "; what its threads were doing: " + root.relativize(dump) : ""));
                        return;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, "watch-" + label);
            w.setDaemon(true);
            w.start();
        }

        /** Waits, then says when it ended: shares that end far apart mean the test times need a fresh run to learn from. */
        void waitAndSay(long start, int tests) throws InterruptedException {
            waitFor();
            TestResults.say("-- " + label + " finished its " + tests + " tests after " + duration((System.currentTimeMillis() - start) / 1000.0));
        }
    }

    static TestProcess startTests(String label, List<String> names, Path runDir, TestResults results) throws IOException {
        Path dir = runDir.resolve(label);
        Files.createDirectories(dir.resolve("tmp"));
        Files.createDirectories(dir.resolve("data"));
        List<String> cmd = javaCommand("mtgar.bridge.LiveTests");
        // its own temporary folder and app data folder (Release.dataDir: friends, notices, tables), so no test sees another's
        cmd.addAll(1, List.of("-Djava.io.tmpdir=" + dir.resolve("tmp"), "-Dproliferate.data=" + dir.resolve("data"), "-Dstdout.encoding=UTF-8"));
        cmd.add(bridge.toString());
        cmd.addAll(names);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(forgeCwd().toFile()).redirectError(dir.resolve("forge.log").toFile());
        pb.environment().remove("LIVETESTS_LIST");
        pb.environment().put("LIVETESTS_STARTS", "1");
        Process p = pb.start();
        java.util.Set<String> mine = new java.util.HashSet<>(names);
        TestProcess[] self = new TestProcess[1];
        Thread reader = new Thread(() -> {
            try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
                 java.io.Writer log = Files.newBufferedWriter(dir.resolve("tests.log"))) {
                for (String line; (line = in.readLine()) != null; ) {
                    log.write(line);
                    log.write('\n');
                    if (line.startsWith("PASS ") || line.startsWith("FAIL ") || line.startsWith("SKIP ")) log.flush();   // a process that hangs or is stopped keeps its log up to there
                    self[0].saw(line);
                    results.line(label, line, mine);
                }
            } catch (IOException e) {
                System.out.println("Reading the output of test process " + label + " failed: " + e.getMessage());
            }
        }, "tests-" + label);
        reader.setDaemon(true);
        self[0] = new TestProcess(label, p, reader);
        reader.start();
        self[0].watch(dir, results, stallMs(names, results.expected));
        return self[0];
    }

    /**
     * How long a test process may go without a result before it counts as hung (TestProcess.watch): 10 minutes, or three
     * times its slowest test when that takes longer. PROLIFERATE_TEST_STALL_MINUTES=N sets it; 0 never stops a process.
     */
    static long stallMs(List<String> names, java.util.Map<String, Double> expected) {
        String set = System.getenv("PROLIFERATE_TEST_STALL_MINUTES");
        if (set != null && !set.isBlank()) {
            try {
                return Math.max(0, Long.parseLong(set.trim())) * 60_000;
            } catch (NumberFormatException e) {
                System.out.println("PROLIFERATE_TEST_STALL_MINUTES takes a number of minutes (not \"" + set + "\"): 10 minutes.");
            }
        }
        double slowest = 0;
        for (String n : names) slowest = Math.max(slowest, expected.getOrDefault(n, 0.0));
        return Math.max(10 * 60_000L, (long) (slowest * 3 * 1000));
    }

    /** What every thread of a process is doing, with the JDK's jstack, into file. False when there is no jstack or it fails. */
    static boolean threadDump(long pid, Path file) {
        Path jstack = Path.of(System.getProperty("java.home"), "bin", WINDOWS ? "jstack.exe" : "jstack");
        if (!Files.isRegularFile(jstack)) return false;
        try {
            Process j = new ProcessBuilder(jstack.toString(), String.valueOf(pid)).redirectErrorStream(true).redirectOutput(file.toFile()).start();
            if (!j.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) { j.destroyForcibly(); return false; }
            return j.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The names a full run does (TEST lines), and those to run alone (ALONE lines), from LiveTests itself. */
    static List<List<String>> listTests(Path runDir) throws Exception {
        List<String> cmd = javaCommand("mtgar.bridge.LiveTests");
        cmd.add(bridge.toString());
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(forgeCwd().toFile()).redirectError(runDir.resolve("list-forge.log").toFile());
        pb.environment().put("LIVETESTS_LIST", "1");
        Process p = pb.start();
        List<String> all = new ArrayList<>(), alone = new ArrayList<>();
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
            for (String line; (line = in.readLine()) != null; ) {
                line = line.trim();
                if (line.matches("TEST [A-Za-z0-9_]+")) all.add(line.substring(5));
                else if (line.matches("ALONE [A-Za-z0-9_]+")) alone.add(line.substring(6));
            }
        }
        p.waitFor();
        return List.of(all, alone);
    }

    /**
     * Runs the tests (none named = all of them) in jobs processes side by side, then the ALONE ones, then once more alone
     * every test that failed or was never reached. One summary; exit code 0 only when none failed.
     */
    static int testSideBySide(List<String> named, int jobs) throws Exception {
        if (!buildBridge()) return 1;
        long start = System.currentTimeMillis();
        RunFolder folder = RunFolder.take();
        if (folder == null) {
            System.out.println("Nine other test runs side by side are going on (bridge/out/test-run*): wait for one to end.");
            return 1;
        }
        Path runDir = folder.dir;
        System.out.println("Listing the tests ...");
        List<List<String>> listed = listTests(runDir);
        java.util.Set<String> aloneNames = new java.util.HashSet<>(listed.get(1));
        List<String> all = named.isEmpty() ? listed.get(0) : new ArrayList<>(new java.util.LinkedHashSet<>(named));
        if (all.isEmpty()) {
            System.out.println("No tests were listed (see " + root.relativize(runDir.resolve("list-forge.log")) + ").");
            return 1;
        }
        List<String> together = new ArrayList<>(), alone = new ArrayList<>();
        for (String n : all) (aloneNames.contains(n) ? alone : together).add(n);
        java.util.Map<String, Double> known = readDurations();
        java.util.Properties settings = readProperties(testSettingsFile());
        jobs = Math.max(1, Math.min(jobs, together.size()));
        System.out.println("Running " + all.size() + " tests: " + together.size() + " in " + jobs + " processes side by side"
                + (alone.isEmpty() ? "" : ", then " + alone.size() + " alone") + ". Every process's output: " + root.relativize(runDir) + "/");
        List<TestProcess> running = new ArrayList<>();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> running.forEach(t -> t.process.descendants().forEach(ProcessHandle::destroy))));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> running.forEach(t -> t.process.destroy())));

        TestResults first = new TestResults(together, known);
        Thread tick = first.ticker();
        List<List<String>> shares = splitTests(together, known, jobs);
        List<Thread> waits = new ArrayList<>();
        for (int i = 0; i < shares.size(); i++) {
            if (shares.get(i).isEmpty()) continue;
            TestProcess t = startTests("p" + (i + 1), shares.get(i), runDir, first);
            running.add(t);
            int n = shares.get(i).size();
            Thread w = new Thread(() -> { try { t.waitAndSay(start, n); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            w.start();
            waits.add(w);
        }
        for (Thread w : waits) w.join();
        first.end(tick);
        long sideBySide = System.currentTimeMillis() - start;
        if (!alone.isEmpty()) {
            System.out.println("Now the " + alone.size() + " tests that run alone ...");
            TestResults lone = new TestResults(alone, known);
            Thread lt = lone.ticker();
            TestProcess t = startTests("alone", alone, runDir, lone);
            running.add(t);
            t.waitFor();
            lone.end(lt);
            lone.status.forEach(first.status::put);
            lone.seconds.forEach(first.seconds::put);
            lone.why.forEach(first.why::put);
            lone.where.forEach(first.where::put);
        }

        // failed, or never reached (a process ended early): once more, alone
        List<String> again = new ArrayList<>();
        for (String n : all) if (!first.status.containsKey(n) || first.status.get(n).equals("FAIL")) again.add(n);
        TestResults second = new TestResults(again, known);
        if (!again.isEmpty()) {
            System.out.println("Running " + again.size() + " test(s) once more, alone: " + String.join(" ", again));
            Thread at = second.ticker();
            TestProcess t = startTests("again", again, runDir, second);
            running.add(t);
            t.waitFor();
            second.end(at);
        }

        // the summary
        List<String> passed = new ArrayList<>(), failed = new ArrayList<>(), skipped = new ArrayList<>(), busy = new ArrayList<>();
        for (String n : all) {
            String k = again.contains(n) ? second.status.get(n) : first.status.get(n);
            if ("PASS".equals(k)) { passed.add(n); if (again.contains(n)) busy.add(n); }
            else if ("SKIP".equals(k)) skipped.add(n);
            else failed.add(n);
        }
        long took = System.currentTimeMillis() - start;
        saveTimes(known, first, second, together, jobs, sideBySide, settings);
        for (TestProcess t : running) clearTree(runDir.resolve(t.label).resolve("tmp"));
        double oneByOne = all.stream().mapToDouble(n -> known.getOrDefault(n, 0.0)).sum();
        System.out.println();
        System.out.println(all.size() + " tests in " + duration(took / 1000.0) + " (" + jobs + " processes side by side"
                + (oneByOne > 600 ? "; one after another they take about " + duration(oneByOne) : "") + ")");
        System.out.println("  PASS " + passed.size() + "   FAIL " + failed.size() + "   SKIP " + skipped.size());
        if (!skipped.isEmpty()) System.out.println("Skipped (a private deck they need is not here): " + String.join(" ", skipped));
        if (!busy.isEmpty()) System.out.println("Passed only when run again alone (they fail with the computer busy): " + String.join(" ", busy));
        for (String n : failed) {
            String why = second.why.getOrDefault(n, second.status.containsKey(n) ? "" : "the test process ended before it");
            System.out.println("FAIL " + n + ": " + cut(why, 200) + "   (output: " + root.relativize(runDir.resolve(second.where.getOrDefault(n, "again")).resolve("tests.log")) + ")");
        }
        if (!failed.isEmpty()) System.out.println("FAILED TESTS: " + String.join(" ", failed));
        System.out.println(failed.isEmpty() ? (skipped.isEmpty() ? "ALL LIVE TESTS PASSED" : "NO TEST FAILED (" + skipped.size() + " skipped)")
                : failed.size() + " LIVE TEST(S) FAILED");
        return failed.isEmpty() ? 0 : 1;
    }

    /**
     * Keeps each test's time for the next split, as if it had run alone: times measured side by side are divided by how much
     * slower the tests ran (compared with the times already known), which is also kept, for the estimates of the question.
     */
    static void saveTimes(java.util.Map<String, Double> known, TestResults first, TestResults second, List<String> together, int jobs,
                          long sideBySideMillis, java.util.Properties settings) throws IOException {
        double measured = 0, before = 0;
        for (String n : together) {
            Double s = first.seconds.get(n), k = known.get(n);
            if (s != null && k != null && !second.status.containsKey(n)) { measured += s; before += k; }
        }
        double slower = before > 60 && measured > 0 ? measured / before : 1;
        java.util.Map<String, Double> next = new java.util.HashMap<>(known);
        first.seconds.forEach((n, s) -> next.put(n, together.contains(n) ? s / slower : s));
        second.seconds.forEach(next::put);   // run alone: as they are
        writeDurations(next);
        if (before > 600) {   // enough of a run to learn from
            settings.setProperty("slowdown." + jobs, String.format(java.util.Locale.ROOT, "%.3f", slower));
            writeProperties(testSettingsFile(), settings, "How many test processes run side by side (java bridge/Launcher.java test). jobs = light | medium | max | a number. Delete this file to be asked again.");
        }
    }

    static java.util.Properties readProperties(Path f) {
        java.util.Properties p = new java.util.Properties();
        if (Files.isRegularFile(f)) {
            try (java.io.Reader r = Files.newBufferedReader(f)) { p.load(r); } catch (IOException e) { /* start again */ }
        }
        return p;
    }

    static void writeProperties(Path f, java.util.Properties p, String comment) throws IOException {
        Files.createDirectories(f.getParent());
        try (java.io.Writer w = Files.newBufferedWriter(f)) { p.store(w, comment); }
    }

    static void clearTree(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException e) { /* still open: left */ } });
        } catch (IOException e) { /* left as it is */ }
    }

    static int live(List<String> flags) throws Exception {
        if (!buildBridge()) return 1;
        List<String> cmd = javaCommand("mtgar.bridge.LiveGame");
        if (!flags.contains("--decks")) cmd.addAll(List.of("--decks", root.resolve("engine/decks").toString()));
        if (!flags.contains("--page")) cmd.addAll(List.of("--page", root.resolve("bridge/web/window.html").toString()));
        for (int i = 0; i < flags.size(); i++) {
            String f = flags.get(i);
            cmd.add(f);
            // file paths are relative to where you ran the launcher, but Forge runs from its own folder
            if ((f.equals("--state") || f.equals("--decks")) && i + 1 < flags.size()) {
                cmd.add(Path.of(flags.get(++i)).toAbsolutePath().toString());
            }
        }
        return new ProcessBuilder(cmd).directory(forgeCwd().toFile()).inheritIO().start().waitFor();
    }

    /** Run one of the bridge's Java tools from Forge's folder (where res/ is). */
    static int forgeTool(String mainClass, List<String> args) throws Exception {
        if (!buildBridge()) return 1;
        List<String> cmd = javaCommand(mainClass);
        cmd.addAll(args);
        return new ProcessBuilder(cmd).directory(forgeCwd().toFile()).inheritIO().start().waitFor();
    }

    /**
     * The deck tester's folders: my-decks/ (your lists) and results/ in the mtg-ar folder. Forge runs from its own
     * folder, so every path is made absolute here.
     */
    static List<String> withFolders(List<String> flags, String... more) {
        List<String> out = absolute(flags);
        if (!flags.contains("--my-decks")) out.addAll(List.of("--my-decks", root.resolve("my-decks").toString()));
        if (!flags.contains("--results")) out.addAll(List.of("--results", root.resolve("results").toString()));
        out.addAll(List.of(more));
        return out;
    }

    /** Arguments that are existing files (relative to where you ran this) become absolute paths. */
    static List<String> absolute(List<String> args) {
        List<String> out = new ArrayList<>();
        for (String a : args) {
            boolean file;
            try {
                file = !a.startsWith("--") && Files.exists(Path.of(a));
            } catch (java.nio.file.InvalidPathException e) {   // "random:UG" on Windows: not a path
                file = false;
            }
            out.add(file ? Path.of(a).toAbsolutePath().toString() : a);
        }
        return out;
    }

    /**
     * The desktop app: the deck tester's server with the app routes (TesterServer --app true, same flags as tester),
     * then http://127.0.0.1:<port>/app/ in an Edge or Chrome "app window" (no browser bars), else the default browser.
     * --open-window false = don't open a window. Stops when the server stops (close the console window).
     */
    static int app(List<String> flags) throws Exception {
        if (!buildBridge()) return 1;
        List<String> rest = new ArrayList<>(flags);
        boolean open = true;
        for (String flag : List.of("--open-window", "--open")) {   // "--open false" is accepted too (R8: it used to be ignored)
            int i = rest.indexOf(flag);
            if (i >= 0 && i + 1 < rest.size()) {
                open = Boolean.parseBoolean(rest.get(i + 1));
                rest.remove(i + 1);
                rest.remove(i);
            }
        }
        if (rest.contains("--quiet")) open = false;   // test servers never open a window
        int pi = rest.indexOf("--prefs");   // Round 9: the settings mirror; Forge runs from its own folder, so make it absolute
        if (pi >= 0 && pi + 1 < rest.size()) rest.set(pi + 1, Path.of(rest.get(pi + 1)).toAbsolutePath().toString());
        String port = rest.contains("--port") && rest.indexOf("--port") + 1 < rest.size() ? rest.get(rest.indexOf("--port") + 1) : "7778";
        String url = "http://127.0.0.1:" + port + "/app/";
        // A server already answers on this port (the app started twice, or the window was closed less than 2.5 min
        // ago): starting another one would only fail to bind the port, so open a window on the running one.
        if (open && serverAnswers(url)) {
            System.out.println("Proliferate is already running on port " + port + ": opening a window on it."
                    + " (If it is another Proliferate, e.g. the Store app, close it or use --port.)");
            openAppWindow(url, prefsFile(rest));
            return 0;
        }
        List<String> cmd = javaCommand("mtgar.bridge.TesterServer");
        cmd.addAll(withFolders(rest, "--page", root.resolve("bridge/web/tester.html").toString(), "--app", "true"));
        if (!rest.contains("--idle-exit-seconds")) cmd.addAll(List.of("--idle-exit-seconds", "150"));   // the server exits when the window has been closed a while
        Process server = new ProcessBuilder(cmd).directory(forgeCwd().toFile()).inheritIO().start();
        if (open) {
            HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
            boolean up = false;
            for (int t = 0; t < 120 && server.isAlive() && !up; t++) {   // wait (up to a minute) until the server answers
                try {
                    up = http.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.discarding()).statusCode() < 500;
                } catch (IOException e) {
                    Thread.sleep(500);
                }
            }
            if (up) openAppWindow(url, prefsFile(rest));
        }
        return server.waitFor();
    }

    /** True when something already answers url (a quick check: nothing listening fails at once). */
    static boolean serverAnswers(String url) {
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
            return http.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(5)).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode() < 500;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Where the app server mirrors the page's settings: --prefs, else prefs.json next to the decks folder (as TesterServer). */
    static Path prefsFile(List<String> flags) {
        int i = flags.indexOf("--prefs");
        if (i >= 0 && i + 1 < flags.size()) return Path.of(flags.get(i + 1)).toAbsolutePath();
        int d = flags.indexOf("--my-decks");
        Path decks = d >= 0 && d + 1 < flags.size() ? Path.of(flags.get(d + 1)).toAbsolutePath() : root.resolve("my-decks");
        return decks.getParent() == null ? decks.resolve("prefs.json") : decks.getParent().resolve("prefs.json");
    }

    /**
     * Open url as an app window: Edge, then Chrome (--app=url), else the default browser. Round 9: once the settings
     * mirror (prefsFile) exists, in the app's own profile (%LOCALAPPDATA%\Proliferate\window-profile), so the window is its
     * own browser process and the autoplay switch applies (same as ProliferateMain.Launcherless; see there).
     */
    static void openAppWindow(String url, Path prefsFile) {
        List<String> browsers = new ArrayList<>();
        if (WINDOWS) {
            for (String env : List.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")) {
                String base = System.getenv(env);
                if (base == null) continue;
                browsers.add(base + "/Microsoft/Edge/Application/msedge.exe");
            }
            for (String env : List.of("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")) {
                String base = System.getenv(env);
                if (base == null) continue;
                browsers.add(base + "/Google/Chrome/Application/chrome.exe");
            }
        } else {
            browsers.addAll(List.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
                    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                    "/usr/bin/microsoft-edge", "/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser"));
        }
        for (String b : browsers) {
            if (!Files.isRegularFile(Path.of(b))) continue;
            try {
                List<String> cmd = new ArrayList<>(List.of(b, "--app=" + url, "--window-size=1440,900", "--autoplay-policy=no-user-gesture-required"));
                String local = System.getenv("LOCALAPPDATA");
                if (local != null && !local.isBlank() && prefsFile != null && Files.isRegularFile(prefsFile)
                        && System.getenv("PROLIFERATE_SHARED_PROFILE") == null) {
                    cmd.add("--user-data-dir=" + Path.of(local, "Proliferate", "window-profile"));
                    cmd.addAll(List.of("--no-first-run", "--no-default-browser-check", "--disable-sync", "--disable-background-mode",
                            "--disable-features=msEdgeWelcomePage,msImplicitSignin,SigninIntercept"));
                }
                new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                System.out.println("Opened the app window (" + Path.of(b).getFileName() + "): " + url);
                return;
            } catch (IOException e) {
                // try the next browser
            }
        }
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(URI.create(url));
                System.out.println("Opened the app in the default browser: " + url);   // app.bat waits for an "Opened" line
                return;
            }
        } catch (Exception | Error e) {
            // no desktop: fall through
        }
        System.out.println("Open " + url + " in your browser.");
    }

    /**
     * Card updates (bridge/src/mtgar/bridge/CardSync.java): check Forge's GitHub for new/changed card scripts, then
     * download, validate against this engine and install them (backup in engine/forge/forge-run/backups/cards-*).
     * The update runs in its own Java process (it loads Forge to validate, which keeps the card zip open), so the
     * staged files are moved into place by a second short process afterwards (or at the app's next start).
     */
    static int updateCards(List<String> flags) throws Exception {
        int code = forgeTool("mtgar.bridge.CardSync", flags);
        if (flags.contains("--check-only") || flags.contains("--status")) return code;
        List<String> cmd = javaCommand("mtgar.bridge.CardSync");
        cmd.add("--apply-pending");
        int applied = new ProcessBuilder(cmd).directory(forgeCwd().toFile()).inheritIO().start().waitFor();
        if (applied != 0) System.out.println("The new card files are staged and go in when the app next starts (close the app first).");
        return code;
    }

    static int client(List<String> flags) throws Exception {
        if (!buildBridge()) return 1;
        List<String> cmd = javaCommand("mtgar.bridge.Client");
        cmd.addAll(flags);
        return new ProcessBuilder(cmd).inheritIO().start().waitFor();
    }

    /** "java -cp bridge/build;forge.jar <mainClass>" using the same Java that runs this launcher. */
    static List<String> javaCommand(String mainClass) throws IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", WINDOWS ? "java.exe" : "java").toString();
        String cp = buildDir() + File.pathSeparator + forgeJar();
        return new ArrayList<>(List.of(java, "-Xmx4096m", "-Dio.netty.tryReflectionSetAccessible=true",
                "-Dfile.encoding=UTF-8", "-cp", cp, mainClass));
    }

    // ------------------------------------------------------------------ fast startup

    /**
     * Forge reads ~35,000 small card files at every start (slow on Windows: the virus scanner checks each one).
     * Forge's own release builds solve this with res/cardsfolder/cardsfolder.zip, which Forge's CardStorageReader
     * reads instead (it reads loose .txt files too, so the zip must sit in a folder WITHOUT them). So, once, we
     * build that release-style folder: engine/forge/forge-run/ = a copy of forge-gui/res, but with the card
     * scripts and token scripts each packed into one cardsfolder.zip. Forge then runs from there.
     * Same files, same content, nothing in Forge changed. Rebuilt automatically when the Forge commit changes.
     */
    static Path packCards() throws IOException {
        Path run = forge.resolve("forge-run");
        Path marker = run.resolve("PACKED_FROM.txt");
        String commit = capture(List.of("git", "rev-parse", "HEAD"), forge);
        if (Files.exists(marker) && Files.readString(marker).startsWith(commit + "\n")) {   // already done
            try {
                writeCardList();   // 0.3.3: every time: it also follows card-files-before.txt, which GitHub's cache of this folder knows nothing of
            } catch (IOException e) {   // another build has it open: packed-check says so if it matters
                System.out.println("Could not write res/" + CARD_LIST + " (" + e.getMessage() + ").");
            }
            return run;
        }
        System.out.println("\n== One time: packing Forge's card files into zips for a fast start (a minute or two) ...");
        long start = System.currentTimeMillis();
        Path gui = forge.resolve("forge-gui"), res = gui.resolve("res");
        Files.deleteIfExists(marker);
        // 0.3.3: packed afresh, no card update is in these zips (0.3.2 shipped such a record: updates were held back). It says so
        // instead of missing: unzipped over 0.3.2 it replaces that one's.
        Files.createDirectories(run.resolve("res"));
        Files.writeString(run.resolve("res").resolve(CARD_RECORD), packedRecord());
        // a) everything in res/ except the card and token scripts (and Forge's separate Adventure game, unused here)
        int copied = 0;
        try (Stream<Path> files = Files.walk(res)) {
            for (Path f : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String rel = res.relativize(f).toString().replace('\\', '/');
                if (rel.startsWith("cardsfolder/") || rel.startsWith("tokenscripts/") || rel.startsWith("adventure/")) continue;
                Path to = run.resolve("res").resolve(rel);
                // already copied earlier: same bytes (2026-12-17: it compared sizes only, so a same-size edit of a res
                // file, e.g. one name swapped in a format's ban list, never reached forge-run)
                if (Files.exists(to) && Files.size(to) == Files.size(f) && Files.mismatch(to, f) == -1L) continue;
                Files.createDirectories(to.getParent());
                Files.copy(f, to, StandardCopyOption.REPLACE_EXISTING);
                copied++;
            }
        }
        // b) the two zips, the same way Forge's installer builds them (fast compression)
        int cards = zipTxtFiles(res.resolve("cardsfolder"), run.resolve("res/cardsfolder/cardsfolder.zip"));
        int tokens = zipTxtFiles(res.resolve("tokenscripts"), run.resolve("res/tokenscripts/cardsfolder.zip"));
        Files.writeString(marker, commit + "\n" + cards + " card scripts, " + tokens + " token scripts\n");
        writeCardList();   // 0.3.3
        System.out.printf("   packed %d card + %d token scripts, copied %d other files in %d s%n",
                cards, tokens, copied, (System.currentTimeMillis() - start) / 1000);
        return run;
    }

    /** Put every .txt file under dir into zip (paths relative to dir). Returns how many. */
    static int zipTxtFiles(Path dir, Path zip) throws IOException {
        Files.createDirectories(zip.getParent());
        Path tmp = zip.resolveSibling(zip.getFileName() + ".tmp");
        int n = 0;
        try (Stream<Path> files = Files.walk(dir);
             java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmp))) {
            out.setLevel(1);
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".txt")).sorted()::iterator) {
                out.putNextEntry(new ZipEntry(dir.relativize(f).toString().replace('\\', '/')));
                Files.copy(f, out);
                out.closeEntry();
                n++;
            }
        }
        Files.move(tmp, zip, StandardCopyOption.REPLACE_EXISTING);
        return n;
    }

    /** The folder Forge runs from: the packed one (built on first use), or forge-gui if packing failed. */
    static Path forgeCwd() {
        try {
            return packCards();
        } catch (IOException e) {
            System.out.println("Could not pack the card files (" + e.getMessage() + "); starting the slow way.");
            return forge.resolve("forge-gui");
        }
    }

    // ------------------------------------------------------------------ helpers

    static int run(List<String> cmd, Path dir, boolean quiet) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile());
            pb.environment().put("JAVA_HOME", System.getProperty("java.home"));   // Maven needs this
            if (quiet) pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
            else pb.inheritIO();
            return pb.start().waitFor();
        } catch (IOException | InterruptedException e) {
            if (!quiet) System.out.println("Could not run " + cmd.get(0) + ": " + e.getMessage());
            return -1;
        }
    }

    static String capture(List<String> cmd, Path dir) {
        try {
            Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                String out = new String(in.readAllBytes()).trim();
                return p.waitFor() == 0 ? out : null;
            }
        } catch (IOException | InterruptedException e) {
            return null;
        }
    }
}
