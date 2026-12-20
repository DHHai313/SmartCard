package com.hospital.station;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.ClaimRequest;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.FailRequest;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Gọi REST API của máy chủ. Lỗi mạng và lỗi nghiệp vụ là hai loại khác nhau. */
public final class HttpServerApi implements ServerApi {
    /** Máy chủ trả lời nhưng từ chối, message là câu tiếng Việt của máy chủ. */
    public static final class Rejected extends RuntimeException {
        Rejected(String message) {
            super(message);
        }
    }

    public static final class Offline extends RuntimeException {
        Offline(Throwable cause) {
            super("Không kết nối được máy chủ", cause);
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private final String base;
    private final String stationKey;

    public HttpServerApi(String base, String stationKey) {
        this.base = base + "/api/station";
        this.stationKey = stationKey;
    }

    @Override
    public Command next() {
        return call("GET", "/commands/next", null, Command.class);
    }

    @Override
    public Challenge challenge() {
        return call("POST", "/challenge", Map.of(), Challenge.class);
    }

    @Override
    public Claim claim(long id, Proof proof) {
        return call("POST", "/commands/" + id + "/claim", new ClaimRequest(proof), Claim.class);
    }

    @Override
    public CompleteResult complete(long id, CompleteRequest request) {
        return call("POST", "/commands/" + id + "/complete", request, CompleteResult.class);
    }

    @Override
    public void fail(long id, String reason) {
        call("POST", "/commands/" + id + "/fail", new FailRequest(reason), Void.class);
    }

    @Override
    public void sync(SyncRequest request) {
        call("POST", "/sync", request, Void.class);
    }

    @Override
    public void pinRequest(long id, PinRequest request) {
        call("POST", "/commands/" + id + "/pin-request", request, Void.class);
    }

    @Override
    public PinReply pinPoll(long id) {
        return call("GET", "/commands/" + id + "/pin", null, PinReply.class);
    }

    @Override
    public void pinLocal(long id) {
        call("POST", "/commands/" + id + "/pin-local", Map.of(), Void.class);
    }

    private <T> T call(String method, String path, Object body, Class<T> type) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Station-Key", stationKey)
                    .header("Content-Type", "application/json");
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() >= 500) {
                throw new IOException("Máy chủ lỗi " + r.statusCode());
            }
            if (r.statusCode() >= 400) {
                JsonNode n = r.body().length == 0 ? null : json.readTree(r.body());
                throw new Rejected(n != null && n.hasNonNull("message") ? n.get("message").asText()
                        : "Máy chủ từ chối (" + r.statusCode() + ")");
            }
            return type == Void.class || r.body().length == 0 ? null : json.readValue(r.body(), type);
        } catch (IOException e) {
            throw new Offline(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Offline(e);
        }
    }
}
