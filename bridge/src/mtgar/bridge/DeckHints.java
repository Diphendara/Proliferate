// mtg-ar bridge. Copyright (C) 2027 Proliferate contributors. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;

/**
 * Deck AI hints: what a deck is about and how the AI should play some of its cards, written by the deck's owner.
 * <p>
 * They are kept beside the deck file, in "&lt;deck file&gt;.ai" (x.txt -&gt; x.txt.ai), so they move with the deck when it is
 * renamed, deleted or restored (AppServer's side files), and the deck file itself stays a plain list that any site can
 * read. The file is plain text that people may write by hand, or that a chatbot writes for them (see {@link #prompt}). A
 * deck has any number of hints, each with the owner's own words (any language) and the rules that came from them; the AI
 * is told all of them together ({@link #combine}):
 * <pre>
 *   [hint]
 *   words: Quiero que sacrifique los elfos primero y que nunca descarte el Craterhoof
 *   card: Sakura-Tribe Elder = sacrifice first
 *   card: Craterhoof Behemoth = never discard
 *
 *   [hint]
 *   deck: combo
 * </pre>
 * When a deck is read for a game ({@link DeckImport#read}) the hints go into the Forge deck's own AI hints
 * ({@link Deck#getAiHints()}): "Plan$&lt;archetype&gt;" for the deck, read by the Strong AI's deck plan, and
 * "CardSVar$&lt;card&gt;$&lt;SVar&gt;$&lt;value&gt;" for each card, which the engine puts on every copy of that card
 * (forge.game.card.DeckCardHints). The card hints are SVars the AI already reads from card scripts, with the values
 * Forge's own cards use, except AIPriorityModifier: Forge's cards use 9, but for creatures the AI mixes the priority
 * with how good each creature is, and 9 did not put a Grizzly Bears before a Colossal Dreadmaw; 30 does.
 */
final class DeckHints {
    private DeckHints() {}

    /** The side file of a deck file: "x.txt" -> "x.txt.ai". */
    static final String EXT = ".ai";

    /** One hint the owner can give a card, and what the AI is told for it. group: hints of one group exclude each other. */
    enum CardHint {
        SACRIFICE_FIRST("sacrifice first", "SacMe", "5", "sacrifice",
                "When the AI has to sacrifice something, it picks this card before the others."),
        DISCARD_FIRST("discard first", "DiscardMe", "5", "discard",
                "When the AI has to discard, it throws this card away before the others."),
        NEVER_DISCARD("never discard", "DoNotDiscardIfAble", "True", "discard",
                "The AI keeps this card in hand when it has to discard, if it has anything else."),
        CAST_EARLY("cast early", "AIPriorityModifier", "30", "timing",
                "When the AI can cast several spells, this one goes first."),
        CAST_LATE("cast late", "AIPriorityModifier", "-30", "timing",
                "When the AI can cast several spells, this one waits until the others are cast."),
        ALWAYS_ATTACK("always attack", "MustAttack", "True", "attack",
                "The AI attacks with this creature whenever it can.");

        final String words, svar, value, group, about;

        CardHint(String words, String svar, String value, String group, String about) {
            this.words = words;
            this.svar = svar;
            this.value = value;
            this.group = group;
            this.about = about;
        }

        /** The hint these words name ("Sacrifice first", "sacrifice-first", "SACRIFICE_FIRST"), or null. */
        static CardHint of(String text) {
            String t = key(text);
            for (CardHint h : values()) if (key(h.words).equals(t) || key(h.name()).equals(t)) return h;
            return null;
        }
    }

    /** What a deck can be about: the Strong AI's deck plans (forge.ai.simulation.DeckPlan.Archetype). */
    static final Map<String, String> PLANS = new LinkedHashMap<>();
    static {
        PLANS.put("aggro", "Attacks early and often; the opponent's life counts more than its own.");
        PLANS.put("burn", "Damage spells straight at the opponent; every point of damage counts.");
        PLANS.put("control", "Answers threats and wins late; its own life counts more.");
        PLANS.put("combo", "Builds towards a combo; looks further ahead in every line.");
        PLANS.put("ramp", "Makes mana first, then casts big spells.");
        PLANS.put("lands", "Plays the long game around its lands.");
        PLANS.put("midrange", "A balanced deck: creatures and answers.");
    }

    /** A deck's hints: its plan ("" = worked out by the AI) and the hints of each card, by the card's Forge name. */
    record Hints(String plan, Map<String, List<CardHint>> cards) {
        static final Hints NONE = new Hints("", Map.of());

        Hints {
            plan = plan == null ? "" : plan;
            Map<String, List<CardHint>> copy = new LinkedHashMap<>();
            if (cards != null) cards.forEach((k, v) -> { if (v != null && !v.isEmpty()) copy.put(k, List.copyOf(v)); });
            cards = java.util.Collections.unmodifiableMap(copy);
        }

        boolean isEmpty() { return plan.isEmpty() && cards.isEmpty(); }
    }

    /** What reading a hints text gave: the hints that could be used, and a line for each that could not. */
    record Read(Hints hints, List<String> problems) {}

    // ------------------------------------------------------------------ the text

    /**
     * Reads a hints text. deck (may be null) gives the card names: a card that is not in it is a problem, and names are
     * written the way the deck has them. Forgiving where a person or a chatbot might differ: any case, "-", "*" and
     * numbered bullets, code fences, "plan:" for "deck:", several hints after one "=" (or ":") split by commas.
     */
    static Read parse(String text, Deck deck) {
        String plan = "";
        Map<String, List<CardHint>> cards = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, String> names = deck == null ? null : cardNames(deck);
        if (text == null) text = "";
        int n = 0;
        for (String raw : text.split("\r?\n")) {
            n++;
            String line = raw.strip();
            if (line.startsWith("```")) continue;
            line = line.replaceFirst("^([-*\u2022]|\\d+[.)])\\s+", "").strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            int colon = line.indexOf(':');
            String head = colon < 0 ? "" : key(line.substring(0, colon));
            String rest = colon < 0 ? "" : line.substring(colon + 1).strip();
            if (head.equals("deck") || head.equals("plan")) {
                String p = rest.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                if (PLANS.containsKey(p)) plan = p;
                else problems.add("Line " + n + ": \"" + rest + "\" is not a deck plan (" + String.join(", ", PLANS.keySet()) + ").");
            } else if (head.equals("card")) {
                int eq = rest.lastIndexOf('=');
                if (eq < 0) { problems.add("Line " + n + ": write the card, then \"=\" and what to do: " + line); continue; }
                String name = rest.substring(0, eq).strip().replaceAll("^\"|\"$", "");
                String card = names == null ? name : names.get(key(name));
                if (card == null) { problems.add("Line " + n + ": \"" + name + "\" is not in this deck."); continue; }
                List<CardHint> list = new ArrayList<>(cards.getOrDefault(card, List.of()));
                for (String w : rest.substring(eq + 1).split("[,;]| and ")) {
                    if (w.isBlank()) continue;
                    CardHint h = CardHint.of(w);
                    if (h == null) { problems.add("Line " + n + ": \"" + w.strip() + "\" is not a hint the AI knows (" + card + ")."); continue; }
                    CardHint clash = list.stream().filter(o -> o.group.equals(h.group) && o != h).findFirst().orElse(null);
                    if (clash != null) { problems.add("Line " + n + ": " + card + ": \"" + h.words + "\" and \"" + clash.words + "\" can't go together; \"" + h.words + "\" is kept."); list.remove(clash); }
                    if (!list.contains(h)) list.add(h);
                }
                if (list.isEmpty()) cards.remove(card); else cards.put(card, list);
            } else {
                problems.add("Line " + n + ": not understood (lines start with \"deck:\" or \"card:\"): " + line);
            }
        }
        return new Read(new Hints(plan, cards), problems);
    }

    /** The hints as text, in the form parse reads. */
    static String format(Hints h) {
        StringBuilder b = new StringBuilder();
        if (!h.plan().isEmpty()) b.append("deck: ").append(h.plan()).append('\n');
        h.cards().forEach((card, list) -> b.append("card: ").append(card).append(" = ")
                .append(String.join(", ", list.stream().map(x -> x.words).toList())).append('\n'));
        return b.toString();
    }

    // ------------------------------------------------------------------ several hints per deck

    /**
     * One thing the owner asked for: their own words, as they wrote them (any language; "" for hints picked in the menus),
     * and the hints that came from them. A deck has any number; the AI is told all of them together ({@link #combine}).
     */
    record Group(String words, Hints hints, List<String> problems) {
        Group {
            words = words == null ? "" : words.strip();
            hints = hints == null ? Hints.NONE : hints;
            problems = problems == null ? List.of() : List.copyOf(problems);
        }
    }

    /** All of a deck's hints together, as the AI gets them, and a line for each one a later hint changed. */
    record Combined(Hints hints, List<String> notes) {}

    /** The line that starts each hint in the side file. */
    static final String GROUP = "[hint]";
    /** The lines of a hint that keep the owner's own words. */
    static final String WORDS = "words:";

    /**
     * Reads a side file: hints that each start with "[hint]", their own words on "words:" lines, then their "deck:" and
     * "card:" lines. Lines before the first "[hint]" are a hint of their own (a file written by hand, or before there were
     * several).
     */
    static List<Group> parseFile(String text, Deck deck) {
        List<Group> out = new ArrayList<>();
        List<String> words = new ArrayList<>(), rules = new ArrayList<>();
        Runnable close = () -> {
            if (!words.isEmpty() || rules.stream().anyMatch(l -> !l.isBlank() && !l.strip().startsWith("#"))) {   // the file's own comment is no hint
                Read r = parse(String.join("\n", rules), deck);
                out.add(new Group(String.join("\n", words), r.hints(), r.problems()));
            }
            words.clear();
            rules.clear();
        };
        for (String raw : (text == null ? "" : text).split("\r?\n", -1)) {
            String line = raw.strip();
            if (line.equalsIgnoreCase(GROUP)) { close.run(); continue; }
            if (line.regionMatches(true, 0, WORDS, 0, WORDS.length())) {
                String w = raw.substring(raw.toLowerCase(Locale.ROOT).indexOf(WORDS) + WORDS.length());
                words.add(w.startsWith(" ") ? w.substring(1) : w);
                continue;
            }
            rules.add(raw);
        }
        close.run();
        return out;
    }

    /** The side file for these hints; hints without any rule are left out (their words alone tell the AI nothing). */
    static String formatFile(List<Group> groups) {
        StringBuilder b = new StringBuilder("# AI hints for this deck (Proliferate). Each [hint] is one thing you asked for, in your own words;\n"
                + "# an AI that plays the deck follows all of them together, a later hint winning over an earlier one.\n");
        for (Group g : groups) {
            if (g.hints().isEmpty()) continue;
            b.append('\n').append(GROUP).append('\n');
            if (!g.words().isEmpty()) for (String w : g.words().split("\r?\n", -1)) b.append(WORDS).append(w.isEmpty() ? "" : " " + w).append('\n');
            b.append(format(g.hints()));
        }
        return b.toString();
    }

    /**
     * All the hints together, in order: a later hint's plan replaces an earlier one, and a later card hint replaces an
     * earlier one of the same kind on that card (cast early / cast late); each replacement is a note for the page.
     */
    static Combined combine(List<Group> groups) {
        String plan = "";
        int planFrom = 0;
        Map<String, List<CardHint>> cards = new LinkedHashMap<>();
        Map<String, Integer> from = new java.util.HashMap<>();   // card + "|" + kind -> the hint (1, 2...) it came from
        List<String> notes = new ArrayList<>();
        int n = 0;
        for (Group g : groups) {
            n++;
            Hints h = g.hints();
            if (!h.plan().isEmpty()) {
                if (!plan.isEmpty() && !plan.equals(h.plan())) notes.add("Hint " + n + " makes the deck " + h.plan() + "; hint " + planFrom + " said " + plan + ".");
                plan = h.plan();
                planFrom = n;
            }
            for (Map.Entry<String, List<CardHint>> e : h.cards().entrySet()) {
                List<CardHint> list = cards.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                for (CardHint x : e.getValue()) {
                    CardHint old = list.stream().filter(o -> o.group.equals(x.group)).findFirst().orElse(null);
                    if (old != null && old != x) {
                        notes.add("Hint " + n + ": " + e.getKey() + " \"" + x.words + "\" replaces \"" + old.words + "\" from hint " + from.get(e.getKey() + "|" + x.group) + ".");
                        list.remove(old);
                    }
                    if (!list.contains(x)) list.add(x);
                    from.put(e.getKey() + "|" + x.group, n);
                }
            }
        }
        return new Combined(new Hints(plan, cards), notes);
    }

    // ------------------------------------------------------------------ the side file

    static File fileOf(File deckFile) { return new File(deckFile.getParentFile(), deckFile.getName() + EXT); }

    /** The raw text of a deck's hints file, "" when there is none. */
    static String text(File deckFile) {
        File f = fileOf(deckFile);
        if (!f.isFile()) return "";
        try {
            return DeckImport.readText(f.toPath());
        } catch (IOException e) {
            System.err.println("Deck hints: could not read " + f.getName() + ": " + e);
            return "";
        }
    }

    /** Writes a deck's hints (no hint with a rule: the file goes). */
    static void save(File deckFile, List<Group> groups) throws IOException {
        File f = fileOf(deckFile);
        if (groups.stream().allMatch(g -> g.hints().isEmpty())) { Files.deleteIfExists(f.toPath()); return; }
        Files.writeString(f.toPath(), formatFile(groups), StandardCharsets.UTF_8);
    }

    /** When the hints file last changed (0 = none): part of a read deck's cache key. */
    static long stamp(File deckFile) {
        File f = fileOf(deckFile);
        return f.isFile() ? f.lastModified() * 31 + f.length() : 0;
    }

    // ------------------------------------------------------------------ into the game

    /** Puts the hints of the deck file (if any), all of them together, into the Forge deck's AI hints, replacing earlier ones. */
    static void attach(File deckFile, Deck deck) {
        if (deckFile == null || deck == null) return;
        String t = text(deckFile);
        if (t.isBlank() && !has(deck)) return;
        attach(deck, combine(parseFile(t, deck)).hints());
    }

    static void attach(Deck deck, Hints h) {
        strip(deck);
        if (!h.plan().isEmpty()) deck.getAiHints().add("Plan$" + h.plan());
        h.cards().forEach((card, list) -> {
            for (CardHint x : list) deck.getAiHints().add("CardSVar$" + card + "$" + x.svar + "$" + x.value);
        });
    }

    /** True when the deck carries hints of ours. */
    static boolean has(Deck deck) {
        return deck != null && deck.getAiHints().stream().anyMatch(DeckHints::ours);
    }

    /** The deck without our hints (Forge's own, such as SideboardingPlan, stay). */
    static void strip(Deck deck) {
        deck.getAiHints().removeIf(DeckHints::ours);
    }

    /** A copy of the deck without our hints, for a seat a person plays (hints are for the AI); the deck itself if it has none. */
    static Deck forPerson(Deck deck) {
        if (!has(deck)) return deck;
        Deck copy = new Deck(deck, deck.getName());
        strip(copy);
        return copy;
    }

    private static boolean ours(String h) {
        String l = h.toLowerCase(Locale.ROOT);
        return l.startsWith("plan$") || l.startsWith("cardsvar$");
    }

    // ------------------------------------------------------------------ the app's routes (AppServer)

    /** A deck file directly in the decks folder, read with its cards; an IllegalArgumentException with a plain message otherwise. */
    private static Deck deckIn(File decks, String file) throws IOException {
        File f = AppServer.plainFileIn(decks, file);
        if (f == null || !AppServer.isDeckName(file)) throw new IllegalArgumentException("bad deck file name");
        if (!f.isFile()) throw new IllegalArgumentException("no such deck file: " + file);
        DeckImport.Result r = DeckImport.read(f, true);
        Deck d = r.parsed() != null ? r.parsed() : r.deck();
        if (d == null || deckCards(d).isEmpty()) throw new IllegalArgumentException(file + ": " + String.join("; ", r.problems()));
        return d;
    }

    /** The answer for a deck's hints: each hint, all of them together, and what the page needs to edit them. */
    private static JsonObject answer(String file, Deck d, List<Group> groups) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("file", file);
        JsonArray gs = new JsonArray();
        for (Group g : groups) {
            JsonObject j = new JsonObject();
            j.addProperty("words", g.words());
            j.add("hints", json(g.hints()));
            j.addProperty("text", format(g.hints()));
            j.add("problems", strings(g.problems()));
            gs.add(j);
        }
        o.add("groups", gs);
        Combined c = combine(groups);
        o.add("combined", json(c.hints()));
        o.add("notes", strings(c.notes()));
        o.add("cards", strings(deckCards(d)));
        o.add("catalog", catalog());
        return o;
    }

    /**
     * GET /api/deck/hints?file=x.txt -> {"ok":true,"file","groups":[{"words","hints":{"plan","cards":{name:[hint words]}},
     * "text","problems"}],"combined":{"plan","cards"},"notes":[],"cards":[names],"catalog":{"plans","cardHints"}}.
     */
    static JsonObject get(File decks, String file) throws IOException {
        Deck d = deckIn(decks, file);
        return answer(file, d, parseFile(text(new File(decks, file)), d));
    }

    /**
     * POST /api/deck/hints {"file","groups":[{"words","text"}],"save":false} -> the same answer as GET for these hints
     * (each text is read and checked). With "save":true they are saved, those without a rule left out. {"text"} alone is
     * one hint without words.
     */
    static JsonObject check(File decks, JsonObject req) throws IOException {
        String file = str(req, "file");
        Deck d = deckIn(decks, file);
        List<Group> groups = new ArrayList<>();
        if (req.has("groups") && req.get("groups").isJsonArray()) {
            for (var e : req.getAsJsonArray("groups")) {
                if (!e.isJsonObject()) continue;
                Read r = parse(str(e.getAsJsonObject(), "text"), d);
                groups.add(new Group(str(e.getAsJsonObject(), "words"), r.hints(), r.problems()));
            }
        } else {
            Read r = parse(str(req, "text"), d);
            groups.add(new Group("", r.hints(), r.problems()));
        }
        boolean save = req.has("save") && req.get("save").isJsonPrimitive() && req.get("save").getAsBoolean();
        if (save) {
            save(new File(decks, file), groups);
            groups.removeIf(g -> g.hints().isEmpty());
        }
        JsonObject o = answer(file, d, groups);
        o.addProperty("saved", save);
        return o;
    }

    /**
     * POST /api/deck/hints/prompt {"file","wish","skip"} -> {"ok":true,"prompt"}: the text to paste into a chatbot. The
     * deck's other hints go with it (skip: the number, from 0, of the hint being changed, which is left out).
     */
    static JsonObject promptFor(File decks, JsonObject req) throws IOException {
        String file = str(req, "file");
        Deck d = deckIn(decks, file);
        List<Group> others = new ArrayList<>(parseFile(text(new File(decks, file)), d));
        int skip = req.has("skip") && req.get("skip").isJsonPrimitive() ? req.get("skip").getAsInt() : -1;
        if (skip >= 0 && skip < others.size()) others.remove(skip);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("prompt", prompt(file.replaceFirst("(?i)\\.(txt|dck|dec)$", ""), d, str(req, "wish"), combine(others).hints()));
        return o;
    }

    private static String str(JsonObject o, String field) {
        return o != null && o.has(field) && o.get(field).isJsonPrimitive() ? o.get(field).getAsString() : "";
    }

    private static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }

    // ------------------------------------------------------------------ names, JSON, the prompt

    /** Every card of the deck (main, sideboard, commanders...), by key(name) and by key(face name) -> the Forge name. */
    static Map<String, String> cardNames(Deck deck) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<DeckSection, forge.deck.CardPool> sec : deck) {
            for (Map.Entry<PaperCard, Integer> e : sec.getValue()) {
                String name = e.getKey().getName();
                out.putIfAbsent(key(name), name);
                for (String face : name.split("\\s*//\\s*")) out.putIfAbsent(key(face), name);
            }
        }
        return out;
    }

    /** The deck's card names, each once, in deck order (commanders first). */
    static List<String> deckCards(Deck deck) {
        Set<String> out = new LinkedHashSet<>();
        if (deck.has(DeckSection.Commander)) for (PaperCard pc : deck.get(DeckSection.Commander).toFlatList()) out.add(pc.getName());
        for (Map.Entry<DeckSection, forge.deck.CardPool> sec : deck) for (Map.Entry<PaperCard, Integer> e : sec.getValue()) out.add(e.getKey().getName());
        return new ArrayList<>(out);
    }

    /** Lower case, letters and digits only: "Sakura-Tribe Elder" and "sakura tribe elder" are the same name. */
    static String key(String s) {
        return s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** What the AI can be told, for the page: plans and card hints with their words and meaning. */
    static JsonObject catalog() {
        JsonObject o = new JsonObject();
        JsonArray plans = new JsonArray();
        PLANS.forEach((id, about) -> { JsonObject p = new JsonObject(); p.addProperty("id", id); p.addProperty("about", about); plans.add(p); });
        o.add("plans", plans);
        JsonArray hints = new JsonArray();
        for (CardHint h : CardHint.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", h.words);
            j.addProperty("group", h.group);
            j.addProperty("about", h.about);
            hints.add(j);
        }
        o.add("cardHints", hints);
        return o;
    }

    static JsonObject json(Hints h) {
        JsonObject o = new JsonObject();
        o.addProperty("plan", h.plan());
        JsonObject cards = new JsonObject();
        h.cards().forEach((card, list) -> { JsonArray a = new JsonArray(); list.forEach(x -> a.add(x.words)); cards.add(card, a); });
        o.add("cards", cards);
        return o;
    }

    /**
     * The text a person pastes into a chatbot of their choice, with what they want in their own words: the deck list,
     * what the AI can be told, and the exact form of the answer, which they paste back (parse reads it).
     */
    static String prompt(String deckName, Deck deck, String wish, Hints now) {
        StringBuilder b = new StringBuilder();
        b.append("I play Magic: The Gathering against a computer opponent (the Forge rules engine). The computer will play my deck \"")
                .append(deckName).append("\", and I can give its AI a few hints about how to play it.\n\n");
        b.append("Turn what I want (below) into hints. Answer ONLY with lines in this exact form, nothing else:\n");
        b.append("deck: <one plan>\ncard: <card name from the list> = <hint>, <hint>\n\n");
        b.append("Plans (at most one \"deck:\" line; leave it out if none fits):\n");
        PLANS.forEach((id, about) -> b.append("- ").append(id).append(": ").append(about).append('\n'));
        b.append("\nCard hints (only these words; never two of the same kind on one card):\n");
        for (CardHint h : CardHint.values()) b.append("- ").append(h.words).append(": ").append(h.about).append(" [kind: ").append(h.group).append("]\n");
        b.append("\nOnly give hints that clearly follow from what I want or from how the deck works. Use card names exactly as in the list.\n\n");
        b.append("What I want (in my own words, any language):\n").append(wish == null || wish.isBlank() ? "<write here what the deck is about and how some cards should be played>" : wish.strip()).append("\n\n");
        if (now != null && !now.isEmpty()) b.append("Hints the deck already has (they stay; don't repeat them, answer only with what is new or different):\n").append(format(now)).append('\n');
        b.append("The deck:\n");
        for (String c : deckCards(deck)) b.append(c).append('\n');
        return b.toString();
    }
}
