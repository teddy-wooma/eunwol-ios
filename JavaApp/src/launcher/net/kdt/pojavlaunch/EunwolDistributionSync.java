package net.kdt.pojavlaunch;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Downloads the Eunwol normal mod distribution and resource packs for iOS.
 */
public final class EunwolDistributionSync {
    private static final String DISTRIBUTION_URL = "https://eunwol.duckdns.org/launcher/distribution.json";
    private static final String RESOURCE_PACK_URL = "https://eunwol.duckdns.org/v1/resourcepack";
    private static final String GIRAFFE_PACK_NAME = "eunwol-giraffe-resourcepack.zip";
    private static final String FONT_PACK_URL = "https://eunwol.duckdns.org/launcher/eunwol-fontpack.zip";
    private static final String FONT_PACK_NAME = "eunwol-fontpack.zip";
    private static final String FONT_PACK_SHA256 = "3cead27f413c7a709975413efab5935ab65429f0c7c10ce72c484ee0bb54420e";

    private EunwolDistributionSync() {
    }

    public static void sync(File gameDir) throws Exception {
        if (!gameDir.exists()) gameDir.mkdirs();
        JsonObject root = downloadJson(DISTRIBUTION_URL);
        JsonObject server = null;
        JsonElement serversElement = root.get("servers");
        if (serversElement != null && serversElement.isJsonArray()) {
            for (JsonElement element : serversElement.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject candidate = element.getAsJsonObject();
                if ("eunwol".equals(string(candidate, "id"))) {
                    server = candidate;
                    break;
                }
            }
        }
        if (server == null) throw new IOException("은월 서버 배포 정보를 찾을 수 없습니다.");

        List<String> extraPacks = new ArrayList<>();
        JsonElement modulesElement = server.get("modules");
        if (modulesElement != null && modulesElement.isJsonArray()) {
            for (JsonElement element : modulesElement.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject module = element.getAsJsonObject();
                JsonElement artifactElement = module.get("artifact");
                if (artifactElement == null || !artifactElement.isJsonObject()) continue;
                JsonObject artifact = artifactElement.getAsJsonObject();
                String type = string(module, "type");
                if ("FabricMod".equals(type)) {
                    if (isIosExcluded(module)) {
                        System.out.println("[EunwolSync] iOS 제외 모드: " + string(module, "name"));
                        continue;
                    }
                    downloadModule(gameDir, artifact, "mods/");
                } else if ("File".equals(type)) {
                    String path = string(artifact, "path");
                    if (path.startsWith("resourcepacks/")) {
                        downloadModule(gameDir, artifact, null);
                        extraPacks.add(new File(path).getName());
                    }
                }
            }
        }

        downloadGiraffePack(gameDir, extraPacks);
        downloadFontPack(gameDir, extraPacks);
        enableResourcePacks(gameDir, extraPacks);
        System.out.println("[EunwolSync] 배포 동기화 완료: " + extraPacks.size() + "개 리소스팩");
    }

    private static boolean isIosExcluded(JsonObject module) {
        String modId = string(module, "modId");
        String jarModId = string(module, "jarModId");
        String id = string(module, "id");
        return "sodium".equals(modId) || "sodium".equals(jarModId)
                || "iris".equals(modId) || "iris".equals(jarModId)
                || "dawn".equals(modId) || "dawn".equals(jarModId)
                || "axiom".equals(modId) || "axiom".equals(jarModId)
                || id.startsWith("generated:sodium:") || id.startsWith("generated:iris:")
                || id.startsWith("generated:dawn:") || id.startsWith("generated:axiom:");
    }

    private static void downloadModule(File gameDir, JsonObject artifact, String prefix) throws Exception {
        String url = string(artifact, "url");
        if (url.isEmpty()) return;
        String path = string(artifact, "path");
        if (path.isEmpty()) path = prefix + fileName(url);
        File target = new File(gameDir, path);
        String md5 = string(artifact, "MD5").toLowerCase(Locale.ROOT);
        if (target.isFile() && (md5.isEmpty() || md5.equals(hash(target, "MD5")))) return;
        System.out.println("[EunwolSync] 다운로드: " + path);
        downloadVerified(url, target, md5, "MD5", path);
    }

    private static void downloadGiraffePack(File gameDir, List<String> packs) {
        try {
            JsonObject response = downloadJson(RESOURCE_PACK_URL);
            JsonElement packElement = response.get("pack");
            if (packElement == null || !packElement.isJsonObject()) return;
            JsonObject pack = packElement.getAsJsonObject();
            String url = string(pack, "url");
            String expected = string(pack, "hash").toLowerCase(Locale.ROOT);
            if (url.isEmpty() || expected.isEmpty()) return;
            File target = new File(gameDir, "resourcepacks/" + GIRAFFE_PACK_NAME);
            if (!(target.isFile() && expected.equals(hash(target, "SHA-1")))) {
                downloadVerified(url, target, expected, "SHA-1", GIRAFFE_PACK_NAME);
            }
            packs.add(0, GIRAFFE_PACK_NAME);
        } catch (Exception e) {
            System.out.println("[EunwolSync] 기린 리소스팩 실패: " + e);
        }
    }

    private static void downloadFontPack(File gameDir, List<String> packs) {
        try {
            File target = new File(gameDir, "resourcepacks/" + FONT_PACK_NAME);
            if (!(target.isFile() && FONT_PACK_SHA256.equals(hash(target, "SHA-256")))) {
                downloadVerified(FONT_PACK_URL, target, FONT_PACK_SHA256, "SHA-256", FONT_PACK_NAME);
            }
            packs.add(Math.min(1, packs.size()), FONT_PACK_NAME);
        } catch (Exception e) {
            System.out.println("[EunwolSync] 폰트 리소스팩 실패: " + e);
        }
    }

    private static void downloadVerified(String url, File target, String expected,
                                         String algorithm, String label) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            File tmp = new File(target.getAbsolutePath() + ".tmp");
            try {
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (InputStream input = new URL(url).openStream();
                     OutputStream output = new FileOutputStream(tmp)) {
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
                }
                if (!expected.isEmpty() && !expected.equalsIgnoreCase(hash(tmp, algorithm))) {
                    throw new IOException("다운로드 검증 실패: " + label);
                }
                if (target.exists() && !target.delete()) {
                    throw new IOException("기존 파일 교체 실패: " + label);
                }
                if (!tmp.renameTo(target)) {
                    throw new IOException("파일 저장 실패: " + label);
                }
                return;
            } catch (Exception e) {
                last = e;
                if (tmp.isFile()) tmp.delete();
            }
        }
        throw last != null ? last : new IOException("파일을 다운로드하지 못했습니다: " + label);
    }

    private static void enableResourcePacks(File gameDir, List<String> names) throws Exception {
        if (names.isEmpty()) return;
        File optionsFile = new File(gameDir, "options.txt");
        List<String> lines = new ArrayList<>();
        if (optionsFile.isFile()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(optionsFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) lines.add(line);
            }
        }
        addPacks(lines, "resourcePacks", names);
        addPacks(lines, "incompatibleResourcePacks", names);
        try (FileOutputStream output = new FileOutputStream(optionsFile)) {
            for (String line : lines) {
                output.write(line.getBytes(StandardCharsets.UTF_8));
                output.write('\n');
            }
        }
    }

    private static void addPacks(List<String> lines, String key, List<String> names) {
        int index = -1;
        JsonArray packs = new JsonArray();
        String prefix = key + ":";
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.startsWith(prefix)) continue;
            index = i;
            try {
                JsonElement parsed = JsonParser.parseString(line.substring(prefix.length()));
                if (parsed != null && parsed.isJsonArray()) packs = parsed.getAsJsonArray();
            } catch (Exception ignored) {
                packs = new JsonArray();
            }
            break;
        }
        for (String name : names) {
            String id = "file/" + name;
            boolean found = false;
            for (JsonElement element : packs) {
                if (element != null && element.isJsonPrimitive()
                        && id.equals(element.getAsString())) {
                    found = true;
                    break;
                }
            }
            if (!found) packs.add(id);
        }
        String value = prefix + packs.toString();
        if (index >= 0) lines.set(index, value);
        else lines.add(value);
    }

    private static JsonObject downloadJson(String url) throws Exception {
        try (InputStream input = new URL(url).openStream()) {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            JsonElement element = JsonParser.parseString(
                    new String(output.toByteArray(), StandardCharsets.UTF_8));
            if (element == null || !element.isJsonObject()) return new JsonObject();
            return element.getAsJsonObject();
        }
    }

    private static String fileName(String url) throws Exception {
        String path = new URL(url).getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        return URLDecoder.decode(name, "UTF-8");
    }

    private static String hash(File file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    private static String string(JsonObject object, String name) {
        if (object == null) return "";
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }
}
