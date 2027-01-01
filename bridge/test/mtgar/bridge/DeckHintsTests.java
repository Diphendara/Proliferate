// mtg-ar bridge tests. Copyright (C) 2027 Proliferate contributors. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import com.google.gson.JsonObject;

import forge.ai.AiController;
import forge.ai.ComputerUtil;
import forge.ai.ComputerUtilAbility;
import forge.ai.PlayerControllerAi;
import forge.ai.simulation.DeckPlan;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.item.PaperCard;

/**
 * Deck AI hints (DeckHints): "this deck is about ..." and "for this card do ...", written by the deck's owner.
 *   deckHintsText     the text form: what is read, what is refused and why, the same hints written back
 *   deckHintsGroups   a deck with several hints, each with the owner's own words: the side file keeps them apart and
 *                     word for word (any language, several lines), the AI gets them together, a later one wins
 *   deckHintsFile     the side file x.txt.ai: the app's routes save and read it, it follows a rename, a read deck carries the
 *                     hints, a person's seat gets the deck without them, the prompt for a chatbot names the cards
 *   deckHintsEngine   every copy of a hinted card has the SVars, also after it changed zone; the opponent's copy doesn't;
 *                     the deck plan the owner chose is the one the AI uses
 *   deckHintsChoices  the AI follows them: sacrifices and discards the card it was told to, keeps the one it must not
 *                     discard, casts first or last what it was told to
 */
final class DeckHintsTests {
    private DeckHintsTests() {}

    static final String[] TESTS = { "deckHintsText", "deckHintsGroups", "deckHintsFile", "deckHintsEngine", "deckHintsChoices" };

    static void run(String name) throws Exception {
        switch (name) {
            case "deckHintsText" -> text();
            case "deckHintsGroups" -> groups();
            case "deckHintsFile" -> file();
            case "deckHintsEngine" -> engine();
            case "deckHintsChoices" -> choices();
            default -> throw new IllegalArgumentException("no such test " + name);
        }
    }

    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    private static PaperCard card(String name) { return forge.StaticData.instance().getCommonCards().getCard(name); }

    private static Deck deck(String... names) {
        Deck d = new Deck("hinted");
        for (String n : names) d.getMain().add(card(n), 4);
        return d;
    }

    private static final String[] CARDS = { "Grizzly Bears", "Colossal Dreadmaw", "Sakura-Tribe Elder", "Fire // Ice", "Forest" };

    private static void text() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse(String.join("\n",
                "```",
                "# what a chatbot might answer",
                "Deck: Combo",
                "- card: sakura tribe elder = Sacrifice first",
                "2. card: Colossal Dreadmaw = cast late, never discard",
                "card: Ice = cast early",
                "card: Grizzly Bears = discard first, never discard",
                "card: Llanowar Elves = cast early",
                "card: Forest = fly away",
                "plan: tempo",
                "hello there",
                "```"), d);
        DeckHints.Hints h = r.hints();
        check(h.plan().equals("combo"), "the plan, in any case: " + h.plan());
        check(h.cards().get("Sakura-Tribe Elder").equals(List.of(DeckHints.CardHint.SACRIFICE_FIRST)), "a name without its dash, a bullet: " + h.cards());
        check(h.cards().get("Colossal Dreadmaw").equals(List.of(DeckHints.CardHint.CAST_LATE, DeckHints.CardHint.NEVER_DISCARD)), "two hints on one line, a numbered line: " + h.cards());
        check(h.cards().get("Fire // Ice").equals(List.of(DeckHints.CardHint.CAST_EARLY)), "a face name is the card: " + h.cards());
        check(h.cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.NEVER_DISCARD)), "of two that can't go together the last is kept: " + h.cards());
        check(!h.cards().containsKey("Forest") && h.cards().size() == 4, "nothing for a hint the AI doesn't know: " + h.cards().keySet());
        String problems = String.join("\n", r.problems());
        check(r.problems().size() == 5, "five problems: " + problems);
        check(problems.contains("\"Llanowar Elves\" is not in this deck"), "a card outside the deck: " + problems);
        check(problems.contains("\"fly away\" is not a hint the AI knows"), "an unknown hint: " + problems);
        check(problems.contains("\"tempo\" is not a deck plan"), "an unknown plan, the earlier one stays: " + problems);
        check(problems.contains("can't go together"), "two that can't go together: " + problems);
        check(problems.contains("not understood") && problems.contains("hello there"), "a line that is neither: " + problems);
        String back = DeckHints.format(h);
        check(back.equals("deck: combo\ncard: Sakura-Tribe Elder = sacrifice first\ncard: Colossal Dreadmaw = cast late, never discard\n"
                + "card: Fire // Ice = cast early\ncard: Grizzly Bears = never discard\n"), "written back the usual way:\n" + back);
        DeckHints.Read again = DeckHints.parse(back, d);
        check(again.problems().isEmpty() && again.hints().equals(h), "and read again to the same hints: " + again.problems());
        check(DeckHints.parse("", d).hints().isEmpty() && DeckHints.parse(null, d).problems().isEmpty(), "no text: no hints, no problem");
    }

    private static void groups() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        String words1 = "Quiero que sacrifique el Sakura-Tribe Elder primero,\ny que lance el Dreadmaw pronto (¡es la clave!)";
        List<DeckHints.Group> gs = List.of(
                new DeckHints.Group(words1, DeckHints.parse("deck: ramp\ncard: Sakura-Tribe Elder = sacrifice first\ncard: Colossal Dreadmaw = cast early", d).hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("card: Grizzly Bears = always attack", d).hints(), List.of()),
                new DeckHints.Group("Mejor que sea un mazo de control y el Dreadmaw, tarde", DeckHints.parse("deck: control\ncard: Colossal Dreadmaw = cast late, never discard", d).hints(), List.of()));
        String file = DeckHints.formatFile(gs);
        check(file.contains("[hint]\nwords: Quiero que sacrifique el Sakura-Tribe Elder primero,\nwords: y que lance el Dreadmaw pronto (¡es la clave!)\ndeck: ramp\n"),
                "the owner's words are kept word for word, each line on a words: line, above their rules:\n" + file);
        List<DeckHints.Group> back = DeckHints.parseFile(file, d);
        check(back.size() == 3 && back.get(0).words().equals(words1) && back.get(1).words().isEmpty() && back.get(2).words().startsWith("Mejor"),
                "read back: three hints with their words: " + back.stream().map(DeckHints.Group::words).toList());
        check(back.get(0).hints().equals(gs.get(0).hints()) && back.get(2).hints().equals(gs.get(2).hints()) && back.stream().allMatch(g -> g.problems().isEmpty()), "and their rules");
        DeckHints.Combined c = DeckHints.combine(back);
        check(c.hints().plan().equals("control"), "the later plan wins: " + c.hints().plan());
        check(c.hints().cards().get("Colossal Dreadmaw").equals(List.of(DeckHints.CardHint.CAST_LATE, DeckHints.CardHint.NEVER_DISCARD)),
                "cast late (hint 3) replaces cast early (hint 1); never discard is added: " + c.hints().cards());
        check(c.hints().cards().get("Sakura-Tribe Elder").equals(List.of(DeckHints.CardHint.SACRIFICE_FIRST)) && c.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.ALWAYS_ATTACK)),
                "the others are all kept: " + c.hints().cards());
        check(c.notes().size() == 2 && c.notes().get(0).equals("Hint 3 makes the deck control; hint 1 said ramp.")
                && c.notes().get(1).equals("Hint 3: Colossal Dreadmaw \"cast late\" replaces \"cast early\" from hint 1."), "each replacement is said: " + c.notes());
        Deck game = deck(CARDS);
        DeckHints.attach(game, c.hints());
        check(game.getAiHints().contains("Plan$control") && game.getAiHints().contains("CardSVar$Colossal Dreadmaw$AIPriorityModifier$-30")
                && !game.getAiHints().contains("CardSVar$Colossal Dreadmaw$AIPriorityModifier$30") && game.getAiHints().contains("CardSVar$Grizzly Bears$MustAttack$True"),
                "the AI is told all of them together: " + game.getAiHints());
        // a file from before there were several hints (or written by hand): one hint, without words
        List<DeckHints.Group> old = DeckHints.parseFile("deck: combo\ncard: Sakura-Tribe Elder = sacrifice first\n", d);
        check(old.size() == 1 && old.get(0).words().isEmpty() && old.get(0).hints().plan().equals("combo"), "an older file is one hint: " + old);
        check(DeckHints.parseFile(DeckHints.formatFile(List.of()), d).isEmpty(), "the file's own comment lines are no hint");
        String bare = DeckHints.formatFile(List.of(new DeckHints.Group("solo palabras", DeckHints.Hints.NONE, List.of())));
        check(!bare.contains("solo palabras") && !bare.contains("\n[hint]\n"), "words without any rule are not saved: " + bare);
    }

    private static void file() throws Exception {
        LiveGame.initForge();
        Path decks = Files.createTempDirectory("deck-hints").resolve("my-decks");
        Files.createDirectories(decks);
        Files.writeString(decks.resolve("Elves.txt"), "4 Grizzly Bears\n4 Colossal Dreadmaw\n4 Sakura-Tribe Elder\n48 Forest\n");
        AppServer app = new AppServer(decks.toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
        app.prefs = null;
        app.value.setRecords(null);
        try {
            JsonObject none = DeckHints.get(decks.toFile(), "Elves.txt");
            check(none.get("ok").getAsBoolean() && none.getAsJsonArray("groups").isEmpty() && none.getAsJsonArray("cards").size() == 4, "a deck without hints: " + none);
            check(none.getAsJsonObject("catalog").getAsJsonArray("cardHints").size() == DeckHints.CardHint.values().length, "the page gets every hint the AI knows");
            JsonObject preview = DeckHints.check(decks.toFile(), OnlineTests.obj("{'file':'Elves.txt','groups':[{'words':'Sacrifica los elfos','text':'deck: ramp\\ncard: Sakura-Tribe Elder = sacrifice first\\ncard: Mox Opal = cast early'}]}"));
            check(!preview.get("saved").getAsBoolean() && !Files.exists(decks.resolve("Elves.txt.ai")), "a preview saves nothing");
            JsonObject g0 = preview.getAsJsonArray("groups").get(0).getAsJsonObject();
            check(g0.getAsJsonArray("problems").size() == 1 && g0.get("text").getAsString().equals("deck: ramp\ncard: Sakura-Tribe Elder = sacrifice first\n")
                    && g0.get("words").getAsString().equals("Sacrifica los elfos"), "the preview: " + preview);
            JsonObject saved = DeckHints.check(decks.toFile(), OnlineTests.obj("{'file':'Elves.txt','save':true,'groups':["
                    + "{'words':'Sacrifica los elfos','text':'deck: ramp\\ncard: Sakura-Tribe Elder = sacrifice first'},"
                    + "{'words':'','text':'card: Grizzly Bears = always attack'},"
                    + "{'words':'Esto no dice nada','text':''}]}"));
            String onDisk = Files.readString(decks.resolve("Elves.txt.ai"));
            check(saved.get("saved").getAsBoolean() && onDisk.contains("[hint]\nwords: Sacrifica los elfos\ndeck: ramp\ncard: Sakura-Tribe Elder = sacrifice first\n")
                    && onDisk.contains("[hint]\ncard: Grizzly Bears = always attack\n") && !onDisk.contains("Esto no dice nada"), "saved beside the deck, two hints:\n" + onDisk);
            check(saved.getAsJsonArray("groups").size() == 2 && saved.getAsJsonObject("combined").getAsJsonObject("cards").size() == 2, "the answer: the saved hints and all of them together: " + saved);
            JsonObject again = DeckHints.get(decks.toFile(), "Elves.txt");
            check(again.getAsJsonArray("groups").get(0).getAsJsonObject().get("words").getAsString().equals("Sacrifica los elfos") && again.get("combined").getAsJsonObject().get("plan").getAsString().equals("ramp"), "read again: " + again);
            check(!AppServer.isDeckName("Elves.txt.ai"), "the side file is never listed as a deck");
            DeckImport.Result r = DeckImport.read(decks.resolve("Elves.txt").toFile(), false);
            check(r.deck().getAiHints().contains("Plan$ramp") && r.deck().getAiHints().contains("CardSVar$Sakura-Tribe Elder$SacMe$5") && r.deck().getAiHints().contains("CardSVar$Grizzly Bears$MustAttack$True"),
                    "a read deck carries all of them: " + r.deck().getAiHints());
            Deck mine = DeckHints.forPerson(r.deck());
            check(mine != r.deck() && !DeckHints.has(mine) && DeckHints.has(r.deck()), "a person's seat gets a copy without them, the deck keeps them");
            JsonObject p = DeckHints.promptFor(decks.toFile(), OnlineTests.obj("{'file':'Elves.txt','wish':'Quiero que nunca descarte el Dreadmaw','skip':1}"));
            String prompt = p.get("prompt").getAsString();
            check(prompt.contains("Quiero que nunca descarte el Dreadmaw") && prompt.contains("Colossal Dreadmaw\n") && prompt.contains("- sacrifice first: ")
                    && prompt.contains("- ramp: ") && prompt.contains("card: Sakura-Tribe Elder = sacrifice first") && !prompt.contains("card: Grizzly Bears = always attack"),
                    "the prompt: the wish, the cards, the hints, the deck's other hints (not the one being changed):\n" + prompt);
            JsonObject ren = app.renameDeck(OnlineTests.obj("{'from':'Elves.txt','to':'Green'}"));
            check(ren.get("ok").getAsBoolean() && Files.exists(decks.resolve("Green.txt.ai")) && !Files.exists(decks.resolve("Elves.txt.ai")), "the hints follow a rename");
            DeckHints.check(decks.toFile(), OnlineTests.obj("{'file':'Green.txt','save':true,'groups':[]}"));
            check(!Files.exists(decks.resolve("Green.txt.ai")), "saving no hints takes the file away");
            check(!DeckHints.has(DeckImport.read(decks.resolve("Green.txt").toFile(), false).deck()), "and the deck reads without them");
            boolean refused = false;
            try { DeckHints.get(decks.toFile(), "../Green.txt"); } catch (IllegalArgumentException e) { refused = true; }
            check(refused, "a name outside the decks folder is refused");
        } finally {
            app.stop("test: done");
        }
    }

    /** A two-player game that is made but not started: the AI owns the hinted deck, the other player the same deck without hints. */
    private static Game game(Deck hinted) {
        LiveGame.initForge();
        List<RegisteredPlayer> ps = new ArrayList<>();
        RegisteredPlayer ai = new RegisteredPlayer(hinted);
        ai.setPlayer(AiStyles.lobbyPlayer("Hinted", 0, "Default", false));
        ps.add(ai);
        Deck plain = new Deck(hinted, "plain");
        DeckHints.strip(plain);
        RegisteredPlayer other = new RegisteredPlayer(plain);
        other.setPlayer(AiStyles.lobbyPlayer("Plain", 1, "Default", false));
        ps.add(other);
        GameRules rules = new GameRules(GameType.Constructed);
        rules.setAppliedVariants(EnumSet.of(GameType.Constructed));
        Game g = new Match(rules, ps, "deck hints").createGame();
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.MAIN1, g.getPlayers().get(1), 2);   // the other player's turn
        return g;
    }

    private static Deck hinted(String text) {
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse(text, d);
        check(r.problems().isEmpty(), "the test's hints read: " + r.problems());
        DeckHints.attach(d, r.hints());
        return d;
    }

    private static Card put(Game g, Player p, String name, ZoneType zone) {
        Card c = Card.fromPaperCard(card(name), p);
        p.getZone(zone).add(c);
        if (zone == ZoneType.Battlefield) c.setSickness(false);
        return c;
    }

    private static void engine() throws Exception {
        Game g = game(hinted("deck: control\ncard: Sakura-Tribe Elder = sacrifice first, cast early\ncard: Ice = never discard"));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        Card elder = put(g, ai, "Sakura-Tribe Elder", ZoneType.Hand);
        check("5".equals(elder.getSVar("SacMe")) && "30".equals(elder.getSVar("AIPriorityModifier")), "a new copy has the SVars: " + elder.getSVars());
        Card moved = g.getAction().moveToGraveyard(elder, null);
        check("5".equals(moved.getSVar("SacMe")) && "30".equals(moved.getSVar("AIPriorityModifier")), "and still after a change of zone: " + moved.getSVars());
        Card ice = put(g, ai, "Fire // Ice", ZoneType.Hand);
        boolean all = true;
        for (var s : ice.getStates()) all &= "True".equals(ice.getState(s).getSVar("DoNotDiscardIfAble"));
        check(all, "both halves of a split card: " + ice.getStates());
        Card bears = put(g, ai, "Grizzly Bears", ZoneType.Hand);
        check(!bears.hasSVar("SacMe") && !bears.hasSVar("AIPriorityModifier"), "a card without hints has none");
        Card theirs = put(g, other, "Sakura-Tribe Elder", ZoneType.Hand);
        check(!theirs.hasSVar("SacMe"), "the other player's copy of the card has none");
        Card script = put(g, other, "Sakura-Tribe Elder", ZoneType.Library);
        check(!script.hasSVar("AIPriorityModifier"), "neither in the library");
        AiController c = ((PlayerControllerAi) ai.getController()).getAi();
        check(c.deckPlan(ai).archetype == DeckPlan.Archetype.CONTROL, "the owner's plan is the AI's: " + c.deckPlan(ai).archetype);
    }

    private static void choices() throws Exception {
        // sacrifice: an edict makes the AI sacrifice one of a Dreadmaw and a Bears; it keeps the big one unless told otherwise
        String[] sac = { "", "card: Colossal Dreadmaw = sacrifice first" };
        String[] got = new String[2];
        for (int i = 0; i < 2; i++) {
            Game g = game(hinted(sac[i]));
            Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
            CardCollection mine = new CardCollection(List.of(put(g, ai, "Colossal Dreadmaw", ZoneType.Battlefield), put(g, ai, "Grizzly Bears", ZoneType.Battlefield)));
            Card edict = put(g, other, "Diabolic Edict", ZoneType.Hand);
            SpellAbility sa = edict.getFirstSpellAbility();
            sa.setActivatingPlayer(other);
            CardCollection out = ComputerUtil.choosePermanentsToSacrifice(ai, mine, 1, sa, false, false);
            got[i] = out.isEmpty() ? "nothing" : out.get(0).getName();
        }
        check(got[0].equals("Grizzly Bears"), "without hints the AI sacrifices the Bears: " + got[0]);
        check(got[1].equals("Colossal Dreadmaw"), "told to, it sacrifices the Dreadmaw: " + got[1]);

        // discard: one card of three; first without hints, then that card may not go, then another must go first
        String first = discard("");
        check(!first.equals("nothing"), "without hints the AI discards something: " + first);
        String kept = discard("card: " + first + " = never discard");
        check(!kept.equals(first) && !kept.equals("nothing"), "told never to discard the " + first + ", it throws away another: " + kept);
        String other = first.equals("Grizzly Bears") ? "Colossal Dreadmaw" : "Grizzly Bears";
        String told = discard("card: " + other + " = discard first");
        check(told.equals(other), "told to discard the " + other + " first, it does: " + told);

        // order: the Dreadmaw goes before the Bears when both can be cast; "cast early" / "cast late" turn that round
        check(order("").equals("Colossal Dreadmaw"), "without hints the Dreadmaw comes first: " + order(""));
        check(order("card: Grizzly Bears = cast early").equals("Grizzly Bears"), "cast early: the Bears first");
        check(order("card: Colossal Dreadmaw = cast late").equals("Grizzly Bears"), "cast late: the Dreadmaw waits");
    }

    /** What the AI discards of a Bears, a Dreadmaw and a Sakura-Tribe Elder, for an opponent's Mind Rot that takes one. */
    private static String discard(String hints) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        CardCollection hand = new CardCollection();
        for (String n : new String[] { "Grizzly Bears", "Colossal Dreadmaw", "Sakura-Tribe Elder" }) hand.add(put(g, ai, n, ZoneType.Hand));
        for (int i = 0; i < 2; i++) put(g, ai, "Forest", ZoneType.Battlefield);
        Card rot = put(g, other, "Mind Rot", ZoneType.Hand);
        SpellAbility sa = rot.getFirstSpellAbility();
        sa.setActivatingPlayer(other);
        CardCollection out = ((PlayerControllerAi) ai.getController()).getAi().getCardsToDiscard(1, 1, hand, sa);
        return out == null || out.isEmpty() ? "nothing" : out.get(0).getName();
    }

    /** The first of the Bears and the Dreadmaw in the AI's order of spells to try. */
    private static String order(String hints) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0);
        List<SpellAbility> all = new ArrayList<>();
        for (String n : new String[] { "Grizzly Bears", "Colossal Dreadmaw" }) {
            SpellAbility sa = put(g, ai, n, ZoneType.Hand).getFirstSpellAbility();
            sa.setActivatingPlayer(ai);
            all.add(sa);
        }
        ComputerUtilAbility.sortSpellAbilities(all);
        return all.get(0).getHostCard().getName();
    }
}
