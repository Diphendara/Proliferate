// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Decks from the PC to the phone (PhoneDecks), two apps on one computer. */
final class PhoneDeckTests {
    private PhoneDeckTests() {}

    static void sendAndGet() throws Exception {
        System.setProperty("proliferate.phoneLoopback", "true");
        PhoneDecks.findPort = 17783;
        Path dir = Files.createTempDirectory("phone-decks");
        File pc = dir.resolve("pc").toFile(), phone = dir.resolve("phone").toFile();
        pc.mkdirs();
        String elves = "1 Llanowar Elves (M19) 314\r\n99 Forest\r\n";
        Files.writeString(pc.toPath().resolve("Elves.txt"), elves);
        Files.writeString(pc.toPath().resolve("Æther & Søn.txt"), "100 Island");
        Files.writeString(pc.toPath().resolve("Secret.txt"), "100 Swamp");
        PhoneDecks a = new PhoneDecks(pc), b = new PhoneDecks(phone);
        try {
            check(!ok(call(a, "send", "{\"files\":[]}")) && !ok(call(a, "send", "{\"files\":[\"../prefs.json\"]}")), "nothing chosen, or a file that is no deck: refused");
            JsonObject s = call(a, "send", "{\"files\":[\"Elves.txt\",\"Æther & Søn.txt\"]}");
            String code = s.get("code").getAsString(), link = s.get("link").getAsString();
            check(ok(s) && s.get("open").getAsBoolean() && code.matches("[A-Z2-9]{6}") && link.endsWith("/d/" + code) && link.length() < 60, "a code and a short link: " + link);

            JsonObject g = call(b, "get", "{\"link\":\"" + link + "\"}");
            check(ok(g) && g.getAsJsonArray("saved").size() == 2 && !new File(phone, "Secret.txt").exists(), "both chosen decks came, the other stayed: " + g);
            check(Files.readString(phone.toPath().resolve("Elves.txt")).equals(elves), "with the same art");
            g = call(b, "get", "{\"code\":\"" + code.toLowerCase() + "\"}");
            check(ok(g) && g.getAsJsonArray("same").size() == 2 && g.getAsJsonArray("saved").isEmpty(), "the typed code finds the PC by itself; nothing twice: " + g);

            Files.writeString(phone.toPath().resolve("Elves.txt"), "100 Forest");
            g = call(b, "get", "{\"link\":\"" + link + "\"}");
            check(g.getAsJsonArray("changed").size() == 1 && Files.readString(phone.toPath().resolve("Elves.txt")).equals("100 Forest"), "a deck changed on the phone is not written over unasked: " + g);
            g = call(b, "get", "{\"link\":\"" + link + "\",\"replace\":true}");
            check(g.getAsJsonArray("saved").size() == 1 && phone.list((d, n) -> n.startsWith("Elves (before")).length == 1, "replaced when asked, the old list is kept");
            check(call(a, "send", null).get("taken").getAsInt() == 4, "the PC sees that they were fetched");

            String base = link.substring(0, link.indexOf("/d/"));
            check(status(base + "/d/" + code) == 200 && status(base + "/decks/ZZZZZZ") == 404 && status(base + "/") == 404 && status(base + "/decks/../Secret.txt") == 404, "nothing without the code");
            check(!ok(call(b, "get", "{\"link\":\"http://93.184.216.34:80/d/" + code + "\"}")) && !ok(call(b, "get", "{\"link\":\"hello\"}")) && !ok(call(b, "get", "{\"code\":\"12\"}")), "only the home network is asked");
            for (int i = 0; i < PhoneDecks.MAX_WRONG; i++) try { status(base + "/decks/ZZZZZZ"); } catch (java.io.IOException closed) { break; }
            check(!call(a, "send", null).get("open").getAsBoolean(), "too many wrong codes close it");

            s = call(a, "send", "{\"files\":[\"Elves.txt\"]}");
            a.stop();
            g = call(b, "get", "{\"code\":\"" + s.get("code").getAsString() + "\"}");
            check(!ok(g) && g.has("notFound"), "closed on the PC: said so");
        } finally {
            a.stop();
            try (var w = Files.walk(dir)) { w.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); }
        }
    }

    private static int status(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setReadTimeout(5000);
        return c.getResponseCode();
    }

    private static JsonObject call(PhoneDecks p, String what, String body) throws Exception {
        return p.api(null, "/api/phone/" + what, body == null ? "GET" : "POST", body == null ? null : JsonParser.parseString(body).getAsJsonObject());
    }

    private static boolean ok(JsonObject o) { return o.has("ok") && o.get("ok").getAsBoolean(); }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("  ok: " + what);
    }
}
