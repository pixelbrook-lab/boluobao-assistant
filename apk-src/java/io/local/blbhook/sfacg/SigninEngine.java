package io.local.blbhook.sfacg;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

public class SigninEngine {
    public enum Outcome {
        SUCCESS,
        ALREADY_SIGNED,
        MAINTENANCE,
        SESSION_INVALID,
        DEVICE_UNREGISTERED,
        VERSION_BLOCKED,
        RISK_CONTROL,
        BUSINESS_ERROR,
        HTTP_ERROR,
        NETWORK_ERROR
    }

    public static class SigninException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final int httpCode;
        private final long errorCode;

        public SigninException(String message, int httpCode, long errorCode) {
            super(message);
            this.httpCode = httpCode;
            this.errorCode = errorCode;
        }

        public int httpCode() {
            return httpCode;
        }

        public long errorCode() {
            return errorCode;
        }
    }

    public static final class SignStatus {
        private final String today;
        private final boolean signedToday;
        private final boolean signedTodayKnown;
        private final Long totalContinueDays;
        private final Long currentMonthContinueDays;
        private final Long maxContinueDays;
        private final Set<String> rawKeys;

        private SignStatus(String today, boolean signedToday, boolean signedTodayKnown,
                           Long totalContinueDays, Long currentMonthContinueDays,
                           Long maxContinueDays, Set<String> rawKeys) {
            this.today = today;
            this.signedToday = signedToday;
            this.signedTodayKnown = signedTodayKnown;
            this.totalContinueDays = totalContinueDays;
            this.currentMonthContinueDays = currentMonthContinueDays;
            this.maxContinueDays = maxContinueDays;
            this.rawKeys = Collections.unmodifiableSet(rawKeys);
        }

        public String today() {
            return today;
        }

        public boolean signedToday() {
            return signedToday;
        }

        public boolean signedTodayKnown() {
            return signedTodayKnown;
        }

        public Long totalContinueDays() {
            return totalContinueDays;
        }

        public Long currentMonthContinueDays() {
            return currentMonthContinueDays;
        }

        public Long maxContinueDays() {
            return maxContinueDays;
        }

        public Set<String> rawKeys() {
            return rawKeys;
        }
    }

    public static final class Reward {
        private final long configId;
        private final boolean finished;
        private final Long day;
        private final Long status;
        private final String type;
        private final String unit;
        private final Map<String, Object> raw;

        private Reward(long configId, boolean finished, Long day, Long status,
                       String type, String unit, Map<String, Object> raw) {
            this.configId = configId;
            this.finished = finished;
            this.day = day;
            this.status = status;
            this.type = type;
            this.unit = unit;
            this.raw = Collections.unmodifiableMap(raw);
        }

        public long configId() {
            return configId;
        }

        public boolean isFinish() {
            return finished;
        }

        public Long day() {
            return day;
        }

        public Long status() {
            return status;
        }

        public String type() {
            return type;
        }

        public String unit() {
            return unit;
        }

        public Map<String, Object> raw() {
            return raw;
        }
    }

    public static final class SignResult {
        private final Outcome outcome;
        private final String message;
        private final Map<String, Object> rewardInfo;
        private final int httpCode;
        private final long errorCode;

        private SignResult(Outcome outcome, String message, Map<String, Object> rewardInfo,
                           int httpCode, long errorCode) {
            this.outcome = outcome;
            this.message = message;
            this.rewardInfo = Collections.unmodifiableMap(rewardInfo);
            this.httpCode = httpCode;
            this.errorCode = errorCode;
        }

        public Outcome outcome() {
            return outcome;
        }

        public String message() {
            return message;
        }

        public Map<String, Object> rewardInfo() {
            return rewardInfo;
        }

        public int httpCode() {
            return httpCode;
        }

        public long errorCode() {
            return errorCode;
        }
    }

    public static final class ClaimResult {
        private final Outcome outcome;
        private final String message;
        private final int httpCode;
        private final long errorCode;

        private ClaimResult(Outcome outcome, String message, int httpCode, long errorCode) {
            this.outcome = outcome;
            this.message = message;
            this.httpCode = httpCode;
            this.errorCode = errorCode;
        }

        public Outcome outcome() {
            return outcome;
        }

        public String message() {
            return message;
        }

        public int httpCode() {
            return httpCode;
        }

        public long errorCode() {
            return errorCode;
        }
    }

    private static final Set<String> DATE_FIELDS = new HashSet<String>(
            Arrays.asList("signdate", "date", "day"));
    private static final Set<String> SIGNED_FIELDS = new HashSet<String>(
            Arrays.asList("signed", "issign", "issignin", "signstatus"));
    private static final Set<String> TODAY_FIELDS = new HashSet<String>(
            Arrays.asList("signedtoday", "issignedtoday", "issigntoday", "todayissign"));
    private static final Set<String> REWARD_FIELDS = new HashSet<String>(Arrays.asList(
            "reward", "rewards", "firemoney", "firecoin", "coupon", "coupons",
            "prize", "prizes", "bonus", "rewardnum"));

    private final SfTransport client;

    public SigninEngine(SfTransport client) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        this.client = client;
    }

    public SignStatus fetchStatus() {
        SfClient.Response weekResponse = client.get("/user/sign/week");
        ApiResponse week = requireSuccess(weekResponse);
        SfClient.Response continueResponse = client.get("/user/sign/continueDay");
        ApiResponse continueDays = requireSuccess(continueResponse);

        String today = todayUtc8();
        WeekState weekState = new WeekState();
        scanWeek(week.data, today, weekState);
        LinkedHashSet<String> rawKeys = new LinkedHashSet<String>();
        collectKeys(week.root, "week", rawKeys);
        collectKeys(continueDays.root, "continueDay", rawKeys);
        Map<String, Object> continueObject = asObject(continueDays.data);
        return new SignStatus(today, weekState.signedToday, weekState.known,
                longField(continueObject, "totalContinueDays"),
                longField(continueObject, "currentMonthContinueDays"),
                longField(continueObject, "maxContinueDays"), rawKeys);
    }

    public SignResult signin() {
        if (isInMaintenanceWindow()) {
            return new SignResult(Outcome.MAINTENANCE,
                    "签到系统在每日凌晨0~1点之间进行维护", Collections.<String, Object>emptyMap(), 0, -1);
        }
        LinkedHashMap<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("signDate", todayUtc8());
        return classifySign(client.put("/user/newSignInfo", MiniJson.stringify(body)));
    }

    public List<Reward> fetchRewards() {
        ApiResponse response = requireSuccess(client.get("/user/sign/reward?page=0&size=100"));
        List<Object> items = null;
        if (response.data instanceof List) {
            items = asList(response.data);
        } else if (response.data instanceof Map) {
            Object value = ((Map<?, ?>) response.data).get("items");
            if (value instanceof List) {
                items = asList(value);
            }
        }
        if (items == null) {
            throw new SigninException("Sign-in reward response did not contain an items array",
                    response.transportCode, response.errorCode);
        }
        ArrayList<Reward> rewards = new ArrayList<Reward>();
        for (Object item : items) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, Object> raw = new LinkedHashMap<String, Object>(asObject(item));
            Long configId = longField(raw, "configId");
            if (configId == null) {
                continue;
            }
            rewards.add(new Reward(configId, booleanValue(raw.get("isFinish"), false),
                    longField(raw, "day"), longField(raw, "status"),
                    stringValue(raw.get("type")), stringValue(raw.get("unit")), raw));
        }
        return Collections.unmodifiableList(rewards);
    }

    public ClaimResult claimReward(long configId) {
        if (configId <= 0) {
            throw new IllegalArgumentException("configId must be positive");
        }
        LinkedHashMap<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("configId", configId);
        SignResult result = classifySign(client.put("/user/sign/reward", MiniJson.stringify(body)));
        return new ClaimResult(result.outcome(), result.message(), result.httpCode(), result.errorCode());
    }

    public static String todayUtc8() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return format.format(new Date());
    }

    public static boolean isInMaintenanceWindow() {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"), Locale.US);
        return calendar.get(Calendar.HOUR_OF_DAY) == 0;
    }

    private static SignResult classifySign(SfClient.Response response) {
        if (response.isNetworkError()) {
            return new SignResult(Outcome.NETWORK_ERROR, "Network request failed",
                    Collections.<String, Object>emptyMap(), 0, -1);
        }
        ApiResponse api;
        try {
            api = ApiResponse.parse(response);
        } catch (IllegalArgumentException e) {
            Outcome outcome = response.isSuccessfulTransport() ? Outcome.BUSINESS_ERROR : Outcome.HTTP_ERROR;
            return new SignResult(outcome, "Invalid JSON response", Collections.<String, Object>emptyMap(),
                    response.code(), -1);
        }

        int effectiveCode = api.apiHttpCode == null ? response.code() : api.apiHttpCode.intValue();
        long errorCode = api.errorCode == null ? -1 : api.errorCode;
        String message = api.message == null || api.message.trim().isEmpty()
                ? defaultMessage(response, effectiveCode) : api.message.trim();
        Map<String, Object> rewardInfo = new LinkedHashMap<String, Object>();
        if (api.root != null) {
            collectRewardInfo(api.root, rewardInfo);
        }

        Outcome outcome;
        if (message.contains("已经签过") || message.contains("已签到")) {
            outcome = Outcome.ALREADY_SIGNED;
        } else if (message.contains("维护") && message.contains("签到")) {
            outcome = Outcome.MAINTENANCE;
        } else if (effectiveCode == 422 && (errorCode == 1146 || message.contains("风险"))) {
            outcome = Outcome.RISK_CONTROL;
        } else if (effectiveCode == 401 && errorCode == 507) {
            outcome = Outcome.DEVICE_UNREGISTERED;
        } else if (effectiveCode == 401) {
            outcome = Outcome.SESSION_INVALID;
        } else if (effectiveCode == 417 || errorCode == 782) {
            outcome = Outcome.VERSION_BLOCKED;
        } else if (!response.isSuccessfulTransport()) {
            outcome = Outcome.HTTP_ERROR;
        } else if ((api.apiHttpCode != null && !is2xx(api.apiHttpCode.intValue())) || errorCode >= 400) {
            outcome = Outcome.BUSINESS_ERROR;
        } else {
            outcome = Outcome.SUCCESS;
        }
        return new SignResult(outcome, message, rewardInfo, response.code(), errorCode);
    }

    private static String defaultMessage(SfClient.Response response, int effectiveCode) {
        if (effectiveCode == 422) {
            return "Upstream business rejection";
        }
        if (!response.isSuccessfulTransport()) {
            return "HTTP request failed with code " + response.code();
        }
        return "Request succeeded";
    }

    private static ApiResponse requireSuccess(SfClient.Response response) {
        if (response.isNetworkError()) {
            throw new SigninException("Network request failed", 0, -1);
        }
        ApiResponse api;
        try {
            api = ApiResponse.parse(response);
        } catch (IllegalArgumentException e) {
            throw new SigninException("Invalid JSON response", response.code(), -1);
        }
        if (!response.isSuccessfulTransport()
                || (api.apiHttpCode != null && !is2xx(api.apiHttpCode.intValue()))
                || (api.errorCode != null && api.errorCode >= 400)) {
            String message = api.message == null ? "Upstream request failed" : api.message;
            throw new SigninException(message, response.code(), api.errorCode == null ? -1 : api.errorCode);
        }
        return api;
    }

    private static final class ApiResponse {
        private final Object root;
        private final Object data;
        private final int transportCode;
        private final Long apiHttpCode;
        private final Long errorCode;
        private final String message;

        private ApiResponse(Object root, Object data, int transportCode,
                            Long apiHttpCode, Long errorCode, String message) {
            this.root = root;
            this.data = data;
            this.transportCode = transportCode;
            this.apiHttpCode = apiHttpCode;
            this.errorCode = errorCode;
            this.message = message;
        }

        private static ApiResponse parse(SfClient.Response response) {
            Object root = response.body().trim().isEmpty() ? null : MiniJson.parse(response.body());
            Object data = root;
            Long apiHttpCode = null;
            Long errorCode = null;
            String message = null;
            if (root instanceof Map) {
                Map<String, Object> object = asObject(root);
                if (object.containsKey("data")) {
                    data = object.get("data");
                }
                Object status = object.get("status");
                if (status instanceof Map) {
                    Map<String, Object> statusObject = asObject(status);
                    apiHttpCode = longField(statusObject, "httpCode");
                    errorCode = longField(statusObject, "errorCode");
                    message = stringValue(statusObject.get("msg"));
                }
            }
            return new ApiResponse(root, data, response.code(), apiHttpCode, errorCode, message);
        }
    }

    private static final class WeekState {
        private boolean known;
        private boolean signedToday;

        private void merge(boolean value) {
            known = true;
            signedToday = signedToday || value;
        }
    }

    private static void scanWeek(Object value, String today, WeekState state) {
        if (value instanceof Map) {
            Map<String, Object> object = asObject(value);
            String date = null;
            Boolean signed = null;
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                String key = entry.getKey().toLowerCase(Locale.ROOT);
                if (DATE_FIELDS.contains(key) && date == null) {
                    date = stringValue(entry.getValue());
                }
                if (SIGNED_FIELDS.contains(key)) {
                    signed = booleanObject(entry.getValue());
                }
                if (TODAY_FIELDS.contains(key)) {
                    Boolean todaySigned = booleanObject(entry.getValue());
                    if (todaySigned != null) {
                        state.merge(todaySigned);
                    }
                }
            }
            if (today.equals(normalizeDate(date)) && signed != null) {
                state.merge(signed);
            }
            for (Object child : object.values()) {
                scanWeek(child, today, state);
            }
        } else if (value instanceof List) {
            List<Object> list = asList(value);
            boolean dateStringArray = !list.isEmpty();
            for (Object item : list) {
                if (!(item instanceof String) || !((String) item).matches("\\d{4}-\\d{2}-\\d{2}")) {
                    dateStringArray = false;
                    break;
                }
            }
            if (dateStringArray) {
                if (list.contains(today)) {
                    state.merge(true);
                }
            } else {
                for (Object item : list) {
                    scanWeek(item, today, state);
                }
            }
        }
    }

    private static String normalizeDate(String value) {
        if (value == null || value.length() < 10) {
            return value;
        }
        String date = value.substring(0, 10);
        return date.matches("\\d{4}-\\d{2}-\\d{2}") ? date : value;
    }

    private static void collectKeys(Object value, String path, Set<String> keys) {
        if (value instanceof Map) {
            for (Map.Entry<String, Object> entry : asObject(value).entrySet()) {
                String childPath = path + "." + entry.getKey();
                keys.add(childPath);
                collectKeys(entry.getValue(), childPath, keys);
            }
        } else if (value instanceof List) {
            int index = 0;
            for (Object item : asList(value)) {
                collectKeys(item, path + "[" + index++ + "]", keys);
            }
        }
    }

    private static void collectRewardInfo(Object value, Map<String, Object> output) {
        if (value instanceof Map) {
            for (Map.Entry<String, Object> entry : asObject(value).entrySet()) {
                if (REWARD_FIELDS.contains(entry.getKey().toLowerCase(Locale.ROOT))
                        && !output.containsKey(entry.getKey())) {
                    output.put(entry.getKey(), entry.getValue());
                }
                collectRewardInfo(entry.getValue(), output);
            }
        } else if (value instanceof List) {
            for (Object item : asList(value)) {
                collectRewardInfo(item, output);
            }
        }
    }

    private static Long longField(Map<String, Object> object, String key) {
        return object == null ? null : longValue(object.get(key));
    }

    private static Long longValue(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof String) {
            try {
                return Long.valueOf(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Boolean booleanObject(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue() != 0;
        }
        if (value instanceof String) {
            String text = ((String) value).trim().toLowerCase(Locale.ROOT);
            if (text.equals("true") || text.equals("1") || text.equals("yes") || text.equals("signed")) {
                return Boolean.TRUE;
            }
            if (text.equals("false") || text.equals("0") || text.equals("no") || text.equals("unsigned")) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    private static boolean booleanValue(Object value, boolean fallback) {
        Boolean result = booleanObject(value);
        return result == null ? fallback : result;
    }

    private static String stringValue(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static boolean is2xx(int code) {
        return code >= 200 && code < 300;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value) {
        return (List<Object>) value;
    }
}
