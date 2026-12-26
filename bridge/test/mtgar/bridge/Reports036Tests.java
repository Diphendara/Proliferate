// Proliferate tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** 0.3.6, player reports. Each entry of TESTS: name, "always" or "named" (runs only when named). */
final class Reports036Tests {
    private Reports036Tests() {}

    static final String[][] TESTS = { { "attackSaysWhyNot", "always" }, { "payNumberNotKnownYet", "always" }, { "sameCardTwoGraveyards", "always" }, { "deckForeignNames", "always" }, { "noIsNotCancel", "always" } };

    static void run(String name) throws Exception {
        switch (name) {
            case "attackSaysWhyNot" -> attackSaysWhyNot();
            case "payNumberNotKnownYet" -> payNumberNotKnownYet();
            case "sameCardTwoGraveyards" -> sameCardTwoGraveyards();
            case "deckForeignNames" -> deckForeignNames();
            case "noIsNotCancel" -> noIsNotCancel();
            default -> throw new IllegalArgumentException("no such test " + name);
        }
    }

    /** What the attack question says about creatures that can't attack somebody: "Hill Giant > Rival1: reason". */
    private static List<String> whyNot(JsonObject d) {
        List<String> out = new ArrayList<>();
        if (d != null && d.has("cantAttack")) for (JsonElement e : d.getAsJsonArray("cantAttack")) {
            JsonObject o = e.getAsJsonObject();
            out.add(ScriptPolicy.str(o, "name") + " > " + ScriptPolicy.str(o, "defender") + ": " + ScriptPolicy.str(o, "by"));
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static JsonObject attack(String cast, String... lines) throws Exception {
        JsonObject[] asked = { null };
        HuntStopsTests.Seat you = new HuntStopsTests.Seat("{'autoEndTurn':true}", d -> {
            if (BoardsQaTests.is(d, "attack") && asked[0] == null) { asked[0] = d.deepCopy(); asked[0].remove("state"); System.out.println("  attack: " + asked[0]); }
            return null;
        });
        HuntStopsTests.go(HuntStopsTests.board(4, lines), null, forge.game.GameType.Constructed, cast == null ? 1 : 2, you, HuntStopsTests.bot(), HuntStopsTests.bot(),
                cast == null ? HuntStopsTests.bot() : HuntStopsTests.bot(cast));
        return asked[0];
    }

    /** fb-0244: "my creatures were not allowed to attack a player but there was nowhere in the played cards anything that was blocking them". */
    static void attackSaysWhyNot() throws Exception {
        // a spell of the turn before, nothing of it in play
        List<String> spell = whyNot(attack("Chronomantic Escape", "activeplayer=p3", "p0battlefield=Island;Hill Giant", "p3battlefield=" + BoardsQaTests.many("Plains", 6), "p3hand=Chronomantic Escape"));
        LiveTests.check(spell.equals(List.of("Hill Giant > Rival2: Chronomantic Escape")), "a spell that has left the table is named: " + spell);
        List<String> card = whyNot(attack(null, "p0battlefield=Island;Hill Giant;Grizzly Bears|Tapped", "p2battlefield=Plains;Blazing Archon"));
        LiveTests.check(card.equals(List.of("Hill Giant > Rival1: Rival1's Blazing Archon")), "a card in play is named with its owner, a tapped creature isn't listed: " + card);
        JsonObject free = attack(null, "p0battlefield=Island;Hill Giant");
        LiveTests.check(free != null && !free.has("cantAttack"), "nothing in the way: nothing is said");
    }

    /** You cast the card at the opponent (or the first thing asked for); everything asked after it: "kind | question". Then the opponent's life. */
    private static List<String> cast(String card, String... lines) throws Exception {
        List<String> asked = new ArrayList<>();
        boolean[] cast = { false };
        BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> {
            if (BoardsQaTests.turn(d) >= 2) return BoardsQaTests.concede();
            if (BoardsQaTests.is(d, "priority")) {
                int c = cast[0] ? -1 : BoardsQaTests.opt(d, "Cast " + card);
                if (c < 0) return null;
                cast[0] = true;
                return BoardsQaTests.pick(d, c);
            }
            if (!cast[0]) return null;
            StringBuilder groups = new StringBuilder();
            for (JsonElement e : d.getAsJsonArray("options")) if (e.getAsJsonObject().has("group")) groups.append(ScriptPolicy.str(e.getAsJsonObject(), "group")).append("; ");
            asked.add(ScriptPolicy.str(d, "kind") + " | " + ScriptPolicy.str(d, "prompt").replaceAll("\\s+", " ") + (groups.length() == 0 ? "" : " | " + groups));
            if (BoardsQaTests.is(d, "number")) return BoardsQaTests.number(d, 2);
            int at = BoardsQaTests.opt(d, "Opponent");
            return BoardsQaTests.is(d, "target") && at >= 0 ? BoardsQaTests.pick(d, at) : null;
        });
        BoardsQaTests.play(BigNumberTests.board(lines), 30, new BoardsQaTests.S("You", you), new BoardsQaTests.S("Opponent", null));
        asked.add("life " + BoardsQaTests.player(you.lastState, "Opponent").get("life"));
        System.out.println("  " + card + ": " + asked);
        return asked;
    }

    private static String pay(List<String> asked) { for (String s : asked) if (s.startsWith("payMana")) return s; return ""; }

    private static String[] mine(String hand, String field) {
        return new String[] { "turn=1", "activeplayer=p0", "activephase=MAIN1", "p0life=40", "p1life=40", "p0hand=" + hand, "p0battlefield=" + field,
                "p0library=" + BoardsQaTests.many("Mountain", 9), "p1library=" + BoardsQaTests.many("Forest", 9) };
    }

    /** fb-0368 (issue 33): Fling's payment said "Fling deals 0 damage", because the creature is sacrificed after the mana. */
    static void payNumberNotKnownYet() throws Exception {
        for (String c : new String[] { "Fling", "Kazuul's Fury" }) {
            List<String> a = cast(c, mine(c, "Craw Wurm;" + BoardsQaTests.many("Mountain", 4)));
            LiveTests.check(pay(a).contains(c + " deals damage equal to the sacrificed creature's power to any target. Target: Opponent. Pay Mana Cost: {"), c + ": the card's own words and the target: " + pay(a));
            LiveTests.check(a.contains("life 34"), c + ": 6 damage lands: " + a);
        }
        String colours = pay(cast("Radiant Flames", mine("Radiant Flames", "Mountain;Forest;Island;Swamp")));
        LiveTests.check(colours.contains("deals X damage to each creature, where X is the number of colors"), "a number from the mana spent: " + colours);
        // what is known stays: a plain number, X chosen before the payment
        String bolt = pay(cast("Lightning Bolt", mine("Lightning Bolt", BoardsQaTests.many("Mountain", 4))));
        LiveTests.check(bolt.contains("Lightning Bolt deals 3 damage to Opponent. Pay Mana Cost"), "a plain number stays: " + bolt);
        String x = pay(cast("Blaze", mine("Blaze", BoardsQaTests.many("Mountain", 4))));
        LiveTests.check(x.contains("deals 2 damage to Opponent"), "a chosen X stays: " + x);
    }

    /** fb-0370: a shock land asks Yes / No; Forge's "Cancel" at an offer is marked as a no, the one that takes a spell back is not. */
    static void noIsNotCancel() throws Exception {
        java.util.Map<String, String> seen = new java.util.LinkedHashMap<>();
        for (String c : List.of("Steam Vents", "Port Town", "Shock")) {
            boolean[] on = { false };
            BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> {
                if (BoardsQaTests.is(d, "priority") && !on[0]) {
                    int i = BoardsQaTests.opt(d, (c.equals("Shock") ? "Cast " : "Play ") + c);
                    if (i >= 0) { on[0] = true; return BoardsQaTests.pick(d, i); }
                    return null;
                }
                if (!on[0]) return null;
                StringBuilder b = new StringBuilder();
                for (JsonElement e : d.getAsJsonArray("options")) {
                    JsonObject o = e.getAsJsonObject();
                    if (o.has("button")) b.append(ScriptPolicy.str(o, "label")).append(o.has("declines") ? "=no " : " ");
                }
                seen.putIfAbsent(c, b.toString().trim());
                return BoardsQaTests.concede();
            });
            BoardsQaTests.play(BigNumberTests.board("p0life=40", "p1life=40", "p0hand=" + c + ";Island", "p0battlefield=Mountain;Memnite", "p1battlefield=Grizzly Bears"), 30, new BoardsQaTests.S("You", you), new BoardsQaTests.S("Opponent", null));
        }
        LiveTests.check(seen.toString().equals("{Steam Vents=Yes No, Port Town=Cancel=no, Shock=Cancel}"), "the words of a no: " + seen);
    }

    /** fb-0374: a deck list in another language: the cards by their set and number, in every way a list writes them. */
    static void deckForeignNames() {
        JsonObject req = new JsonObject();
        req.addProperty("format", "commander");
        req.addProperty("text", "Commander\n1 Atraxa, Praetors' Voice\nDeck\n1 Fouille du Cellier (CLB) 47\n1 Fouille du Cellier (CLB) #47\n1 [M11:239] \u6CBC\u6CFD\n1 \u6CBC\u6CFD|M11|[239]\n1 Fouille du Cellier\n94 Plains\n");
        List<String> got = new ArrayList<>();
        for (JsonElement e : TesterServer.check(req).getAsJsonArray("lines")) {
            JsonObject o = e.getAsJsonObject();
            String n = o.has("name") ? o.get("name").getAsString() + " " + o.get("set").getAsString() + " " + o.get("number").getAsString() : "?";
            if (!n.startsWith("Atraxa") && !n.startsWith("Plains")) got.add(n);
        }
        LiveTests.check(got.equals(List.of("Undercellar Sweep CLB 47", "Undercellar Sweep CLB 47", "Swamp M11 239", "Swamp M11 239", "?")), "found by set and number: " + got);
    }

    /** fb-0356: the same card in two players' graveyards was one tile, "Grizzly Bears x2", and nobody could say whose was taken. */
    static void sameCardTwoGraveyards() throws Exception {
        String[] all = java.util.Arrays.copyOf(mine("Cemetery Gatekeeper", BoardsQaTests.many("Mountain", 2)), 11);
        all[9] = "p0graveyard=Grizzly Bears;Grizzly Bears";
        all[10] = "p1graveyard=Grizzly Bears;Grizzly Bears";
        String t = "";
        for (String s : cast("Cemetery Gatekeeper", all)) if (s.contains("g:Grizzly Bears")) t = s;
        LiveTests.check(t.endsWith("| g:Grizzly Bears; g:Grizzly Bears; g:Grizzly Bears (Opponent); g:Grizzly Bears (Opponent); "), "one tile for each player's: " + t);
    }
}
