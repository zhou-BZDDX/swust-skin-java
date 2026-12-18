package cn.edu.swust.mc.skin.plugins.mcserverpanel;

import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 皮肤站实例联动：注入 authlib-injector 与在线时长上报插件/模组。
 * 上报包按实例目录和日志自动识别加载器与 Minecraft 版本。
 */
final class IntegrationService {
    private static final String AUTHLIB_RESOURCE = "integrations/authlib-injector.jar";
    private static final String AUTHLIB_FILE = "authlib-injector.jar";
    private static final String AGENT_PREFIX = "-javaagent:authlib-injector.jar=";
    private static final Pattern AGENT = Pattern.compile(
            "(?i)(?:^|\\s)-javaagent:authlib-injector\\.jar=\\S+");
    private static final Pattern FIRST_TOKEN = Pattern.compile("^(\\s*)(\"[^\"]*\"|'[^']*'|\\S+)");
    private static final Pattern VERSION = Pattern.compile("(\\d+(?:\\.\\d+){0,2})");
    private static final Pattern MC_FABRIC = Pattern.compile(
            "(?i)Loading Minecraft\\s+([0-9][^\\s]*) with Fabric Loader");
    private static final Pattern MC_NEOFORGE = Pattern.compile(
            "(?i)Loading Minecraft\\s+([0-9][^\\s]*) with NeoForge");
    private static final Pattern MC_FORGE = Pattern.compile(
            "(?i)Loading Minecraft\\s+([0-9][^\\s]*) with Forge");
    private static final Pattern MC_FORGE_OLD = Pattern.compile(
            "(?i)for Minecraft\\s+([0-9][^\\s]*)");
    private static final Pattern FORGE_FILE_VERSION = Pattern.compile(
            "(?i)(?:minecraftforge-universal|forge)-([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern STARTING = Pattern.compile(
            "(?i)Starting minecraft server version\\s+([0-9][^\\s]*)");
    private static final Pattern PAPER_API = Pattern.compile(
            "(?i)Implementing API version\\s+([0-9][^\\s]*)");

    private final PluginContext context;
    private final InstanceStore store;

    IntegrationService(PluginContext context, InstanceStore store) {
        this.context = context;
        this.store = store;
    }

    Map<String, Object> status(InstanceStore.Instance instance, String yggdrasilUrl) throws IOException {
        Path dir = store.dir(instance);
        Detection detection = detect(instance, dir);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("loader", detection.loader);
        data.put("loaderLabel", loaderLabel(detection.loader));
        data.put("version", detection.version);
        data.put("summary", summary(detection));
        data.put("detection", detection.evidence);
        data.put("startup", instance.startup);
        data.put("yggdrasilUrl", yggdrasilUrl);
        data.put("authlib", authlibStatus(dir, instance.startup, yggdrasilUrl));
        data.put("report", reportStatus(dir, detection));
        data.put("configPath", detection.report == null ? "" : detection.report.configPath);
        return data;
    }

    Map<String, Object> inject(InstanceStore.Instance instance, String yggdrasilUrl) throws IOException {
        Path dir = store.dir(instance);
        Files.createDirectories(dir);
        List<String> messages = new ArrayList<>();

        copyResource(AUTHLIB_RESOURCE, dir.resolve(AUTHLIB_FILE));
        messages.add("已写入 authlib-injector.jar");

        String before = instance.startup == null ? "" : instance.startup;
        String after = injectAgent(before, yggdrasilUrl);
        if (after == null) {
            messages.add("启动命令不是 java 开头，未自动注入 javaagent；请手动添加 "
                    + AGENT_PREFIX + yggdrasilUrl);
        } else if (!after.equals(before)) {
            instance.startup = after;
            store.save(instance);
            messages.add("启动命令已加入 " + AGENT_PREFIX + yggdrasilUrl);
        } else {
            messages.add("启动命令已经包含皮肤站验证参数");
        }

        Detection detection = detect(instance, dir);
        if (detection.report == null) {
            messages.add("未安装在线时长上报：" + detection.reportReason);
        } else {
            try {
                installReport(dir, detection.report);
                messages.add("已安装在线时长上报：" + detection.report.targetName);
            } catch (Exception e) {
                messages.add("在线时长上报安装失败：" + e.getMessage());
                context.warn("实例 " + instance.name() + " 上报插件安装失败：" + e.getMessage());
            }
        }

        Map<String, Object> result = status(instance, yggdrasilUrl);
        result.put("messages", messages);
        result.put("restartRequired", true);
        return result;
    }

    private Map<String, Object> authlibStatus(Path dir, String startup, String yggdrasilUrl) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("installed", Files.isRegularFile(dir.resolve(AUTHLIB_FILE)));
        data.put("file", AUTHLIB_FILE);
        String configured = agentUrl(startup);
        data.put("agentConfigured", configured != null);
        data.put("agentUrl", configured == null ? "" : configured);
        data.put("agentMatches", yggdrasilUrl.equals(configured));
        return data;
    }

    private Map<String, Object> reportStatus(Path dir, Detection detection) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("supported", detection.report != null);
        data.put("reason", detection.report == null ? detection.reportReason : "");
        if (detection.report == null) {
            data.put("installed", false);
            data.put("artifact", "");
            data.put("target", "");
            data.put("configExists", false);
            return data;
        }
        ReportArtifact report = detection.report;
        String installed = installedReportName(dir, report);
        data.put("installed", installed != null);
        data.put("installedFile", installed == null ? "" : installed);
        data.put("artifact", report.targetName);
        data.put("target", report.targetDir + "/" + report.targetName);
        data.put("configPath", report.configPath);
        data.put("configExists", Files.isRegularFile(dir.resolve(report.configPath)));
        return data;
    }

    private void installReport(Path dir, ReportArtifact report) throws IOException {
        Path targetDir = dir.resolve(report.targetDir);
        Files.createDirectories(targetDir);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(targetDir, "minecraft-server-report-*.jar")) {
            for (Path old : stream) {
                if (!old.getFileName().toString().equals(report.targetName)) Files.deleteIfExists(old);
            }
        }
        copyResource(report.resource, targetDir.resolve(report.targetName));
    }

    private String installedReportName(Path dir, ReportArtifact report) {
        Path targetDir = dir.resolve(report.targetDir);
        if (!Files.isDirectory(targetDir)) return null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(targetDir, "minecraft-server-report-*.jar")) {
            for (Path item : stream) return item.getFileName().toString();
        } catch (IOException ignored) {
        }
        return null;
    }

    private static void copyResource(String resource, Path target) throws IOException {
        try (InputStream input = IntegrationService.class.getResourceAsStream("/" + resource)) {
            if (input == null) throw new IOException("缺少内置文件：" + resource);
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling(target.getFileName() + ".tmp-" + System.nanoTime());
            try {
                Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (Exception e) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    /** 把 javaagent 放在 java 之后、-jar/@args 之前；已有参数则更新 URL。 */
    private static String injectAgent(String startup, String yggdrasilUrl) {
        String command = startup == null ? "" : startup;
        String cleaned = AGENT.matcher(command).replaceAll("").trim();
        Matcher token = FIRST_TOKEN.matcher(cleaned);
        if (!token.find() || !isJavaToken(token.group(2))) return null;
        return new StringBuilder(cleaned)
                .insert(token.end(), " " + AGENT_PREFIX + yggdrasilUrl)
                .toString();
    }

    private static String agentUrl(String startup) {
        if (startup == null) return null;
        Matcher matcher = Pattern.compile("(?i)-javaagent:authlib-injector\\.jar=(\\S+)").matcher(startup);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static boolean isJavaToken(String token) {
        String value = token == null ? "" : token.trim();
        if ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'"))) {
            value = value.substring(1, value.length() - 1);
        }
        value = value.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        String name = slash >= 0 ? value.substring(slash + 1) : value;
        return name.equalsIgnoreCase("java") || name.equalsIgnoreCase("java.exe");
    }

    private Detection detect(InstanceStore.Instance instance, Path dir) throws IOException {
        Detection detection = new Detection();
        String startup = instance.startup == null ? "" : instance.startup;
        String lower = startup.toLowerCase(Locale.ROOT);
        String log = readTail(dir.resolve("logs/latest.log"), 512 * 1024);

        Path neoForge = dir.resolve("libraries/net/neoforged/neoforge");
        Path forge = dir.resolve("libraries/net/minecraftforge/forge");
        Path fabricLoader = dir.resolve("libraries/net/fabricmc/fabric-loader");
        Path legacyForgeJar = rootForgeJar(dir);

        if (Files.isDirectory(neoForge)) {
            detection.loader = "neoforge";
            String raw = firstChildName(neoForge);
            detection.version = neoMcVersion(raw);
            detection.evidence = "libraries/net/neoforged/neoforge/" + (raw == null ? "" : raw);
        } else if (Files.isDirectory(forge) || legacyForgeJar != null) {
            detection.loader = "forge";
            if (Files.isDirectory(forge)) {
                String raw = firstChildName(forge);
                detection.version = raw == null ? "" : cleanVersion(raw);
                detection.evidence = "libraries/net/minecraftforge/forge/" + (raw == null ? "" : raw);
            } else {
                detection.version = forgeFileVersion(legacyForgeJar);
                detection.evidence = "Forge 服务端 jar: " + legacyForgeJar.getFileName();
            }
        } else if (Files.isRegularFile(dir.resolve("fabric-server-launch.jar"))
                || Files.isDirectory(fabricLoader)
                || lower.contains("fabric-server-launch")) {
            detection.loader = "fabric";
            detection.evidence = "Fabric 启动文件/目录";
        } else if (Files.isRegularFile(dir.resolve("velocity.jar")) || lower.contains("velocity")) {
            detection.loader = "velocity";
            detection.evidence = "velocity.jar";
        } else if (Files.isRegularFile(dir.resolve("paper.jar"))
                || Files.isRegularFile(dir.resolve("paperclip.jar"))
                || Files.isRegularFile(dir.resolve("purpur.jar"))
                || Files.isRegularFile(dir.resolve("spigot.jar"))
                || Files.isRegularFile(dir.resolve("craftbukkit.jar"))
                || Files.isRegularFile(dir.resolve("bukkit.yml"))
                || lower.contains("paper.jar")
                || lower.contains("purpur.jar")) {
            detection.loader = "paper";
            detection.evidence = "Paper/Bukkit 文件";
        } else if (lower.contains("neoforge") || lower.contains("libraries/net/neoforged")) {
            detection.loader = "neoforge";
            detection.version = versionAfter(lower, "neoforge/");
            detection.evidence = "启动命令 NeoForge";
        } else if (lower.contains("forge") || lower.contains("libraries/net/minecraftforge")) {
            detection.loader = "forge";
            detection.version = versionAfter(lower, "forge/");
            if (detection.version.isBlank()) detection.version = versionAfter(lower, "forge-");
            detection.evidence = "启动命令 Forge";
        } else if (lower.contains("fabric")) {
            detection.loader = "fabric";
            detection.evidence = "启动命令 Fabric";
        } else if (Files.isRegularFile(dir.resolve("server.jar"))) {
            detection.loader = "vanilla";
            detection.evidence = "server.jar";
        } else {
            detection.loader = "unknown";
            detection.evidence = "未发现已知服务端文件";
        }

        if (detection.version == null || detection.version.isBlank()) {
            detection.version = versionFromLog(log, detection.loader);
        }
        if (detection.version.isBlank() && "paper".equals(detection.loader)) {
            detection.version = paperVersion(dir);
        }
        if (detection.version.isBlank() && "fabric".equals(detection.loader)) {
            detection.version = fabricVersion(dir, log);
        }
        if (detection.version.isBlank() && "neoforge".equals(detection.loader)) {
            detection.version = versionFromLog(log, "neoforge");
        }
        detection.version = cleanVersion(detection.version);

        detection.report = chooseReport(detection);
        return detection;
    }

    private ReportArtifact chooseReport(Detection detection) {
        if ("paper".equals(detection.loader)) {
            return reportArtifact(detection, "integrations/dist/paper/universal/minecraft-server-report-paper.jar",
                    "plugins", "minecraft-server-report-paper.jar",
                    "plugins/MinecraftServerReport/config.properties");
        }
        if ("velocity".equals(detection.loader)) {
            detection.reportReason = "在线时长上报不支持 Velocity 代理端；authlib 仍会注入";
            return null;
        }
        if ("vanilla".equals(detection.loader) || "unknown".equals(detection.loader)) {
            detection.reportReason = "原版/未识别服务端没有可用的插件或模组入口；authlib 仍会注入";
            return null;
        }
        if (detection.version.isBlank()) {
            detection.reportReason = "无法识别 Minecraft 版本，请先启动一次实例生成 logs/latest.log 后再试";
            return null;
        }
        if ("forge".equals(detection.loader)) {
            String family = forgeFamily(detection.version);
            if (family == null) {
                detection.reportReason = "Forge " + detection.version + " 没有对应的上报包";
                return null;
            }
            return reportArtifact(detection, "integrations/dist/forge/" + family
                            + "/minecraft-server-report-forge-" + family + "-1.0.0.jar",
                    "mods", "minecraft-server-report-forge-" + family + "-1.0.0.jar",
                    "config/minecraft-server-report/config.properties");
        }
        if ("fabric".equals(detection.loader)) {
            String family = fabricFamily(detection.version);
            if (family == null) {
                detection.reportReason = "Fabric " + detection.version + " 没有对应的上报包";
                return null;
            }
            return reportArtifact(detection, "integrations/dist/fabric/" + family
                            + "/minecraft-server-report-fabric-" + family + "-1.0.0.jar",
                    "mods", "minecraft-server-report-fabric-" + family + "-1.0.0.jar",
                    "config/minecraft-server-report/config.properties");
        }
        if ("neoforge".equals(detection.loader)) {
            String family = neoFamily(detection.version);
            if (!NEOFORGE_VERSIONS.contains(family)) {
                detection.reportReason = "NeoForge " + detection.version + " 没有对应的上报包";
                return null;
            }
            return reportArtifact(detection, "integrations/dist/neoforge/" + family
                            + "/minecraft-server-report-neoforge-" + family + "-1.0.0.jar",
                    "mods", "minecraft-server-report-neoforge-" + family + "-1.0.0.jar",
                    "config/minecraft-server-report/config.properties");
        }
        detection.reportReason = "不支持的服务端类型";
        return null;
    }

    private ReportArtifact reportArtifact(Detection detection, String resource, String targetDir,
                                           String targetName, String configPath) {
        if (IntegrationService.class.getResource("/" + resource) == null) {
            detection.reportReason = "缺少内置上报包：" + resource;
            return null;
        }
        return new ReportArtifact(resource, targetDir, targetName, configPath);
    }

    private static final Set<String> NEOFORGE_VERSIONS = Set.of(
            "1.20.2", "1.20.4", "1.20.6", "1.21", "1.21.1", "1.21.3", "1.21.4",
            "1.21.5", "1.21.8", "1.21.10", "1.21.11", "26.1", "26.2", "26.3", "26.4");

    private static String forgeFamily(String version) {
        if (!atLeast(version, "1.6") || atLeast(version, "1.21")) return null;
        if (!atLeast(version, "1.8")) return "1.6-1.7";
        if (!atLeast(version, "1.13")) return "1.8-1.12";
        if (!atLeast(version, "1.17")) return "1.13-1.16";
        if (atLeast(version, "1.17") && !atLeast(version, "1.18")) return "1.17";
        if (atLeast(version, "1.18") && !atLeast(version, "1.19")) return "1.18";
        if (atLeast(version, "1.19") && !atLeast(version, "1.20")) return "1.19";
        if (atLeast(version, "1.20")) return "1.20";
        return null;
    }

    private static String neoFamily(String version) {
        int[] parts = parts(version);
        if (parts.length >= 2 && parts[0] >= 26) return parts[0] + "." + parts[1];
        return cleanVersion(version);
    }

    private static String fabricFamily(String version) {
        if (version == null || version.isBlank()) return null;
        if (version.startsWith("26.")) return "26";
        int[] parts = parts(version);
        if (parts.length < 2 || parts[0] != 1) return null;
        int minor = parts[1];
        if (minor < 14) return null;
        if (minor <= 19) return "1." + minor;
        if (minor == 20) {
            int patch = parts.length > 2 ? parts[2] : 0;
            return patch >= 5 ? "1.20.5" : "1.20";
        }
        if (minor >= 21 && minor < 26) return "1.21";
        return null;
    }

    private static String neoMcVersion(String raw) {
        if (raw == null) return "";
        int[] parts = parts(raw);
        if (parts.length < 2) return "";
        int major = parts[0];
        int minor = parts[1];
        if (major == 20) return "1.20." + minor;
        if (major == 21) return minor == 0 ? "1.21" : "1.21." + minor;
        if (major >= 26) return major + "." + minor;
        return "";
    }

    private static String versionFromLog(String log, String loader) {
        if (log == null || log.isBlank()) return "";
        Matcher fabric = MC_FABRIC.matcher(log);
        if (fabric.find()) return cleanVersion(fabric.group(1));
        Matcher neo = MC_NEOFORGE.matcher(log);
        if (neo.find()) return cleanVersion(neo.group(1));
        Matcher forge = MC_FORGE.matcher(log);
        if (forge.find()) return cleanVersion(forge.group(1));
        Matcher forgeOld = MC_FORGE_OLD.matcher(log);
        if (forgeOld.find()) return cleanVersion(forgeOld.group(1));
        Matcher paper = PAPER_API.matcher(log);
        if (paper.find()) return cleanVersion(paper.group(1));
        Matcher starting = STARTING.matcher(log);
        if (starting.find()) return cleanVersion(starting.group(1));
        return "";
    }

    private static String paperVersion(Path dir) {
        String current = readSmall(dir.resolve(".paper/version_history.json"), 64 * 1024);
        if (!current.isBlank()) {
            Matcher mc = Pattern.compile("(?i)MC:\\s*([0-9][0-9.]*)").matcher(current);
            if (mc.find()) return cleanVersion(mc.group(1));
            Matcher version = Pattern.compile("(?i)\"currentVersion\"\\s*:\\s*\"([0-9][0-9.]*)\"").matcher(current);
            if (version.find()) return cleanVersion(version.group(1));
        }
        return highestNumericChild(dir.resolve("versions"));
    }

    private static Path rootForgeJar(Path dir) {
        if (!Files.isDirectory(dir)) return null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path item : stream) {
                if (!Files.isRegularFile(item)) continue;
                String name = item.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!name.endsWith(".jar")) continue;
                // Forge 1.6/1.7 服务端安装后通常把 universal jar 放在实例根目录。
                if (name.startsWith("forge-") || name.startsWith("minecraftforge-universal-")) return item;
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static String forgeFileVersion(Path jar) {
        if (jar == null) return "";
        Matcher matcher = FORGE_FILE_VERSION.matcher(jar.getFileName().toString());
        return matcher.find() ? cleanVersion(matcher.group(1)) : "";
    }

    private static String fabricVersion(Path dir, String log) {
        String fromLog = versionFromLog(log, "fabric");
        if (!fromLog.isBlank()) return fromLog;
        return highestNumericChild(dir.resolve("libraries/net/minecraft/server"));
    }

    private static String highestNumericChild(Path dir) {
        if (!Files.isDirectory(dir)) return "";
        String best = "";
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path item : stream) {
                String name = cleanVersion(item.getFileName().toString());
                if (!name.isBlank() && (best.isBlank() || compare(name, best) > 0)) best = name;
            }
        } catch (IOException ignored) {
        }
        return best;
    }

    private static String firstChildName(Path dir) {
        if (!Files.isDirectory(dir)) return null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path item : stream) return item.getFileName().toString();
        } catch (IOException ignored) {
        }
        return null;
    }

    private static String readTail(Path file, int limit) {
        if (!Files.isRegularFile(file)) return "";
        try (InputStream input = Files.newInputStream(file)) {
            long size = Files.size(file);
            if (size > limit) input.skipNBytes(size - limit);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static String readSmall(Path file, int limit) {
        if (!Files.isRegularFile(file)) return "";
        try (InputStream input = Files.newInputStream(file)) {
            return new String(input.readNBytes(limit), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static String cleanVersion(String value) {
        if (value == null) return "";
        Matcher matcher = VERSION.matcher(value);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static int[] parts(String version) {
        String clean = cleanVersion(version);
        if (clean.isBlank()) return new int[0];
        String[] values = clean.split("\\.");
        int[] result = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            try {
                result[i] = Integer.parseInt(values[i]);
            } catch (NumberFormatException e) {
                result[i] = 0;
            }
        }
        return result;
    }

    private static int compare(String a, String b) {
        int[] left = parts(a);
        int[] right = parts(b);
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int l = i < left.length ? left[i] : 0;
            int r = i < right.length ? right[i] : 0;
            if (l != r) return Integer.compare(l, r);
        }
        return 0;
    }

    private static boolean atLeast(String value, String minimum) {
        return compare(value, minimum) >= 0;
    }

    private static String versionAfter(String text, String marker) {
        int index = text.indexOf(marker);
        if (index < 0) return "";
        return cleanVersion(text.substring(index + marker.length()));
    }

    private static String loaderLabel(String loader) {
        return switch (loader) {
            case "paper" -> "Paper / Spigot";
            case "forge" -> "Forge";
            case "fabric" -> "Fabric";
            case "neoforge" -> "NeoForge";
            case "velocity" -> "Velocity 代理";
            case "vanilla" -> "原版服务端";
            default -> "未识别";
        };
    }

    private static String summary(Detection detection) {
        String label = loaderLabel(detection.loader);
        return detection.version == null || detection.version.isBlank()
                ? label : label + " " + detection.version;
    }

    private static final class Detection {
        String loader = "unknown";
        String version = "";
        String evidence = "";
        String reportReason = "";
        ReportArtifact report;
    }

    private record ReportArtifact(String resource, String targetDir, String targetName, String configPath) {
    }
}
