package pl.logowanie.premium;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class MojangClient {
    public record Profile(UUID uuid, String name) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public CompletableFuture<Optional<Profile>> lookup(String name) {
        return get("https://api.mojang.com/users/profiles/minecraft/" + encode(name));
    }

    /** Pusty wynik = klient NIE zalogował tej sesji na swoim koncie Mojang. */
    public CompletableFuture<Optional<Profile>> hasJoined(String name, String serverHash) {
        return get("https://sessionserver.mojang.com/session/minecraft/hasJoined?username="
                + encode(name) + "&serverId=" + encode(serverHash));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private CompletableFuture<Optional<Profile>> get(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            int status = response.statusCode();
            if (status == 204 || status == 404) return Optional.empty();
            if (status != 200) throw new IllegalStateException("Mojang API: HTTP " + status);
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            String id = json.get("id").getAsString().replaceFirst(
                    "(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5");
            return Optional.of(new Profile(UUID.fromString(id), json.get("name").getAsString()));
        });
    }
}
