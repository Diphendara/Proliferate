// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import forge.game.Game;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.mulligan.AbstractMulligan;
import forge.game.mulligan.LondonMulligan;
import forge.game.mulligan.MulliganService;
import forge.game.player.Player;
import forge.game.zone.ZoneType;

/**
 * Play with friends: everybody sees their hand and decides at the same time (owner, Dec 26, 2026). Forge asks one player after the other,
 * and whoever wasn't first looked at an empty table for as long as the others thought.
 *
 * The game's thread still does everything that happens in the game: shuffles, draws, cards to the bottom. Each open question has a thread
 * of its own, which only asks. One lock ("turn") lets a single one of all these threads touch the game at any moment; a question gives it
 * back while it waits for the person (Decider.receiveWaiting), and nowhere else. So nothing in Forge ever runs side by side.
 *
 * Only for a game with two people or more (LiveGame sets Game.handsTogether). What a later player no longer knows here is whether an
 * earlier one took a mulligan.
 */
final class OpeningHands implements MulliganService.Table {
    private final Game game;
    private final List<Decider> seats;
    private final ReentrantLock turn = new ReentrantLock(true);
    private final LinkedBlockingQueue<Runnable> answers = new LinkedBlockingQueue<>();
    private Player first;

    OpeningHands(Game game, List<Decider> seats) {
        this.game = game;
        this.seats = seats;
    }

    /** One person's opening hand. */
    private static final class Hand {
        final LondonMulligan of;
        final Decider seat;
        boolean woken;

        Hand(LondonMulligan of, Decider seat) { this.of = of; this.seat = seat; }
    }
    private final List<Hand> open = new ArrayList<>();

    @Override
    public boolean run(Player firstPlayer, List<AbstractMulligan> mulligans) {
        first = firstPlayer;
        List<AbstractMulligan> others = new ArrayList<>();
        open.clear();
        answers.clear();
        for (AbstractMulligan m : mulligans) {
            if (!(m instanceof LondonMulligan london)) return false;
            Decider d = seatOf(m.getPlayer());
            if (d == null) others.add(m); else open.add(new Hand(london, d));
        }
        if (open.size() < 2) return false;
        List<Decider> done = new ArrayList<>();
        turn.lock();
        try {
            for (Hand h : List.copyOf(open)) { h.seat.hands = this; ask(h); }
            for (AbstractMulligan m : others) {   // the AI players: nobody waits for them, and they wait for nobody
                while (!m.hasKept()) {
                    if (!m.canMulligan() || m.getPlayer().hasLost() || m.getPlayer().getController().mulliganKeepHand(first, m.cardsToBottomIfKept())) m.keep();
                    else m.mulligan();
                }
            }
            long overSince = 0;
            while (!open.isEmpty()) {
                Runnable next = null;
                turn.unlock();
                try { next = answers.poll(200, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return true; } finally { turn.lock(); }
                if (next != null) next.run();
                // who has kept already and leaves: known at once, not only at the first turn (the last one left may still be choosing)
                done.clear();
                for (Decider d : seats) if (open.stream().noneMatch(h -> h.seat == d)) done.add(d);
                Decider.takeOut(done);
                if (game.getAge() != forge.game.GameStage.GameOver) continue;
                // over: nobody needs to answer any more. The threads come back before the result goes out
                if (overSince == 0) overSince = System.currentTimeMillis();
                for (Hand h : open) if (!h.woken && h.seat.waitingSince != 0) { h.woken = true; h.seat.wake(); }
                if (System.currentTimeMillis() - overSince > 5000) break;
            }
        } finally {
            turn.unlock();
        }
        return true;
    }

    private Decider seatOf(Player p) {
        for (Decider d : seats) if (d.player() == p && d.game() == game) return d;
        return null;
    }

    /** "Keep this hand?" The answer comes back to the game's thread. */
    private void ask(Hand h) {
        if (!h.of.canMulligan() || h.of.getPlayer().hasLost()) { kept(h); return; }
        beside(h, () -> {
            boolean keep = h.of.getPlayer().getController().mulliganKeepHand(first, h.of.cardsToBottomIfKept());
            return () -> { if (keep) kept(h); else another(h); };
        });
    }

    private void kept(Hand h) {
        h.of.keep();
        open.remove(h);
    }

    private void another(Hand h) {
        if (h.of.getPlayer().hasLost() || game.getAge() == forge.game.GameStage.GameOver) { kept(h); return; }
        if (!h.of.newHand()) { ask(h); return; }
        int n = h.of.tuckCardsDuringMulligan();
        if (n <= 0) { h.of.putBack(CardCollection.EMPTY); ask(h); return; }
        beside(h, () -> {
            CardCollectionView picked = h.of.getPlayer().getController().tuckCardsViaMulligan(new CardCollection(h.of.getPlayer().getCardsIn(ZoneType.Hand)), n);
            return () -> { h.of.putBack(picked); ask(h); };
        });
    }

    /** Asks on a thread of its own; what it returns runs on the game's thread. */
    private void beside(Hand h, Callable<Runnable> question) {
        Thread t = new Thread(null, () -> {
            Runnable next;
            turn.lock();
            try {
                next = question.call();
            } catch (Throwable e) {   // as if the game's thread had met it
                next = () -> { if (e instanceof Error x) throw x; throw e instanceof RuntimeException x ? x : new IllegalStateException(e); };
            } finally {
                turn.unlock();
            }
            answers.add(next);
        }, "Game-hand-" + h.seat.seatNumber(), 16L << 20);   // ("Game-": Forge goes by the name)
        t.setDaemon(true);
        t.start();
    }

    /** Before waiting for the person: the others may go on. True = take it back afterwards (goOn). */
    boolean pause() {
        if (!turn.isHeldByCurrentThread()) return false;
        turn.unlock();
        return true;
    }

    void goOn() { turn.lock(); }
}
