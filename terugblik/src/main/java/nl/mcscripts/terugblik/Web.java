package nl.mcscripts.terugblik;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Kleine webserver om logs te bekijken. Alleen lezen, en alleen met een inloglink uit het spel. */
public final class Web {
    public interface Bron {
        List<Map<String, Object>> zoek(Map<String, String> vraag, boolean chat) throws Exception;
        List<Map<String, Object>> spelers(String tijd) throws Exception;
    }

    private record Toegang(String naam, boolean chat, long tot) {}

    private static final long LINK = 2 * 60_000L, SESSIE = 12 * 3_600_000L;
    private static final Map<String, String> BESTANDEN = Map.of("/", "index.html", "/app.js", "app.js", "/stijl.css", "stijl.css");

    private final SecureRandom toeval = new SecureRandom();
    private final Map<String, Toegang> links = new ConcurrentHashMap<>(), sessies = new ConcurrentHashMap<>();
    private final HttpServer server;
    private final ExecutorService threads = Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "Terugblik-web"); t.setDaemon(true); return t; });
    private final Bron bron;

    public Web(String adres, int poort, Bron bron) throws IOException {
        this.bron = bron;
        server = HttpServer.create(new InetSocketAddress(adres, poort), 0);
        server.createContext("/", this::antwoord);
        server.setExecutor(threads);
        server.start();
    }

    public int poort() { return server.getAddress().getPort(); }

    /** Pad van een link die een keer werkt, binnen twee minuten. */
    public String maakLink(String naam, boolean chat) {
        links.values().removeIf(t -> t.tot() < System.currentTimeMillis());
        String code = code();
        links.put(code, new Toegang(naam, chat, System.currentTimeMillis() + LINK));
        return "/in?code=" + code;
    }

    /** Logt iedereen uit. */
    public void wisSessies() { links.clear(); sessies.clear(); }

    public void sluit() { server.stop(0); threads.shutdownNow(); }

    private String code() {
        byte[] b = new byte[32];
        toeval.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private void antwoord(HttpExchange h) throws IOException {
        try (h) { verwerk(h); }
    }

    private void verwerk(HttpExchange h) throws IOException {
        try {
            var k = h.getResponseHeaders();
            k.set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'");
            k.set("X-Content-Type-Options", "nosniff");
            k.set("Referrer-Policy", "no-referrer");
            k.set("Cache-Control", "no-store");
            String pad = h.getRequestURI().getPath();
            if (!h.getRequestMethod().equals("GET")) { stuur(h, 405, "text/plain", "Alleen lezen."); return; }
            Map<String, String> vraag = vraag(h.getRequestURI().getRawQuery());
            if (pad.equals("/in")) { logIn(h, vraag.getOrDefault("code", "")); return; }
            if (BESTANDEN.containsKey(pad)) {
                String naam = BESTANDEN.get(pad);
                String type = naam.endsWith("js") ? "text/javascript" : naam.endsWith("css") ? "text/css" : "text/html";
                try (InputStream in = Web.class.getResourceAsStream("/web/" + naam)) { stuur(h, 200, type, new String(in.readAllBytes(), StandardCharsets.UTF_8)); }
                return;
            }
            Toegang t = toegang(h);
            if (t == null) { stuur(h, 401, "application/json", "{\"fout\":\"Log in met /tb web in Minecraft.\"}"); return; }
            Object uit = switch (pad) {
                case "/api/zoek" -> Map.of("naam", t.naam(), "chat", t.chat(), "regels", bron.zoek(vraag, t.chat()));
                case "/api/spelers" -> bron.spelers(vraag.getOrDefault("tijd", "1d"));
                default -> null;
            };
            if (uit == null) stuur(h, 404, "application/json", "{\"fout\":\"Niet gevonden.\"}");
            else stuur(h, 200, "application/json", json(uit));
        } catch (IllegalArgumentException e) {
            stuur(h, 400, "application/json", json(Map.of("fout", String.valueOf(e.getMessage()))));
        } catch (IOException e) {
            throw e; // de browser is weg
        } catch (Exception e) {
            stuur(h, 500, "application/json", "{\"fout\":\"Er ging iets mis. Kijk in de console.\"}");
        }
    }

    private void logIn(HttpExchange h, String code) throws IOException {
        Toegang t = links.remove(code);
        if (t == null || t.tot() < System.currentTimeMillis()) { stuur(h, 403, "text/plain", "Deze link is verlopen of al gebruikt. Typ opnieuw /tb web."); return; }
        String sessie = code();
        sessies.values().removeIf(s -> s.tot() < System.currentTimeMillis());
        sessies.put(sessie, new Toegang(t.naam(), t.chat(), System.currentTimeMillis() + SESSIE));
        h.getResponseHeaders().set("Set-Cookie", "terugblik=" + sessie + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + SESSIE / 1000);
        h.getResponseHeaders().set("Location", "/");
        h.sendResponseHeaders(303, -1);
    }

    private Toegang toegang(HttpExchange h) {
        for (String kop : h.getRequestHeaders().getOrDefault("Cookie", List.of()))
            for (String c : kop.split(";\\s*"))
                if (c.startsWith("terugblik=")) {
                    Toegang t = sessies.get(c.substring(10));
                    if (t != null && t.tot() > System.currentTimeMillis()) return t;
                }
        return null;
    }

    private static Map<String, String> vraag(String q) {
        Map<String, String> uit = new HashMap<>();
        if (q != null) for (String deel : q.split("&")) {
            int i = deel.indexOf('=');
            if (i > 0) uit.put(deel.substring(0, i), URLDecoder.decode(deel.substring(i + 1), StandardCharsets.UTF_8));
        }
        return uit;
    }

    private static void stuur(HttpExchange h, int status, String type, String tekst) throws IOException {
        byte[] b = tekst.getBytes(StandardCharsets.UTF_8);
        h.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        h.sendResponseHeaders(status, b.length);
        h.getResponseBody().write(b);
    }

    static String json(Object o) {
        if (o == null) return "null";
        if (o instanceof Number || o instanceof Boolean) return o.toString();
        if (o instanceof Map<?, ?> m) return "{" + String.join(",", m.entrySet().stream().map(e -> json(e.getKey().toString()) + ":" + json(e.getValue())).toList()) + "}";
        if (o instanceof Collection<?> c) return "[" + String.join(",", c.stream().map(Web::json).toList()) + "]";
        StringBuilder s = new StringBuilder("\"");
        for (char c : o.toString().toCharArray()) {
            if (c == '"' || c == '\\') s.append('\\').append(c);
            else if (c < 0x20 || c == '<' || c == 0x2028 || c == 0x2029) s.append(String.format("\\u%04x", (int) c));
            else s.append(c);
        }
        return s.append('"').toString();
    }
}
