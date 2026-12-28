// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameType;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import forge.util.MyRandom;

/**
 * EXPERIMENT (try/server-host): can another process play the same game again from the seed and the players' answers?
 *   record FILE SEED PEOPLE TURNS     PEOPLE scripted people and 4 - PEOPLE of Forge's AIs; every answer goes to FILE with a line about the whole board before it
 *   replay FILE                       the same decks and seed, the people's answers from FILE (the AIs think again): says where the first difference is
 */
public final class ReplayTry {
    static final List<JsonObject> LOG = new ArrayList<>();
    static int at = 0, turns, people;
    static boolean replay;
    static String differs = null;
    static long started, firstAsk;
    static volatile boolean end;
    static final Map<Integer, Long> TURN_AT = new java.util.TreeMap<>();

    /** Everything the rules know about the table that is easy to say, and how often the dice were asked so far. */
    static String board(Game g) {
        StringBuilder b = new StringBuilder();
        b.append(g.getPhaseHandler().getTurn()).append(' ').append(g.getPhaseHandler().getPhase()).append(" dice ").append(MyRandom.callCount()).append(" stack ").append(g.getStack().size());
        for (Player p : g.getRegisteredPlayers()) {
            b.append("\n").append(p.getName()).append(' ').append(p.getLife()).append(' ').append(p.getPoisonCounters()).append(p.hasLost() ? " out" : "");
            for (ZoneType z : List.of(ZoneType.Hand, ZoneType.Library, ZoneType.Battlefield, ZoneType.Graveyard, ZoneType.Exile, ZoneType.Command)) {
                b.append("\n ").append(z).append(':');
                for (Card c : p.getCardsIn(z)) {
                    b.append(' ').append(c.getId()).append('=').append(c.getName());
                    if (z == ZoneType.Battlefield) b.append(c.isTapped() ? " T" : "").append(' ').append(c.getNetPower()).append('/').append(c.getNetToughness()).append(" d").append(c.getDamage()).append(c.getCounters());
                    b.append(';');
                }
            }
            for (Card c : p.getCommanders()) for (Player q : g.getRegisteredPlayers()) { int d = q.getCommanderDamage(c); if (d > 0) b.append("\n cmd ").append(q.getName()).append(' ').append(d); }
        }
        return b.toString();
    }

    static final class Person implements Channel {
        final int seat;
        final FriendsSoak.Mind mind;
        JsonObject asked;
        boolean told;
        int errors;
        Person(int seat, long seed) { this.seat = seat; mind = new FriendsSoak.Mind(seed); }

        @Override public void send(JsonObject m) {
            String t = ScriptPolicy.str(m, "type");
            if ("decision".equals(t)) { asked = m; errors = 0; }
            if ("error".equals(t)) errors++;
        }

        @Override public JsonObject takeSaid() { return null; }

        @Override public JsonObject receive() {
            JsonObject q = asked;
            Game g = ViewJson.lastViewedGame();
            if (q == null || g == null) throw new IllegalStateException("asked without a board");
            if (firstAsk == 0) firstAsk = System.nanoTime();
            int turn = g.getPhaseHandler().getTurn();
            TURN_AT.putIfAbsent(turn, System.nanoTime());
            if (turn >= turns || end) { end = true; if (!g.isGameOver()) g.setGameOver(forge.game.GameEndReason.Draw); return JsonParser.parseString("{\"concede\":true}").getAsJsonObject(); }
            String now = board(g), about = seat + " " + ScriptPolicy.str(q, "kind") + " " + q.get("seq") + " " + (q.has("options") ? q.getAsJsonArray("options").size() : 0);
            if (replay && differs == null) {
                if (at >= LOG.size()) { differs = "more questions than recorded: " + about; return concede(g); }
                JsonObject r = LOG.get(at++);
                if (!about.equals(ScriptPolicy.str(r, "about")) || !now.equals(ScriptPolicy.str(r, "board"))) {
                    String[] a = (ScriptPolicy.str(r, "about") + "\n" + ScriptPolicy.str(r, "board")).split("\n"), b = (about + "\n" + now).split("\n");
                    StringBuilder d = new StringBuilder();
                    for (int i = 0; i < Math.max(a.length, b.length); i++) { String x = i < a.length ? a[i] : "-", y = i < b.length ? b[i] : "-"; if (!x.equals(y)) d.append("\n   was ").append(cut(x, y)).append("\n   is  ").append(cut(y, x)); }
                    differs = "answer " + at + " of " + LOG.size() + ", turn " + turn + d;
                    return concede(g);
                }
                return r.getAsJsonObject("answer").deepCopy();
            }
            JsonObject a;
            try { a = mind.decide(q); } catch (RuntimeException e) { a = ScriptPolicy.choose(q, List.of(0)); }
            if (a == null || a.has("concede") || a.has("undo") && Boolean.getBoolean("try.noundo")) a = ScriptPolicy.choose(q, List.of(0));
            if (errors > 4) { List<Integer> c = new ArrayList<>(); for (int i = 0; i < (q.has("min") ? q.get("min").getAsInt() : 1); i++) c.add(i); a = ScriptPolicy.choose(q, c); }
            if (!told) { told = true; a.add("smartStops", JsonParser.parseString("{\"enabled\":true,\"myStops\":[\"MAIN1\",\"MAIN2\"],\"theirStops\":[],\"stopWhenTargeted\":true,\"stopWhenAttacked\":true,\"aiPaceMs\":0,\"animSpeed\":0}")); }
            JsonObject r = new JsonObject();
            r.addProperty("about", about);
            r.addProperty("board", now);
            r.add("answer", a.deepCopy());
            LOG.add(r);
            return a;
        }

        private JsonObject concede(Game g) { end = true; if (!g.isGameOver()) g.setGameOver(forge.game.GameEndReason.Draw); return JsonParser.parseString("{\"concede\":true}").getAsJsonObject(); }
        private static String cut(String x, String y) { int i = 0; while (i < x.length() && i < y.length() && x.charAt(i) == y.charAt(i)) i++; int f = Math.max(0, i - 60); return x.substring(0, Math.min(20, x.length())) + " ... " + x.substring(f, Math.min(x.length(), f + 160)); }
    }

    public static void main(String[] args) throws Exception {
        PrintStream out = System.out;
        replay = args[0].equals("replay");
        Path file = Path.of(args[1]);
        long seed;
        if (replay) {
            List<String> lines = Files.readAllLines(file);
            JsonObject h = JsonParser.parseString(lines.get(0)).getAsJsonObject();
            seed = h.get("seed").getAsLong(); people = h.get("people").getAsInt(); turns = h.get("turns").getAsInt();
            for (String l : lines.subList(1, lines.size())) LOG.add(JsonParser.parseString(l).getAsJsonObject());
        } else { seed = Long.parseLong(args[2]); people = Integer.parseInt(args[3]); turns = Integer.parseInt(args[4]); }
        LiveGame.initForge();
        List<String> precons = new ArrayList<>(LiveGame.preconNames());
        java.util.Collections.sort(precons);
        Random r = new Random(seed);
        List<LiveGame.Seat> seats = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Deck d = DeckImport.readDck(new java.io.File(LiveGame.PRECONS, precons.get(r.nextInt(precons.size())) + ".dck"));
            seats.add(new LiveGame.Seat(i < people ? FriendsSoak.FRIENDS[i] : "Robot" + i, d.getName(), i < people ? new Person(i, seed * 10 + i) : null, d));
        }
        started = System.nanoTime();
        JsonObject res = LiveGame.play(".", seats, seed, null, GameType.Commander, 0, 0, new Shortcuts.Options(false, false, 2, false), AiStyles.Setup.NONE, null);
        long ms = (System.nanoTime() - firstAsk) / 1_000_000;
        if (!replay) {
            JsonObject h = new JsonObject();
            h.addProperty("seed", seed); h.addProperty("people", people); h.addProperty("turns", turns);
            StringBuilder b = new StringBuilder(h + "\n");
            for (JsonObject o : LOG) b.append(o).append('\n');
            Files.writeString(file, b, StandardCharsets.UTF_8);
        }
        StringBuilder t = new StringBuilder();
        for (int n : new int[] {15, 30, 45, 60, 90}) if (TURN_AT.containsKey(n)) t.append(" turn ").append(n).append(" after ").append((TURN_AT.get(n) - firstAsk) / 1_000_000).append(" ms;");
        out.println((replay ? "REPLAY" : "RECORD") + " seed " + seed + ", people " + people + ", turns " + res.get("turns") + ", answers " + (replay ? at + " of " + LOG.size() : LOG.size() + "") + ", " + ms + " ms;" + t
                + (replay ? differs == null && at == LOG.size() ? " SAME" : " DIFFERS at " + differs : ""));
        System.exit(0);
    }
}
