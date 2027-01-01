// mtg-ar bridge. Copyright (C) 2027 Proliferate contributors. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;

import forge.game.Game;

/**
 * Game.isGameOver() is synchronized, and Game.setGameOver holds the game's lock while it tells every listener. A game
 * ended from another thread (TestGameLimit, the deck tester's and tournaments' time limit) therefore deadlocked with a
 * thread that held a lock one of those listeners needs and asked isGameOver(): a full run side by side (2027-01-01) hung
 * for good in undoSeen (LeakTests' wire, under the Decider's lock). Those places ask getAge() instead, which takes no lock.
 * Here another thread holds the game's lock, as a setGameOver half way through does, and each place must not wait for it.
 * And a game over its time limit that still moves is ended on its own thread (TestGameLimit.OwnEnd), so that no other thread
 * holds the game's lock while the listeners hear of it (Shortcuts and LiveGame's Watcher call setGameOver from a listener).
 * Registered in LiveTests.
 *   gameLockLeakWire   LeakTests' wire reads a message
 *   gameLockShortcuts  the deck tester's shortcuts see a turn begin
 *   gameLockLimit      a game over its time limit ends on its own thread, as a draw
 */
final class GameLockTests {
    private GameLockTests() {}

    static void leakWire() throws Exception {
        Game game = PayAudit.newGame();
        LeakTests.Truth truth = new LeakTests.Truth();
        truth.game = game;
        LeakTests.Wire wire = new LeakTests.Wire("You", truth);
        JsonObject m = new JsonObject();
        m.addProperty("type", "gameOver");
        LiveTests.check(returnsWhileLocked(game, () -> wire.read(m)), "the wire reads a message while another thread holds the game's lock");
    }

    static void shortcuts() throws Exception {
        Game game = PayAudit.newGame();
        Shortcuts s = new Shortcuts(game, Shortcuts.Options.OFF);
        var turn = new forge.game.event.GameEventTurnBegan(game.getRegisteredPlayers().get(0).getView(), 1);
        LiveTests.check(returnsWhileLocked(game, () -> s.onGameEvent(turn)), "the shortcuts see a turn begin while another thread holds the game's lock");
    }

    static void limit() throws Exception {
        Game game = PayAudit.newGame();
        var who = game.getRegisteredPlayers().get(0).getView();
        java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        Thread[] endedOn = new Thread[1];
        game.subscribeToEvents(new Object() {
            @com.google.common.eventbus.Subscribe
            public void onGameEvent(forge.game.event.GameEventGameOutcome e) { endedOn[0] = Thread.currentThread(); }
        });
        Thread t = new Thread(() -> {   // a game that keeps moving, as a long game does when its time is up
            try {
                for (int i = 0; i < 400 && game.getAge() != forge.game.GameStage.GameOver; i++) {
                    game.fireEvent(new forge.game.event.GameEventTurnBegan(who, 1));
                    Thread.sleep(50);
                }
                done.complete(null);
            } catch (Throwable e) {
                done.completeExceptionally(e);
            }
        }, "Game-lock-test");
        t.setDaemon(true);
        t.start();
        long t0 = System.currentTimeMillis();
        boolean timedOut = new TestGameLimit(game, done, t).await(1);
        long took = System.currentTimeMillis() - t0;
        LiveTests.check(timedOut && game.getAge() == forge.game.GameStage.GameOver, "the game is ended by its time limit: " + game.getAge());
        LiveTests.check(endedOn[0] == t, "on its own thread, not another one: " + (endedOn[0] == null ? "no outcome" : endedOn[0].getName()));
        LiveTests.check(game.getOutcome() != null && game.getOutcome().getWinCondition() == forge.game.GameEndReason.Draw, "as a draw (ended by the limit)");
        LiveTests.check(took < 4500, "at its next event, not after the wait for a hung game: " + took + " ms");
    }

    /** Runs what on a thread of its own while this one holds the game's lock; true when it ended within 5 s. */
    private static boolean returnsWhileLocked(Game game, Runnable what) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        Thread t = new Thread(() -> { what.run(); done.countDown(); }, "game-lock-test");
        t.setDaemon(true);   // when it does wait for the lock, it ends as soon as the lock is free, below
        synchronized (game) {
            t.start();
            if (done.await(5, TimeUnit.SECONDS)) return true;
        }
        t.join(5000);
        return false;
    }
}
