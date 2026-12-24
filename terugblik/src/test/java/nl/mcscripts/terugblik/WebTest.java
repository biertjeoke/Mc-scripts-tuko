package nl.mcscripts.terugblik;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WebTest {
    Web web;
    boolean metChat;
    final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach void start() throws Exception {
        web = new Web("127.0.0.1", 0, new Web.Bron() {
            @Override public List<Map<String, Object>> zoek(Map<String, String> v, boolean chat) {
                metChat = chat;
                if ("fout".equals(v.get("tijd"))) throw new IllegalArgumentException("Geef een tijd op.");
                return List.of(Map.of("wie", v.getOrDefault("speler", "-"), "tekst", "</script>\"\n"));
            }
            @Override public List<Map<String, Object>> spelers(String tijd) { return List.of(); }
        });
    }
    @AfterEach void stop() { web.sluit(); }

    private HttpResponse<String> haal(String pad, String cookie) throws Exception {
        var r = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + web.poort() + pad));
        if (cookie != null) r.header("Cookie", cookie);
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void zonderInloggenZieJeNiets() throws Exception {
        assertEquals(401, haal("/api/zoek", null).statusCode());
        assertEquals(401, haal("/api/spelers", "terugblik=raad-eens").statusCode());
        assertEquals(403, haal("/in?code=raad-eens", null).statusCode());
        assertEquals(200, haal("/", null).statusCode());
        assertEquals(401, haal("/../config.yml", null).statusCode());
    }

    @Test void linkWerktEenKeer() throws Exception {
        String link = web.maakLink("Admin", false);
        var in = haal(link, null);
        assertEquals(303, in.statusCode());
        String kop = in.headers().firstValue("Set-Cookie").orElseThrow(), cookie = kop.split(";")[0];
        assertTrue(kop.contains("HttpOnly") && kop.contains("SameSite=Strict"));
        assertEquals(403, haal(link, null).statusCode());

        var uit = haal("/api/zoek?speler=St%C3%A9ve", cookie);
        assertEquals(200, uit.statusCode());
        assertFalse(metChat);
        assertTrue(uit.body().contains("Stéve"));
        assertFalse(uit.body().contains("</script>"));
        assertEquals(400, haal("/api/zoek?tijd=fout", cookie).statusCode());
        assertEquals(404, haal("/api/anders", cookie).statusCode());

        web.wisSessies();
        assertEquals(401, haal("/api/zoek", cookie).statusCode());
    }
}
