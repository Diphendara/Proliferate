// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.many;

import java.util.ArrayList;
import java.util.List;

/**
 * fb-0408 (a Zuko deck and a Toph deck): what the AI does with firebending and earthbend. The AI has its own first turn.
 *   aiFireMana     mana from firebending is spent before combat ends: a card, a token, damage, a counter, a Clue; its lands stay ready
 */
final class AiBendingTests {
    private AiBendingTests() {}

    static final String[][] TESTS = { { "aiFireMana", "always" } };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "aiFireMana" -> fire(f);
            default -> throw new IllegalArgumentException("no such test " + name);
        }
        f.done();
    }

    private static AiChoiceTests.Seat board(String... more) throws Exception {
        List<String> l = new ArrayList<>(List.of("activeplayer=p1", "p1library=" + many("Mountain", 20), "p0library=" + many("Wastes", 20)));
        l.addAll(List.of(more));
        return AiChoiceTests.board(2, 2, null, l.toArray(new String[0]));
    }

    /** Times the ability of this card (not its triggers, one for each attack trigger it has) was used in the AI's own combat. */
    private static long used(AiChoiceTests.Seat s, String card, int triggers) {
        synchronized (s.log) { return s.log.stream().filter(l -> l.startsWith("CAST Opponent " + card) && l.contains("COMBAT_") && !l.contains("COMBAT_BEGIN")).count() - triggers; }
    }

    /** The same board without the switch, and with it. */
    private static void fire(AiChoiceTests.Findings f, String card, int triggers, int before, int after, String what, String... board) throws Exception {
        try {
            forge.ai.SmartAi.test = (p, piece) -> !forge.ai.SmartAi.BENDING.equals(piece) && !forge.ai.SmartAi.TARGET.equals(piece);
            long old = used(board(board), card, triggers);
            f.check(before < 0 || old == before, "before: " + what + ": " + old);
        } finally { forge.ai.SmartAi.test = null; }
        long now = used(board(board), card, triggers);
        f.check(now == after, what + ": " + now);
    }

    private static void fire(AiChoiceTests.Findings f) throws Exception {
        fire(f, "Zuko, Exiled Prince", 1, -1, 1, "Zuko, Exiled Prince: three red mana for the top card", "p1battlefield=Zuko, Exiled Prince");
        fire(f, "Loyal Fire Sage", 1, 0, 1, "five mana from three attackers: an Ally", "p1battlefield=Rough Rhino Cavalry;Loyal Fire Sage;Zhao, Ruthless Admiral");
        fire(f, "Fire Sages", 1, 0, 1, "Fire Sages: a counter", "p1battlefield=Fire Sages;Zhao, Ruthless Admiral");
        fire(f, "Fire Nation Turret", 0, 0, 4, "Zhao's own two mana and two from the Turret: four charge counters", "p1battlefield=Zhao, Ruthless Admiral;Fire Nation Turret|Tapped");
        fire(f, "Vindictive Warden", 1, -1, 1, "one red mana and two lands nobody needs", "p1battlefield=Vindictive Warden;Mountain;Mountain", "p1hand=");
        fire(f, "Vindictive Warden", 1, 0, 0, "the lands stay for the card in hand", "p1battlefield=Vindictive Warden;Forest;Forest", "p1hand=Grizzly Bears");
    }
}
