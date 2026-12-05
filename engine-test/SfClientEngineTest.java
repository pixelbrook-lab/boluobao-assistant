package io.local.blbhook.sfacg;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

public final class SfClientEngineTest {
    private static final String COOKIE = ".SFCommunity=fake-community; session_APP=fake-session";
    private static final String DEVICE = "910D166A-736E-3231-8B21-8D12DFD75F16";
    private static final String UA = "boluobao/5.2.96(android;35)/TEST/" + DEVICE + "/TEST";

    private volatile String mode = "success";
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<Request>());
    private final List<String> logs = Collections.synchronizedList(new ArrayList<String>());

    public static void main(String[] args) throws Exception {
        new SfClientEngineTest().run();
    }

    private void run() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        SfClient.Credentials credentials = new SfClient.Credentials(
                COOKIE, DEVICE, UA, "lPQDb9AKO7$LjkPG", SfSignature.Variant.V2);
        SfClient.Logger logger = new SfClient.Logger() {
            @Override
            public void debug(String message) {
                logs.add(message);
            }

            @Override
            public void warn(String message) {
                logs.add(message);
            }
        };
        SfClient client = new SfClient(base, credentials, logger);
        SigninEngine engine = new SigninEngine(client);
        String today = SigninEngine.todayUtc8();

        SigninEngine.SignStatus status = engine.fetchStatus();
        assertEquals(today, status.today(), "status date");
        assertTrue(status.signedTodayKnown(), "today sign state known");
        assertTrue(status.signedToday(), "today signed");
        assertEquals(12L, status.totalContinueDays(), "total days");
        assertEquals(5L, status.currentMonthContinueDays(), "month days");
        assertEquals(30L, status.maxContinueDays(), "max days");
        assertTrue(status.rawKeys().contains("week.data.items[0].isSignIn"), "raw week keys");
        assertTrue(status.rawKeys().contains("continueDay.data.totalContinueDays"), "raw streak keys");

        List<SigninEngine.Reward> rewards = engine.fetchRewards();
        assertEquals(2, rewards.size(), "reward count");
        assertEquals(123L, rewards.get(0).configId(), "configId");
        assertTrue(!rewards.get(0).isFinish(), "unfinished reward");
        assertTrue(rewards.get(1).isFinish(), "finished reward");
        SigninEngine.ClaimResult claim = engine.claimReward(123);
        assertEquals(SigninEngine.Outcome.SUCCESS, claim.outcome(), "claim success");
        Request claimRequest = lastRequest("/user/sign/reward");
        assertEquals("PUT", claimRequest.method, "claim method");
        assertEquals("{\"configId\":123}", claimRequest.body, "claim body");

        if (SigninEngine.isInMaintenanceWindow()) {
            assertEquals(SigninEngine.Outcome.MAINTENANCE, engine.signin().outcome(),
                    "local maintenance guard");
            System.out.println("NOTE: live classification submissions skipped inside 00:00-00:59 UTC+8");
        } else {
            mode = "success";
            SigninEngine.SignResult success = engine.signin();
            assertEquals(SigninEngine.Outcome.SUCCESS, success.outcome(), "sign success");
            assertEquals(200, success.httpCode(), "success HTTP");
            assertTrue(success.rewardInfo().containsKey("reward"), "reward list extracted");
            assertEquals(2L, success.rewardInfo().get("coupon"), "coupon extracted");
            Request signRequest = lastRequest("/user/newSignInfo");
            assertEquals("PUT", signRequest.method, "sign method");
            assertEquals("{\"signDate\":\"" + today + "\"}", signRequest.body, "sign body");

            mode = "already";
            SigninEngine.SignResult already = engine.signin();
            assertEquals(SigninEngine.Outcome.ALREADY_SIGNED, already.outcome(), "already signed");

            mode = "business";
            SigninEngine.SignResult business = engine.signin();
            assertEquals(SigninEngine.Outcome.BUSINESS_ERROR, business.outcome(), "HTTP 200 business error");
            assertEquals(200, business.httpCode(), "wrapped transport HTTP");
            assertEquals(505L, business.errorCode(), "business error code");

            mode = "session";
            assertEquals(SigninEngine.Outcome.SESSION_INVALID, engine.signin().outcome(), "session invalid");

            mode = "maintenance";
            assertEquals(SigninEngine.Outcome.MAINTENANCE, engine.signin().outcome(), "server maintenance");

            mode = "device";
            SigninEngine.SignResult device = engine.signin();
            assertEquals(SigninEngine.Outcome.DEVICE_UNREGISTERED, device.outcome(),
                    "device unregistered: http=" + device.httpCode() + ", error=" + device.errorCode()
                            + ", message=" + device.message());

            mode = "version";
            assertEquals(SigninEngine.Outcome.VERSION_BLOCKED, engine.signin().outcome(), "version blocked");

            mode = "risk";
            assertEquals(SigninEngine.Outcome.RISK_CONTROL, engine.signin().outcome(), "risk control");
        }

        SfClient.Response http500 = client.get("/http500");
        assertEquals(500, http500.code(), "non-2xx code returned");
        assertTrue(http500.body().contains("simulated HTTP 500"), "non-2xx body returned");
        assertTrue(!http500.isNetworkError(), "HTTP 500 is not network error");

        synchronized (requests) {
            int minimum = SigninEngine.isInMaintenanceWindow() ? 5 : 12;
            assertTrue(requests.size() >= minimum, "captured request count");
            for (Request request : requests) {
                verifyHeaders(request);
            }
        }
        String capturedSecurity = lastRequest("/user/sign/reward").header("SFSecurity");
        synchronized (logs) {
            for (String log : logs) {
                assertTrue(!log.contains(COOKIE), "cookie masked from logs");
                assertTrue(!log.contains("fake-community"), "community token masked from logs");
                assertTrue(!log.contains("fake-session"), "session token masked from logs");
                assertTrue(!log.contains(capturedSecurity), "SFSecurity masked from logs");
            }
        }

        server.stop(0);
        SfClient.Response network = client.get("/user/sign/week");
        assertTrue(network.isNetworkError(), "network failure returned");
        assertEquals(0, network.code(), "network code");
        if (!SigninEngine.isInMaintenanceWindow()) {
            assertEquals(SigninEngine.Outcome.NETWORK_ERROR, engine.signin().outcome(),
                    "network error classification");
        }
        System.out.println("PASS SfClientEngineTest: headers/body/gzip/status/rewards/claim/"
                + "success/already/business200/401/maintenance/device/version/risk/network");
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(method, path, exchange.getRequestURI().getQuery(), body,
                exchange.getRequestHeaders().getFirst("Accept-Charset"),
                exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestHeaders().getFirst("Accept"),
                exchange.getRequestHeaders().getFirst("User-Agent"),
                exchange.getRequestHeaders().getFirst("SFSecurity"),
                exchange.getRequestHeaders().getFirst("Cookie"),
                exchange.getRequestHeaders().getFirst("Content-Type"),
                exchange.getRequestHeaders().getFirst("Accept-Encoding")));

        if (path.equals("/http500")) {
            respond(exchange, 500, "{\"message\":\"simulated HTTP 500\"}", false);
        } else if (path.equals("/user/sign/week")) {
            String today = SigninEngine.todayUtc8();
            respond(exchange, 200, "{\"status\":{\"httpCode\":200,\"errorCode\":200,\"msg\":\"ok\"},"
                    + "\"data\":{\"items\":[{\"date\":\"" + today + "T00:00:00+08:00\",\"desc\":\"Today\","
                    + "\"isSignIn\":true,\"reward\":[{\"name\":\"代券\",\"num\":5}]}]}}", false);
        } else if (path.equals("/user/sign/continueDay")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":200},\"data\":{"
                    + "\"totalContinueDays\":12,\"currentMonthContinueDays\":5,\"maxContinueDays\":30}}", false);
        } else if (path.equals("/user/sign/reward") && method.equals("GET")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":200},\"data\":{\"items\":["
                    + "{\"recordID\":1,\"configId\":123,\"day\":7,\"status\":1,\"isFinish\":false,"
                    + "\"type\":\"coupon\",\"unit\":\"张\"},"
                    + "{\"recordID\":2,\"configId\":124,\"day\":14,\"status\":2,\"isFinish\":true}]}}", false);
        } else if (path.equals("/user/sign/reward") && method.equals("PUT")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":200,\"errorCode\":200,\"msg\":\"claimed\"},"
                    + "\"data\":{}}", false);
        } else if (path.equals("/user/newSignInfo") && method.equals("PUT")) {
            respondSignin(exchange);
        } else {
            respond(exchange, 404, "{\"status\":{\"httpCode\":404,\"errorCode\":404,\"msg\":\"not found\"}}", false);
        }
    }

    private void respondSignin(HttpExchange exchange) throws IOException {
        if (mode.equals("success")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":200,\"errorCode\":200,\"msg\":\"signed\"},"
                    + "\"data\":{\"reward\":[{\"name\":\"代券\",\"num\":5}],\"fireMoney\":0,\"coupon\":2}}", true);
        } else if (mode.equals("already")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":200,\"errorCode\":400,"
                    + "\"msg\":\"您今天已经签过到了,请明天再来\"}}", false);
        } else if (mode.equals("business")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":422,\"errorCode\":505,"
                    + "\"msg\":\"模拟业务失败\"}}", false);
        } else if (mode.equals("session")) {
            respond(exchange, 401, "{\"status\":{\"httpCode\":401,\"errorCode\":400,"
                    + "\"msg\":\"需要登录才能访问该资源\"}}", true);
        } else if (mode.equals("maintenance")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":422,\"errorCode\":505,"
                    + "\"msg\":\"签到系统在每日凌晨0~1点之间进行维护,请您选在其他时间签到哦\"}}", false);
        } else if (mode.equals("device")) {
            respond(exchange, 401, "{\"status\":{\"httpCode\":401,\"errorCode\":507,"
                    + "\"msg\":\"设备未登记\"}}", false);
        } else if (mode.equals("version")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":417,\"errorCode\":782,"
                    + "\"msg\":\"客户端版本过低\"}}", false);
        } else if (mode.equals("risk")) {
            respond(exchange, 200, "{\"status\":{\"httpCode\":422,\"errorCode\":1146,"
                    + "\"msg\":\"账号存在风险，请在官方 App 验证\"}}", false);
        } else {
            throw new IOException("unknown mode");
        }
    }

    private static void respond(HttpExchange exchange, int code, String body, boolean gzip) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (gzip) {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream output = new GZIPOutputStream(compressed)) {
                output.write(bytes);
            }
            bytes = compressed.toByteArray();
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
        }
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private Request lastRequest(String path) {
        synchronized (requests) {
            for (int i = requests.size() - 1; i >= 0; i--) {
                if (requests.get(i).path.equals(path)) {
                    return requests.get(i);
                }
            }
        }
        throw new AssertionError("No request for " + path);
    }

    private static void verifyHeaders(Request request) {
        assertEquals("UTF-8", request.header("Accept-Charset"), "Accept-Charset");
        assertEquals(SfClient.PUBLIC_AUTHORIZATION, request.header("Authorization"), "Authorization");
        assertEquals("application/vnd.sfacg.api+json;version=1", request.header("Accept"), "Accept");
        assertEquals(UA, request.header("User-Agent"), "User-Agent");
        assertEquals(COOKIE, request.header("Cookie"), "Cookie");
        assertEquals("gzip", request.header("Accept-Encoding"), "Accept-Encoding");
        String security = request.header("SFSecurity");
        assertTrue(security != null && security.matches(
                "nonce=[0-9A-F-]{36}&timestamp=\\d{13}&devicetoken=" + DEVICE + "&sign=[0-9A-F]{32}"),
                "SFSecurity format");
        if (request.method.equals("PUT")) {
            assertEquals("application/json; charset=UTF-8", request.header("Content-Type"), "PUT Content-Type");
        } else {
            assertTrue(request.header("Content-Type") == null, "GET has no Content-Type");
        }
    }

    private static void assertEquals(Object expected, Object actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
    }

    private static final class Request {
        private final String method;
        private final String path;
        private final String query;
        private final String body;
        private final String acceptCharset;
        private final String authorization;
        private final String accept;
        private final String userAgent;
        private final String security;
        private final String cookie;
        private final String contentType;
        private final String acceptEncoding;

        private Request(String method, String path, String query, String body,
                        String acceptCharset, String authorization, String accept, String userAgent,
                        String security, String cookie, String contentType, String acceptEncoding) {
            this.method = method;
            this.path = path;
            this.query = query;
            this.body = body;
            this.acceptCharset = acceptCharset;
            this.authorization = authorization;
            this.accept = accept;
            this.userAgent = userAgent;
            this.security = security;
            this.cookie = cookie;
            this.contentType = contentType;
            this.acceptEncoding = acceptEncoding;
        }

        private String header(String name) {
            if (name.equals("Accept-Charset")) return acceptCharset;
            if (name.equals("Authorization")) return authorization;
            if (name.equals("Accept")) return accept;
            if (name.equals("User-Agent")) return userAgent;
            if (name.equals("SFSecurity")) return security;
            if (name.equals("Cookie")) return cookie;
            if (name.equals("Content-Type")) return contentType;
            if (name.equals("Accept-Encoding")) return acceptEncoding;
            throw new IllegalArgumentException(name);
        }
    }
}
