package forge.game.card;

import java.util.Set;

import forge.card.CardRules;
import forge.card.CardStateName;
import forge.card.ICardFace;
import forge.deck.Deck;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;

/**
 * Proliferate (deck AI hints): card SVars that a deck gives its own cards, so the AI plays them the way the deck's owner
 * asked ("sacrifice this one first", "never discard it", "cast it early").
 * <p>
 * They are kept in the deck's AI hints ({@link Deck#getAiHints()}), one per card and SVar:
 * {@code CardSVar$<card name>$<SVar>$<value>}, for example {@code CardSVar$Sakura-Tribe Elder$SacMe$5}. The SVars are
 * the ones the AI already reads from card scripts (SacMe, DiscardMe, DoNotDiscardIfAble, AIPriorityModifier, MustAttack).
 * <p>
 * Forge builds a card again from its paper card each time it changes zone, so the SVars are put on in
 * {@link CardFactory#getCard}: every new copy of the card, in the real game and in the AI's simulated copies of it (they
 * keep the same deck), has them.
 */
public final class DeckCardHints {
    private DeckCardHints() {}

    /** The start of a card hint in a deck's AI hints. */
    public static final String PREFIX = "CardSVar$";

    /** Puts the SVars the owner's deck has for this card on every state of the card. */
    public static void apply(final Card c, final Player owner) {
        if (c == null || owner == null) {
            return;
        }
        final Set<String> hints = hintsOf(owner);
        if (hints == null || hints.isEmpty()) {
            return;
        }
        for (final String h : hints) {
            if (!h.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
                continue;
            }
            final String[] part = h.substring(PREFIX.length()).split("\\$", 3);
            if (part.length < 3 || part[1].isBlank() || !named(c, part[0].trim())) {
                continue;
            }
            for (final CardStateName s : c.getStates()) {
                c.getState(s).setSVar(part[1].trim(), part[2].trim());
            }
        }
    }

    /** The AI hints of the player's deck, or null (no match yet, a player outside the match's list, no deck). */
    private static Set<String> hintsOf(final Player owner) {
        try {
            if (owner.getGame() == null || owner.getGame().getMatch() == null) {
                return null;
            }
            final RegisteredPlayer rp = owner.getRegisteredPlayer();
            final Deck deck = rp == null ? null : rp.getDeck();
            return deck == null ? null : deck.getAiHints();
        } catch (final RuntimeException e) {   // indexOf -1 while a player is still being made
            return null;
        }
    }

    /** The card's own name, or the name of one of its faces (a hint may name "Fable of the Mirror-Breaker"). */
    private static boolean named(final Card c, final String name) {
        if (name.isEmpty()) {
            return false;
        }
        final CardRules rules = c.getRules();
        if (rules == null) {
            return name.equalsIgnoreCase(c.getName());
        }
        if (name.equalsIgnoreCase(rules.getName())) {
            return true;
        }
        final ICardFace main = rules.getMainPart(), other = rules.getOtherPart();
        return main != null && name.equalsIgnoreCase(main.getName()) || other != null && name.equalsIgnoreCase(other.getName());
    }
}
