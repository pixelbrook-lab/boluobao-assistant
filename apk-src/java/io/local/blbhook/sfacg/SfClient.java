package io.local.blbhook.sfacg;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public class SfClient implements SfTransport {
    public static final String API_HOST = "https://api.sfacg.com";
    public static final String PUBLIC_AUTHORIZATION =
            "Basic YW5kcm9pZHVzZXI6MWEjJDUxLXl0Njk7KkFjdkBxeHE=";

    public interface Logger {
        void debug(String message);

        void warn(String message);
    }

    public static final class Credentials {
        private final String cookie;
        private final String deviceToken;
        private final String userAgent;
        private final String salt;
        private final SfSignature.Variant variant;

        public Credentials(String cookie, String deviceToken, String userAgent,
                           String salt, SfSignature.Variant variant) {
            if (deviceToken == null || deviceToken.trim().isEmpty()) {
                throw new IllegalArgumentException("deviceToken must not be empty");
            }
            if (userAgent == null || userAgent.trim().isEmpty()) {
                throw new IllegalArgumentException("userAgent must not be empty");
            }
            if (salt == null || salt.isEmpty()) {
                throw new IllegalArgumentException("salt must not be empty");
            }
            if (variant == null) {
                throw new IllegalArgumentException("variant must not be null");
            }
            this.cookie = cookie == null ? "" : cookie;
            this.deviceToken = deviceToken;
            this.userAgent = userAgent;
            this.salt = salt;
            this.variant = variant;
        }

        public String cookie() {
            return cookie;
        }

        public String deviceToken() {
            return deviceToken;
        }

        public String userAgent() {
            return userAgent;
        }

        public String salt() {
            return salt;
        }

        public SfSignature.Variant variant() {
            return variant;
        }
    }

    public static final class Response {
        private final int code;
        private final String body;
        private final Map<String, List<String>> headers;
        private final IOException networkError;

        private Response(int code, String body, Map<String, List<String>> headers,
                         IOException networkError) {
            this.code = code;
            this.body = body;
            this.headers = headers;
            this.networkError = networkError;
        }

        public int code() {
            return code;
        }

        public String body() {
            return body;
        }

        public Map<String, List<String>> headers() {
            return headers;
        }

        public boolean isNetworkError() {
            return networkError != null;
        }

        public IOException networkError() {
            return networkError;
        }

        public boolean isSuccessfulTransport() {
            return networkError == null && code >= 200 && code < 300;
        }

        static Response create(int code, String body, Map<String, List<String>> headers,
                               IOException networkError) {
            return new Response(code, body == null ? "" : body,
                    headers == null ? Collections.<String, List<String>>emptyMap() : headers,
                    networkError);
        }
    }

    private static final class NoOpLogger implements Logger {
        @Override
        public void debug(String message) {
        }

        @Override
        public void warn(String message) {
        }
    }

    private static final Logger NO_OP_LOGGER = new NoOpLogger();

    private final String baseUrl;
    private final Credentials credentials;
    private final Logger logger;

    public SfClient(Credentials credentials, Logger logger) {
        this(API_HOST, credentials, logger);
    }

    SfClient(String baseUrl, Credentials credentials, Logger logger) {
        if (baseUrl == null || !(baseUrl.startsWith("https://") || baseUrl.startsWith("http://"))) {
            throw new IllegalArgumentException("baseUrl must be an HTTP(S) URL");
        }
        if (credentials == null) {
            throw new IllegalArgumentException("credentials must not be null");
        }
        this.baseUrl = baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.credentials = credentials;
        this.logger = logger == null ? NO_OP_LOGGER : logger;
    }

    public Response get(String pathAndQuery) {
        return request("GET", pathAndQuery, null);
    }

    public Response put(String path, String jsonBody) {
        if (jsonBody == null) {
            throw new IllegalArgumentException("jsonBody must not be null");
        }
        return request("PUT", path, jsonBody);
    }

    private Response request(String method, String pathAndQuery, String jsonBody) {
        if (pathAndQuery == null || !pathAndQuery.startsWith("/") || pathAndQuery.startsWith("//")) {
            throw new IllegalArgumentException("path must start with exactly one '/'");
        }
        HttpURLConnection connection = null;
        try {
            long timestamp = System.currentTimeMillis();
            String nonce = SfSignature.newNonce();
            String security = SfSignature.header(credentials.salt(), credentials.variant(),
                    nonce, credentials.deviceToken(), timestamp);
            URL url = new URL(baseUrl + pathAndQuery);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept-Charset", "UTF-8");
            connection.setRequestProperty("Authorization", PUBLIC_AUTHORIZATION);
            connection.setRequestProperty("Accept", "application/vnd.sfacg.api+json;version=1");
            connection.setRequestProperty("User-Agent", credentials.userAgent());
            connection.setRequestProperty("SFSecurity", security);
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (!credentials.cookie().isEmpty()) {
                connection.setRequestProperty("Cookie", credentials.cookie());
            }

            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }

            int code = connection.getResponseCode();
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String body = readBody(stream, connection.getContentEncoding());
            Map<String, List<String>> headers = copyHeaders(connection.getHeaderFields());
            logger.debug("SF request method=" + method + " path=" + pathAndQuery + " http=" + code);
            return new Response(code, body, headers, null);
        } catch (IOException e) {
            logger.warn("SF network error method=" + method + " path=" + pathAndQuery
                    + " type=" + e.getClass().getSimpleName());
            return new Response(0, "", Collections.<String, List<String>>emptyMap(), e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readBody(InputStream stream, String contentEncoding) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream input = "gzip".equalsIgnoreCase(contentEncoding)
                ? new GZIPInputStream(stream) : stream;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, List<String>> copyHeaders(Map<String, List<String>> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyMap();
        }
        LinkedHashMap<String, List<String>> result = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                List<String> values = entry.getValue() == null
                        ? Collections.<String>emptyList()
                        : Collections.unmodifiableList(new ArrayList<String>(entry.getValue()));
                result.put(entry.getKey(), values);
            }
        }
        return Collections.unmodifiableMap(result);
    }
}
