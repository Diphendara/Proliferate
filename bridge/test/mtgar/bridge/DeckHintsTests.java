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
 *                     hints, a person's seat gets the deck without them, the prompt for a chatbot names the cards; the
 *                     empty template has no words and makes the chatbot wait for the owner to explain the deck
 *   deckHintsEngine   every copy of a hinted card has the SVars, also after it changed zone; the opponent's copy doesn't;
 *                     the deck plan the owner chose is the one the AI uses
 *   deckHintsChoices  the AI follows them: sacrifices and discards the card it was told to, keeps the one it must not
 *                     discard, casts first or last what it was told to
 *   deckHintsMore     the more detailed card hints: they are read (and refused together with their opposite), reach the
 *                     card as SVars, and the AI follows them: a creature kept home does not attack, a card never sacrificed
 *                     is spared by an edict while there is another and never paid as a cost, a key card is worth more and
 *                     an expendable one less, a card cast before combat is cast in the first main phase
 *   deckHintsStyle    the deck's play style ("style: aggressive, hold tricks"): read, one of a pair refuses the other, kept
 *                     in the side file, a later hint's style wins; the AI of that deck gets the profile settings, the other
 *                     player keeps its own profile, and a deck without styles changes nothing
 *   deckHintsCombo    the deck's combos ("combo: A + B") and win cards ("win: C"): read (a card not in the deck and a
 *                     one-card combo refused), kept in the side file, put together from several hints; the AI's combo
 *                     plan has them, their pieces are key cards and worth more together, the deck is not taken for a
 *                     combo deck, and a win card is kept when the AI has to discard or sacrifice
 *   deckHintsWhen     card hints that hold only for part of the game ("always attack until max speed, then keep home",
 *                     "from turn 3", "while my life is above 10"): read, written back, in the deck with their condition;
 *                     the card has the SVar only while the condition holds, and the AI attacks or stays home by it
 *   deckHintsKeep     the opening hand the owner wants ("keep: a 1-drop creature, all colors, mulligan to 5"): read and
 *                     written back; the AI keeps a hand with it, sends back one without it until the smallest hand, and
 *                     never puts on the bottom what it kept the hand for
 *   deckHintsCounts   conditions on what is in play, in hand and in the graveyard, by kind of card or by name ("while
 *                     Colossal Dreadmaw is in play", "from 4 lands", "with 2+ goblins", "while the opponent has no flyers", two joined
 *                     with "and"): read, written back, and the card has the SVar only while they hold
 *   deckHintsPlay     "cast after combat" waits for the second main phase (classic and Strong AI), "never block" keeps a
 *                     creature out of the blocks, "counter: <cards>" reaches the AI's profile
 *   deckHintsChoose   "choose <type>" ("card: Collective Inferno = choose Elemental"): read with the type as Forge writes it
 *                     (a plural too), an unknown type refused, written back, a later hint wins; the card gets AIChooseType,
 *                     and the AI names that type instead of its deck's most common one, unless the card doesn't allow it
 *   deckHintsPriority "priority 1" to "priority 10": with "priority 10" the commander (Mendicant Core) is cast before
 *                     a mana rock and a "cast early" card (Collector's Cage); read as the page and the chatbot write it
 *   deckHintsPrompt   the prompt for a chatbot: it may ask first, it is told about dictation, each card comes with its
 *                     mana cost and type (the commander with its text), it is asked for "# why" / "# not possible" lines,
 *                     its example answer reads without a problem; a chatbot's notes, on their own line or after a hint,
 *                     are skipped; several hints' opening hands add up (a later number replaces the earlier one)
 */
final class DeckHintsTests {
    private DeckHintsTests() {}

    static final String[] TESTS = { "deckHintsText", "deckHintsGroups", "deckHintsFile", "deckHintsEngine", "deckHintsChoices", "deckHintsMore", "deckHintsStyle", "deckHintsCombo", "deckHintsWhen", "deckHintsKeep", "deckHintsCounts", "deckHintsPlay", "deckHintsChoose", "deckHintsPrompt", "deckHintsPriority" };

    static void run(String name) throws Exception {
        switch (name) {
            case "deckHintsText" -> text();
            case "deckHintsGroups" -> groups();
            case "deckHintsFile" -> file();
            case "deckHintsEngine" -> engine();
            case "deckHintsChoices" -> choices();
            case "deckHintsMore" -> more();
            case "deckHintsStyle" -> style();
            case "deckHintsCombo" -> combo();
            case "deckHintsWhen" -> when();
            case "deckHintsKeep" -> keep();
            case "deckHintsCounts" -> counts();
            case "deckHintsPlay" -> play();
            case "deckHintsChoose" -> choose();
            case "deckHintsPrompt" -> promptParts();
            case "deckHintsPriority" -> priority();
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
            check(none.getAsJsonObject("catalog").getAsJsonArray("cardHints").size() == DeckHints.CardHint.values().length - 10 + 2, "the page gets every hint the AI knows (the 10 priorities as one, and \"choose\")");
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
            check(prompt.contains("Quiero que nunca descarte el Dreadmaw") && prompt.contains("\nColossal Dreadmaw | {4}{G}{G} | Creature - Dinosaur\n") && prompt.contains("- sacrifice first: ")
                    && prompt.contains("- ramp: ") && prompt.contains("card: Sakura-Tribe Elder = sacrifice first") && !prompt.contains("card: Grizzly Bears = always attack"),
                    "the prompt: the wish, the cards, the hints, the deck's other hints (not the one being changed):\n" + prompt);
            // the empty template: the owner explains the deck to the chatbot afterwards (typed or by voice)
            String tpl = DeckHints.promptFor(decks.toFile(), OnlineTests.obj("{'file':'Elves.txt','wish':'Esto no va','template':true}")).get("prompt").getAsString();
            check(!tpl.contains("Esto no va") && !tpl.contains("What I want") && tpl.contains("Don't write any hints yet") && tpl.contains("When I say I'm done")
                    && tpl.contains("For now answer only: " + DeckHints.TEMPLATE_READY) && tpl.strip().endsWith("wait for me to explain the deck."),
                    "the template: no words, the chatbot waits, and is reminded at the end:\n" + tpl);
            check(tpl.contains("\nColossal Dreadmaw | ") &&tpl.contains("- sacrifice first: ") && tpl.contains("card: Sakura-Tribe Elder = sacrifice first") && tpl.contains("card: <card name from the list> = <hint>"),
                    "and it has the deck, the hints, the deck's other hints and the form of the answer");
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

    private static void more() throws Exception {
        // the text: every new hint is read, and one of a kind refuses its opposite
        LiveGame.initForge();
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse("card: Grizzly Bears = keep home, key card, cast before combat\n"
                + "card: Sakura-Tribe Elder = never sacrifice, expendable, before land drop\n"
                + "card: Colossal Dreadmaw = ambush, reanimation spell", d);
        check(r.problems().isEmpty(), "the new hints are read: " + r.problems());
        check(r.hints().cards().get("Grizzly Bears").size() == 3 && r.hints().cards().get("Colossal Dreadmaw").size() == 2, "all of them: " + r.hints().cards());
        r = DeckHints.parse("card: Grizzly Bears = always attack, keep home\ncard: Colossal Dreadmaw = key card, expendable\n"
                + "card: Sakura-Tribe Elder = sacrifice first, never sacrifice\ncard: Forest = cast before combat, ambush", d);
        check(r.problems().size() == 4 && r.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.KEEP_HOME)),
                "opposites don't go together, the later one is kept: " + r.problems() + " " + r.hints().cards());
        String prompt = DeckHints.prompt("t", d, "", DeckHints.Hints.NONE);
        check(prompt.contains("keep home") && prompt.contains("never sacrifice") && prompt.contains("key card"), "the chatbot is told the new hints");

        // the SVars on the card
        Game g = game(hinted("card: Grizzly Bears = keep home, key card, cast before combat\ncard: Sakura-Tribe Elder = never sacrifice, expendable, before land drop\n"
                + "card: Colossal Dreadmaw = ambush, reanimation spell"));
        Player ai = g.getPlayers().get(0);
        Card bears = put(g, ai, "Grizzly Bears", ZoneType.Hand), elder = put(g, ai, "Sakura-Tribe Elder", ZoneType.Hand), maw = put(g, ai, "Colossal Dreadmaw", ZoneType.Hand);
        check("True".equals(bears.getSVar("AIKeepHome")) && "300".equals(bears.getSVar("AIEvaluationModifier")) && "ALWAYS".equals(bears.getSVar("PlayMain1")), "Bears: " + bears.getSVars());
        check("True".equals(elder.getSVar("AINeverSacrifice")) && "-100".equals(elder.getSVar("AIEvaluationModifier")) && "True".equals(elder.getSVar("PlayBeforeLandDrop")), "Elder: " + elder.getSVars());
        check("True".equals(maw.getSVar("AmbushAI")) && "True".equals(maw.getSVar("IsReanimatorCard")), "Dreadmaw: " + maw.getSVars());
        SpellAbility cast = bears.getFirstSpellAbility();
        cast.setActivatingPlayer(ai);
        check(ComputerUtil.castPermanentInMain1(ai, cast), "cast before combat: the Bears go in the first main phase");

        // worth: a key card is worth more, an expendable one less
        Player other = g.getPlayers().get(1);   // the same cards without hints
        int key = forge.ai.ComputerUtilCard.evaluateCreature(put(g, ai, "Grizzly Bears", ZoneType.Battlefield));
        int plain = forge.ai.ComputerUtilCard.evaluateCreature(put(g, other, "Grizzly Bears", ZoneType.Battlefield));
        check(key == plain + 300, "a key card is worth 300 more: " + key + " / " + plain);
        int cheap = forge.ai.ComputerUtilCard.evaluateCreature(put(g, ai, "Sakura-Tribe Elder", ZoneType.Battlefield));
        int elderPlain = forge.ai.ComputerUtilCard.evaluateCreature(put(g, other, "Sakura-Tribe Elder", ZoneType.Battlefield));
        check(cheap == elderPlain - 100, "an expendable one 100 less: " + cheap + " / " + elderPlain);

        // keep home: with nobody to block, both creatures attack; the Bears kept home stay back
        check(attackers("").containsAll(List.of("Grizzly Bears", "Colossal Dreadmaw")), "without hints both attack: " + attackers(""));
        List<String> att = attackers("card: Grizzly Bears = keep home");
        check(att.contains("Colossal Dreadmaw") && !att.contains("Grizzly Bears"), "kept home, the Bears don't attack: " + att);

        // never sacrifice: an edict takes the other creature while there is one, the card itself when it is the only one
        check(edict("card: Grizzly Bears = never sacrifice", "Colossal Dreadmaw", "Grizzly Bears").equals("Colossal Dreadmaw"), "the edict takes the Dreadmaw, not the Bears");
        check(edict("card: Grizzly Bears = never sacrifice", "Grizzly Bears").equals("Grizzly Bears"), "alone, the Bears still go: the sacrifice has to be made");
        // and as a cost it is never paid
        Game cg = game(hinted("card: Grizzly Bears = never sacrifice"));
        Player cai = cg.getPlayers().get(0);
        put(cg, cai, "Grizzly Bears", ZoneType.Battlefield);
        SpellAbility any = put(cg, cai, "Sakura-Tribe Elder", ZoneType.Hand).getFirstSpellAbility();
        any.setActivatingPlayer(cai);
        check(ComputerUtil.chooseSacrificeType(cai, "Creature", any, null, false, 1, null) == null, "a sacrifice cost is never paid with it");
        put(cg, cai, "Colossal Dreadmaw", ZoneType.Battlefield);
        CardCollection paid = ComputerUtil.chooseSacrificeType(cai, "Creature", any, null, false, 1, null);
        check(paid != null && paid.size() == 1 && paid.get(0).getName().equals("Colossal Dreadmaw"), "another creature pays it: " + paid);
    }

    private static void choose() throws Exception {
        LiveGame.initForge();
        String[] names = { "Collective Inferno", "Grizzly Bears", "Forest" };
        Deck d = deck(names);
        // the text: the type as Forge writes it, a plural, an unknown type, two on one card
        DeckHints.Read r = DeckHints.parse("card: Collective Inferno = choose elementals", d);
        check(r.problems().isEmpty() && "Elemental".equals(r.hints().chooses().get("Collective Inferno")), "read as Forge writes the type: " + r.problems() + " " + r.hints().chooses());
        String back = DeckHints.format(r.hints());
        check(back.equals("card: Collective Inferno = choose Elemental\n"), "written back: " + back);
        check(DeckHints.parse(back, d).hints().equals(r.hints()), "and read again to the same hints");
        r = DeckHints.parse("card: Collective Inferno = choose Blorpian\ncard: Grizzly Bears = choose Goblin, choose Elf, keep home", d);
        check(r.problems().size() == 2 && r.problems().get(0).contains("\"choose Blorpian\" doesn't name a type") && r.problems().get(1).contains("can't go together"),
                "an unknown type is refused, of two the later is kept: " + r.problems());
        check(!r.hints().chooses().containsKey("Collective Inferno") && "Elf".equals(r.hints().chooses().get("Grizzly Bears"))
                && r.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.KEEP_HOME)), "the other hints of the card stay: " + r.hints());
        DeckHints.Combined c = DeckHints.combine(List.of(
                new DeckHints.Group("", DeckHints.parse("card: Collective Inferno = choose Goblin", d).hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("card: Collective Inferno = choose Elemental", d).hints(), List.of())));
        check("Elemental".equals(c.hints().chooses().get("Collective Inferno")) && c.notes().size() == 1
                && c.notes().get(0).equals("Hint 2: Collective Inferno \"choose Elemental\" replaces \"choose Goblin\" from hint 1."), "a later hint wins, and it is said: " + c.notes());
        check(DeckHints.prompt("t", d, "", DeckHints.Hints.NONE).contains("- choose <type>: "), "the chatbot is told about it");
        check(DeckHints.catalog().getAsJsonArray("cardHints").asList().stream().anyMatch(e -> e.getAsJsonObject().get("id").getAsString().equals("choose")), "the page offers it");

        // in the game: without the hint the AI names its most common creature type (its Bears); told, the Elemental
        String plain = chosenType(names, "");
        check(plain.equals("Bear"), "without hints the AI names its most common type: " + plain);
        String told = chosenType(names, "card: Collective Inferno = choose Elemental");
        check(told.equals("Elemental"), "told, it names Elemental: " + told);
        String notAllowed = chosenType(names, "card: Collective Inferno = choose Forest");
        check(notAllowed.equals("Bear"), "a type the card doesn't allow (a land type for a creature type): as before: " + notAllowed);
    }

    private static void promptParts() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        d.getOrCreate(forge.deck.DeckSection.Commander).add(card("Mendicant Core, Guidelight"), 1);
        String p = DeckHints.prompt("t", d, "Quiero que el Dreadmaw vaya tarde", DeckHints.Hints.NONE);
        check(p.contains("ask me first") && p.contains("may be speaking to you") && p.contains("# why:") && p.contains("# not possible:") && p.contains("# covered:"),
                "the chatbot may ask, is told about dictation, and explains each rule and what it couldn't do");
        check(p.contains("\nGrizzly Bears | {1}{G} | Creature - Bear\n") && p.contains("\nForest | - | Basic Land - Forest\n") && p.contains("\nFire // Ice | "),
                "each card with its mana cost and type:\n" + p);
        check(p.contains("\nCommander: Mendicant Core, Guidelight | {W}{U} | Legendary Artifact Creature - Robot | text: Mendicant Core's power") && p.contains("Max speed — Whenever you cast an artifact spell"),
                "the commander first, with its text on one line");
        check(p.contains("keep: a 1-drop creature, at least 2 lands, all colors, mulligan to 5") && p.contains("not one named card"), "the opening hand is explained, with an example");
        check(p.strip().endsWith("then the \"# approximated\", \"# not possible\" and \"# covered\" lines.") && p.lastIndexOf("WHAT I WANT") > p.indexOf("THE DECK (") && p.lastIndexOf("Quiero que el Dreadmaw vaya tarde") > p.indexOf("THE DECK ("),
                "the player's words come after the deck, and the form is said once more at the end");
        check(!p.contains("HINTS THE DECK ALREADY HAS"), "no section for hints the deck doesn't have");
        // the example answer is one the app reads without a problem
        Deck goblins = new Deck("goblins");
        for (String n : new String[] { "Goblin Guide", "Foundry Street Denizen", "Skullclamp", "Mountain" }) goblins.getMain().add(card(n), 4);
        DeckHints.Read ex = DeckHints.parse(DeckHints.EXAMPLE_ANSWER, goblins);
        check(ex.problems().isEmpty() && ex.hints().plan().equals("aggro") && ex.hints().keep().equals(List.of("creature=1", "lands>=2", "min=6"))
                && ex.hints().when().get("Goblin Guide").size() == 2 && ex.hints().cards().get("Skullclamp").size() == 2, "the prompt's example reads: " + ex.problems() + " " + ex.hints());
        // a chatbot's note after a hint, on the same line
        DeckHints.Read inline = DeckHints.parse("card: Grizzly Bears = cast early   # why: \"los osos primero\"\n# not possible: nada", d);
        check(inline.problems().isEmpty() && inline.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.CAST_EARLY)), "a note after a hint is skipped: " + inline.problems());
        // a chatbot's ways of saying the opening hand, with notes in it: the 1-drop isn't lost
        for (String said : new String[] { "a 1-drop creature (Grizzly Bears, Llanowar Elves), at least 2 lands, all colors", "one 1-drop creature, at least 2 lands, all colors",
                "at least one 1-drop creature, at least 2 lands, both main colors", "a 1 mana value creature, 2+ lands, all colors",
                "a 1-drop creature such as Llanowar Elves, at least 2 lands, all colors", "a 1-drop creature + at least 2 lands + lands of both colors",
                "una criatura de coste 1, al menos 2 tierras, todos los colores", "una criatura de un maná, al menos dos tierras y una tierra de cada color" }) {
            DeckHints.Read k = DeckHints.parse("keep: " + said, d);
            check(k.problems().isEmpty() && k.hints().keep().equals(List.of("creature=1", "lands>=2", "colors")), "\"" + said + "\" reads: " + k.hints().keep() + " " + k.problems());
        }
        DeckHints.Read es = DeckHints.parse("mano inicial: una criatura de coste 1, mulligan hasta 5 cartas", d);
        check(es.problems().isEmpty() && es.hints().keep().equals(List.of("creature=1", "min=5")), "a Spanish opening hand line: " + es.hints().keep() + " " + es.problems());
        check(p.contains("ask me about it too") && p.contains("in those words, in English"), "the chatbot asks about the opening hand, and writes it in English");
        // opening hands of several hints add up; a number is replaced, and it is said
        DeckHints.Combined c = DeckHints.combine(List.of(
                new DeckHints.Group("", DeckHints.parse("keep: a 1-drop creature, at least 2 lands, all colors", d).hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("keep: mulligan to 5, at least 3 lands", d).hints(), List.of())));
        check(c.hints().keep().equals(List.of("creature=1", "colors", "min=5", "lands>=3")), "the opening hand adds up: " + c.hints().keep());
        check(c.notes().size() == 1 && c.notes().get(0).equals("Hint 2: the opening hand asks for at least 3 lands instead of at least 2 lands from hint 1."), "the replaced number is said: " + c.notes());
    }

    /** The creature type the AI names for Collective Inferno ("As this enchantment enters, choose a creature type"), with four Bears in play. */
    private static String chosenType(String[] names, String hints) {
        Deck d = deck(names);
        DeckHints.Read r = DeckHints.parse(hints, d);
        check(r.problems().isEmpty(), "the test's hints read: " + r.problems());
        DeckHints.attach(d, r.hints());
        if (!hints.isEmpty()) check(d.getAiHints().stream().anyMatch(h -> h.startsWith("CardSVar$Collective Inferno$AIChooseType$")), "the deck carries the hint: " + d.getAiHints());
        Game g = game(d);
        Player ai = g.getPlayers().get(0);
        for (int i = 0; i < 4; i++) put(g, ai, "Grizzly Bears", ZoneType.Battlefield);
        Card inferno = put(g, ai, "Collective Inferno", ZoneType.Hand);
        SpellAbility sa = forge.game.ability.AbilityFactory.getAbility(inferno, "ChooseCT");
        sa.setActivatingPlayer(ai);
        return ai.getController().chooseSomeType("Creature", sa, new ArrayList<>(forge.card.CardType.getAllCreatureTypes()));
    }

    private static void style() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse("deck: aggro\nstyle: aggressive, Hold tricks; counter-big-spells", d);
        check(r.problems().isEmpty() && r.hints().styles().equals(List.of(DeckHints.Style.AGGRESSIVE, DeckHints.Style.HOLD_TRICKS, DeckHints.Style.COUNTER_BIG)),
                "the styles are read, in any case and with - for spaces: " + r.problems() + " " + r.hints().styles());
        check(DeckHints.format(r.hints()).contains("style: aggressive, hold tricks, counter big spells"), "and written back: " + DeckHints.format(r.hints()));
        DeckHints.Read clash = DeckHints.parse("style: aggressive, cautious, sneaky", d);
        check(clash.hints().styles().equals(List.of(DeckHints.Style.CAUTIOUS)) && clash.problems().size() == 2,
                "a pair doesn't go together (the later is kept) and an unknown style is refused: " + clash.problems());
        var both = DeckHints.combine(List.of(new DeckHints.Group("", DeckHints.parse("style: tap out, aggressive", d).hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("style: keep mana open", d).hints(), List.of())));
        check(both.hints().styles().equals(List.of(DeckHints.Style.AGGRESSIVE, DeckHints.Style.KEEP_MANA_OPEN)) && both.notes().size() == 1,
                "a later hint's style wins over its pair only: " + both.hints().styles() + " " + both.notes());
        Path f = Files.createTempFile("hints", ".ai");
        try {
            Files.writeString(f, DeckHints.formatFile(List.of(new DeckHints.Group("fast", r.hints(), List.of()))));
            var back = DeckHints.parseFile(Files.readString(f), d);
            check(back.size() == 1 && back.get(0).hints().styles().equals(r.hints().styles()), "the side file keeps them");
        } finally { Files.deleteIfExists(f); }
        String prompt = DeckHints.prompt("t", d, "", DeckHints.Hints.NONE);
        check(prompt.contains("style:") && prompt.contains("hold tricks") && prompt.contains("keep mana open"), "the chatbot is told the styles");

        // the profile settings: the hinted seat plays its style, the other player keeps the Default profile
        Game g = game(hinted("style: aggressive, counter big spells, tap out"));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        check(forge.ai.AiProfileUtil.getBoolProperty(ai, forge.ai.AiProps.PLAY_AGGRO)
                && forge.ai.AiProfileUtil.getIntProperty(ai, forge.ai.AiProps.CHANCE_TO_ATTACK_INTO_TRADE) == 100
                && forge.ai.AiProfileUtil.getIntProperty(ai, forge.ai.AiProps.MIN_SPELL_CMC_TO_COUNTER) == 4
                && !forge.ai.AiProfileUtil.getBoolProperty(ai, forge.ai.AiProps.FLAT_MC_CONSIDER_HOLDING), "the deck's AI plays aggressive, counters big spells, taps out");
        AiController c = ((PlayerControllerAi) ai.getController()).getAi();
        check(c.getIntProperty(forge.ai.AiProps.CHANCE_TO_ATTACK_INTO_TRADE) == 100, "also through the AI's own getter");
        check(!forge.ai.AiProfileUtil.getBoolProperty(other, forge.ai.AiProps.PLAY_AGGRO)
                && forge.ai.AiProfileUtil.getIntProperty(other, forge.ai.AiProps.CHANCE_TO_ATTACK_INTO_TRADE) == 0
                && forge.ai.AiProfileUtil.getIntProperty(other, forge.ai.AiProps.MIN_SPELL_CMC_TO_COUNTER) == 0, "the other player keeps its profile");
        check(forge.ai.AiProfileUtil.getIntProperty(ai, forge.ai.AiProps.MULLIGAN_THRESHOLD)
                == forge.ai.AiProfileUtil.getIntProperty(other, forge.ai.AiProps.MULLIGAN_THRESHOLD), "a setting no style names stays the profile's");
        Game none = game(hinted("card: Grizzly Bears = cast early"));
        check(!forge.ai.AiProfileUtil.getBoolProperty(none.getPlayers().get(0), forge.ai.AiProps.PLAY_AGGRO), "a deck without styles changes nothing");

        // aggressive in play: the Bears attack into the other Bears (they trade) only when the deck plays aggressive
        check(!tradeAttack(""), "without a style the Bears don't attack into a trade");
        check(tradeAttack("style: aggressive"), "aggressive, they do");
    }

    private static void combo() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse("combo: sakura-tribe elder + Colossal Dreadmaw\ncombo: Colossal Dreadmaw + Sakura-Tribe Elder\n"
                + "win: Colossal Dreadmaw\ncombo: Grizzly Bears + Lightning Bolt\ncombo: Grizzly Bears", d);
        check(r.hints().combos().equals(List.of(List.of("Sakura-Tribe Elder", "Colossal Dreadmaw"))), "one combo, the same twice kept once: " + r.hints().combos());
        check(r.hints().wins().equals(List.of("Colossal Dreadmaw")), "the win card: " + r.hints().wins());
        check(r.problems().size() == 2 && r.problems().get(0).contains("Lightning Bolt") && r.problems().get(1).contains("two or more"),
                "a card not in the deck and a one-card combo are refused: " + r.problems());
        String text = DeckHints.format(r.hints());
        check(text.contains("combo: Sakura-Tribe Elder + Colossal Dreadmaw") && text.contains("win: Colossal Dreadmaw"), "written back: " + text);
        check(DeckHints.parse(text, d).hints().equals(r.hints()), "and read again the same");
        var both = DeckHints.combine(List.of(new DeckHints.Group("", r.hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("combo: Grizzly Bears + Fire // Ice\nwin: Grizzly Bears, Colossal Dreadmaw", d).hints(), List.of())));
        check(both.hints().combos().size() == 2 && both.hints().wins().equals(List.of("Colossal Dreadmaw", "Grizzly Bears")), "several hints add up: " + both.hints());
        String prompt = DeckHints.prompt("t", d, "", DeckHints.Hints.NONE);
        check(prompt.contains("combo: <card> + <card>") && prompt.contains("win: <card>"), "the chatbot is told about combos and win cards");

        // in the deck: the combo and the win card, and the win card is kept from discards and sacrifices
        Deck hd = hinted("combo: Sakura-Tribe Elder + Colossal Dreadmaw\nwin: Grizzly Bears");
        check(hd.getAiHints().contains("Combo$Sakura-Tribe Elder;Colossal Dreadmaw") && hd.getAiHints().contains("Win$Grizzly Bears")
                && hd.getAiHints().contains("CardSVar$Grizzly Bears$DoNotDiscardIfAble$True") && hd.getAiHints().contains("CardSVar$Grizzly Bears$AINeverSacrifice$True"),
                "the deck carries them: " + hd.getAiHints());
        check(new Deck(hd, "copy").getAiHints().contains("Combo$Sakura-Tribe Elder;Colossal Dreadmaw"),
                "a copy of the deck keeps the combo whole (Forge splits a deck's hints at |)");
        Deck told = hinted("win: Grizzly Bears\ncard: Grizzly Bears = discard first");
        check(!told.getAiHints().contains("CardSVar$Grizzly Bears$DoNotDiscardIfAble$True"), "unless the owner said to discard it first");
        Deck person = DeckHints.forPerson(hd);
        check(person.getAiHints().stream().noneMatch(h -> h.startsWith("Combo$") || h.startsWith("Win$")), "a person's seat gets none");

        // the AI's combo plan
        Game g = game(hd);
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        forge.ai.simulation.ComboPlan plan = forge.ai.simulation.ComboPlan.scan(ai);
        check(plan.has(forge.ai.simulation.ComboPlan.Kind.OWN) && plan.getCombos().size() == 2, "the plan has the combo and the win card: " + plan.getCombos());
        check(plan.isEmpty() && plan.primary() == null, "but the deck is not taken for a combo deck");
        AiController c = ((PlayerControllerAi) ai.getController()).getAi();
        check(c.deckPlan(ai).archetype != DeckPlan.Archetype.COMBO, "its plan stays " + c.deckPlan(ai).archetype);
        check(!forge.ai.simulation.ComboPlan.scan(other).has(forge.ai.simulation.ComboPlan.Kind.OWN), "the other player's plan has none");
        Card elder = put(g, ai, "Sakura-Tribe Elder", ZoneType.Library), fire = put(g, ai, "Fire // Ice", ZoneType.Library);
        check(plan.isKeyCard(elder) && !plan.isKeyCard(fire), "a combo piece is a key card, another card is not");
        int none = plan.term(ai);
        ai.getZone(ZoneType.Library).remove(elder);
        ai.getZone(ZoneType.Hand).add(elder);
        int one = plan.term(ai);
        put(g, ai, "Colossal Dreadmaw", ZoneType.Battlefield);
        int all = plan.term(ai);
        check(none == 0 && one > none && all > one, "the pieces are worth more together: " + none + " / " + one + " / " + all
                + " (hand " + ai.getCardsIn(ZoneType.Hand) + ", battlefield " + ai.getCardsIn(ZoneType.Battlefield) + ", " + plan.getCombos() + ")");

        // a win card is not what the AI discards
        String first = discard("");
        String kept = discard("win: " + first);
        check(!kept.equals(first) && !kept.equals("nothing"), "the " + first + " as a win card is kept; it throws away the " + kept);
        check(edict("win: Grizzly Bears", "Colossal Dreadmaw", "Grizzly Bears").equals("Colossal Dreadmaw"), "nor what it sacrifices");
    }

    private static void when() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse("card: Grizzly Bears = always attack until max speed, then keep home\n"
                + "card: Sakura-Tribe Elder = cast early from turn 3, expendable while my life is above 10\n"
                + "card: Colossal Dreadmaw = key card when the opponent is at 5 or less, never discard", d);
        check(r.problems().isEmpty(), "conditions are read: " + r.problems());
        var bears = r.hints().when().get("Grizzly Bears");
        check(bears != null && bears.size() == 2 && bears.get(0).hint() == DeckHints.CardHint.ALWAYS_ATTACK && bears.get(0).when().code().equals("speed<4")
                && bears.get(1).hint() == DeckHints.CardHint.KEEP_HOME && bears.get(1).when().code().equals("speed>=4"),
                "\"then\" holds when the condition before it doesn't: " + bears);
        check(!r.hints().cards().containsKey("Grizzly Bears"), "and the two attack hints don't clash: their conditions differ");
        var elder = r.hints().when().get("Sakura-Tribe Elder");
        check(elder.get(0).when().code().equals("turn>=3") && elder.get(1).when().code().equals("life>10"), "from turn 3, life above 10: " + elder);
        check(r.hints().when().get("Colossal Dreadmaw").get(0).when().code().equals("opplife<=5")
                && r.hints().cards().get("Colossal Dreadmaw").equals(List.of(DeckHints.CardHint.NEVER_DISCARD)), "a hint with and one without a condition on one card");
        String text = DeckHints.format(r.hints());
        check(text.contains("card: Grizzly Bears = always attack until max speed, keep home at max speed"), "written back: " + text);
        check(DeckHints.parse(text, d).hints().equals(r.hints()), "and read again the same");
        check(DeckHints.json(r.hints()).getAsJsonObject("cards").getAsJsonArray("Grizzly Bears").size() == 2, "the page gets them as words");
        DeckHints.Read bad = DeckHints.parse("card: Grizzly Bears = always attack sometimes\ncard: Colossal Dreadmaw = then keep home", d);
        check(bad.problems().size() == 2 && bad.hints().isEmpty(), "an unknown condition, and then with nothing before it, are refused: " + bad.problems());
        var both = DeckHints.combine(List.of(new DeckHints.Group("", r.hints(), List.of()),
                new DeckHints.Group("", DeckHints.parse("card: Grizzly Bears = keep home until max speed", d).hints(), List.of())));
        check(both.hints().when().get("Grizzly Bears").stream().noneMatch(t -> t.hint() == DeckHints.CardHint.ALWAYS_ATTACK) && both.notes().size() == 1,
                "a later hint with the same condition replaces: " + both.hints().when() + " " + both.notes());

        // in the deck, and on the card only while the condition holds
        Deck hd = hinted("card: Grizzly Bears = always attack until max speed, then keep home\ncard: Sakura-Tribe Elder = expendable while my life is above 10");
        check(hd.getAiHints().contains("CardSVar$Grizzly Bears$MustAttack$True$speed<4") && hd.getAiHints().contains("CardSVar$Grizzly Bears$AIKeepHome$True$speed>=4"),
                "the deck carries the conditions: " + hd.getAiHints());
        Game g = game(hd);
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        Card b = put(g, ai, "Grizzly Bears", ZoneType.Battlefield), e = put(g, ai, "Sakura-Tribe Elder", ZoneType.Battlefield);
        check(b.hasSVar("MustAttack") && !b.hasSVar("AIKeepHome"), "speed 0: it must attack: " + b.getSVars());
        check("-100".equals(e.getSVar("AIEvaluationModifier")), "life 20: the Elder is expendable");
        ai.setSpeed(4);
        ai.setLife(8, null);
        forge.game.card.DeckCardHints.refresh(g);
        check(!b.hasSVar("MustAttack") && b.hasSVar("AIKeepHome"), "max speed: it stays home: " + b.getSVars());
        check(!e.hasSVar("AIEvaluationModifier"), "life 8: no longer expendable: " + e.getSVars());
        ai.setSpeed(2);
        forge.game.card.DeckCardHints.refresh(g);
        check(b.hasSVar("MustAttack") && !b.hasSVar("AIKeepHome"), "speed down again: it attacks again");
        Card theirs = put(g, other, "Grizzly Bears", ZoneType.Battlefield);
        check(!theirs.hasSVar("MustAttack") && !theirs.hasSVar("AIKeepHome"), "the other player's Bears have none");

        // in play: into an untapped Dreadmaw the Bears attack (they must) until max speed, then stay home
        check(speedAttack(0), "speed 0: the Bears attack");
        check(!speedAttack(4), "speed 4: they stay home to block");
    }

    /** Whether the AI's Bears ("always attack until max speed, then keep home") attack into an opponent's Dreadmaw at this speed. */
    private static boolean speedAttack(int speed) {
        Game g = game(hinted("card: Grizzly Bears = always attack until max speed, then keep home"));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        ai.setSpeed(speed);
        put(g, ai, "Grizzly Bears", ZoneType.Battlefield);
        put(g, other, "Colossal Dreadmaw", ZoneType.Battlefield);
        forge.game.card.DeckCardHints.refresh(g);
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.COMBAT_DECLARE_ATTACKERS, ai, 3);
        forge.game.combat.Combat combat = new forge.game.combat.Combat(ai);
        new forge.ai.AiAttackController(ai).declareAttackers(combat);
        return !combat.getAttackers().isEmpty();
    }

    private static final String[] RG = { "Llanowar Elves", "Grizzly Bears", "Colossal Dreadmaw", "Lightning Bolt", "Forest", "Mountain" };

    private static void keep() throws Exception {
        LiveGame.initForge();
        Deck d = deck(RG);
        DeckHints.Read r = DeckHints.parse("keep: a one-drop creature, both colors; mulligan down to 5", d);
        check(r.problems().isEmpty() && r.hints().keep().equals(List.of("creature=1", "colors", "min=5")), "read: " + r.problems() + " " + r.hints().keep());
        check(DeckHints.parse("keep: Colossal Dreadmaw and at least 2 lands", d).hints().keep().equals(List.of("card=Colossal Dreadmaw", "lands>=2")),
                "a card of the deck, a number of lands");
        DeckHints.Read bad = DeckHints.parse("keep: something shiny, a 1-drop creature", d);
        check(bad.problems().size() == 1 && bad.hints().keep().equals(List.of("creature=1")), "what it can't look for is refused: " + bad.problems());
        String text = DeckHints.format(r.hints());
        check(text.contains("keep: a 1-drop creature, all colors, mulligan to 5"), "written back: " + text);
        check(DeckHints.parse(text, d).hints().equals(r.hints()), "and read again the same");
        DeckHints.attach(d, r.hints());
        check(d.getAiHints().contains("Keep$creature=1;colors;min=5"), "in the deck: " + d.getAiHints());

        Game g = game(d);
        Player ai = g.getPlayers().get(0);
        CardCollection good = hand(g, ai, "Llanowar Elves", "Forest", "Mountain", "Lightning Bolt", "Colossal Dreadmaw", "Forest", "Grizzly Bears");
        CardCollection noOne = hand(g, ai, "Forest", "Mountain", "Grizzly Bears", "Colossal Dreadmaw", "Lightning Bolt", "Forest", "Forest");
        CardCollection oneColor = hand(g, ai, "Llanowar Elves", "Forest", "Forest", "Grizzly Bears", "Colossal Dreadmaw", "Forest", "Grizzly Bears");
        check(forge.ai.DeckKeep.keep(ai, good, 0), "a 1-drop creature and both colors: kept");
        check(!forge.ai.DeckKeep.keep(ai, noOne, 0) && !forge.ai.DeckKeep.keep(ai, noOne, 1), "no 1-drop: back, at 7 and at 6");
        check(forge.ai.DeckKeep.keep(ai, noOne, 2), "at 5, the smallest hand asked for, it keeps what it has");
        check(!forge.ai.DeckKeep.keep(ai, oneColor, 0), "no Mountain for the red spells: back");
        Card elves = good.get(0), mountain = good.get(2);
        var bottom = forge.ai.DeckKeep.toBottom(ai, good, 2, new CardCollection(List.of(elves, mountain)));
        check(bottom.size() == 2 && !bottom.contains(elves) && !bottom.contains(mountain), "what the hand was kept for stays in it: " + bottom);
        Game none = game(deck(RG));
        check(forge.ai.DeckKeep.keep(none.getPlayers().get(0), noOne, 0) == null, "a deck without the hint: the AI's usual rules");

        // through the AI's own mulligan decision
        for (Card c : good) ai.getZone(ZoneType.Hand).add(c);
        check(((PlayerControllerAi) ai.getController()).mulliganKeepHand(ai, 0), "the AI keeps the good hand");
        for (Card c : good) ai.getZone(ZoneType.Hand).remove(c);
        for (Card c : noOne) ai.getZone(ZoneType.Hand).add(c);
        check(!((PlayerControllerAi) ai.getController()).mulliganKeepHand(ai, 0), "and sends back the one without a 1-drop");
    }

    private static void counts() throws Exception {
        LiveGame.initForge();
        Deck d = deck(CARDS);
        String[][] cases = {
            { "always attack while Colossal Dreadmaw is in play", "me:Battlefield:Card.namedColossal Dreadmaw>=1" },
            { "always attack while I control Colossal Dreadmaw", "me:Battlefield:Card.namedColossal Dreadmaw>=1" },
            { "always attack while Colossal Dreadmaw is not in play", "me:Battlefield:Card.namedColossal Dreadmaw=0" },
            { "always attack while the opponent controls Llanowar Elves", "opp:Battlefield:Card.namedLlanowar Elves>=1" },
            { "cast early from 4 lands", "me:Battlefield:Land>=4" },
            { "cast early before four lands", "me:Battlefield:Land<4" },
            { "key card with 3+ creatures", "me:Battlefield:Creature>=3" },
            { "key card while I have at least 2 artifacts", "me:Battlefield:Artifact>=2" },
            { "always attack while the opponent has no flyers", "opp:Battlefield:Creature.withFlying=0" },
            { "always attack while the opponent has no creatures", "opp:Battlefield:Creature=0" },
            { "keep home while the opponent has 2 or more creatures", "opp:Battlefield:Creature>=2" },
            { "never block with an empty hand", "me:Hand:Card=0" },
            { "cast late with 3+ cards in hand", "me:Hand:Card>=3" },
            { "expendable with 7+ cards in my graveyard", "me:Graveyard:Card>=7" },
            { "discard first with 2+ instants or sorceries in my graveyard", "me:Graveyard:Instant,Sorcery>=2" },
            { "sacrifice first while I have 2+ goblins", "me:Battlefield:Goblin>=2" },
            { "sacrifice first with an elf", "me:Battlefield:Elf>=1" },
            { "key card with 2+ tokens", "me:Battlefield:Card.token>=2" },
            { "always attack while I have 2+ creatures and my life is above 5", "me:Battlefield:Creature>=2&life>5" },
        };
        for (String[] c : cases) {
            DeckHints.Read r = DeckHints.parse("card: Grizzly Bears = " + c[0], d);
            var told = r.hints().when().get("Grizzly Bears");
            check(r.problems().isEmpty() && told != null && told.size() == 1 && told.get(0).when().code().equals(c[1]),
                    "\"" + c[0] + "\" -> " + c[1] + ": " + r.problems() + " " + told);
            String text = DeckHints.format(r.hints());
            check(DeckHints.parse(text, d).hints().equals(r.hints()), "written back and read again the same: " + text);
        }
        DeckHints.Read two = DeckHints.parse("card: Grizzly Bears = always attack while I have 2+ creatures and my life is above 5, then keep home", d);
        check(two.problems().size() == 1, "\"then\" after two conditions is refused: " + two.problems());
        DeckHints.Read unknown = DeckHints.parse("card: Grizzly Bears = always attack while Nothing Such Card is in play", d);
        check(unknown.problems().size() == 1, "a card that doesn't exist is refused: " + unknown.problems());

        // on the cards
        Game g = game(hinted("card: Grizzly Bears = always attack while Colossal Dreadmaw is in play, keep home while the opponent has 1+ flyers\n"
                + "card: Sakura-Tribe Elder = sacrifice first while I have 2+ goblins and my life is above 5"));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        Card bears = put(g, ai, "Grizzly Bears", ZoneType.Battlefield), elder = put(g, ai, "Sakura-Tribe Elder", ZoneType.Battlefield);
        check(!bears.hasSVar("MustAttack") && !bears.hasSVar("AIKeepHome") && !elder.hasSVar("SacMe"), "nothing holds yet: " + bears.getSVars());
        put(g, ai, "Colossal Dreadmaw", ZoneType.Battlefield);
        put(g, other, "Serra Angel", ZoneType.Battlefield);
        put(g, ai, "Goblin Guide", ZoneType.Battlefield);
        put(g, ai, "Goblin Guide", ZoneType.Battlefield);
        forge.game.card.DeckCardHints.refresh(g);
        check(bears.hasSVar("MustAttack") && bears.hasSVar("AIKeepHome"), "with the Dreadmaw in play it attacks; with an opposing flyer it stays home: " + bears.getSVars());
        check("5".equals(elder.getSVar("SacMe")), "two goblins and life above 5: sacrifice the Elder first");
        ai.setLife(4, null);
        forge.game.card.DeckCardHints.refresh(g);
        check(!elder.hasSVar("SacMe"), "at life 4 the second condition fails: " + elder.getSVars());
    }

    private static void play() throws Exception {
        LiveGame.initForge();
        // cast after combat
        Game g = game(hinted("card: Grizzly Bears = cast after combat"));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.MAIN1, ai, 3);
        for (int i = 0; i < 3; i++) put(g, ai, "Forest", ZoneType.Battlefield);
        SpellAbility late = put(g, ai, "Grizzly Bears", ZoneType.Hand).getFirstSpellAbility();
        late.setActivatingPlayer(ai);
        SpellAbility plain = put(g, ai, "Colossal Dreadmaw", ZoneType.Hand).getFirstSpellAbility();
        plain.setActivatingPlayer(ai);
        AiController c = ((PlayerControllerAi) ai.getController()).getAi();
        check(c.canPlaySa(late) == forge.ai.AiPlayDecision.WaitForMain2, "before combat the Bears wait: " + c.canPlaySa(late));
        check(!ComputerUtil.castPermanentInMain1(ai, late), "and are not a first-main-phase permanent");
        check(!forge.ai.simulation.FlatMonteCarloPicker.isDiscoverable(late), "the Strong AI isn't offered them before combat");
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.MAIN2, ai, 3);
        check(c.canPlaySa(late) != forge.ai.AiPlayDecision.WaitForMain2, "after combat they may go: " + c.canPlaySa(late));

        // never block: the opponent's Bears attack; the AI's Dreadmaw blocks them, unless told never to
        check(blocks(""), "without hints the Dreadmaw blocks the Bears");
        check(!blocks("card: Colossal Dreadmaw = never block"), "told never to block, it doesn't");

        // counter: the names reach the AI's profile, the deck's own or any card of the game
        Deck d = deck(CARDS);
        DeckHints.Read r = DeckHints.parse("counter: Llanowar Elves; Colossal Dreadmaw, Serra Angel; No Such Card", d);
        check(r.hints().counters().equals(List.of("Llanowar Elves", "Colossal Dreadmaw", "Serra Angel")) && r.problems().size() == 1,
                "cards to counter: " + r.hints().counters() + " " + r.problems());
        check(DeckHints.parse(DeckHints.format(r.hints()), d).hints().equals(r.hints()), "written back and read again");
        Game cg = game(hinted("counter: Llanowar Elves; Serra Angel"));
        check("Llanowar Elves;Serra Angel".equals(forge.ai.AiProfileUtil.getProperty(cg.getPlayers().get(0), forge.ai.AiProps.ALWAYS_COUNTER_SPELLS_FROM_NAMED_CARDS)),
                "the deck's AI always counters them: " + forge.ai.AiProfileUtil.getProperty(cg.getPlayers().get(0), forge.ai.AiProps.ALWAYS_COUNTER_SPELLS_FROM_NAMED_CARDS));
        check(!"Llanowar Elves;Serra Angel".equals(forge.ai.AiProfileUtil.getProperty(cg.getPlayers().get(1), forge.ai.AiProps.ALWAYS_COUNTER_SPELLS_FROM_NAMED_CARDS)), "the other player's doesn't");
    }

    /** Whether the AI blocks the opponent's attacking Grizzly Bears with its Colossal Dreadmaw. */
    private static boolean blocks(String hints) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        Card maw = put(g, ai, "Colossal Dreadmaw", ZoneType.Battlefield);
        Card bears = put(g, other, "Grizzly Bears", ZoneType.Battlefield);
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.COMBAT_DECLARE_BLOCKERS, other, 3);
        forge.game.combat.Combat combat = new forge.game.combat.Combat(other);
        combat.addAttacker(bears, ai);
        new forge.ai.AiBlockController(ai, false).assignBlockersForCombat(combat);
        return combat.getBlockers(bears).contains(maw);
    }

    /** Cards for a hand of the player, made but not put in any zone. */
    private static CardCollection hand(Game g, Player p, String... names) {
        CardCollection out = new CardCollection();
        for (String n : names) out.add(Card.fromPaperCard(card(n), p));
        return out;
    }

    /** Whether the AI attacks with a Grizzly Bears into an opponent's untapped Grizzly Bears (an even trade). */
    private static boolean tradeAttack(String hints) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        put(g, ai, "Grizzly Bears", ZoneType.Battlefield);
        put(g, other, "Grizzly Bears", ZoneType.Battlefield);
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.COMBAT_DECLARE_ATTACKERS, ai, 3);
        forge.game.combat.Combat combat = new forge.game.combat.Combat(ai);
        new forge.ai.AiAttackController(ai).declareAttackers(combat);
        return !combat.getAttackers().isEmpty();
    }

    /** What the AI sacrifices of these creatures to an opponent's Diabolic Edict. */
    private static String edict(String hints, String... creatures) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0), other = g.getPlayers().get(1);
        CardCollection mine = new CardCollection();
        for (String n : creatures) mine.add(put(g, ai, n, ZoneType.Battlefield));
        SpellAbility sa = put(g, other, "Diabolic Edict", ZoneType.Hand).getFirstSpellAbility();
        sa.setActivatingPlayer(other);
        CardCollection out = ComputerUtil.choosePermanentsToSacrifice(ai, mine, 1, sa, false, false);
        return out.isEmpty() ? "nothing" : out.get(0).getName();
    }

    /** The AI's attackers on its own turn with a Bears and a Dreadmaw, against an opponent with nothing on the table. */
    private static List<String> attackers(String hints) {
        Game g = game(hinted(hints));
        Player ai = g.getPlayers().get(0);
        put(g, ai, "Grizzly Bears", ZoneType.Battlefield);
        put(g, ai, "Colossal Dreadmaw", ZoneType.Battlefield);
        g.getPhaseHandler().devModeSet(forge.game.phase.PhaseType.COMBAT_DECLARE_ATTACKERS, ai, 3);
        forge.game.combat.Combat combat = new forge.game.combat.Combat(ai);
        new forge.ai.AiAttackController(ai).declareAttackers(combat);
        List<String> out = new ArrayList<>();
        for (Card c : combat.getAttackers()) out.add(c.getName());
        return out;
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
    private static final String[] CORE = { "Collector's Cage", "Azorius Signet", "Plains", "Island" };

    /** The spell the AI casts first on turn 2: Mendicant Core in the command zone, a Cage and a Signet in hand, two lands. */
    private static String coreFirst(String hints) {
        Deck d = deck(CORE);
        d.getOrCreate(forge.deck.DeckSection.Commander).add(card("Mendicant Core, Guidelight"), 1);
        DeckHints.Read r = DeckHints.parse(hints, d);
        check(r.problems().isEmpty(), "the test's hints read: " + r.problems());
        DeckHints.attach(d, r.hints());
        Game g = game(d);
        Player ai = g.getPlayers().get(0);
        put(g, ai, "Plains", ZoneType.Battlefield);
        put(g, ai, "Island", ZoneType.Battlefield);
        List<SpellAbility> all = new ArrayList<>();
        for (Object[] c : new Object[][] { { "Mendicant Core, Guidelight", ZoneType.Command }, { "Collector's Cage", ZoneType.Hand }, { "Azorius Signet", ZoneType.Hand } }) {
            SpellAbility sa = put(g, ai, (String) c[0], (ZoneType) c[1]).getFirstSpellAbility();
            sa.setActivatingPlayer(ai);
            all.add(sa);
        }
        ComputerUtilAbility.sortSpellAbilities(all);
        return all.get(0).getHostCard().getName();
    }

    private static void priority() throws Exception {
        LiveGame.initForge();
        // the words
        Deck d = deck(CARDS);
        for (String w : new String[] { "priority 10", "Priority: 10", "priority 10/10", "priority level 10" }) {
            DeckHints.Read r = DeckHints.parse("card: Grizzly Bears = " + w, d);
            check(r.problems().isEmpty() && r.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.PRIORITY_10)), "\"" + w + "\" reads: " + r.problems());
        }
        DeckHints.Read r = DeckHints.parse("card: Grizzly Bears = cast early, priority 3", d);
        check(r.hints().cards().get("Grizzly Bears").equals(List.of(DeckHints.CardHint.PRIORITY_3)) && r.problems().size() == 1, "a priority replaces cast early: " + r.problems());
        check(!DeckHints.parse("card: Grizzly Bears = priority 11", d).problems().isEmpty(), "11 is no priority");
        check(DeckHints.parse("card: Grizzly Bears = priority 10 until turn 4", d).problems().isEmpty(), "a priority takes a condition");
        check(DeckHints.format(DeckHints.parse("card: Grizzly Bears = priority 7", d).hints()).contains("card: Grizzly Bears = priority 7"), "written back");
        String cat = DeckHints.catalog().toString();
        check(cat.contains("\"id\":\"priority\"") && cat.contains("\"value\":\"level\"") && !cat.contains("priority 1\""), "the page gets one priority hint with a level");
        String p = DeckHints.prompt("t", d, "el comandante primero", DeckHints.Hints.NONE);
        check(p.contains("- priority <1 to 10>: ") && !p.contains("- priority 1: "), "the chatbot is told the scale once");
        // the game: the user's turn 2
        String none = coreFirst("card: Collector's Cage = cast early");
        check(!none.equals("Mendicant Core, Guidelight"), "with the Cage cast early, the commander waits: " + none);
        String told = coreFirst("card: Collector's Cage = cast early\ncard: Mendicant Core, Guidelight = priority 10");
        check(told.equals("Mendicant Core, Guidelight"), "priority 10: the commander goes first: " + told);
        String seven = coreFirst("card: Collector's Cage = priority 9\ncard: Mendicant Core, Guidelight = priority 7");
        check(seven.equals("Collector's Cage"), "a higher number goes first: " + seven);
    }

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
