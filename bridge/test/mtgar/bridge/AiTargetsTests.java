// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;
import forge.ai.SmartAi;
import forge.game.GameType;

/**
 * 0.3.8, the owner's game of Dec 27, 2026: an AI ran into walls while another player was open, and took an artifact instead
 * of the sweep a turn before it died. Each board is played with the piece of
 * {@link SmartAi} off (the AI of 0.3.7) and on, and there are boards where the other choice is right.
 */
final class AiTargetsTests {
    private AiTargetsTests() {}

    private interface Work { void run() throws Exception; }

    private static void without(String piece, Work w) throws Exception {
        SmartAi.test = (p, x) -> !x.equals(piece) && !x.equals(SmartAi.TARGET) && !x.equals(SmartAi.BLOCK_TRADE);
        try { w.run(); } finally { SmartAi.test = null; }
    }

    private static String many(String n, int k) { return BoardsQaTests.many(n, k); }

    /** The AI's first attack: "Fourth: 4 creatures", or "nobody". */
    private static String attack(String... lines) throws Exception {
        AiChoiceTests.Seat s = AiChoiceTests.board(4, 3, null, lines);
        synchronized (s.log) {
            for (String l : s.log) if (l.startsWith("ATTACK Opponent -> ") && l.contains("@ turn 2 "))
                return l.substring(19, l.indexOf(':')) + ": " + l.substring(l.indexOf(": ") + 2, l.indexOf(" @ turn")).split("\\), |, (?=[A-Z])").length + " creatures";
        }
        return "nobody";
    }

    static void openPlayer() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String wall = "battlefield=" + many("Wall of Wood", 6), giants = "p1battlefield=" + many("Hill Giant", 4);
        String[] walls = { giants, "p0" + wall, "p2" + wall, "p3battlefield=" + many("Gilded Lotus", 2) };
        without(SmartAi.OPEN, () -> f.check(!attack(walls).startsWith("Fourth"), "0.3.7: four Hill Giants run into the walls"));
        String a = attack(walls);
        f.check(a.startsWith("Fourth: 4"), "You and Third have six walls each, Fourth has two Lotuses and no creature: Fourth is attacked by all four (" + a + ")");
        // somebody far behind with nothing on the table: not every AI on every turn, whoever it is
        long before = BoardsQaTests.seed;
        int you = 0, fourth = 0, home = 0;
        try {
            for (int seed = 1; seed <= 12; seed++) {
                BoardsQaTests.seed = seed;
                a = attack(giants, "p0battlefield=Wastes", "p2" + wall, "p3" + wall);
                if (a.startsWith("You")) you++; else if (a.equals("nobody")) home++;
                a = attack(giants, "p0" + wall, "p2" + wall, "p3battlefield=Wastes");
                if (a.startsWith("Fourth")) fourth++; else if (a.equals("nobody")) home++;
            }
        } finally { BoardsQaTests.seed = before; }
        f.check(you >= 3 && you <= 9 && fourth >= 3 && fourth <= 9 && you + fourth + home == 24, "far behind: every second time, the same for You and Fourth, and else they stay home (You "
                + you + ", Fourth " + fourth + " of 12 each, home " + home + ")");
        a = attack(giants, "p0" + wall, "p2" + wall, "p3battlefield=Wastes", "p3life=20");
        f.check(a.startsWith("Fourth"), "far behind, but dead in two attacks: finished (" + a + ")");
        a = attack("p1battlefield=" + many("Hill Giant", 3), "p0battlefield=" + many("Colossal Dreadmaw", 3), "p2battlefield=" + many("Colossal Dreadmaw", 3), "p1life=60", "p3battlefield=" + many("Gilded Lotus", 3));
        f.check(a.equals("nobody") || a.startsWith("Fourth"), "never into the Dreadmaws (" + a + ")");
        a = attack("p1battlefield=" + many("Colossal Dreadmaw", 4), "p0battlefield=Wastes", "p2battlefield=Grizzly Bears", "p3battlefield=" + many("Hill Giant", 5));
        f.check(a.startsWith("Fourth"), "Dreadmaws get through the strongest player's blockers: he is attacked, not the open You (" + a + ")");
        a = attack("p1life=10", "p1battlefield=" + many("Hill Giant", 4), "p0battlefield=Wastes", "p2battlefield=" + many("Hill Giant", 6), "p3battlefield=Wastes");
        f.check(a.equals("nobody") || a.endsWith(": 1 creatures"), "ten life, and Third's six Giants would kill it: its blockers stay home, open players or not (" + a + ")");
        f.done();
    }
}
