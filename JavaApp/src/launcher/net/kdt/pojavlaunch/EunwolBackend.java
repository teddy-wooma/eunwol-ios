package net.kdt.pojavlaunch;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.kdt.pojavlaunch.value.MinecraftAccount;
import net.kdt.pojavlaunch.uikit.UIKit;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * iOS launcher side of the Eunwol backend approval / mod token flow.
 */
public final class EunwolBackend {
    public static final String BASE_URL = "https://eunwol.duckdns.org";
    private static final String LAUNCHER_VERSION = "1.0.76";
    private static final int HTTP_TIMEOUT_MS = 20000;
    private static final long APPROVAL_TIMEOUT_MS = 5 * 60 * 1000L;

    private static volatile String sessionToken;
    private static volatile String modToken;
    private static volatile String refreshToken;
    private static volatile boolean heartbeatStarted;
    private static volatile boolean approvalAlertShown;
    private static ScheduledExecutorService heartbeatExecutor;

    private EunwolBackend() {
    }

    public static synchronized void prepare(MinecraftAccount account) throws Exception {
        if (account == null || account.accessToken == null
                || account.accessToken.trim().isEmpty()
                || "0".equals(account.accessToken.trim())) {
            System.out.println("[EunwolBackend] No Microsoft token; skipping backend session.");
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("minecraftAccessToken", account.accessToken);
        body.addProperty("launcherVersion", LAUNCHER_VERSION);
        body.addProperty("os", "ios");

        JsonObject response = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpResult result = request("POST", "/v1/launcher/session/start", null, body);
            response = result.json();
            String status = string(response, "status");
            if (result.status == 200 && "approved".equals(status)
                    && string(response, "sessionToken").length() > 0) {
                break;
            }
            if ("pending".equals(status) || string(response, "pendingToken").length() > 0) {
                String pendingToken = string(response, "pendingToken");
                String requestId = string(response, "requestId");
                if (pendingToken.isEmpty()) {
                    throw new IOException("은월 승인 정보가 없습니다. 요청번호: " + requestId);
                }
                System.out.println("[EunwolBackend] 승인 대기 요청번호: " + requestId);
                waitForApproval(pendingToken, requestId);
                continue;
            }
            throwSessionError(result);
        }

        if (response == null || !"approved".equals(string(response, "status"))
                || string(response, "sessionToken").isEmpty()) {
            throw new IOException("은월 백엔드 승인에 실패했습니다.");
        }

        sessionToken = string(response, "sessionToken");
        modToken = string(response, "modToken");
        refreshToken = string(response, "refreshToken");

        try {
            JsonObject childBody = new JsonObject();
            childBody.addProperty("clientId", java.util.UUID.randomUUID().toString());
            HttpResult child = request("POST", "/v1/mod/session/child", sessionToken, childBody);
            if (child.status == 200) {
                JsonObject childJson = child.json();
                String childModToken = string(childJson, "modToken");
                String childRefreshToken = string(childJson, "refreshToken");
                if (!childModToken.isEmpty()) modToken = childModToken;
                if (!childRefreshToken.isEmpty()) refreshToken = childRefreshToken;
            }
        } catch (Exception e) {
            System.out.println("[EunwolBackend] Child session failed, using parent token: " + e);
        }

        writeEnvironment();
        startHeartbeat();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                request("POST", "/v1/launcher/session/end", sessionToken, new JsonObject());
            } catch (Exception ignored) {
            }
        }, "EunwolSessionEnd"));
        System.out.println("[EunwolBackend] Session approved for iOS.");
    }

    private static void waitForApproval(String pendingToken, String requestId) throws Exception {
        if (!approvalAlertShown) {
            approvalAlertShown = true;
            try {
                UIKit.showError("은월 승인 대기",
                        "관리자 승인을 기다리는 중입니다.\n요청번호: " + requestId
                                + "\n\n승인되면 자동으로 계속됩니다.", false);
            } catch (Throwable t) {
                System.out.println("[EunwolBackend] 승인 대기 알림 표시 실패: " + t);
            }
        }
        long deadline = System.currentTimeMillis() + APPROVAL_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(3000L);
            HttpResult result = request("GET", "/v1/launcher/status", pendingToken, null);
            JsonObject response = result.json();
            if (result.status == 200 && "approved".equals(string(response, "status"))) {
                return;
            }
            if (result.status == 403) throwSessionError(result);
            if (result.status == 401) {
                throw new IOException("승인 정보가 만료되었습니다. 다시 로그인해 주세요.");
            }
        }
        throw new IOException("관리자 승인 대기 시간이 초과되었습니다. 요청번호: " + requestId);
    }

    private static void throwSessionError(HttpResult result) throws IOException {
        JsonObject response = result.json();
        String message = "";
        JsonElement error = response.get("error");
        if (error != null && error.isJsonObject()) {
            message = string(error.getAsJsonObject(), "message");
        }
        if (message.isEmpty()) message = string(response, "message");
        if (result.status == 426) throw new IOException("런처 버전이 오래되었습니다.");
        if (message.isEmpty()) {
            if (result.status == 403) message = "사용할 수 없는 계정입니다.";
            else message = "은월 백엔드 세션 오류 (HTTP " + result.status + ")";
        }
        throw new IOException(message);
    }

    private static void writeEnvironment() {
        if (modToken != null) {
            EunwolEnv.set("EUNWOL_MOD_TOKEN", modToken);
            EunwolEnv.set("EUNWOL_TRADE_TOKEN", modToken);
        }
        if (refreshToken != null) EunwolEnv.set("EUNWOL_MOD_REFRESH", refreshToken);
        EunwolEnv.set("EUNWOL_API_URL", BASE_URL);
        EunwolEnv.set("EUNWOL_LAUNCHER_VERSION", LAUNCHER_VERSION);
    }

    private static void startHeartbeat() {
        if (heartbeatStarted || sessionToken == null) return;
        heartbeatStarted = true;
        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "EunwolHeartbeat");
            thread.setDaemon(true);
            return thread;
        });
        heartbeatExecutor.scheduleWithFixedDelay(() -> {
            String token = sessionToken;
            if (token == null) return;
            try {
                JsonObject body = new JsonObject();
                body.addProperty("launcherVersion", LAUNCHER_VERSION);
                body.addProperty("uptimeSeconds", 0);
                request("POST", "/v1/launcher/heartbeat", token, body);
            } catch (Exception e) {
                System.out.println("[EunwolBackend] heartbeat failed: " + e);
            }
        }, 30, 60, TimeUnit.SECONDS);
    }

    public static String getSessionToken() {
        return sessionToken;
    }

    public static JsonObject getJson(String path, String token) throws Exception {
        return request("GET", path, token, null).json();
    }

    public static String getString(String path, String token) throws Exception {
        return request("GET", path, token, null).text;
    }

    public static void downloadToFile(String path, String token, File target) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(BASE_URL + path).openConnection();
        connection.setConnectTimeout(HTTP_TIMEOUT_MS);
        connection.setReadTimeout(60000);
        connection.setRequestMethod("GET");
        if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
        int status = connection.getResponseCode();
        InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (status != 200) {
            String message = readText(input);
            throw new IOException("HTTP " + status + ": " + message);
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (InputStream in = input; OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
        }
    }

    private static HttpResult request(String method, String path, String token,
                                      JsonObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(BASE_URL + path).openConnection();
        connection.setConnectTimeout(HTTP_TIMEOUT_MS);
        connection.setReadTimeout(30000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = connection.getResponseCode();
        InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        String text = readText(input);
        return new HttpResult(status, text);
    }

    private static String readText(InputStream input) throws IOException {
        if (input == null) return "";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        try (InputStream in = input) {
            while ((read = in.read(buffer)) >= 0) output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String string(JsonObject object, String name) {
        if (object == null) return "";
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }

    private static final class HttpResult {
        final int status;
        final String text;

        HttpResult(int status, String text) {
            this.status = status;
            this.text = text;
        }

        JsonObject json() {
            try {
                JsonElement element = JsonParser.parseString(text);
                return element != null && element.isJsonObject()
                        ? element.getAsJsonObject() : new JsonObject();
            } catch (Exception e) {
                return new JsonObject();
            }
        }
    }
}
