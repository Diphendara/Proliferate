// mtg-ar bridge tests. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import com.google.gson.JsonObject;

/**
 * Test vs AI's "Random from my decks" seat ("random:mine"). Registered in LiveTests.
 *   randomMine   the pool holds only your decks that fit the format (no commander, a banned card or a file that is not a
 *                deck are left out), never the deck under test; two such seats at one table get two different decks;
 *                the start check refuses a run when no deck fits and names the seat; the report calls the seat
 *                "Random from my decks"
 */
final class RandomMineTests {
    private RandomMineTests() {}

    private static final String MOUNTAINS = "\n\nDeck\n1 Sol Ring\n98 Mountain\n";

    private static Path folder(String... nameAndText) throws Exception {
        Path dir = Files.createTempDirectory("random-mine");
        for (int i = 0; i < nameAndText.length; i += 2) Files.writeString(dir.resolve(nameAndText[i]), nameAndText[i + 1]);
        return dir;
    }

    private static DeckTester.Config config(Path dir, String... seats) {
        DeckTester.Config cfg = new DeckTester.Config();
        cfg.myDecks = dir.toString();
        cfg.commander = true;
        cfg.format = "commander";
        cfg.seats.addAll(List.of(seats));
        return cfg;
    }

    static void randomMine() throws Exception {
        Path dir = folder(
                "Tested.txt", "Commander\n1 Purphoros, God of the Forge" + MOUNTAINS,
                "Etali.txt", "Commander\n1 Etali, Primal Storm" + MOUNTAINS,
                "Krenko.txt", "Commander\n1 Krenko, Mob Boss" + MOUNTAINS,
                "No commander.txt", "Deck\n1 Sol Ring\n99 Mountain\n",
                "Banned.txt", "Commander\n1 Etali, Primal Storm\n\nDeck\n1 Black Lotus\n98 Mountain\n",
                "notes.md", "not a deck");
        DeckTester.Config cfg = config(dir, "Tested.txt", "random:mine", "random:mine", "random");
        DeckTester t = new DeckTester(cfg, new DeckTester.Progress());
        List<String> names = new ArrayList<>();
        for (String spec : t.minePool()) names.add(Path.of(spec).getFileName().toString());
        System.out.println("  pool " + names + ", left out " + cfg.mineSkipped);
        LiveTests.check(names.equals(List.of("Etali.txt", "Krenko.txt")), "the pool: your decks that fit, not the one under test: " + names);
        LiveTests.check(cfg.mineSkipped == 2, "no commander and a banned card left out: " + cfg.mineSkipped);
        LiveTests.check(DeckTester.isRandom("random:mine") && DeckTester.isRandomMine(" Random:Mine "), "random:mine is a random seat");

        Set<String> seen = new HashSet<>();
        for (long seed = 1; seed <= 20; seed++) {   // the Randoms a run's games use (DeckTester.playOne: seeds follow each other)
            String a = t.resolve("random:mine", new Random(seed * 31 + 7)).getName();
            seen.add(a);
            String b = t.resolveMine(new Random(seed * 31 + 7), List.of("Tested", a)).getName();
            LiveTests.check(!b.equals(a), "a second such seat gets another deck: " + a + " / " + b);
        }
        LiveTests.check(seen.equals(Set.of("Etali", "Krenko")), "over 20 games both decks come up: " + seen);
        LiveTests.check(TesterServer.checkSeats(cfg, "commander", new JsonObject()) == null, "the start check accepts the run");

        Path none = folder("Tested.txt", "Commander\n1 Purphoros, God of the Forge" + MOUNTAINS, "No commander.txt", "Deck\n1 Sol Ring\n99 Mountain\n");
        JsonObject out = TesterServer.checkSeats(config(none, "Tested.txt", "random", "random:mine"), "commander", new JsonObject());
        System.out.println("  no deck fits: " + out);
        LiveTests.check(out != null && out.get("error").getAsString().contains("Random from my decks") && out.get("seat").getAsInt() == 3,
                "no deck fits: refused at the start, naming the seat: " + out);

        cfg.results = Files.createTempDirectory("random-mine-report").toString();
        List<DeckTester.GameRecord> recs = List.of(
                new DeckTester.GameRecord(1, 1, List.of("Tested", "Etali", "Krenko", "Some Precon"), 0, 40, false, Arrays.asList(null, "combat damage", "combat damage", "combat damage"),
                        Arrays.asList(null, 30, 35, 38), List.of(), null, new JsonObject(), "", 1.0, false, false),
                new DeckTester.GameRecord(2, 2, List.of("Tested", "Krenko", "Etali", "Other Precon"), 1, 40, false, Arrays.asList("combat damage", null, "combat damage", "combat damage"),
                        Arrays.asList(30, null, 35, 38), List.of(), null, new JsonObject(), "", 1.0, false, false));
        JsonObject s = Report.write(cfg, recs, 1000);
        String seat2 = s.getAsJsonArray("seats").get(1).getAsJsonObject().get("deck").getAsString();
        LiveTests.check(seat2.equals("Random from my decks"), "the report names the seat: " + seat2);

        // Watch AI play it (AppServer): a seat "random:mine" plays one of your decks that fit, not one already at the table
        AppServer app = new AppServer(dir.toFile(), dir);
        var mine = new com.google.gson.JsonPrimitive("random:mine");
        Set<String> watched = new HashSet<>();
        for (int seed = 1; seed <= 20; seed++) {
            // the game start puts your deck's name in "taken" once it is read; Etali sits at the table already
            Set<String> taken = new HashSet<>(Set.of("Tested", "Etali"));
            String n = app.resolveDeck(mine, true, new Random(seed), "Rival 1", taken).getName();
            LiveTests.check(n.equals("Krenko"), "Watch: not your deck nor one already at the table: " + n);
            LiveTests.check(taken.contains("Krenko"), "Watch: the deck picked is taken for the next seat: " + taken);
            watched.add(app.resolveDeck(mine, true, new Random(seed), "Rival 2", new HashSet<>(Set.of("Tested"))).getName());
        }
        LiveTests.check(watched.equals(Set.of("Etali", "Krenko")), "Watch: only decks that fit (no commander and banned left out): " + watched);
        String why = null;
        Path empty = folder("No commander.txt", "Deck\n1 Sol Ring\n99 Mountain\n");
        try {
            new AppServer(empty.toFile(), empty).resolveDeck(mine, true, new Random(1), "Rival 1", new HashSet<>());
        } catch (IllegalArgumentException e) {
            why = e.getMessage();
        }
        LiveTests.check(why != null && why.contains("Random from my decks"), "Watch: no deck fits, a clear message: " + why);

        // the whole request, as the Deck Lab sends it: two games, both rivals "random:mine"
        TesterServer server = AiVsAiTests.serverWith(dir, Files.createTempDirectory("random-mine-results"));
        JsonObject r = server.run(com.google.gson.JsonParser.parseString("{\"deck\":\"Tested.txt\",\"opponents\":[\"random:mine\",\"random:mine\"],"
                + "\"format\":\"commander\",\"games\":2,\"maxRounds\":2,\"quiet\":true,\"source\":\"test\"}").getAsJsonObject());
        LiveTests.check(!r.has("error"), "the run starts: " + r);
        JsonObject st = AiVsAiTests.waitDone(server, 300);
        LiveTests.check("done".equals(st.get("status").getAsString()), "the run finishes: " + st.get("error"));
        JsonObject sum = st.getAsJsonObject("summary");
        LiveTests.check(sum.get("errors").getAsInt() == 0, "no game failed: " + sum.get("errors"));
        for (int i = 1; i <= 2; i++) {
            String n = sum.getAsJsonArray("seats").get(i).getAsJsonObject().get("deck").getAsString();
            LiveTests.check(Set.of("Etali", "Krenko", "Random from my decks").contains(n), "seat " + (i + 1) + " played your decks: " + n);
        }
    }
}
