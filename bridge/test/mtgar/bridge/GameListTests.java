// mtg-ar bridge tests. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Test vs AI's "Game by game" list (summary.json "gameList", report.md). Registered in LiveTests.
 *   gameByGame   every game names the decks you played against, how it went for you (won, likely win, lost with how,
 *                draw, failed), the winning deck and the round; the results agree with the Won / Lost / Draw tiles;
 *                report.md has the table; a run longer than GAME_LIST_MAX lists the first ones and says so
 */
final class GameListTests {
    private GameListTests() {}

    private static DeckTester.GameRecord game(int n, List<String> decks, int winner, boolean timeout, boolean early,
                                              String[] how, Integer[] lost, String error) {
        return new DeckTester.GameRecord(n, n, decks, winner, 40, timeout, Arrays.asList(how), Arrays.asList(lost),
                List.of(), error, new JsonObject(), "", 1.0, false, early);
    }

    static void gameByGame() throws Exception {
        DeckTester.Config cfg = new DeckTester.Config();
        cfg.seats.addAll(List.of("mine.txt", "random:mine", "random"));
        cfg.results = Files.createTempDirectory("game-list").toString();
        List<DeckTester.GameRecord> recs = new ArrayList<>();
        recs.add(game(1, List.of("Mine", "Etali", "Ahoy Mateys"), 0, false, false,
                new String[] { null, "combat damage", "combat damage" }, new Integer[] { null, 30, 35 }, null));
        recs.add(game(2, List.of("Mine", "Krenko", "Vampiric Bloodline"), 2, false, false,
                new String[] { "poison", "combat damage", null }, new Integer[] { 24, 33, null }, null));
        recs.add(game(3, List.of("Mine", "Etali", "Hail, Caesar"), -1, true, false,
                new String[] { "timeout/draw", "timeout/draw", "timeout/draw" }, new Integer[] { null, null, null }, null));
        recs.add(game(4, List.of("Mine", "Krenko", "Ahoy Mateys"), 0, false, true,
                new String[] { null, "behind at early end", "behind at early end" }, new Integer[] { null, null, null }, null));
        recs.add(game(5, List.of("Mine", "Etali", "?"), -1, false, false,
                new String[] { "error", "error", "error" }, new Integer[] { null, null, null }, "java.lang.IllegalStateException: test"));
        JsonObject s = Report.write(cfg, recs, 1000);
        JsonArray list = s.getAsJsonArray("gameList");
        System.out.println("  " + list);
        LiveTests.check(list.size() == 5 && !s.has("gameListCut"), "every game is listed, the failed one too: " + list.size());
        JsonObject g1 = list.get(0).getAsJsonObject(), g2 = list.get(1).getAsJsonObject(), g3 = list.get(2).getAsJsonObject(),
                g4 = list.get(3).getAsJsonObject(), g5 = list.get(4).getAsJsonObject();
        LiveTests.check(g1.get("game").getAsInt() == 1 && g1.getAsJsonArray("opponents").toString().equals("[\"Etali\",\"Ahoy Mateys\"]"),
                "game 1 names the decks you played against: " + g1);
        LiveTests.check("won".equals(g1.get("result").getAsString()) && "Mine".equals(g1.get("winner").getAsString()) && !g1.has("how"), "game 1: won: " + g1);
        LiveTests.check("lost".equals(g2.get("result").getAsString()) && "Vampiric Bloodline".equals(g2.get("winner").getAsString())
                && "poison".equals(g2.get("how").getAsString()) && g2.get("round").getAsInt() == Report.round(24, 3), "game 2: lost to poison, round of your loss: " + g2);
        LiveTests.check("draw".equals(g3.get("result").getAsString()) && g3.get("winner").isJsonNull() && !g3.has("how"),
                "game 3: a draw, no winner, no \"timeout/draw\" repeated: " + g3);
        LiveTests.check("likely win".equals(g4.get("result").getAsString()), "game 4: a likely win (early end): " + g4);
        LiveTests.check("error".equals(g5.get("result").getAsString()) && !g5.has("winner"), "game 5: failed: " + g5);

        JsonObject you = s.getAsJsonObject("you");
        int won = 0, lost = 0, draw = 0;
        for (var e : list) {
            String r = e.getAsJsonObject().get("result").getAsString();
            if (r.equals("won") || r.equals("likely win")) won++;
            else if (r.equals("lost")) lost++;
            else if (r.equals("draw")) draw++;
        }
        LiveTests.check(won == you.get("wins").getAsInt() && lost == you.get("losses").getAsInt() && draw == you.get("draws").getAsInt(),
                "the list agrees with the Won / Lost / Draw tiles: " + won + "/" + lost + "/" + draw + " vs " + you);

        Path dir = Path.of(s.get("resultsDir").getAsString());
        String md = Files.readString(dir.resolve("report.md")), html = Files.readString(dir.resolve("report.html"));
        LiveTests.check(md.contains("## Game by game") && md.contains("| 2 | Krenko, Vampiric Bloodline | lost (poison) | Vampiric Bloodline |"),
                "report.md has the game-by-game table");
        LiveTests.check(html.contains("Game by game") && html.contains("Hail, Caesar"), "so does report.html");

        List<DeckTester.GameRecord> many = new ArrayList<>();
        for (int i = 1; i <= Report.GAME_LIST_MAX + 5; i++) {
            many.add(game(i, List.of("Mine", "Etali", "Ahoy Mateys"), 0, false, false,
                    new String[] { null, "combat damage", "combat damage" }, new Integer[] { null, 30, 35 }, null));
        }
        JsonObject big = Report.write(cfg, many, 1000);
        LiveTests.check(big.getAsJsonArray("gameList").size() == Report.GAME_LIST_MAX && big.get("gameListCut").getAsBoolean(),
                "a longer run lists the first " + Report.GAME_LIST_MAX + " games and says so");
        LiveTests.check(Files.readString(Path.of(big.get("resultsDir").getAsString()).resolve("report.md")).contains("all in games.csv"),
                "report.md says where the rest are");
    }
}
