package cn.edu.swust.mc.skin.plugins.activity;

import cn.edu.swust.mc.skin.AuthUser;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 活动、报名、核验、身份与证明导出的业务逻辑。 */
final class ActivityService {
    static final String STATUS_DRAFT = "DRAFT";
    static final String STATUS_OPEN = "OPEN";
    static final String STATUS_CLOSED = "CLOSED";
    static final String VERIFY_PENDING = "PENDING";
    static final String VERIFY_PASSED = "PASSED";
    static final String VERIFY_REJECTED = "REJECTED";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy年MM月dd日");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("MM.dd");
    private static final String NON_STUDENT_CLASS = "非本校/已毕业";

    record Eligibility(String status, int grade, String label, boolean proofAllowed,
                       int enrollmentYear, int graduationYear) {
    }

    record ProofFile(byte[] bytes, String filename) {
    }

    record ProofDownload(Path path, String filename) {
    }

    private record StampedDraft(String source, String exportId, String title,
                                List<String> activityTitles, List<Map<String, Object>> participants) {
    }

    private final ActivityStore store;
    private final PluginContext context;
    private final PlaytimeSource playtime;
    private final PlatformDirectory platformDirectory;
    private final ActivityNotifier notifier;
    private volatile boolean linkageWarned;

    ActivityService(ActivityStore store, PluginContext context) {
        this.store = store;
        this.context = context;
        this.playtime = new PlaytimeSource(store.dataDir());
        this.platformDirectory = new PlatformDirectory(store.dataDir());
        this.notifier = new ActivityNotifier(context, store);
    }

    // ---------------------------------------------------------------- 活动

    Map<String, Object> publicActivities(AuthUser user, String keyword, String status) {
        String query = lower(keyword);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> activity : sorted(store.activities())) {
            String value = str(activity.get("status"));
            if (STATUS_DRAFT.equals(value)) continue;
            if (!status.isBlank() && !status.equals(value)) continue;
            if (!query.isEmpty() && !str(activity.get("title")).toLowerCase(Locale.ROOT).contains(query)) continue;
            rows.add(publicRow(activity, user));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows);
        result.put("total", rows.size());
        return result;
    }

    Map<String, Object> publicActivity(String id, AuthUser user) {
        Map<String, Object> activity = requireActivity(id);
        if (STATUS_DRAFT.equals(str(activity.get("status"))) && (user == null || !user.admin)) {
            throw Web.notFound("活动不存在或尚未发布");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activity", publicRow(activity, user));
        result.put("stats", stats(id));
        result.put("mine", user == null ? null : participation(activity, user.id));
        List<String> serverIds = stringList(activity.get("playtimeServerIds"));
        result.put("playtimeServerNames", selectedServers(serverIds).stream()
                .map(server -> str(server.get("name"))).toList());
        return result;
    }

    synchronized Map<String, Object> saveActivity(Map<String, Object> body, AuthUser admin) {
        String id = str(body.get("id")).trim();
        List<Map<String, Object>> activities = store.activities();
        Map<String, Object> existing = null;
        if (!id.isEmpty()) {
            existing = find(activities, id);
            if (existing == null) throw Web.notFound("活动不存在");
        }
        String title = required(body.get("title"), "活动名称", 80);
        String summary = optional(body.get("summary"), 200);
        String description = optional(body.get("description"), 5000);
        String location = optional(body.get("location"), 100);
        String startTime = time(body.get("startTime"));
        String endTime = time(body.get("endTime"));
        String signupStart = time(body.get("signupStart"));
        String signupEnd = time(body.get("signupEnd"));
        if (!startTime.isEmpty() && !endTime.isEmpty() && endTime.compareTo(startTime) < 0) {
            throw Web.badRequest("活动结束时间不能早于开始时间");
        }
        if (!signupStart.isEmpty() && !signupEnd.isEmpty() && signupEnd.compareTo(signupStart) < 0) {
            throw Web.badRequest("报名截止时间不能早于报名开始时间");
        }
        int capacity = Math.max(0, Math.min(9999, (int) number(body.get("capacity"), 0)));
        int minPlaytimeMinutes = Math.max(0, Math.min(60 * 24 * 365 * 10,
                (int) number(body.get("minPlaytimeMinutes"), 0)));
        List<String> playtimeServerIds = stringList(body.get("playtimeServerIds")).stream()
                .filter(serverId -> serverId.matches("^[A-Za-z0-9_-]{1,64}$"))
                .distinct()
                .limit(50)
                .toList();
        if (minPlaytimeMinutes > 0 && playtimeServerIds.isEmpty()) {
            throw Web.badRequest("设置最低在线时长时，请选择用于统计的服务器");
        }
        if (!playtimeServerIds.isEmpty() && playtime.available()) {
            Set<String> known = new LinkedHashSet<>();
            for (Map<String, Object> server : playtime.servers()) known.add(str(server.get("id")));
            if (playtime.readFailed()) {
                throw Web.badRequest("读取服务器列表失败，请稍后再试");
            }
            if (!known.containsAll(playtimeServerIds)) {
                throw Web.badRequest("所选服务器不存在或已被删除，请重新选择");
            }
        }
        Map<String, Object> activity;
        if (existing == null) {
            activity = new LinkedHashMap<>();
            activity.put("id", "act_" + Long.toHexString(System.nanoTime()));
            activity.put("status", STATUS_DRAFT);
            activity.put("createdAt", Instant.now().toString());
            activity.put("createdBy", admin.username);
            activities.add(activity);
        } else {
            activity = existing;
        }
        activity.put("title", title);
        activity.put("summary", summary);
        activity.put("description", description);
        activity.put("location", location);
        activity.put("startTime", startTime);
        activity.put("endTime", endTime);
        activity.put("signupStart", signupStart);
        activity.put("signupEnd", signupEnd);
        activity.put("capacity", capacity);
        activity.put("minPlaytimeMinutes", minPlaytimeMinutes);
        activity.put("playtimeServerIds", playtimeServerIds);
        activity.put("proofEnabled", bool(body.get("proofEnabled"), true));
        activity.put("autoSignup", bool(body.get("autoSignup"), bool(activity.get("autoSignup"), false)));
        activity.put("updatedAt", Instant.now().toString());
        store.writeActivities(activities);
        return publicRow(activity, admin);
    }

    synchronized Map<String, Object> setStatus(String id, String status, boolean notify) {
        if (!List.of(STATUS_DRAFT, STATUS_OPEN, STATUS_CLOSED).contains(status)) {
            throw Web.badRequest("活动状态不合法");
        }
        List<Map<String, Object>> activities = store.activities();
        Map<String, Object> activity = find(activities, id);
        if (activity == null) throw Web.notFound("活动不存在");
        String previousStatus = str(activity.get("status"));
        activity.put("status", status);
        activity.put("updatedAt", Instant.now().toString());
        store.writeActivities(activities);
        if (notify && STATUS_OPEN.equals(status) && !STATUS_OPEN.equals(previousStatus)) {
            notifier.onActivityPublished(activity);
        }
        return publicRow(activity, null);
    }

    synchronized void deleteActivity(String id) {
        List<Map<String, Object>> activities = store.activities();
        Map<String, Object> activity = find(activities, id);
        if (activity == null) throw Web.notFound("活动不存在");
        activities.remove(activity);
        store.writeActivities(activities);
        List<Map<String, Object>> participations = store.participations();
        participations.removeIf(row -> id.equals(str(row.get("activityId"))));
        store.writeParticipations(participations);
    }

    Map<String, Object> adminActivities(String keyword, String status, int page, int size) {
        String query = lower(keyword);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> activity : sorted(store.activities())) {
            if (!status.isBlank() && !status.equals(str(activity.get("status")))) continue;
            if (!query.isEmpty() && !str(activity.get("title")).toLowerCase(Locale.ROOT).contains(query)) continue;
            Map<String, Object> row = publicRow(activity, null);
            row.put("stats", stats(str(activity.get("id"))));
            rows.add(row);
        }
        return page(rows, page, size);
    }

    // ---------------------------------------------------------------- 报名与核验

    synchronized Map<String, Object> signup(AuthUser user, String activityId) {
        Map<String, Object> activity = requireActivity(activityId);
        ensurePublished(activity);
        if (!signupOpen(activity, joinedCount(activityId))) {
            throw Web.badRequest("活动当前不可报名（未开放、已截止或人数已满）");
        }
        List<Map<String, Object>> rows = store.participations();
        Map<String, Object> existing = findParticipation(rows, activityId, user.id);
        if (existing != null && "JOINED".equals(str(existing.get("status")))) {
            throw Web.conflict("你已经报名该活动");
        }
        String now = Instant.now().toString();
        if (existing != null) {
            existing.put("status", "JOINED");
            existing.put("verify", VERIFY_PENDING);
            existing.put("verifyNote", "");
            existing.put("joinedAt", now);
            existing.put("updatedAt", now);
        } else {
            existing = new LinkedHashMap<>();
            existing.put("activityId", activityId);
            existing.put("userId", user.id);
            existing.put("username", user.username);
            existing.put("nickname", user.nickname);
            existing.put("source", "SELF");
            existing.put("status", "JOINED");
            existing.put("verify", VERIFY_PENDING);
            existing.put("verifyNote", "");
            existing.put("joinedAt", now);
            existing.put("updatedAt", now);
            rows.add(existing);
        }
        store.writeParticipations(rows);
        return participationView(activity, existing);
    }

    synchronized Map<String, Object> cancel(AuthUser user, String activityId) {
        Map<String, Object> activity = requireActivity(activityId);
        List<Map<String, Object>> rows = store.participations();
        Map<String, Object> existing = findParticipation(rows, activityId, user.id);
        if (existing == null || !"JOINED".equals(str(existing.get("status")))) {
            throw Web.badRequest("你没有报名该活动");
        }
        if (activityEnded(activity)) {
            throw Web.badRequest("活动已结束，无法取消报名");
        }
        if (!cancelOpen(activity)) {
            throw Web.badRequest("报名时间已结束，无法取消报名");
        }
        existing.put("status", "CANCELLED");
        existing.put("verify", VERIFY_PENDING);
        existing.put("updatedAt", Instant.now().toString());
        store.writeParticipations(rows);
        return Map.of("cancelled", true);
    }

    Map<String, Object> adminActivity(String id, String keyword, String verify, int page, int size) {
        Map<String, Object> activity = requireActivity(id);
        Map<String, Map<String, Object>> profiles = platformProfiles();
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, List<String>> playerNames = platformDirectory.playerNamesByUser();
        int minPlaytimeMinutes = number(activity.get("minPlaytimeMinutes"), 0);
        List<String> playtimeServerIds = stringList(activity.get("playtimeServerIds"));
        bindServerPlayers(playtimeServerIds);
        String query = lower(keyword);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> row : store.participations()) {
            if (!id.equals(str(row.get("activityId")))) continue;
            if (!"JOINED".equals(str(row.get("status")))) continue;
            if (!verify.isBlank() && !verify.equals(str(row.get("verify")))) continue;
            String userId = str(row.get("userId"));
            Map<String, Object> identity = mergeIdentity(profileFor(userId, profiles), preferences.get(userId), userId);
            String name = str(identity.get("realName"));
            String studentNo = str(identity.get("studentNo"));
            if (!query.isEmpty()) {
                String haystack = (str(row.get("username")) + " " + str(row.get("nickname")) + " " + name + " "
                        + studentNo + " " + str(identity.get("className")) + " " + str(identity.get("college")))
                        .toLowerCase(Locale.ROOT);
                if (!haystack.contains(query)) continue;
            }
            Map<String, Object> view = participationView(activity, row);
            view.put("realName", name);
            view.put("studentNo", studentNo);
            view.put("school", str(identity.get("school")));
            view.put("college", str(identity.get("college")));
            view.put("className", str(identity.get("className")));
            view.put("major", str(identity.get("major")));
            view.put("nonStudent", bool(identity.get("nonStudent"), false));
            view.put("proofOptIn", bool(identity.get("proofOptIn"), false));
            view.put("playerNames", playerNames.getOrDefault(userId, List.of()));
            view.put("playtimeRequiredMinutes", minPlaytimeMinutes);
            rows.add(view);
        }
        List<String> userIds = rows.stream().map(row -> str(row.get("userId"))).toList();
        Map<String, PlaytimeSource.Playtime> times = playtime.forUsers(userIds, playtimeServerIds);
        PlaytimeSource.Playtime fallback = playtime.readFailed()
                ? PlaytimeSource.Playtime.unavailable() : PlaytimeSource.Playtime.zero();
        for (Map<String, Object> row : rows) {
            applyPlaytime(row, times.getOrDefault(str(row.get("userId")), fallback),
                    minPlaytimeMinutes, playtimeServerIds);
        }
        rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row.get("joinedAt"))).reversed());
        List<Map<String, Object>> serverPlayers = new ArrayList<>();
        if (!playtimeServerIds.isEmpty()) {
            String checkMode = minPlaytimeMinutes > 0 ? "DURATION" : "ENTERED";
            long requiredMillis = minPlaytimeMinutes * 60_000L;
            for (Map<String, Object> player : playtime.serverPlayers(playtimeServerIds)) {
                String siteUserId = str(player.get("siteUserId"));
                Map<String, Object> profile = siteUserId.isBlank() ? null : profileFor(siteUserId, profiles);
                player.put("siteUsername", profile == null ? "" : str(profile.get("username")));
                player.put("siteNickname", profile == null ? "" : str(profile.get("nickname")));
                player.put("siteUserStatus", profile == null ? "" : str(profile.get("status")));
                player.put("playtimeCheck", checkMode);
                player.put("playtimeEligible", minPlaytimeMinutes <= 0
                        || number(player.get("activeMillis"), 0) >= requiredMillis);
                serverPlayers.add(player);
            }
        }
        Map<String, Object> result = page(rows, page, size);
        result.put("activity", publicRow(activity, null));
        result.put("stats", stats(id));
        result.put("playtimeSource", playtime.status());
        result.put("minPlaytimeMinutes", minPlaytimeMinutes);
        result.put("playtimeServerIds", playtimeServerIds);
        result.put("playtimeServers", selectedServers(playtimeServerIds));
        result.put("playtimePlayers", serverPlayers);
        return result;
    }

    synchronized Map<String, Object> verifyByPlaytime(String activityId, AuthUser admin) {
        Map<String, Object> activity = requireActivity(activityId);
        int minPlaytimeMinutes = number(activity.get("minPlaytimeMinutes"), 0);
        List<String> playtimeServerIds = stringList(activity.get("playtimeServerIds"));
        bindServerPlayers(playtimeServerIds);
        if (minPlaytimeMinutes <= 0 && playtimeServerIds.isEmpty()) {
            throw Web.badRequest("该活动未设置在线时长要求");
        }
        if (!playtime.available()) {
            throw Web.badRequest("服务器在线时长数据暂不可用，请确认服务器插件已启用并收到上报");
        }
        List<Map<String, Object>> rows = store.participations();
        Map<String, Map<String, Object>> existing = new LinkedHashMap<>();
        List<Map<String, Object>> pending = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (!activityId.equals(str(row.get("activityId")))) continue;
            String userId = str(row.get("userId"));
            existing.put(userId, row);
            if ("JOINED".equals(str(row.get("status"))) && VERIFY_PENDING.equals(str(row.get("verify")))) {
                pending.add(row);
            }
        }
        Map<String, PlaytimeSource.Playtime> candidates = playtime.allUsers(playtimeServerIds);
        if (playtime.readFailed()) {
            throw Web.badRequest("读取服务器在线时长失败，请稍后再试");
        }
        long requiredMillis = minPlaytimeMinutes * 60_000L;
        String now = Instant.now().toString();
        int passed = 0;
        int failed = 0;
        int added = 0;
        for (Map<String, Object> row : pending) {
            PlaytimeSource.Playtime value = candidates.getOrDefault(str(row.get("userId")),
                    PlaytimeSource.Playtime.zero());
            if (eligible(value, requiredMillis)) {
                row.put("verify", VERIFY_PASSED);
                row.put("verifyNote", playtimePassNote(value, minPlaytimeMinutes));
                row.put("verifiedAt", now);
                row.put("verifiedBy", admin.username);
                passed++;
            } else {
                row.put("verifyNote", playtimeFailNote(value, minPlaytimeMinutes, requiredMillis));
                failed++;
            }
            row.put("updatedAt", now);
        }
        Map<String, Map<String, Object>> profiles = platformProfiles();
        for (Map.Entry<String, PlaytimeSource.Playtime> entry : candidates.entrySet()) {
            String userId = entry.getKey();
            Map<String, Object> previous = existing.get(userId);
            if (previous != null && "JOINED".equals(str(previous.get("status")))) continue;
            PlaytimeSource.Playtime value = entry.getValue();
            if (!eligible(value, requiredMillis)) continue;
            Map<String, Object> profile = profileFor(userId, profiles);
            if (profile == null || !"ACTIVE".equals(str(profile.get("status")))) continue;
            Map<String, Object> row = previous == null ? new LinkedHashMap<>() : previous;
            row.put("activityId", activityId);
            row.put("userId", userId);
            row.put("username", str(profile.get("username")));
            row.put("nickname", str(profile.get("nickname")));
            row.put("source", "SERVER");
            row.put("status", "JOINED");
            row.put("verify", VERIFY_PASSED);
            row.put("verifyNote", playtimePassNote(value, minPlaytimeMinutes));
            row.put("joinedAt", now);
            row.put("updatedAt", now);
            row.put("verifiedAt", now);
            row.put("verifiedBy", admin.username);
            row.put("playtimeActiveMillis", value.activeMillis());
            if (previous == null) rows.add(row);
            existing.put(userId, row);
            added++;
            passed++;
        }
        if (added > 0 || failed > 0 || passed > 0) store.writeParticipations(rows);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checked", pending.size() + added);
        result.put("added", added);
        result.put("passed", passed);
        result.put("failed", failed);
        String scope = playtimeServerIds.isEmpty() ? "服务器" : "所选服务器";
        if (pending.isEmpty() && added == 0) {
            result.put("message", "没有可核验的玩家");
        } else if (minPlaytimeMinutes > 0) {
            result.put("message", "已按" + scope + "在线时长核验：自动加入 " + added + " 人，通过 "
                    + passed + " 人，未达标 " + failed + " 人");
        } else {
            result.put("message", "已校验" + scope + "进入状态：自动加入 " + added + " 人，通过 "
                    + passed + " 人，未进入 " + failed + " 人");
        }
        return result;
    }

    private static boolean eligible(PlaytimeSource.Playtime value, long requiredMillis) {
        if (!value.available() || !value.played()) return false;
        return requiredMillis <= 0 || value.activeMillis() >= requiredMillis;
    }

    private static String playtimePassNote(PlaytimeSource.Playtime value, int requiredMinutes) {
        return requiredMinutes > 0
                ? "在线时长自动核验通过（累计活跃 " + durationText(value.activeMillis()) + "）"
                : "已进入所选服务器，自动加入并核验通过";
    }

    private static String playtimeFailNote(PlaytimeSource.Playtime value, int requiredMinutes,
                                           long requiredMillis) {
        return requiredMinutes > 0
                ? "在线时长未达标：累计活跃 " + durationText(value.activeMillis())
                        + "，要求 " + durationText(requiredMillis)
                : "尚未进入所选服务器，未自动加入";
    }

    synchronized List<Map<String, Object>> verify(String activityId, List<String> userIds, String verify, String note,
                                                  AuthUser admin) {
        if (!List.of(VERIFY_PENDING, VERIFY_PASSED, VERIFY_REJECTED).contains(verify)) {
            throw Web.badRequest("核验状态不合法");
        }
        requireActivity(activityId);
        List<Map<String, Object>> rows = store.participations();
        List<Map<String, Object>> updated = new ArrayList<>();
        String now = Instant.now().toString();
        for (String userId : userIds) {
            Map<String, Object> row = findParticipation(rows, activityId, userId);
            if (row == null || !"JOINED".equals(str(row.get("status")))) continue;
            row.put("verify", verify);
            row.put("verifyNote", optional(note, 200));
            row.put("verifiedAt", now);
            row.put("verifiedBy", admin.username);
            row.put("updatedAt", now);
            updated.add(row);
        }
        store.writeParticipations(rows);
        return updated;
    }

    // ---------------------------------------------------------------- 身份

    Map<String, Object> me(AuthUser user) {
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, Object> identity = mergeIdentity(profileOf(user), preferences.get(user.id), user.id);
        Map<String, Object> view = identityView(identity);
        List<Map<String, Object>> mine = new ArrayList<>();
        for (Map<String, Object> participation : store.participations()) {
            if (!user.id.equals(str(participation.get("userId")))) continue;
            if (!"JOINED".equals(str(participation.get("status")))) continue;
            Map<String, Object> activity = find(store.activities(), str(participation.get("activityId")));
            if (activity == null) continue;
            Map<String, Object> row = participationView(activity, participation);
            row.put("activityStatus", str(activity.get("status")));
            mine.add(row);
        }
        mine.sort(Comparator.comparing((Map<String, Object> row) -> str(row.get("joinedAt"))).reversed());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("identity", view);
        result.put("playtime", playtimeView(user.id));
        result.put("activities", mine);
        result.put("verifiedCount", mine.stream()
                .filter(row -> VERIFY_PASSED.equals(str(row.get("verify")))).count());
        return result;
    }

    /** 只保存活动插件自己的参与偏好；姓名、学号等身份信息始终读取站点个人资料。 */
    synchronized Map<String, Object> savePreferences(AuthUser user, Map<String, Object> body) {
        boolean optIn = bool(body.get("proofOptIn"), false);
        boolean continueParticipate = bool(body.get("continueParticipate"), false);
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, Object> existing = preferences.get(user.id);
        Map<String, Object> identity = mergeIdentity(profileOf(user), existing, user.id);
        if (bool(identity.get("nonStudent"), false) && optIn) {
            throw Web.badRequest("已选择「非本校学生 / 已毕业学生」，不进入活动证明名单");
        }
        if (optIn) {
            if (str(identity.get("realName")).isBlank()) {
                throw Web.badRequest("开启活动证明前，请先在「个人资料」中填写姓名");
            }
            if (!str(identity.get("studentNo")).matches("^51\\d{8}$")) {
                throw Web.badRequest("请在「个人资料」中填写 51 开头的 10 位学号");
            }
            if (str(identity.get("className")).isBlank()) {
                throw Web.badRequest("开启活动证明前，请先在「个人资料」中填写班级");
            }
        }
        Map<String, Object> preference = existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
        preference.put("userId", user.id);
        preference.put("username", user.username);
        preference.put("proofOptIn", optIn);
        preference.put("proofOptInSet", true);
        preference.put("continueParticipate", continueParticipate);
        preference.put("updatedAt", Instant.now().toString());
        preferences.put(user.id, preference);
        store.writeIdentities(preferences);
        return identityView(mergeIdentity(profileOf(user), preference, user.id));
    }

    Map<String, Object> identities(String keyword, String eligibilityFilter, int page, int size) {
        String query = lower(keyword);
        Map<String, Map<String, Object>> profiles = platformProfiles();
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, List<String>> playerNames = platformDirectory.playerNamesByUser();
        Set<String> userIds = new LinkedHashSet<>(profiles.keySet());
        userIds.addAll(preferences.keySet());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String userId : userIds) {
            Map<String, Object> preference = preferences.get(userId);
            Map<String, Object> identity = mergeIdentity(profileFor(userId, profiles), preference, userId);
            boolean optedIn = preference != null && (bool(preference.get("proofOptIn"), false)
                    || bool(preference.get("continueParticipate"), false));
            if (!hasIdentity(identity) && !optedIn) continue;
            Map<String, Object> view = identityView(identity);
            List<String> names = playerNames.getOrDefault(userId, List.of());
            view.put("playerNames", names);
            if (!query.isEmpty()) {
                String haystack = (str(view.get("username")) + " " + str(view.get("nickname")) + " "
                        + str(view.get("realName")) + " " + str(view.get("studentNo")) + " "
                        + str(view.get("college")) + " " + str(view.get("className")) + " "
                        + String.join(" ", names))
                        .toLowerCase(Locale.ROOT);
                if (!haystack.contains(query)) continue;
            }
            String eligibilityStatus = str(view.get("eligibility"));
            if (!eligibilityFilter.isBlank() && !eligibilityFilter.equals(eligibilityStatus)) continue;
            rows.add(view);
        }
        rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row.get("updatedAt"))).reversed());
        return page(rows, page, size);
    }

    // ---------------------------------------------------------------- 模板与设置

    Map<String, Object> settings() {
        Map<String, Object> settings = store.settings();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("templateUploaded", store.hasTemplate());
        result.put("templateName", repairFileName(str(settings.get("templateName"))));
        result.put("templateSize", number(settings.get("templateSize"), 0));
        result.put("templateUploadedAt", str(settings.get("templateUploadedAt")));
        result.put("defaultIssuer", str(settings.get("defaultIssuer")));
        result.put("defaultCollege", str(settings.get("defaultCollege")));
        result.put("defaultAffiliatedUnit", str(settings.get("defaultAffiliatedUnit")));
        result.put("defaultProofPrefix", str(settings.get("defaultProofPrefix")).isBlank()
                ? "CS" : str(settings.get("defaultProofPrefix")));
        return result;
    }

    synchronized Map<String, Object> saveSettings(Map<String, Object> body) {
        Map<String, Object> settings = store.settings();
        settings.put("defaultIssuer", optional(body.get("defaultIssuer"), 300));
        settings.put("defaultCollege", optional(body.get("defaultCollege"), 60));
        settings.put("defaultAffiliatedUnit", optional(body.get("defaultAffiliatedUnit"), 80));
        settings.put("defaultProofPrefix", optional(body.get("defaultProofPrefix"), 30));
        settings.put("updatedAt", Instant.now().toString());
        store.writeSettings(settings);
        return settings();
    }

    synchronized Map<String, Object> saveTemplate(String filename, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) throw Web.badRequest("请选择 DOCX 模板文件");
        if (bytes.length > 12 * 1024 * 1024) throw Web.badRequest("模板文件不能超过 12MB");
        ProofService.validateTemplate(bytes);
        store.writeTemplate(bytes);
        Map<String, Object> settings = store.settings();
        String name = filename == null || filename.isBlank() ? "template.docx" : repairFileName(filename.trim());
        if (!name.toLowerCase(Locale.ROOT).endsWith(".docx")) name = name + ".docx";
        settings.put("templateName", name);
        settings.put("templateSize", bytes.length);
        settings.put("templateUploadedAt", Instant.now().toString());
        store.writeSettings(settings);
        return settings();
    }

    byte[] templateBytes() throws IOException {
        byte[] bytes = store.template();
        if (bytes == null) throw Web.notFound("尚未上传活动证明模板");
        return bytes;
    }

    Path templatePath() {
        Path path = store.templatePath();
        if (!Files.isRegularFile(path)) throw Web.notFound("尚未上传活动证明模板");
        return path;
    }

    String templateName() {
        String name = repairFileName(str(store.settings().get("templateName")));
        return name.isBlank() ? "template.docx" : name;
    }

    // ---------------------------------------------------------------- 导出

    Map<String, Object> exportPreviewForAdmin(List<String> activityIds, String mode, AuthUser admin) {
        List<String> verified = verifyExportActivities(activityIds, admin);
        Map<String, Object> result = exportPreview(activityIds, mode);
        result.put("verifiedActivities", verified);
        return result;
    }

    /** 所选活动启用服务器校验时，生成证明前先执行一次在线时长核验。 */
    private List<String> verifyExportActivities(List<String> activityIds, AuthUser admin) {
        List<String> verified = new ArrayList<>();
        if (activityIds == null || activityIds.isEmpty()) return verified;
        for (Map<String, Object> activity : selectedActivities(activityIds)) {
            int minutes = number(activity.get("minPlaytimeMinutes"), 0);
            List<String> serverIds = stringList(activity.get("playtimeServerIds"));
            if (minutes <= 0 && serverIds.isEmpty()) continue;
            verifyByPlaytime(str(activity.get("id")), admin);
            verified.add(str(activity.get("title")));
        }
        return verified;
    }

    Map<String, Object> exportPreview(List<String> activityIds, String mode) {
        List<Map<String, Object>> activities = selectedActivities(activityIds);
        String effectiveMode = "all".equalsIgnoreCase(mode) ? "all" : "any";
        Map<String, Set<String>> passed = passedActivities(activities);
        Map<String, Map<String, Object>> profiles = platformProfiles();
        Map<String, Map<String, Object>> preferences = store.identities();
        List<Map<String, Object>> eligible = new ArrayList<>();
        List<Map<String, Object>> excluded = new ArrayList<>();
        Set<String> seenStudents = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : passed.entrySet()) {
            String userId = entry.getKey();
            if ("all".equals(effectiveMode) && entry.getValue().size() < activities.size()) continue;
            Map<String, Object> identity = mergeIdentity(profileFor(userId, profiles), preferences.get(userId), userId);
            ParticipationUser user = participationUser(userId);
            List<Map<String, Object>> matched = new ArrayList<>();
            for (Map<String, Object> activity : activities) {
                if (entry.getValue().contains(str(activity.get("id")))) matched.add(activity);
            }
            Map<String, Object> row = participantRow("ACTIVITY", userId, user.username, user.nickname,
                    identity.get("realName"),
                    identity.get("studentNo"),
                    identity.get("college"),
                    identity.get("className"),
                    identity.get("major"),
                    identity.get("graduationYear"),
                    matched);
            boolean optIn = bool(identity.get("proofOptIn"), false);
            boolean continueParticipate = bool(identity.get("continueParticipate"), false);
            classify(row, optIn, continueParticipate);
            if (Boolean.TRUE.equals(row.get("included"))) {
                if (!str(row.get("studentNo")).isBlank()) seenStudents.add(str(row.get("studentNo")));
                eligible.add(row);
            } else {
                excluded.add(row);
            }
        }
        for (Map<String, Object> fixed : fixedParticipants()) {
            String studentNo = str(fixed.get("studentNo"));
            if (!studentNo.isBlank() && seenStudents.contains(studentNo)) continue;
            Map<String, Object> row = participantRow("FIXED", "fixed:" + str(fixed.get("id")),
                    str(fixed.get("name")), str(fixed.get("name")), fixed.get("name"), fixed.get("studentNo"),
                    fixed.get("college"), fixed.get("className"), fixed.get("major"), fixed.get("graduationYear"),
                    activities);
            classify(row, true, false);
            if (Boolean.TRUE.equals(row.get("included"))) {
                eligible.add(row);
                if (!studentNo.isBlank()) seenStudents.add(studentNo);
            } else {
                excluded.add(row);
            }
        }
        eligible.sort(Comparator.comparing(row -> str(row.get("realName"))));
        excluded.sort(Comparator.comparing(row -> str(row.get("realName"))));
        Map<String, Object> settings = store.settings();
        String prefix = str(settings.get("defaultProofPrefix"));
        if (prefix.isBlank()) prefix = "CS";
        List<String> titles = activities.stream().map(activity -> str(activity.get("title"))).toList();
        LocalDate[] dateRange = activityDateRange(activities);
        LocalDate firstActivityDate = dateRange[0];
        LocalDate lastActivityDate = dateRange[1];
        String singleDateText = formatActivityDate(firstActivityDate);
        String rangeDateText = singleDateText + " 至 " + formatActivityDate(lastActivityDate);
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("proofNo", firstActivityDate.getYear() + prefix + "XXXX");
        defaults.put("issueDate", LocalDate.now().format(DATE));
        defaults.put("issuer", str(settings.get("defaultIssuer")));
        String affiliatedUnit = str(settings.get("defaultAffiliatedUnit"));
        if (affiliatedUnit.isBlank()) affiliatedUnit = "计算机科学与技术学院";
        defaults.put("affiliatedUnit", affiliatedUnit);
        defaults.put("activityText", String.join("、", titles));
        defaults.put("proofNoPrefix", prefix);
        defaults.put("dateMode", "single");
        defaults.put("activityDateSingle", singleDateText);
        defaults.put("activityDateStart", singleDateText);
        defaults.put("activityDateEnd", formatActivityDate(lastActivityDate));
        defaults.put("activityDateRange", rangeDateText);
        defaults.put("activityYear", firstActivityDate.getYear());
        defaults.put("activityMonth", firstActivityDate.getMonthValue());
        defaults.put("activityDay", firstActivityDate.getDayOfMonth());
        defaults.put("activityStartYear", firstActivityDate.getYear());
        defaults.put("activityStartMonth", firstActivityDate.getMonthValue());
        defaults.put("activityStartDay", firstActivityDate.getDayOfMonth());
        defaults.put("activityEndYear", lastActivityDate.getYear());
        defaults.put("activityEndMonth", lastActivityDate.getMonthValue());
        defaults.put("activityEndDay", lastActivityDate.getDayOfMonth());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", effectiveMode);
        result.put("activityIds", activities.stream().map(activity -> str(activity.get("id"))).toList());
        result.put("activityTitles", titles);
        result.put("total", eligible.size() + excluded.size());
        result.put("eligibleCount", eligible.size());
        result.put("excludedCount", excluded.size());
        result.put("eligible", eligible);
        result.put("excluded", excluded);
        result.put("defaults", defaults);
        result.put("fixedCount", fixedParticipants().size());
        return result;
    }

    private Map<String, Object> participantRow(String source, String userId, String username, String nickname,
                                               Object realName, Object studentNo, Object college, Object className,
                                               Object major, Object graduationYear,
                                               List<Map<String, Object>> activities) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source", source);
        row.put("userId", userId);
        row.put("username", username);
        row.put("nickname", nickname);
        row.put("realName", str(realName));
        row.put("studentNo", str(studentNo));
        row.put("college", str(college));
        row.put("className", str(className));
        row.put("major", str(major));
        row.put("graduationYear", graduationYear);
        row.put("activityIds", activities.stream().map(activity -> str(activity.get("id"))).toList());
        row.put("activities", activities.stream().map(activity -> str(activity.get("title"))).toList());
        return row;
    }

    private void classify(Map<String, Object> row, boolean optIn, boolean continueParticipate) {
        boolean nonStudent = bool(row.get("nonStudent"), false)
                || NON_STUDENT_CLASS.equals(str(row.get("className")).trim());
        row.put("nonStudent", nonStudent);
        Eligibility eligibility = eligibility(row.get("studentNo"), row.get("graduationYear"));
        row.put("eligibility", eligibility.status());
        row.put("grade", eligibility.grade());
        row.put("gradeLabel", eligibility.label());
        row.put("enrollmentYear", eligibility.enrollmentYear());
        if (eligibility.graduationYear() > 0) row.put("graduationYear", eligibility.graduationYear());
        row.put("defaultAllowed", eligibility.proofAllowed());
        row.put("continueParticipate", continueParticipate);
        row.put("proofAllowed", optIn && (eligibility.proofAllowed() || continueParticipate));
        String reason = exclusionReason(optIn, continueParticipate, row, eligibility);
        row.put("included", reason == null);
        if (reason != null) row.put("reason", reason);
    }

    synchronized Map<String, Object> exportProofs(Map<String, Object> body, AuthUser admin) throws IOException {
        List<String> activityIds = stringList(body.get("activityIds"));
        String mode = str(body.get("mode"));
        verifyExportActivities(activityIds, admin);
        Map<String, Object> preview = exportPreview(activityIds, mode);
        byte[] template = store.template();
        if (template == null) throw Web.badRequest("请先上传活动证明模板");
        Map<String, Object> settings = store.settings();
        @SuppressWarnings("unchecked")
        Map<String, Object> defaults = (Map<String, Object>) preview.getOrDefault("defaults", Map.of());
        String issuer = optional(body.get("issuer"), 300);
        if (issuer.isBlank()) issuer = str(defaults.get("issuer"));
        String issueDate = optional(body.get("issueDate"), 30);
        if (issueDate.isBlank()) issueDate = str(defaults.get("issueDate"));
        issueDate = formatActivityDate(parseProofDate(issueDate, "签发日期"));
        String proofNo = optional(body.get("proofNo"), 40);
        if (proofNo.isBlank()) proofNo = str(defaults.get("proofNo"));
        String activityText = optional(body.get("activityText"), 300);
        if (activityText.isBlank()) activityText = str(defaults.get("activityText"));
        String affiliatedUnit = optional(body.get("affiliatedUnit"), 80);
        if (affiliatedUnit.isBlank()) affiliatedUnit = str(defaults.get("affiliatedUnit"));
        String dateMode = "range".equalsIgnoreCase(str(body.get("dateMode"))) ? "range" : "single";

        List<Map<String, Object>> rows = new ArrayList<>();
        int excluded = 0;
        Object rawRows = body.get("rows");
        if (rawRows instanceof List<?> list && !list.isEmpty()) {
            Map<String, String> userIdByStudentNo = new LinkedHashMap<>();
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> previewEligible = (List<Map<String, Object>>) preview.get("eligible");
            if (previewEligible != null) {
                for (Map<String, Object> item : previewEligible) {
                    String no = str(item.get("studentNo")).trim();
                    String uid = str(item.get("userId")).trim();
                    if (!no.isEmpty() && !uid.isEmpty() && !uid.startsWith("fixed:")) {
                        userIdByStudentNo.putIfAbsent(no, uid);
                    }
                }
            }
            Set<String> seen = new LinkedHashSet<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> raw)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                String studentNo = optional(raw.get("studentNo"), 20);
                String userId = optional(raw.get("userId"), 60);
                if (userId.isBlank()) userId = userIdByStudentNo.getOrDefault(studentNo, "");
                row.put("userId", userId);
                row.put("realName", optional(raw.get("realName"), 40));
                row.put("studentNo", studentNo);
                row.put("className", optional(raw.get("className"), 80));
                row.put("college", optional(raw.get("college"), 80));
                row.put("major", optional(raw.get("major"), 80));
                row.put("graduationYear", raw.get("graduationYear"));
                row.put("activities", stringList(body.get("activities")));
                classify(row, true, bool(raw.get("continueParticipate"), false));
                if (!Boolean.TRUE.equals(row.get("included")) || studentNo.isBlank() || seen.contains(studentNo)) {
                    excluded++;
                    continue;
                }
                seen.add(studentNo);
                rows.add(row);
            }
        } else {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> eligible = (List<Map<String, Object>>) preview.get("eligible");
            rows.addAll(eligible);
            excluded = number(preview.get("excludedCount"), 0);
        }
        if (rows.isEmpty()) throw Web.badRequest("没有符合条件的参与者，请检查学号、身份信息与年级");

        List<Map<String, String>> tableRows = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("name", str(row.get("realName")));
            item.put("className", str(row.get("className")));
            item.put("studentNo", str(row.get("studentNo")));
            tableRows.add(item);
        }
        Map<String, String> values = new LinkedHashMap<>();
        put(values, "proofNo", proofNo);
        put(values, "issueDate", issueDate);
        put(values, "issuer", issuer);
        put(values, "activities", activityText);
        put(values, "activityCount", String.valueOf(activityIds.size()));
        List<Map<String, Object>> exportActivities = selectedActivities(activityIds);
        putActivityDates(values, exportActivities, dateMode);
        LocalDate[] exportDateRange = activityDateRange(exportActivities);
        String defaultStartText = formatActivityDate(exportDateRange[0]);
        String defaultEndText = formatActivityDate(exportDateRange[1]);
        String activityDateText;
        if ("range".equals(dateMode)) {
            String startText = optional(body.get("activityDateStart"), 80);
            String endText = optional(body.get("activityDateEnd"), 80);
            LocalDate startDate = startText.isBlank()
                    ? exportDateRange[0] : parseProofDate(startText, "正文日期开始日期");
            LocalDate endDate = endText.isBlank()
                    ? exportDateRange[1] : parseProofDate(endText, "正文日期结束日期");
            if (endDate.isBefore(startDate)) {
                throw Web.badRequest("正文日期结束日期不能早于开始日期");
            }
            activityDateText = formatActivityDate(startDate) + " 至 " + formatActivityDate(endDate);
        } else {
            String singleText = optional(body.get("activityDateSingle"), 80);
            LocalDate singleDate = singleText.isBlank()
                    ? exportDateRange[0] : parseProofDate(singleText, "正文日期");
            activityDateText = formatActivityDate(singleDate);
        }
        put(values, "活动日期文本", activityDateText);
        put(values, "activityDateText", activityDateText);
        put(values, "活动名称", activityText);
        put(values, "挂靠单位", affiliatedUnit);
        put(values, "affiliatedUnit", affiliatedUnit);
        put(values, "签发单位", issuer);
        put(values, "编号前缀", str(defaults.get("proofNoPrefix")));
        put(values, "generatedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        byte[] docx = ProofService.renderGroup(template, values, tableRows);

        String exportId = "exp_" + Long.toHexString(System.nanoTime());
        int activityYear = number(defaults.get("activityYear"), LocalDate.now().getYear());
        int activityMonth = Math.max(1, Math.min(12, number(defaults.get("activityMonth"), 1)));
        int activityDay = Math.max(1, Math.min(31, number(defaults.get("activityDay"), 1)));
        String dateText = LocalDate.of(activityYear, activityMonth, activityDay).format(FILE_DATE);
        String filenameBase = dateText + (activityText.isBlank() ? proofNo : activityText);
        if (filenameBase.length() > 90) filenameBase = filenameBase.substring(0, 90);
        String filename = safeFileName(filenameBase + "活动证明.docx");
        store.saveExport(exportId, docx);

        Map<String, Object> record = new LinkedHashMap<>();
        String notifyToken = newNotifyToken();
        record.put("id", exportId);
        record.put("notifyToken", notifyToken);
        record.put("activityIds", preview.get("activityIds"));
        record.put("activityTitles", preview.get("activityTitles"));
        record.put("mode", preview.get("mode"));
        record.put("count", rows.size());
        record.put("excludedCount", excluded);
        record.put("filename", filename);
        record.put("issuer", issuer);
        record.put("issueDate", issueDate);
        record.put("proofNo", proofNo);
        record.put("dateMode", dateMode);
        record.put("createdAt", Instant.now().toString());
        record.put("createdBy", admin.username);
        record.put("snapshots", rows);
        List<String> infoCheckUserIds = previewParticipantUserIds(preview);
        record.put("infoCheckUserIds", infoCheckUserIds);
        List<Map<String, Object>> records = store.exports();
        records.add(0, record);
        if (records.size() > 100) records = new ArrayList<>(records.subList(0, 100));
        store.writeExports(records);
        if (notifyFlag(body)) {
            List<Map<String, Object>> infoCheckMembers = proofInfoCheckMembers(
                    stringList(preview.get("activityIds")), infoCheckUserIds);
            if (!infoCheckMembers.isEmpty()) {
                notifier.onProofInfoCheck(stringList(preview.get("activityTitles")), infoCheckMembers,
                        proofInfoCheckMentionIds(infoCheckMembers), filename, notifyToken);
            }
        }
        return exportSummary(record);
    }

    // ---------------------------------------------------------------- 固定参与人员

    private static List<Map<String, Object>> manualFixedParticipants(Map<String, Object> settings) {
        Object value = settings == null ? null : settings.get("fixedParticipants");
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) copy.put(String.valueOf(entry.getKey()), entry.getValue());
            rows.add(copy);
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> fixedGroups(Map<String, Object> settings) {
        Object value = settings == null ? null : settings.get("fixedGroups");
        if (!(value instanceof List<?> list)) return new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            rows.add(new LinkedHashMap<>((Map<String, Object>) map));
        }
        return rows;
    }

    /** 固定参与人员 = 手动维护的固定人员 + 当前部门/角色成员（实时同步成员增减）。 */
    List<Map<String, Object>> fixedParticipants() {
        Map<String, Object> settings = store.settings();
        List<Map<String, Object>> rows = new ArrayList<>(manualFixedParticipants(settings));
        List<Map<String, Object>> groups = fixedGroups(settings);
        if (groups.isEmpty()) return rows;
        Set<String> seenStudentNos = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            String no = str(row.get("studentNo")).trim();
            if (!no.isEmpty()) seenStudentNos.add(no);
        }
        Map<String, Map<String, Object>> profiles = platformProfiles();
        Map<String, List<String>> deptMembers = platformDirectory.deptMembers();
        Map<String, List<String>> roleMembers = platformDirectory.roleMembers();
        Set<String> seenUsers = new LinkedHashSet<>();
        for (Map<String, Object> group : groups) {
            String type = "ROLE".equalsIgnoreCase(str(group.get("type"))) ? "ROLE" : "DEPT";
            String targetId = str(group.get("targetId")).trim();
            if (targetId.isEmpty()) continue;
            String groupName = str(group.get("name")).trim();
            if (groupName.isEmpty()) groupName = targetId;
            List<String> members = ("ROLE".equals(type) ? roleMembers : deptMembers)
                    .getOrDefault(targetId, List.of());
            for (String userId : members) {
                if (!seenUsers.add(userId)) continue;
                Map<String, Object> profile = profiles.get(userId);
                if (profile == null || !"ACTIVE".equals(str(profile.get("status")))) continue;
                Map<String, Object> fields = profileFields(profile);
                String studentNo = str(fields.get("studentId")).trim();
                if (!studentNo.isEmpty() && !seenStudentNos.add(studentNo)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", "group_" + type.toLowerCase(Locale.ROOT) + "_" + targetId + ":" + userId);
                row.put("name", str(fields.get("realName")).trim());
                row.put("username", str(profile.get("username")));
                row.put("className", str(fields.get("className")).trim());
                row.put("studentNo", studentNo);
                row.put("college", str(fields.get("college")).trim());
                row.put("major", str(fields.get("major")).trim());
                row.put("graduationYear", null);
                row.put("source", "GROUP");
                row.put("groupType", type);
                row.put("groupTargetId", targetId);
                row.put("groupName", groupName);
                row.put("groupLabel", ("ROLE".equals(type) ? "角色" : "部门") + "：" + groupName);
                rows.add(row);
            }
        }
        return rows;
    }

    Map<String, Object> fixedGroupsView() {
        List<Map<String, Object>> groups = fixedGroups(store.settings());
        Map<String, List<String>> deptMembers = platformDirectory.deptMembers();
        Map<String, List<String>> roleMembers = platformDirectory.roleMembers();
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> group : groups) {
            String type = "ROLE".equalsIgnoreCase(str(group.get("type"))) ? "ROLE" : "DEPT";
            String targetId = str(group.get("targetId")).trim();
            List<String> members = ("ROLE".equals(type) ? roleMembers : deptMembers)
                    .getOrDefault(targetId, List.of());
            Map<String, Object> row = new LinkedHashMap<>(group);
            row.put("type", type);
            row.put("typeLabel", "ROLE".equals(type) ? "角色" : "部门");
            row.put("memberCount", members.size());
            items.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        return result;
    }

    Map<String, Object> fixedGroupOptions() {
        Set<String> added = new LinkedHashSet<>();
        for (Map<String, Object> group : fixedGroups(store.settings())) {
            String type = "ROLE".equalsIgnoreCase(str(group.get("type"))) ? "ROLE" : "DEPT";
            added.add(type + ":" + str(group.get("targetId")));
        }
        Map<String, List<String>> deptMembers = platformDirectory.deptMembers();
        Map<String, List<String>> roleMembers = platformDirectory.roleMembers();
        List<Map<String, Object>> departments = new ArrayList<>();
        for (Map<String, Object> dept : platformDirectory.departments()) {
            String id = str(dept.get("id"));
            Map<String, Object> row = new LinkedHashMap<>(dept);
            row.put("memberCount", deptMembers.getOrDefault(id, List.of()).size());
            row.put("added", added.contains("DEPT:" + id));
            departments.add(row);
        }
        List<Map<String, Object>> roles = new ArrayList<>();
        for (Map<String, Object> role : platformDirectory.roles()) {
            String id = str(role.get("id"));
            Map<String, Object> row = new LinkedHashMap<>(role);
            row.put("memberCount", roleMembers.getOrDefault(id, List.of()).size());
            row.put("added", added.contains("ROLE:" + id));
            roles.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("departments", departments);
        result.put("roles", roles);
        return result;
    }

    synchronized Map<String, Object> saveFixedGroup(Map<String, Object> body) {
        String type = "ROLE".equalsIgnoreCase(str(body.get("type"))) ? "ROLE" : "DEPT";
        String targetId = str(body.get("targetId")).trim();
        if (targetId.isEmpty()) throw Web.badRequest("缺少部门或角色 ID");
        String name = "";
        List<Map<String, Object>> targets = "ROLE".equals(type)
                ? platformDirectory.roles() : platformDirectory.departments();
        for (Map<String, Object> target : targets) {
            if (targetId.equals(str(target.get("id")))) {
                name = str(target.get("name")).trim();
                break;
            }
        }
        if (name.isEmpty()) throw Web.badRequest("所选部门或角色不存在或已停用");
        Map<String, Object> settings = store.settings();
        List<Map<String, Object>> groups = fixedGroups(settings);
        String id = "fg_" + type.toLowerCase(Locale.ROOT) + "_" + targetId;
        boolean exists = groups.stream().anyMatch(group -> id.equals(str(group.get("id"))));
        if (!exists) {
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("id", id);
            group.put("type", type);
            group.put("targetId", targetId);
            group.put("name", name);
            group.put("createdAt", Instant.now().toString());
            groups.add(group);
            settings.put("fixedGroups", groups);
            store.writeSettings(settings);
        }
        return fixedGroupsView();
    }

    synchronized Map<String, Object> deleteFixedGroup(String id) {
        Map<String, Object> settings = store.settings();
        List<Map<String, Object>> groups = fixedGroups(settings);
        boolean removed = groups.removeIf(group -> id.equals(str(group.get("id"))));
        if (!removed) throw Web.notFound("固定人员分组不存在");
        settings.put("fixedGroups", groups);
        store.writeSettings(settings);
        return fixedGroupsView();
    }

    Map<String, Object> fixedCandidates(String keyword) {
        String query = lower(keyword);
        Set<String> fixedNos = new LinkedHashSet<>();
        for (Map<String, Object> row : fixedParticipants()) fixedNos.add(str(row.get("studentNo")));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> profile : platformProfiles().values()) {
            Map<String, Object> fields = profileFields(profile);
            String studentNo = str(fields.get("studentId"));
            String realName = str(fields.get("realName"));
            if (studentNo.isBlank() || realName.isBlank()) continue;
            if (fixedNos.contains(studentNo)) continue;
            String haystack = (str(profile.get("username")) + " " + str(profile.get("nickname")) + " "
                    + realName + " " + studentNo + " " + str(fields.get("className")))
                    .toLowerCase(Locale.ROOT);
            if (!query.isEmpty() && !haystack.contains(query)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", profile.get("id"));
            row.put("username", profile.get("username"));
            row.put("realName", realName);
            row.put("studentNo", studentNo);
            row.put("className", fields.get("className"));
            row.put("college", fields.get("college"));
            row.put("major", fields.get("major"));
            row.put("graduationYear", null);
            rows.add(row);
        }
        rows.sort(Comparator.comparing(row -> str(row.get("realName"))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows);
        result.put("total", rows.size());
        return result;
    }

    synchronized Map<String, Object> saveFixedParticipant(Map<String, Object> body) {
        String name = required(body.get("name"), "姓名", 40);
        String className = required(body.get("className"), "专业班级", 80);
        String studentNo = required(body.get("studentNo"), "学号", 20);
        if (!studentNo.matches("^51\\d{8}$")) throw Web.badRequest("固定人员学号格式应为 51 + 4 位入学年份 + 4 位数字");
        int graduationYear = number(body.get("graduationYear"), Integer.parseInt(studentNo.substring(2, 6)) + 4);
        Map<String, Object> row = new LinkedHashMap<>();
        String id = optional(body.get("id"), 40);
        row.put("id", id.isBlank() ? "fixed_" + Long.toHexString(System.nanoTime()) : id);
        row.put("name", name);
        row.put("className", className);
        row.put("studentNo", studentNo);
        row.put("college", optional(body.get("college"), 80));
        row.put("major", optional(body.get("major"), 80));
        row.put("graduationYear", graduationYear);
        Map<String, Object> settings = store.settings();
        List<Map<String, Object>> rows = new ArrayList<>(manualFixedParticipants(settings));
        rows.removeIf(item -> str(row.get("id")).equals(str(item.get("id"))));
        rows.add(row);
        settings.put("fixedParticipants", rows);
        store.writeSettings(settings);
        return row;
    }

    synchronized void deleteFixedParticipant(String id) {
        Map<String, Object> settings = store.settings();
        List<Map<String, Object>> rows = new ArrayList<>(manualFixedParticipants(settings));
        rows.removeIf(item -> id.equals(str(item.get("id"))));
        settings.put("fixedParticipants", rows);
        store.writeSettings(settings);
    }

    // ---------------------------------------------------------------- 在线模板编辑

    Map<String, Object> templatePreview() throws IOException {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filename", store.hasTemplate() ? templateName() : "");
        result.put("html", store.hasTemplate() ? ProofService.previewHtml(store.template()) : "");
        return result;
    }

    List<Map<String, Object>> templateParagraphs() throws IOException {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ProofService.Paragraph paragraph : ProofService.paragraphs(templateBytes())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", paragraph.index());
            row.put("text", paragraph.text());
            rows.add(row);
        }
        return rows;
    }

    synchronized List<Map<String, Object>> saveTemplateParagraphs(List<Map<String, Object>> paragraphs) throws IOException {
        Map<Integer, String> texts = new LinkedHashMap<>();
        for (Map<String, Object> row : paragraphs) {
            texts.put(number(row.get("index"), -1), str(row.get("text")));
        }
        byte[] updated = ProofService.updateParagraphs(templateBytes(), texts);
        store.writeTemplate(updated);
        Map<String, Object> settings = store.settings();
        settings.put("templateSize", updated.length);
        settings.put("templateUpdatedAt", Instant.now().toString());
        store.writeSettings(settings);
        return templateParagraphs();
    }

    Map<String, Object> exports() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> record : store.exports()) rows.add(exportSummary(record));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows);
        result.put("total", rows.size());
        return result;
    }

    synchronized void deleteExport(String id) {
        if (id == null || !id.matches("exp_[0-9a-f]+")) throw Web.notFound("导出记录不存在");
        List<Map<String, Object>> records = store.exports();
        boolean removed = records.removeIf(record -> id.equals(str(record.get("id"))));
        if (!removed) throw Web.notFound("导出记录不存在");
        store.writeExports(records);
        store.deleteExport(id);
    }

    byte[] exportFile(String id) throws IOException {
        if (id == null || !id.matches("exp_[0-9a-f]+")) throw Web.notFound("导出文件不存在");
        byte[] zip = store.exportZip(id);
        if (zip == null) throw Web.notFound("导出文件不存在");
        return zip;
    }

    Path exportPath(String id) {
        if (id == null || !id.matches("exp_[0-9a-f]+")) throw Web.notFound("导出文件不存在");
        Path path = store.exportPath(id);
        if (!Files.isRegularFile(path)) throw Web.notFound("导出文件不存在");
        return path;
    }

    String exportFilename(String id) {
        for (Map<String, Object> record : store.exports()) {
            if (id.equals(str(record.get("id")))) return str(record.get("filename"));
        }
        return "活动证明.zip";
    }

    /** 通过通知中的随机链接下载对应的活动证明 DOCX 或盖章 PDF。 */
    ProofDownload publicProof(String token) {
        String value = token == null ? "" : token.trim();
        if (value.isEmpty() || !value.matches("^[0-9a-f]{32}$")) {
            throw Web.notFound("证明文件不存在或链接已失效");
        }
        for (Map<String, Object> record : store.exports()) {
            if (!value.equals(str(record.get("notifyToken")))) continue;
            String id = str(record.get("id"));
            if (!id.matches("^exp_[0-9a-f]+")) continue;
            Path path = store.exportPath(id);
            if (Files.isRegularFile(path)) return new ProofDownload(path, str(record.get("filename")));
        }
        for (Map<String, Object> record : store.stamped()) {
            if (!bool(record.get("uploaded"), false) || !value.equals(str(record.get("notifyToken")))) continue;
            String id = str(record.get("id"));
            if (!id.matches("^pdf_[0-9a-f]+$")) continue;
            Path path = store.stampedPath(id);
            if (Files.isRegularFile(path)) return new ProofDownload(path, str(record.get("filename")));
        }
        throw Web.notFound("证明文件不存在或链接已失效");
    }

    /** 通知链接打开的文件下载与预览页面。 */
    String publicProofPage(String token) throws IOException {
        ProofDownload download = publicProof(token);
        String filename = download.filename();
        String tokenValue = token == null ? "" : token.trim();
        String fileUrl = "/api/plugins/activity/proof/file?token=" + tokenValue;
        String inlineUrl = fileUrl + "&inline=1";
        boolean pdf = filename.toLowerCase(Locale.ROOT).endsWith(".pdf");
        String preview;
        if (pdf) {
            preview = "<div class=\"pdf-preview\" id=\"pdf-preview\" data-pdf-url=\"" + escapeHtml(fileUrl)
                    + "\"><div class=\"pdf-loading\">正在加载 PDF 预览…</div></div>";
        } else {
            String content;
            try {
                content = ProofService.previewHtml(Files.readAllBytes(download.path()));
                if (content.isBlank()) content = "<p class=\"preview-empty\">文档内容为空</p>";
            } catch (Exception e) {
                content = "<p class=\"preview-empty\">无法解析文档内容，请下载后使用 Word 查看。</p>";
            }
            preview = "<div class=\"doc-preview\">" + content + "</div>";
        }
        String escapedName = escapeHtml(filename);
        String kindLabel = pdf ? "已盖章 PDF" : "活动证明 DOCX";
        String extraAction = pdf
                ? "<a class=\"btn desktop-only\" href=\"" + escapeHtml(inlineUrl)
                        + "\" target=\"_blank\" rel=\"noopener\">新窗口打开</a>"
                : "";
        String css = """
                :root { --navy:#0b2a44; --muted:#617386; --paper:#f5f3ee; --line:#e3ded2; --gold:#b08a45; }
                * { box-sizing:border-box; }
                body { margin:0; min-height:100vh; padding:32px 18px; background:radial-gradient(circle at top left,#eef4fa 0,var(--paper) 55%); color:#1e2d3b; font-family:"Microsoft YaHei","PingFang SC",system-ui,sans-serif; }
                .proof-page { max-width:1040px; margin:0 auto; }
                .proof-header { display:flex; align-items:flex-start; justify-content:space-between; gap:16px; flex-wrap:wrap; margin-bottom:18px; padding:24px 26px; border-radius:18px; background:linear-gradient(135deg,#0b2a44,#173f62); color:#fff; box-shadow:0 18px 40px rgba(11,42,68,.18); }
                .eyebrow { margin:0 0 6px; font-size:11px; letter-spacing:.18em; color:#e5c98b; }
                .proof-header h1 { margin:0; font-size:26px; line-height:1.3; }
                .file-name { margin:8px 0 0; font-size:13px; color:#d8e5f2; word-break:break-all; }
                .badge { display:inline-flex; padding:5px 12px; border-radius:999px; background:rgba(255,255,255,.14); border:1px solid rgba(255,255,255,.22); font-size:12px; white-space:nowrap; }
                .actions { display:flex; gap:10px; flex-wrap:wrap; margin-bottom:16px; }
                .btn { display:inline-flex; align-items:center; justify-content:center; min-height:40px; padding:0 18px; border-radius:10px; border:1px solid var(--line); background:#fff; color:var(--navy); text-decoration:none; font-size:13px; font-weight:700; box-shadow:0 4px 12px rgba(11,42,68,.06); }
                .btn.primary { background:var(--navy); border-color:var(--navy); color:#fff; }
                .preview-card { border:1px solid var(--line); border-radius:18px; background:rgba(255,255,255,.92); box-shadow:0 18px 40px rgba(11,42,68,.08); overflow:hidden; }
                .preview-head { display:flex; align-items:center; justify-content:space-between; gap:10px; flex-wrap:wrap; padding:16px 20px; border-bottom:1px solid var(--line); background:#fbfaf7; }
                .preview-head h2 { margin:0; font-size:16px; color:var(--navy); }
                .preview-head span { font-size:11px; color:var(--muted); }
                .preview-body { padding:20px; background:#eef1f4; }
                .pdf-preview { display:flex; flex-direction:column; align-items:center; gap:12px; padding:10px; background:#eef1f4; border-radius:12px; overflow:auto; }
                .pdf-preview canvas { width:100%; max-width:820px; height:auto; background:#fff; box-shadow:0 2px 10px rgba(0,0,0,.08); border-radius:4px; display:block; }
                .pdf-loading, .pdf-error { padding:36px 16px; text-align:center; color:var(--muted); font-size:13px; line-height:1.8; }
                .doc-preview { max-width:820px; margin:0 auto; padding:56px 64px; background:#fff; border:1px solid var(--line); box-shadow:0 10px 30px rgba(11,42,68,.09); font-family:"SimSun","Songti SC",serif; font-size:15px; line-height:2; color:#111; }
                .doc-preview p { margin:0 0 10px; text-indent:2em; }
                .doc-preview p.align-center { text-align:center; text-indent:0; }
                .doc-preview p.align-right { text-align:right; text-indent:0; }
                .doc-preview p.align-justify { text-align:justify; }
                .doc-preview p.is-empty { text-indent:0; line-height:1.2; }
                .doc-table { width:100%; margin-top:20px; border-collapse:collapse; font-family:"SimSun","Songti SC",serif; font-size:12px; line-height:1.6; }
                .doc-table td { border:1px solid #333; padding:7px 8px; text-align:center; vertical-align:middle; word-break:break-all; }
                .preview-empty { margin:24px 0; text-align:center; color:var(--muted); }
                .footnote { margin:16px 4px 0; font-size:11px; line-height:1.8; color:var(--muted); text-align:center; }
                @media (max-width:720px) { body { padding:16px 10px; } .proof-header { padding:20px; } .preview-body { padding:10px; } .doc-preview { padding:28px 20px; } .desktop-only { display:none !important; } }
                """;
        String scriptTag = pdf
                ? "<script type=\"module\" src=\"/plugin-assets/activity/assets/proof-preview.js\"></script>"
                : "";
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + escapedName + " · 文件预览</title><style>" + css + "</style></head><body>"
                + "<main class=\"proof-page\"><header class=\"proof-header\"><div>"
                + "<p class=\"eyebrow\">ACTIVITY PROOF</p><h1>活动证明文件</h1>"
                + "<p class=\"file-name\">" + escapedName + "</p></div>"
                + "<span class=\"badge\">" + kindLabel + "</span></header>"
                + "<div class=\"actions\"><a class=\"btn primary\" href=\"" + escapeHtml(fileUrl)
                + "\">下载文件</a>" + extraAction + "</div>"
                + "<section class=\"preview-card\"><div class=\"preview-head\"><h2>文件预览</h2><span>"
                + escapedName + "</span></div><div class=\"preview-body\">" + preview + "</div></section>"
                + "<p class=\"footnote\">该下载链接来自活动通知，请勿转发给无关人员；文件删除后链接将自动失效。</p>"
                + "</main>" + scriptTag + "</body></html>";
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /** 用户为自己的已核验活动生成证明（单份 DOCX，适合直接下载或打印）。 */
    ProofFile userProof(AuthUser user, List<String> activityIds) throws IOException {
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, Object> identity = mergeIdentity(profileOf(user), preferences.get(user.id), user.id);
        if (bool(identity.get("nonStudent"), false)) {
            throw Web.badRequest("已选择「非本校学生 / 已毕业学生」，不进入活动证明名单");
        }
        if (!bool(identity.get("proofOptIn"), false)) {
            throw Web.badRequest("你尚未开启活动证明，请先在「我的活动」中开启");
        }
        Eligibility eligibility = eligibility(str(identity.get("studentNo")), identity.get("graduationYear"));
        boolean continueParticipate = bool(identity.get("continueParticipate"), false);
        if (!eligibility.proofAllowed() && !continueParticipate) {
            throw Web.badRequest(eligibility.label() + "已过默认参与时间段，请在参与设置中选择继续参与");
        }
        List<Map<String, Object>> activities = new ArrayList<>();
        List<String> passed = new ArrayList<>();
        Set<String> requested = new LinkedHashSet<>(activityIds);
        for (Map<String, Object> activity : sorted(store.activities())) {
            String id = str(activity.get("id"));
            if (!requested.isEmpty() && !requested.contains(id)) continue;
            Map<String, Object> participation = findParticipation(store.participations(), id, user.id);
            if (participation == null || !"JOINED".equals(str(participation.get("status")))) continue;
            if (!VERIFY_PASSED.equals(str(participation.get("verify")))) continue;
            activities.add(activity);
            passed.add(id);
        }
        if (activities.isEmpty()) throw Web.badRequest("没有已核验通过的活动");
        byte[] template = store.template();
        if (template == null) throw Web.badRequest("管理员尚未上传活动证明模板");
        Map<String, Object> settings = store.settings();
        String prefix = str(settings.get("defaultProofPrefix"));
        if (prefix.isBlank()) prefix = "CS";
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("realName", str(identity.get("realName")));
        row.put("studentNo", str(identity.get("studentNo")));
        row.put("college", str(identity.get("college")));
        row.put("className", str(identity.get("className")));
        row.put("major", str(identity.get("major")));
        row.put("username", user.username);
        row.put("graduationYear", identity.get("graduationYear"));
        row.put("activities", activities.stream().map(activity -> str(activity.get("title"))).toList());
        row.put("activityIds", passed);
        String proofNo = activityDate(activities).getYear() + prefix + "XXXX";
        String issuer = str(settings.get("defaultIssuer"));
        String affiliatedUnit = str(settings.get("defaultAffiliatedUnit"));
        if (affiliatedUnit.isBlank()) affiliatedUnit = "计算机科学与技术学院";
        Map<String, String> values = proofValues(row, proofNo, LocalDate.now().format(DATE), issuer);
        put(values, "活动名称", String.join("、", activities.stream()
                .map(activity -> str(activity.get("title"))).toList()));
        put(values, "签发单位", issuer);
        put(values, "挂靠单位", affiliatedUnit);
        put(values, "affiliatedUnit", affiliatedUnit);
        put(values, "编号前缀", prefix);
        putActivityDates(values, activities, "single");
        List<Map<String, String>> tableRows = new ArrayList<>();
        Map<String, String> tableRow = new LinkedHashMap<>();
        tableRow.put("name", str(identity.get("realName")));
        tableRow.put("className", str(identity.get("className")));
        tableRow.put("studentNo", str(identity.get("studentNo")));
        tableRows.add(tableRow);
        byte[] docx = ProofService.renderGroup(template, values, tableRows);
        String titleText = String.join("、", activities.stream()
                .map(activity -> str(activity.get("title"))).toList());
        String filenameBase = activityDate(activities).format(FILE_DATE) + titleText;
        if (filenameBase.length() > 90) filenameBase = filenameBase.substring(0, 90);
        return new ProofFile(docx, safeFileName(filenameBase + "活动证明.docx"));
    }

    // ---------------------------------------------------------------- 已盖章 PDF

    private StampedDraft resolveStampedDraft(Map<String, Object> body) {
        String source = "EXPORT".equalsIgnoreCase(str(body.get("source"))) ? "EXPORT" : "MANUAL";
        List<Map<String, Object>> participants = new ArrayList<>();
        List<String> activityTitles = new ArrayList<>();
        String title = optional(body.get("title"), 100);
        String exportId = optional(body.get("exportId"), 40);
        if ("EXPORT".equals(source)) {
            Map<String, Object> record = findExport(exportId);
            if (record == null) throw Web.badRequest("导出记录不存在");
            activityTitles = stringList(record.get("activityTitles"));
            if (title.isBlank()) title = str(record.get("filename")).replaceAll("(?i)\\.docx$", "");
            Object snapshots = record.get("snapshots");
            if (snapshots instanceof List<?> list) {
                Map<String, String> userIdByStudentNo = new LinkedHashMap<>();
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> raw)) continue;
                    Map<String, Object> participant = new LinkedHashMap<>();
                    String participantUserId = str(raw.get("userId"));
                    String participantStudentNo = str(raw.get("studentNo"));
                    if (participantUserId.isBlank() && !participantStudentNo.isBlank()) {
                        if (userIdByStudentNo.isEmpty()) {
                            for (Map<String, Object> profile : platformProfiles().values()) {
                                Map<String, Object> fields = profileFields(profile);
                                String no = str(fields.get("studentId")).trim();
                                String uid = str(profile.get("id")).trim();
                                if (!no.isEmpty() && !uid.isEmpty()) userIdByStudentNo.putIfAbsent(no, uid);
                            }
                        }
                        participantUserId = userIdByStudentNo.getOrDefault(participantStudentNo, "");
                    }
                    participant.put("userId", participantUserId);
                    participant.put("username", str(raw.get("username")));
                    participant.put("realName", str(raw.get("realName")));
                    participant.put("studentNo", participantStudentNo);
                    participant.put("className", str(raw.get("className")));
                    participant.put("college", str(raw.get("college")));
                    if (!participantStudentNo.isBlank()) participants.add(participant);
                }
            }
        } else {
            List<String> userIds = stringList(body.get("userIds"));
            Map<String, Map<String, Object>> profiles = platformProfiles();
            Map<String, Map<String, Object>> preferences = store.identities();
            for (String userId : userIds) {
                Map<String, Object> identity = mergeIdentity(profileFor(userId, profiles), preferences.get(userId), userId);
                Map<String, Object> participant = new LinkedHashMap<>();
                participant.put("userId", userId);
                participant.put("username", str(identity.get("username")));
                participant.put("realName", str(identity.get("realName")));
                participant.put("studentNo", str(identity.get("studentNo")));
                participant.put("className", str(identity.get("className")));
                participant.put("college", str(identity.get("college")));
                if (!str(participant.get("studentNo")).isBlank()) participants.add(participant);
            }
            for (String activityId : stringList(body.get("activityIds"))) {
                Map<String, Object> activity = find(store.activities(), activityId);
                if (activity != null) activityTitles.add(str(activity.get("title")));
            }
        }
        if (participants.isEmpty() && !"MANUAL".equals(source)) {
            throw Web.badRequest("参与名单为空，请选择已填写身份信息的用户");
        }
        if (title.isBlank()) title = "活动证明";
        return new StampedDraft(source, exportId, title, activityTitles, participants);
    }

    synchronized Map<String, Object> prepareStamped(Map<String, Object> body, AuthUser admin) {
        StampedDraft draft = resolveStampedDraft(body);
        String id = "pdf_" + Long.toHexString(System.nanoTime());
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("id", id);
        record.put("title", draft.title());
        record.put("source", draft.source());
        record.put("exportId", draft.exportId());
        record.put("activityTitles", draft.activityTitles());
        record.put("participants", draft.participants());
        record.put("participantCount", draft.participants().size());
        record.put("publicAll", "MANUAL".equals(draft.source()) && draft.participants().isEmpty());
        record.put("uploaded", false);
        record.put("notifyToken", newNotifyToken());
        record.put("createdAt", Instant.now().toString());
        record.put("createdBy", admin.username);
        List<Map<String, Object>> records = store.stamped();
        records.add(0, record);
        if (records.size() > 200) records = new ArrayList<>(records.subList(0, 200));
        store.writeStamped(records);
        Map<String, Object> result = adminStampedSummary(record);
        result.put("participants", draft.participants());
        return result;
    }

    synchronized Map<String, Object> updateStamped(Map<String, Object> body, AuthUser admin) {
        String id = str(body == null ? "" : body.get("id")).trim();
        if (!id.matches("^pdf_[0-9a-f]+$")) throw Web.notFound("盖章文件不存在");
        List<Map<String, Object>> records = store.stamped();
        Map<String, Object> record = null;
        for (Map<String, Object> row : records) {
            if (id.equals(str(row.get("id")))) {
                record = row;
                break;
            }
        }
        if (record == null || !bool(record.get("uploaded"), false)) throw Web.notFound("盖章文件不存在");
        StampedDraft draft = resolveStampedDraft(body);
        record.put("title", draft.title());
        record.put("source", draft.source());
        record.put("exportId", draft.exportId());
        record.put("activityTitles", draft.activityTitles());
        record.put("participants", draft.participants());
        record.put("participantCount", draft.participants().size());
        record.put("publicAll", "MANUAL".equals(draft.source()) && draft.participants().isEmpty());
        record.put("updatedAt", Instant.now().toString());
        record.put("updatedBy", admin.username);
        store.writeStamped(records);
        return adminStampedSummary(record);
    }

    synchronized Map<String, Object> replaceStampedFile(String id, String filename, byte[] bytes, AuthUser admin)
            throws IOException {
        if (id == null || !id.matches("^pdf_[0-9a-f]+$")) throw Web.notFound("盖章文件不存在");
        List<Map<String, Object>> records = store.stamped();
        Map<String, Object> record = null;
        for (Map<String, Object> row : records) {
            if (id.equals(str(row.get("id")))) {
                record = row;
                break;
            }
        }
        if (record == null || !bool(record.get("uploaded"), false)) throw Web.notFound("盖章文件不存在");
        validateStampedPdf(bytes);
        String name = stampedFileName(record, filename);
        record.put("filename", name);
        record.put("size", bytes.length);
        record.put("uploadedAt", Instant.now().toString());
        record.put("updatedAt", Instant.now().toString());
        record.put("updatedBy", admin.username);
        store.saveStampedPdf(id, bytes);
        store.writeStamped(records);
        return adminStampedSummary(record);
    }

    private static void validateStampedPdf(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw Web.badRequest("请选择 PDF 文件");
        if (bytes.length > 20 * 1024 * 1024) throw Web.badRequest("PDF 文件不能超过 20MB");
        if (bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F') {
            throw Web.badRequest("仅支持上传 PDF 文件");
        }
    }

    private static String stampedFileName(Map<String, Object> record, String filename) {
        String name = repairFileName(filename == null ? "" : filename.trim());
        if (name.isBlank()) name = str(record.get("title")) + ".pdf";
        if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) name = name + ".pdf";
        return safeFileName(name);
    }

    synchronized Map<String, Object> uploadStamped(String id, String filename, byte[] bytes, boolean notify)
            throws IOException {
        List<Map<String, Object>> records = store.stamped();
        Map<String, Object> record = null;
        for (Map<String, Object> row : records) {
            if (id.equals(str(row.get("id")))) {
                record = row;
                break;
            }
        }
        if (record == null) throw Web.notFound("上传任务不存在");
        validateStampedPdf(bytes);
        record.put("filename", stampedFileName(record, filename));
        record.put("size", bytes.length);
        record.put("uploaded", true);
        record.put("uploadedAt", Instant.now().toString());
        String notifyToken = str(record.get("notifyToken"));
        if (!notifyToken.matches("^[0-9a-f]{32}$")) {
            notifyToken = newNotifyToken();
            record.put("notifyToken", notifyToken);
        }
        store.saveStampedPdf(id, bytes);
        store.writeStamped(records);
        if (notify) {
            List<String> notifyUserIds = new ArrayList<>();
            if (record.get("participants") instanceof List<?> participants) {
                for (Object item : participants) {
                    if (!(item instanceof Map<?, ?> participant)) continue;
                    String userId = str(participant.get("userId"));
                    if (!userId.isBlank() && !userId.startsWith("fixed:")) notifyUserIds.add(userId);
                }
            }
            notifier.onProofIssued(record, notifyUserIds, notifyToken);
        }
        return stampedSummary(record);
    }

    Map<String, Object> notificationStatus() {
        boolean enabled = notifier.enabled();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", enabled);
        result.put("capabilityEnabled", enabled);
        result.put("platformPath", "#/admin/notifications?tab=bots");
        return result;
    }

    Map<String, Object> notifyTemplates() {
        Map<String, Object> settings = store.settings();
        Object raw = settings.get("notifyTemplates");
        Map<?, ?> saved = raw instanceof Map<?, ?> map ? map : Map.of();
        List<Map<String, Object>> events = new ArrayList<>();
        for (String event : ActivityNotifier.templateEvents()) {
            String title = savedTemplateField(saved, event, "title");
            String content = savedTemplateField(saved, event, "content");
            if (ActivityNotifier.isLegacyDefaultContent(event, content)) content = "";
            String defaultTitle = ActivityNotifier.defaultTitleTemplate(event);
            String defaultContent = ActivityNotifier.defaultContentTemplate(event);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", event);
            item.put("label", ActivityNotifier.templateLabel(event));
            item.put("description", ActivityNotifier.templateDescription(event));
            item.put("title", title.isEmpty() ? defaultTitle : title);
            item.put("content", content.isEmpty() ? defaultContent : content);
            item.put("defaultTitle", defaultTitle);
            item.put("defaultContent", defaultContent);
            item.put("customized", !title.isEmpty() || !content.isEmpty());
            item.put("variables", ActivityNotifier.templateVariables(event));
            events.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("platformPath", "#/admin/notifications?tab=bots");
        result.put("capabilityEnabled", notifier.enabled());
        result.put("events", events);
        return result;
    }

    synchronized Map<String, Object> saveNotifyTemplates(Map<String, Object> body) {
        Map<String, Object> settings = store.settings();
        Object rawInput = body == null ? null : body.get("templates");
        Map<?, ?> input;
        if (rawInput instanceof Map<?, ?> map) input = map;
        else input = body == null ? Map.of() : body;
        Object rawExisting = settings.get("notifyTemplates");
        Map<?, ?> existing = rawExisting instanceof Map<?, ?> map ? map : Map.of();
        Map<String, Object> next = new LinkedHashMap<>();
        for (String event : ActivityNotifier.templateEvents()) {
            String title = savedTemplateField(existing, event, "title");
            String content = savedTemplateField(existing, event, "content");
            Object item = input.get(event);
            if (item instanceof Map<?, ?> template) {
                title = String.valueOf(optional(template.get("title"), 200)).trim();
                content = String.valueOf(optional(template.get("content"), 8000)).trim();
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("title", title);
            entry.put("content", content);
            next.put(event, entry);
        }
        settings.put("notifyTemplates", next);
        settings.put("updatedAt", Instant.now().toString());
        store.writeSettings(settings);
        return notifyTemplates();
    }

    private static String savedTemplateField(Map<?, ?> saved, String event, String field) {
        Object item = saved.get(event);
        if (!(item instanceof Map<?, ?> template)) return "";
        return str(template.get(field)).trim();
    }

    synchronized Map<String, Object> notifyPublishedManually(String activityId) {
        if (!notifier.enabled()) throw Web.badRequest("活动通知当前未启用");
        Map<String, Object> activity = requireActivity(activityId);
        notifier.onActivityPublished(activity);
        return Map.of("sent", true);
    }

    synchronized Map<String, Object> notifyProofInfoManually(String exportId) {
        if (!notifier.enabled()) throw Web.badRequest("活动通知当前未启用");
        if (exportId == null || !exportId.matches("^exp_[0-9a-f]+$")) throw Web.notFound("导出记录不存在");
        List<Map<String, Object>> records = store.exports();
        Map<String, Object> record = null;
        for (Map<String, Object> row : records) {
            if (exportId.equals(str(row.get("id")))) {
                record = row;
                break;
            }
        }
        if (record == null) throw Web.notFound("导出记录不存在");
        if (!Files.isRegularFile(store.exportPath(exportId))) throw Web.notFound("导出文件不存在");
        List<String> checkUserIds = stringList(record.get("infoCheckUserIds"));
        if (checkUserIds.isEmpty()) checkUserIds = participantUserIds(record.get("snapshots"));
        List<Map<String, Object>> members = proofInfoCheckMembers(
                stringList(record.get("activityIds")), checkUserIds);
        if (members.isEmpty()) throw Web.badRequest("该证明名单中没有可通知的站点成员");
        String token = ensureNotifyToken(record);
        store.writeExports(records);
        List<String> mentionIds = proofInfoCheckMentionIds(members);
        notifier.onProofInfoCheck(stringList(record.get("activityTitles")), members, mentionIds,
                str(record.get("filename")), token);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sent", true);
        result.put("recipients", members.size());
        result.put("mentions", mentionIds.size());
        return result;
    }

    synchronized Map<String, Object> notifyProofIssuedManually(String stampedId) {
        if (!notifier.enabled()) throw Web.badRequest("活动通知当前未启用");
        if (stampedId == null || !stampedId.matches("^pdf_[0-9a-f]+$")) throw Web.notFound("盖章文件不存在");
        List<Map<String, Object>> records = store.stamped();
        Map<String, Object> record = null;
        for (Map<String, Object> row : records) {
            if (stampedId.equals(str(row.get("id")))) {
                record = row;
                break;
            }
        }
        if (record == null || !bool(record.get("uploaded"), false)) throw Web.notFound("盖章文件不存在");
        if (!Files.isRegularFile(store.stampedPath(stampedId))) throw Web.notFound("盖章文件不存在");
        boolean publicAll = bool(record.get("publicAll"), false);
        List<String> ids = participantUserIds(record.get("participants"));
        if (ids.isEmpty() && !publicAll) throw Web.badRequest("该证明名单中没有可通知的站点成员");
        String token = ensureNotifyToken(record);
        store.writeStamped(records);
        notifier.onProofIssued(record, ids, token);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sent", true);
        result.put("recipients", ids.size());
        result.put("publicAll", publicAll);
        return result;
    }

    private static List<String> previewParticipantUserIds(Map<String, Object> preview) {
        Set<String> ids = new LinkedHashSet<>();
        for (String key : List.of("eligible", "excluded")) {
            Object raw = preview == null ? null : preview.get(key);
            if (!(raw instanceof List<?> list)) continue;
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> row)) continue;
                String userId = str(row.get("userId")).trim();
                if (!userId.isEmpty() && !userId.startsWith("fixed:")) ids.add(userId);
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * 构建信息核对通知的成员列表：status 为所选活动的核验状态（已通过 / 待核验 / 未通过），
     * mention 表示该成员信息尚未填写完整、需要在通知中 @ 提醒。
     */
    private List<Map<String, Object>> proofInfoCheckMembers(List<String> activityIds, List<String> mentionCandidates) {
        Map<String, Map<String, Object>> preferences = store.identities();
        Map<String, Map<String, Object>> profiles = platformProfiles();
        Set<String> activitySet = new LinkedHashSet<>();
        if (activityIds != null) {
            for (String id : activityIds) {
                String value = str(id).trim();
                if (!value.isEmpty()) activitySet.add(value);
            }
        }
        Map<String, String> verifyByUser = new LinkedHashMap<>();
        Map<String, String> participationNames = new LinkedHashMap<>();
        for (Map<String, Object> row : store.participations()) {
            if (!"JOINED".equals(str(row.get("status")))) continue;
            String activityId = str(row.get("activityId")).trim();
            if (!activitySet.isEmpty() && !activitySet.contains(activityId)) continue;
            String userId = str(row.get("userId")).trim();
            if (userId.isEmpty() || userId.startsWith("fixed:")) continue;
            String verify = str(row.get("verify")).trim();
            String status = VERIFY_PASSED.equals(verify) ? "已通过"
                    : VERIFY_REJECTED.equals(verify) ? "未通过" : "待核验";
            int rank = VERIFY_PASSED.equals(verify) ? 3 : VERIFY_REJECTED.equals(verify) ? 1 : 2;
            int existingRank = verifyByUser.containsKey(userId) ? verifyRank(verifyByUser.get(userId)) : 0;
            if (rank > existingRank) verifyByUser.put(userId, status);
            String name = str(row.get("username")).trim();
            if (!name.isEmpty()) participationNames.putIfAbsent(userId, name);
        }
        Set<String> mentionSet = new LinkedHashSet<>();
        List<String> candidates = mentionCandidates == null ? List.of() : mentionCandidates;
        Set<String> mentionScope = new LinkedHashSet<>();
        if (!verifyByUser.isEmpty()) mentionScope.addAll(verifyByUser.keySet());
        else {
            for (String rawId : candidates) {
                String userId = str(rawId).trim();
                if (!userId.isEmpty() && !userId.startsWith("fixed:")) mentionScope.add(userId);
            }
        }
        for (String userId : mentionScope) {
            Map<String, Object> profile = profileFor(userId, profiles);
            Map<String, Object> preference = preferences.get(userId);
            Map<String, Object> identity = mergeIdentity(profile, preference, userId);
            String realName = str(identity.get("realName")).trim();
            String studentNo = str(identity.get("studentNo")).trim();
            String className = str(identity.get("className")).trim();
            boolean incomplete = realName.isEmpty()
                    || !studentNo.matches("^51\\d{8}$")
                    || className.isEmpty();
            boolean nonStudent = bool(identity.get("nonStudent"), false);
            boolean explicitOptOut = preference != null && bool(preference.get("proofOptInSet"), false)
                    && !bool(preference.get("proofOptIn"), false);
            if (incomplete && !nonStudent && !explicitOptOut) mentionSet.add(userId);
        }
        if (verifyByUser.isEmpty()) {
            for (String rawId : candidates) {
                String userId = str(rawId).trim();
                if (!userId.isEmpty() && !userId.startsWith("fixed:")) verifyByUser.put(userId, "待核验");
            }
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Map.Entry<String, String> entry : verifyByUser.entrySet()) {
            String userId = entry.getKey();
            Map<String, Object> profile = profileFor(userId, profiles);
            Map<String, Object> preference = preferences.get(userId);
            Map<String, Object> identity = mergeIdentity(profile, preference, userId);
            String username = str(identity.get("username")).trim();
            if (username.isEmpty()) username = participationNames.getOrDefault(userId, "");
            if (username.isEmpty()) continue;
            Map<String, Object> member = new LinkedHashMap<>();
            member.put("userId", userId);
            member.put("username", username);
            member.put("status", entry.getValue());
            member.put("mention", mentionSet.contains(userId));
            entries.add(member);
        }
        entries.sort(Comparator.comparing(entry -> str(entry.get("username")), String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    private static int verifyRank(String status) {
        if ("已通过".equals(status)) return 3;
        if ("未通过".equals(status)) return 1;
        return 2;
    }

    private static List<String> proofInfoCheckMentionIds(List<Map<String, Object>> members) {
        List<String> ids = new ArrayList<>();
        if (members == null) return ids;
        for (Map<String, Object> member : members) {
            if (bool(member.get("mention"), false)) ids.add(str(member.get("userId")));
        }
        return ids;
    }

    private static String ensureNotifyToken(Map<String, Object> record) {
        String token = str(record.get("notifyToken"));
        if (!token.matches("^[0-9a-f]{32}$")) {
            token = newNotifyToken();
            record.put("notifyToken", token);
        }
        return token;
    }

    private List<String> participantUserIds(Object rawRows) {
        if (!(rawRows instanceof List<?> list)) return List.of();
        Map<String, String> byStudentNo = null;
        Set<String> ids = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> raw)) continue;
            String userId = str(raw.get("userId")).trim();
            String studentNo = str(raw.get("studentNo")).trim();
            if (userId.isBlank() && !studentNo.isBlank()) {
                if (byStudentNo == null) {
                    byStudentNo = new LinkedHashMap<>();
                    for (Map<String, Object> profile : platformProfiles().values()) {
                        Map<String, Object> fields = profileFields(profile);
                        String no = str(fields.get("studentId")).trim();
                        String uid = str(profile.get("id")).trim();
                        if (!no.isEmpty() && !uid.isEmpty()) byStudentNo.putIfAbsent(no, uid);
                    }
                }
                userId = byStudentNo.getOrDefault(studentNo, "");
            }
            if (!userId.isBlank() && !userId.startsWith("fixed:")) ids.add(userId);
        }
        return new ArrayList<>(ids);
    }

    static boolean notifyFlag(Map<String, Object> body) {
        if (body == null || !body.containsKey("notify")) return true;
        return bool(body.get("notify"), true);
    }

    Map<String, Object> stampedList() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> record : store.stamped()) {
            if (bool(record.get("uploaded"), false)) rows.add(adminStampedSummary(record));
        }
        rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row.get("uploadedAt"))).reversed());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows);
        result.put("total", rows.size());
        return result;
    }

    private Map<String, Object> adminStampedSummary(Map<String, Object> record) {
        Map<String, Object> row = stampedSummary(record);
        List<String> participantIds = new ArrayList<>();
        if (record.get("participants") instanceof List<?> participants) {
            for (Object item : participants) {
                if (!(item instanceof Map<?, ?> participant)) continue;
                String userId = str(participant.get("userId")).trim();
                if (!userId.isEmpty() && !userId.startsWith("fixed:")) participantIds.add(userId);
            }
        }
        row.put("participantIds", participantIds);
        return row;
    }

    synchronized void deleteStamped(String id) {
        List<Map<String, Object>> records = store.stamped();
        boolean removed = records.removeIf(record -> id.equals(str(record.get("id"))));
        if (!removed) throw Web.notFound("盖章文件不存在");
        store.writeStamped(records);
        store.deleteStampedPdf(id);
    }

    byte[] stampedFile(String id) throws IOException {
        Map<String, Object> record = findStamped(id);
        if (record == null || !bool(record.get("uploaded"), false)) throw Web.notFound("盖章文件不存在");
        byte[] bytes = store.stampedPdf(id);
        if (bytes == null) throw Web.notFound("盖章文件不存在");
        return bytes;
    }

    Path stampedPath(String id) {
        Map<String, Object> record = findStamped(id);
        if (record == null || !bool(record.get("uploaded"), false)) throw Web.notFound("盖章文件不存在");
        Path path = store.stampedPath(id);
        if (!Files.isRegularFile(path)) throw Web.notFound("盖章文件不存在");
        return path;
    }

    Path myStampedPath(AuthUser user, String id) {
        Map<String, Object> record = findStamped(id);
        if (record == null || !bool(record.get("uploaded"), false) || !matchesParticipant(record, user)) {
            throw Web.notFound("盖章文件不存在");
        }
        return stampedPath(id);
    }

    String stampedFilename(String id) {
        Map<String, Object> record = findStamped(id);
        return record == null ? "盖章证明.pdf" : str(record.get("filename"));
    }

    /** 参与者可见的盖章证明：按用户 ID 或身份表学号匹配名单。 */
    Map<String, Object> myStamped(AuthUser user) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> record : store.stamped()) {
            if (!bool(record.get("uploaded"), false)) continue;
            if (matchesParticipant(record, user)) rows.add(stampedSummary(record));
        }
        rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row.get("uploadedAt"))).reversed());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows);
        result.put("total", rows.size());
        return result;
    }

    byte[] myStampedFile(AuthUser user, String id) throws IOException {
        Map<String, Object> record = findStamped(id);
        if (record == null || !bool(record.get("uploaded"), false) || !matchesParticipant(record, user)) {
            throw Web.notFound("盖章文件不存在");
        }
        return stampedFile(id);
    }

    private boolean matchesParticipant(Map<String, Object> record, AuthUser user) {
        if (bool(record.get("publicAll"), false)) return true;
        Map<String, Object> identity = mergeIdentity(profileOf(user), store.identities().get(user.id), user.id);
        String studentNo = str(identity.get("studentNo"));
        Object participants = record.get("participants");
        if (!(participants instanceof List<?> list)) return false;
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> participant)) continue;
            if (user.id.equals(str(participant.get("userId")))) return true;
            if (!studentNo.isBlank() && studentNo.equals(str(participant.get("studentNo")))) return true;
        }
        return false;
    }

    private Map<String, Object> findStamped(String id) {
        if (id == null || !id.matches("pdf_[0-9a-f]+")) return null;
        for (Map<String, Object> record : store.stamped()) {
            if (id.equals(str(record.get("id")))) return record;
        }
        return null;
    }

    private Map<String, Object> findExport(String id) {
        for (Map<String, Object> record : store.exports()) {
            if (id.equals(str(record.get("id")))) return record;
        }
        return null;
    }

    private Map<String, Object> stampedSummary(Map<String, Object> record) {
        Map<String, Object> row = new LinkedHashMap<>(record);
        row.remove("participants");
        row.remove("notifyToken");
        return row;
    }

    // ---------------------------------------------------------------- 辅助

    static Eligibility eligibility(Object studentNoValue, Object graduationYearValue) {
        String studentNo = str(studentNoValue).trim();
        if (studentNo.isEmpty()) return new Eligibility("NONE", 0, "未填写", false, 0, 0);
        if (!studentNo.matches("^51\\d{8}$")) {
            return new Eligibility("INVALID", 0, "学号格式无效", false, 0, 0);
        }
        int enrollmentYear = Integer.parseInt(studentNo.substring(2, 6));
        LocalDate now = LocalDate.now();
        int academicYear = now.getMonthValue() >= 9 ? now.getYear() : now.getYear() - 1;
        if (enrollmentYear < 2000 || enrollmentYear > now.getYear()) {
            return new Eligibility("INVALID", 0, "学号年份无效", false, enrollmentYear, 0);
        }
        int graduationYear = number(graduationYearValue, enrollmentYear + 4);
        if (graduationYear < enrollmentYear || graduationYear > enrollmentYear + 10) {
            graduationYear = enrollmentYear + 4;
        }
        int grade = academicYear - enrollmentYear + 1;
        // 默认参与只覆盖大一至大三；大四起需手动“继续参与”，毕业后同样默认退出
        LocalDate cutoff = LocalDate.of(graduationYear, 8, 31);
        if (now.isAfter(cutoff)) {
            return new Eligibility("GRADUATED", grade, "已毕业", false, enrollmentYear, graduationYear);
        }
        if (grade < 1) {
            return new Eligibility("INVALID", 0, "学号年份无效", false, enrollmentYear, graduationYear);
        }
        if (grade >= 4) {
            return new Eligibility("SENIOR", grade, "大四", false, enrollmentYear, graduationYear);
        }
        String label = switch (grade) {
            case 1 -> "大一";
            case 2 -> "大二";
            default -> "大三";
        };
        return new Eligibility("ELIGIBLE", grade, label, true, enrollmentYear, graduationYear);
    }

    private String exclusionReason(boolean optIn, boolean continueParticipate, Map<String, Object> row,
                                    Eligibility eligibility) {
        if (bool(row.get("nonStudent"), false) || NON_STUDENT_CLASS.equals(str(row.get("className")).trim())) {
            return "非本校学生 / 已毕业学生，不进入活动证明名单";
        }
        if (!optIn) return "未开启活动证明";
        if (!eligibility.proofAllowed() && !continueParticipate) {
            return ("SENIOR".equals(eligibility.status()) ? "大四" : "已毕业") + "，已过默认参与时间段";
        }
        if (str(row.get("realName")).isBlank()) return "未填写姓名";
        if (str(row.get("studentNo")).isBlank()) return "未填写学号";
        if (str(row.get("className")).isBlank()) return "未填写专业班级";
        if ("INVALID".equals(eligibility.status())) return eligibility.label();
        return null;
    }

    private Map<String, String> proofValues(Map<String, Object> row, String proofNo, String issueDate, String issuer) {
        List<String> activities = stringList(row.get("activities"));
        Map<String, String> values = new LinkedHashMap<>();
        put(values, "name", str(row.get("realName")));
        put(values, "studentNo", str(row.get("studentNo")));
        put(values, "college", str(row.get("college")));
        put(values, "className", str(row.get("className")));
        put(values, "major", str(row.get("major")));
        put(values, "username", str(row.get("username")));
        put(values, "activities", String.join("、", activities));
        put(values, "activityCount", String.valueOf(activities.size()));
        Eligibility eligibility = eligibility(row.get("studentNo"), row.get("graduationYear"));
        put(values, "enrollmentYear", String.valueOf(eligibility.enrollmentYear()));
        put(values, "graduationYear", String.valueOf(eligibility.graduationYear()));
        put(values, "proofNo", proofNo);
        put(values, "issueDate", issueDate);
        put(values, "issuer", issuer);
        put(values, "generatedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        return values;
    }

    private static void putActivityDates(Map<String, String> values, List<Map<String, Object>> activities,
                                         String dateMode) {
        LocalDate[] range = activityDateRange(activities);
        LocalDate start = range[0];
        LocalDate end = range[1];
        boolean rangeMode = "range".equalsIgnoreCase(dateMode);
        String startYear = padDatePart(start.getYear(), 4);
        String startMonth = padDatePart(start.getMonthValue(), 2);
        String startDay = padDatePart(start.getDayOfMonth(), 2);
        String endYear = padDatePart(end.getYear(), 4);
        String endMonth = padDatePart(end.getMonthValue(), 2);
        String endDay = padDatePart(end.getDayOfMonth(), 2);
        put(values, "活动年份", startYear);
        put(values, "活动月份", startMonth);
        put(values, "活动日期", startDay);
        put(values, "活动开始年份", startYear);
        put(values, "活动开始月份", startMonth);
        put(values, "活动开始日期", startDay);
        put(values, "活动结束年份", endYear);
        put(values, "活动结束月份", endMonth);
        put(values, "活动结束日期", endDay);
        put(values, "activityStartYear", startYear);
        put(values, "activityStartMonth", startMonth);
        put(values, "activityStartDay", startDay);
        put(values, "activityEndYear", endYear);
        put(values, "activityEndMonth", endMonth);
        put(values, "activityEndDay", endDay);
        String dateText = formatActivityDate(start) + (rangeMode ? " 至 " + formatActivityDate(end) : "");
        put(values, "活动日期文本", dateText);
        put(values, "activityDateText", dateText);
        values.put("_proofDateMode", rangeMode ? "range" : "single");
    }

    private static String padDatePart(int value, int width) {
        return String.format(Locale.ROOT, "%0" + width + "d", value);
    }

    private static String formatActivityDate(LocalDate date) {
        return padDatePart(date.getYear(), 4) + "年"
                + padDatePart(date.getMonthValue(), 2) + "月"
                + padDatePart(date.getDayOfMonth(), 2) + "日";
    }

    private static LocalDate parseProofDate(String raw, String label) {
        String text = str(raw).trim();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(\\d{4})\\s*(?:年|[-/.])\\s*(\\d{1,2})\\s*(?:月|[-/.])\\s*(\\d{1,2})\\s*日?$")
                .matcher(text);
        if (!matcher.matches()) {
            throw Web.badRequest(label + "格式不正确，请使用 YYYY年MM月DD日");
        }
        try {
            return LocalDate.of(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
        } catch (Exception e) {
            throw Web.badRequest(label + "不是有效日期，请检查年月日");
        }
    }

    private static LocalDate parseActivityDate(Object value) {
        String raw = str(value).trim();
        if (raw.length() < 10) return null;
        try {
            return LocalDate.parse(raw.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate[] activityDateRange(List<Map<String, Object>> activities) {
        LocalDate earliest = null;
        LocalDate latest = null;
        for (Map<String, Object> activity : activities) {
            LocalDate start = parseActivityDate(activity.get("startTime"));
            LocalDate end = parseActivityDate(activity.get("endTime"));
            if (start == null) start = end;
            if (end == null) end = start;
            if (start != null && (earliest == null || start.isBefore(earliest))) earliest = start;
            if (end != null && (latest == null || end.isAfter(latest))) latest = end;
        }
        if (earliest == null) earliest = LocalDate.now();
        if (latest == null || latest.isBefore(earliest)) latest = earliest;
        return new LocalDate[]{earliest, latest};
    }

    private static LocalDate activityDate(List<Map<String, Object>> activities) {
        return activityDateRange(activities)[0];
    }

    private static void put(Map<String, String> values, String key, String value) {
        values.put(key, value == null ? "" : value);
        String snake = key.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
        if (!snake.equals(key)) values.put(snake, value == null ? "" : value);
    }

    private List<Map<String, Object>> selectedActivities(List<String> ids) {
        if (ids == null || ids.isEmpty()) throw Web.badRequest("请至少选择一个活动");
        List<Map<String, Object>> activities = new ArrayList<>();
        for (String id : new LinkedHashSet<>(ids)) {
            Map<String, Object> activity = find(store.activities(), id);
            if (activity == null) throw Web.badRequest("活动不存在：" + id);
            activities.add(activity);
        }
        activities.sort(Comparator.comparing(activity -> str(activity.get("startTime"))));
        return activities;
    }

    /** userId → 通过核验的活动 id 集合（仅统计所选活动）。 */
    private Map<String, Set<String>> passedActivities(List<Map<String, Object>> activities) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> byUser = new LinkedHashMap<>();
        for (Map<String, Object> participation : store.participations()) {
            if (!"JOINED".equals(str(participation.get("status")))) continue;
            if (!VERIFY_PASSED.equals(str(participation.get("verify")))) continue;
            byUser.computeIfAbsent(str(participation.get("userId")), key -> new ArrayList<>()).add(participation);
        }
        for (Map.Entry<String, List<Map<String, Object>>> entry : byUser.entrySet()) {
            Set<String> ids = new LinkedHashSet<>();
            for (Map<String, Object> participation : entry.getValue()) {
                String activityId = str(participation.get("activityId"));
                boolean selected = activities.stream().anyMatch(activity -> activityId.equals(str(activity.get("id"))));
                if (selected) ids.add(activityId);
            }
            if (!ids.isEmpty()) result.put(entry.getKey(), ids);
        }
        return result;
    }

    private ParticipationUser participationUser(String userId) {
        for (Map<String, Object> row : store.participations()) {
            if (userId.equals(str(row.get("userId")))) {
                return new ParticipationUser(str(row.get("username")), str(row.get("nickname")));
            }
        }
        return new ParticipationUser("", "");
    }

    private record ParticipationUser(String username, String nickname) {
    }

    private Map<String, Map<String, Object>> platformProfiles() {
        Map<String, Map<String, Object>> profiles = new LinkedHashMap<>();
        try {
            for (Map<String, Object> profile : context.listUserProfiles()) {
                String id = str(profile.get("id"));
                if (!id.isEmpty()) profiles.put(id, profile);
            }
        } catch (LinkageError | RuntimeException e) {
            warnLinkage(e);
        }
        if (profiles.isEmpty()) {
            for (Map<String, Object> profile : platformDirectory.activeUsers()) {
                String id = str(profile.get("id"));
                if (!id.isEmpty()) profiles.put(id, profile);
            }
        }
        return profiles;
    }

    /** 列表只含启用用户；历史报名用户可能已停用，仍按 ID 读取资料兜底。 */
    private Map<String, Object> profileFor(String userId, Map<String, Map<String, Object>> profiles) {
        Map<String, Object> profile = profiles == null ? null : profiles.get(userId);
        if (profile != null) return profile;
        try {
            profile = context.findUserProfile(userId);
            if (profile != null) return profile;
        } catch (LinkageError | RuntimeException e) {
            warnLinkage(e);
        }
        return platformDirectory.user(userId);
    }

    /** 插件热更新后宿主可能仍是旧版本；回退旧身份数据，避免后台页面整体 500。 */
    private void warnLinkage(Throwable error) {
        if (linkageWarned) return;
        linkageWarned = true;
        context.warn("宿主版本与活动插件不匹配，站点用户目录已改用插件内置数据库兜底；"
                + "建议重启宿主服务后重新加载插件（" + error.getClass().getSimpleName() + "）");
    }

    private static Map<String, Object> profileOf(AuthUser user) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", user.id);
        profile.put("username", user.username);
        profile.put("nickname", user.nickname);
        profile.put("updateTime", user.updateTime);
        profile.put("fields", user.fields);
        return profile;
    }

    /** 合并站点个人资料与插件内旧的参与偏好；资料字段以平台为准，旧身份仅作兼容兜底。 */
    private static Map<String, Object> mergeIdentity(Map<String, Object> profile, Map<String, Object> preference,
                                                String fallbackUserId) {
        Map<String, Object> fields = profileFields(profile);
        Map<String, Object> result = new LinkedHashMap<>();
        String userId = profile == null ? "" : str(profile.get("id"));
        result.put("userId", userId.isBlank() ? str(fallbackUserId) : userId);
        result.put("username", profile != null ? str(profile.get("username"))
                : preference == null ? "" : str(preference.get("username")));
        result.put("nickname", profile != null ? str(profile.get("nickname"))
                : preference == null ? "" : str(preference.get("nickname")));
        String profileClass = str(fields.get("className")).trim();
        String preferenceClass = preference == null ? "" : str(preference.get("className")).trim();
        boolean nonStudent = NON_STUDENT_CLASS.equals(profileClass)
                || (profileClass.isEmpty() && NON_STUDENT_CLASS.equals(preferenceClass));
        result.put("nonStudent", nonStudent);
        if (nonStudent) {
            result.put("school", "");
            result.put("realName", "");
            result.put("studentNo", "");
            result.put("college", "");
            result.put("className", NON_STUDENT_CLASS);
            result.put("major", "");
        } else {
            result.put("school", profileField(fields, preference, "school", "school"));
            result.put("realName", profileField(fields, preference, "realName", "realName"));
            result.put("studentNo", profileField(fields, preference, "studentId", "studentNo"));
            result.put("college", profileField(fields, preference, "college", "college"));
            result.put("className", profileClass.isEmpty()
                    ? preferenceClass : profileClass);
            result.put("major", profileField(fields, preference, "major", "major"));
        }
        int graduationYear = nonStudent || preference == null ? 0 : number(preference.get("graduationYear"), 0);
        if (graduationYear > 0) result.put("graduationYear", graduationYear);
        boolean completeIdentity = !nonStudent
                && !str(result.get("realName")).isBlank()
                && !str(result.get("studentNo")).isBlank()
                && !str(result.get("className")).isBlank();
        boolean explicitOptIn = preference != null && bool(preference.get("proofOptInSet"), false);
        result.put("proofOptIn", !nonStudent && (explicitOptIn
                ? bool(preference.get("proofOptIn"), false) : completeIdentity));
        result.put("continueParticipate", !nonStudent
                && preference != null && bool(preference.get("continueParticipate"), false));
        String profileUpdatedAt = profile == null ? "" : str(profile.get("updateTime"));
        String preferenceUpdatedAt = preference == null ? "" : str(preference.get("updatedAt"));
        result.put("profileUpdatedAt", profileUpdatedAt);
        result.put("preferencesUpdatedAt", preferenceUpdatedAt);
        result.put("updatedAt", later(profileUpdatedAt, preferenceUpdatedAt));
        boolean legacyIdentity = preference != null && (!str(preference.get("realName")).isBlank()
                || !str(preference.get("studentNo")).isBlank());
        result.put("source", !fields.isEmpty() ? "PLATFORM" : legacyIdentity ? "LEGACY" : "NONE");
        return result;
    }

    private static Map<String, Object> profileFields(Map<String, Object> profile) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (profile != null && profile.get("fields") instanceof Map<?, ?> raw) {
            for (Map.Entry<?, ?> entry : raw.entrySet()) {
                fields.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return fields;
    }

    private static String profileField(Map<String, Object> fields, Map<String, Object> preference,
                                       String platformKey, String legacyKey) {
        String value = str(fields.get(platformKey)).trim();
        if (!value.isEmpty()) return value;
        return preference == null ? "" : str(preference.get(legacyKey)).trim();
    }

    private static boolean hasIdentity(Map<String, Object> identity) {
        return !str(identity.get("realName")).isBlank()
                || !str(identity.get("studentNo")).isBlank()
                || !str(identity.get("className")).isBlank()
                || !str(identity.get("college")).isBlank()
                || !str(identity.get("major")).isBlank()
                || !str(identity.get("school")).isBlank();
    }

    private static String later(String first, String second) {
        return str(first).compareTo(str(second)) >= 0 ? str(first) : str(second);
    }

    private Map<String, Object> identityView(Map<String, Object> identity) {
        Map<String, Object> result = new LinkedHashMap<>(identity);
        boolean nonStudent = bool(identity.get("nonStudent"), false)
                || NON_STUDENT_CLASS.equals(str(identity.get("className")).trim());
        result.put("nonStudent", nonStudent);
        Eligibility eligibility = eligibility(result.get("studentNo"), result.get("graduationYear"));
        result.put("eligibility", eligibility.status());
        result.put("grade", eligibility.grade());
        result.put("gradeLabel", eligibility.label());
        result.put("defaultAllowed", !nonStudent && eligibility.proofAllowed());
        result.put("proofAllowed", !nonStudent && (eligibility.proofAllowed()
                || bool(identity.get("continueParticipate"), false)));
        result.put("enrollmentYear", eligibility.enrollmentYear());
        result.put("graduationYear", eligibility.graduationYear());
        return result;
    }

    private Map<String, Object> playtimeView(String userId) {
        PlaytimeSource.Playtime value = playtime.playtime(userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", value.available());
        result.put("totalMillis", value.totalMillis());
        result.put("afkMillis", value.afkMillis());
        result.put("activeMillis", value.activeMillis());
        result.put("lastSeenAt", value.lastSeenAt());
        return result;
    }

    /** 管理端选择统计服务器时使用的列表。 */
    Map<String, Object> playtimeServers() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", playtime.servers());
        result.put("source", playtime.status());
        return result;
    }

    /** 手动绑定弹窗使用的站点用户列表。 */
    Map<String, Object> playtimeUsers(String keyword, int page, int size) {
        String query = lower(keyword);
        List<Map<String, Object>> all = new ArrayList<>();
        for (Map<String, Object> profile : platformProfiles().values()) {
            Map<String, Object> fields = profileFields(profile);
            String username = str(profile.get("username"));
            String nickname = str(profile.get("nickname"));
            String realName = str(fields.get("realName"));
            String studentNo = str(fields.get("studentId"));
            String haystack = (username + " " + nickname + " " + realName + " " + studentNo)
                    .toLowerCase(Locale.ROOT);
            if (!query.isEmpty() && !haystack.contains(query)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", str(profile.get("id")));
            row.put("username", username);
            row.put("nickname", nickname);
            row.put("realName", realName);
            row.put("studentNo", studentNo);
            all.add(row);
        }
        Map<String, Object> paged = page(all, page, size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", paged.get("records"));
        result.put("total", paged.get("total"));
        result.put("page", paged.get("page"));
        result.put("size", paged.get("size"));
        return result;
    }

    /** 管理员手动把服务器玩家绑定到指定站点账号。 */
    synchronized Map<String, Object> bindPlayer(String serverId, String uuid, String userId) {
        if (!playtime.available()) throw Web.badRequest("服务器在线时长数据暂不可用");
        Map<String, Object> profile = profileFor(userId, platformProfiles());
        if (profile == null) throw Web.notFound("用户不存在");
        if (!"ACTIVE".equals(str(profile.get("status")))) throw Web.badRequest("该账号已停用");
        Map<String, Object> player = playtime.player(serverId, uuid);
        if (player == null) throw Web.notFound("服务器玩家不存在");
        String sitePlayerId = "";
        String sitePlayerName = str(player.get("playerName"));
        Map<String, Object> sitePlayer = context.findPlayer(uuid, sitePlayerName);
        if (sitePlayer != null && sitePlayer.get("owner") instanceof Map<?, ?> owner
                && userId.equals(str(owner.get("id")))) {
            sitePlayerId = str(sitePlayer.get("id"));
            sitePlayerName = str(sitePlayer.get("name"));
        }
        if (!playtime.bindUser(serverId, uuid, userId, sitePlayerId, sitePlayerName)) {
            throw Web.badRequest("绑定失败，请确认服务器统计库可写");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bound", true);
        result.put("siteUserId", userId);
        result.put("siteUsername", str(profile.get("username")));
        return result;
    }

    /** 按站点角色名/UUID 自动补全服务器玩家与站点账号的绑定。 */
    private int bindServerPlayers(List<String> serverIds) {
        if (!playtime.available()) return 0;
        int bound = 0;
        for (Map<String, Object> player : playtime.unboundPlayers(serverIds)) {
            Map<String, Object> sitePlayer = context.findPlayer(
                    str(player.get("uuid")), str(player.get("playerName")));
            if (sitePlayer == null || !(sitePlayer.get("owner") instanceof Map<?, ?> owner)) continue;
            String siteUserId = str(owner.get("id"));
            if (siteUserId.isBlank()) continue;
            if (playtime.bindUser(str(player.get("serverId")), str(player.get("uuid")), siteUserId,
                    str(sitePlayer.get("id")), str(sitePlayer.get("name")))) {
                bound++;
            }
        }
        if (bound > 0) context.info("已根据角色名自动绑定 " + bound + " 个服务器玩家");
        return bound;
    }

    private List<Map<String, Object>> selectedServers(List<String> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> server : playtime.servers()) {
            byId.put(str(server.get("id")), server);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (String id : ids) {
            Map<String, Object> server = byId.get(id);
            if (server == null) {
                server = new LinkedHashMap<>();
                server.put("id", id);
                server.put("name", id);
                server.put("address", "");
                server.put("visible", true);
            }
            result.add(server);
        }
        return result;
    }

    private static void applyPlaytime(Map<String, Object> row, PlaytimeSource.Playtime value,
                                      int requiredMinutes, List<String> serverIds) {
        String mode = requiredMinutes > 0 ? "DURATION"
                : serverIds != null && !serverIds.isEmpty() ? "ENTERED" : "NONE";
        row.put("playtimeCheck", mode);
        row.put("playtimeAvailable", value.available());
        row.put("playtimeTotalMillis", value.totalMillis());
        row.put("playtimeAfkMillis", value.afkMillis());
        row.put("playtimeActiveMillis", value.activeMillis());
        row.put("playtimeLastSeenAt", value.lastSeenAt());
        row.put("playtimePlayed", value.played());
        boolean eligible = switch (mode) {
            case "DURATION" -> value.available() && value.activeMillis() >= requiredMinutes * 60_000L;
            case "ENTERED" -> value.available() && value.played();
            default -> true;
        };
        row.put("playtimeEligible", eligible);
    }

    static String durationText(long millis) {
        long minutes = Math.max(0, millis) / 60_000L;
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (hours <= 0) return rest + " 分钟";
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分钟";
    }

    private Map<String, Object> publicRow(Map<String, Object> activity, AuthUser user) {
        Map<String, Object> row = new LinkedHashMap<>(activity);
        String id = str(activity.get("id"));
        int joined = joinedCount(id);
        row.put("joinedCount", joined);
        row.put("passedCount", passedCount(id));
        row.put("signupOpen", "OPEN".equals(str(activity.get("status")))
                && signupOpen(activity, joined));
        row.put("cancelOpen", cancelOpen(activity));
        row.put("spotsLeft", number(activity.get("capacity"), 0) > 0
                ? Math.max(0, number(activity.get("capacity"), 0) - joined) : -1);
        if (user != null) row.put("mine", participation(activity, user.id));
        return row;
    }

    private Map<String, Object> participationView(Map<String, Object> activity, Map<String, Object> participation) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("activityId", str(activity.get("id")));
        row.put("title", str(activity.get("title")));
        row.put("summary", str(activity.get("summary")));
        row.put("location", str(activity.get("location")));
        row.put("startTime", str(activity.get("startTime")));
        row.put("endTime", str(activity.get("endTime")));
        row.put("status", str(participation.get("status")));
        row.put("verify", str(participation.get("verify")));
        row.put("verifyNote", str(participation.get("verifyNote")));
        row.put("source", str(participation.get("source")));
        row.put("joinedAt", str(participation.get("joinedAt")));
        row.put("updatedAt", str(participation.get("updatedAt")));
        row.put("cancelOpen", cancelOpen(activity));
        row.put("userId", str(participation.get("userId")));
        row.put("username", str(participation.get("username")));
        row.put("nickname", str(participation.get("nickname")));
        return row;
    }

    private Map<String, Object> participation(Map<String, Object> activity, String userId) {
        String activityId = str(activity.get("id"));
        Map<String, Object> row = findParticipation(store.participations(), activityId, userId);
        if (row == null) return null;
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("status", str(row.get("status")));
        view.put("verify", str(row.get("verify")));
        view.put("verifyNote", str(row.get("verifyNote")));
        view.put("joinedAt", str(row.get("joinedAt")));
        view.put("cancelOpen", cancelOpen(activity));
        return view;
    }

    private Map<String, Object> stats(String activityId) {
        int joined = 0;
        int pending = 0;
        int passed = 0;
        int rejected = 0;
        for (Map<String, Object> row : store.participations()) {
            if (!activityId.equals(str(row.get("activityId")))) continue;
            if (!"JOINED".equals(str(row.get("status")))) continue;
            joined++;
            String verify = str(row.get("verify"));
            if (VERIFY_PENDING.equals(verify)) pending++;
            else if (VERIFY_PASSED.equals(verify)) passed++;
            else if (VERIFY_REJECTED.equals(verify)) rejected++;
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("joined", joined);
        stats.put("pending", pending);
        stats.put("passed", passed);
        stats.put("rejected", rejected);
        return stats;
    }

    private int joinedCount(String activityId) {
        int count = 0;
        for (Map<String, Object> row : store.participations()) {
            if (activityId.equals(str(row.get("activityId"))) && "JOINED".equals(str(row.get("status")))) count++;
        }
        return count;
    }

    private int passedCount(String activityId) {
        int count = 0;
        for (Map<String, Object> row : store.participations()) {
            if (activityId.equals(str(row.get("activityId"))) && "JOINED".equals(str(row.get("status")))
                    && VERIFY_PASSED.equals(str(row.get("verify")))) count++;
        }
        return count;
    }

    private static boolean activityEnded(Map<String, Object> activity) {
        if (activity == null) return false;
        if (STATUS_CLOSED.equals(str(activity.get("status")))) return true;
        String endTime = str(activity.get("endTime"));
        if (endTime.isBlank()) return false;
        String now = LocalDateTime.now().withSecond(0).withNano(0).toString();
        return now.compareTo(endTime) > 0;
    }

    private static boolean cancelOpen(Map<String, Object> activity) {
        if (activity == null) return true;
        if (activityEnded(activity)) return false;
        String signupEnd = str(activity.get("signupEnd"));
        if (signupEnd.isBlank()) return true;
        String now = LocalDateTime.now().withSecond(0).withNano(0).toString();
        return now.compareTo(signupEnd) <= 0;
    }

    private static boolean signupOpen(Map<String, Object> activity, int joined) {
        if (!"OPEN".equals(str(activity.get("status")))) return false;
        String now = LocalDateTime.now().withSecond(0).withNano(0).toString();
        String signupStart = str(activity.get("signupStart"));
        String signupEnd = str(activity.get("signupEnd"));
        if (!signupStart.isEmpty() && now.compareTo(signupStart) < 0) return false;
        if (!signupEnd.isEmpty() && now.compareTo(signupEnd) > 0) return false;
        int capacity = number(activity.get("capacity"), 0);
        return capacity <= 0 || joined < capacity;
    }

    private void ensurePublished(Map<String, Object> activity) {
        if (!"OPEN".equals(str(activity.get("status")))) throw Web.badRequest("活动尚未开放报名");
    }

    private Map<String, Object> requireActivity(String id) {
        if (id == null || id.isBlank()) throw Web.badRequest("缺少活动 ID");
        Map<String, Object> activity = find(store.activities(), id);
        if (activity == null) throw Web.notFound("活动不存在");
        return activity;
    }

    private static Map<String, Object> find(List<Map<String, Object>> activities, String id) {
        for (Map<String, Object> activity : activities) {
            if (id.equals(str(activity.get("id")))) return activity;
        }
        return null;
    }

    private static Map<String, Object> findParticipation(List<Map<String, Object>> rows, String activityId,
                                                         String userId) {
        for (Map<String, Object> row : rows) {
            if (activityId.equals(str(row.get("activityId"))) && userId.equals(str(row.get("userId")))) return row;
        }
        return null;
    }

    private static List<Map<String, Object>> sorted(List<Map<String, Object>> activities) {
        List<Map<String, Object>> rows = new ArrayList<>(activities);
        rows.sort(Comparator.comparing((Map<String, Object> activity) -> str(activity.get("startTime")))
                .reversed());
        return rows;
    }

    private static Map<String, Object> page(List<Map<String, Object>> rows, int page, int size) {
        int current = Math.max(1, page);
        int capped = Math.min(Math.max(1, size), 200);
        int from = Math.min((current - 1) * capped, rows.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", rows.stream().skip(from).limit(capped).toList());
        result.put("total", rows.size());
        result.put("page", current);
        result.put("size", capped);
        return result;
    }

    private static Map<String, Object> exportSummary(Map<String, Object> record) {
        Map<String, Object> row = new LinkedHashMap<>(record);
        row.remove("snapshots");
        row.remove("notifyToken");
        row.remove("infoCheckUserIds");
        return row;
    }

    private static String newNotifyToken() {
        return java.util.UUID.randomUUID().toString().replace("-", "");
    }

    /** 修复历史上传时把 UTF-8 字节按 Latin-1 解释导致的乱码文件名。 */
    static String repairFileName(String name) {
        if (name == null || name.isBlank()) return "";
        boolean highLatin = name.chars().anyMatch(c -> c > 0x7F && c <= 0xFF);
        boolean allLatin = name.chars().allMatch(c -> c <= 0xFF);
        if (!highLatin || !allLatin) return name;
        try {
            String repaired = new String(name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),
                    java.nio.charset.StandardCharsets.UTF_8);
            return repaired.contains("\uFFFD") ? name : repaired;
        } catch (Exception e) {
            return name;
        }
    }

    static String safeFileName(String value) {
        String name = value == null ? "file" : value.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        return name.isEmpty() ? "file" : name;
    }

    private static String required(Object value, String label, int max) {
        String text = str(value).trim();
        if (text.isEmpty()) throw Web.badRequest("请填写" + label);
        if (text.length() > max) throw Web.badRequest(label + "不能超过 " + max + " 个字符");
        return text;
    }

    private static String optional(Object value, int max) {
        String text = str(value).trim();
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static String time(Object value) {
        String text = str(value).trim();
        if (text.isEmpty()) return "";
        try {
            return parseDateTime(text);
        } catch (Exception e) {
            throw Web.badRequest("时间格式无法识别，可填写 2026-12-05、2026/12/5 19:30、2026年12月5日 19:30 等");
        }
    }

    /** 宽容解析常见日期时间写法，统一保存为 yyyy-MM-dd'T'HH:mm。 */
    private static String parseDateTime(String raw) {
        String normalized = normalizeDigits(raw)
                .replace('：', ':')
                .replace('／', '/')
                .replace('－', '-')
                .replace('—', '-')
                .replace("年", "-")
                .replace("月", "-")
                .replace("日", " ")
                .replace("号", " ")
                .replace("时", ":")
                .replace("点", ":")
                .replace("分", ":")
                .replace('T', ' ')
                .replace('t', ' ')
                .replace('/', '-')
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException();
        String meridiem = "";
        for (String marker : List.of("凌晨", "早上", "上午", "中午", "下午", "傍晚", "晚上")) {
            if (normalized.contains(marker)) {
                meridiem = marker;
                normalized = normalized.replace(marker, " ").replaceAll("\\s+", " ").trim();
                break;
            }
        }
        String englishMeridiem = normalized.matches("(?si).*\\bpm\\b.*") ? "pm"
                : normalized.matches("(?si).*\\bam\\b.*") ? "am" : "";
        normalized = normalized.replaceAll("(?i)\\b(am|pm)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        int space = normalized.indexOf(' ');
        String datePart = (space < 0 ? normalized : normalized.substring(0, space)).replace('.', '-');
        String timePart = space < 0 ? "" : normalized.substring(space + 1).trim();
        String[] dateBits = datePart.split("-");
        int year;
        int month;
        int day;
        if (dateBits.length == 3) {
            if (dateBits[0].length() == 4) {
                year = Integer.parseInt(dateBits[0]);
                month = Integer.parseInt(dateBits[1]);
                day = Integer.parseInt(dateBits[2]);
            } else if (dateBits[2].length() == 4) {
                year = Integer.parseInt(dateBits[2]);
                month = Integer.parseInt(dateBits[0]);
                day = Integer.parseInt(dateBits[1]);
            } else {
                year = Integer.parseInt(dateBits[0]);
                month = Integer.parseInt(dateBits[1]);
                day = Integer.parseInt(dateBits[2]);
            }
        } else if (dateBits.length == 2) {
            year = LocalDate.now().getYear();
            month = Integer.parseInt(dateBits[0]);
            day = Integer.parseInt(dateBits[1]);
        } else {
            throw new IllegalArgumentException();
        }
        if (year >= 0 && year < 100) year += 2000;
        if (year < 1 || year > 9999) throw new IllegalArgumentException();
        int hour = 0;
        int minute = 0;
        if (!timePart.isEmpty()) {
            String[] timeBits = timePart.split(":");
            hour = Integer.parseInt(timeBits[0].trim());
            if (timeBits.length > 1) {
                String minuteText = timeBits[1].trim().replaceAll("^([0-9]{1,2}).*$", "$1");
                minute = minuteText.isEmpty() ? 0 : Integer.parseInt(minuteText);
            }
        }
        if (List.of("下午", "傍晚", "晚上").contains(meridiem) && hour < 12) hour += 12;
        else if ("中午".equals(meridiem) && hour < 11) hour += 12;
        else if ("凌晨".equals(meridiem) && hour == 12) hour = 0;
        else if (List.of("早上", "上午").contains(meridiem) && hour == 12) hour = 0;
        if ("pm".equals(englishMeridiem) && hour < 12) hour += 12;
        else if ("am".equals(englishMeridiem) && hour == 12) hour = 0;
        LocalDate.of(year, month, day);
        LocalTime.of(hour, minute);
        return String.format(Locale.ROOT, "%04d-%02d-%02dT%02d:%02d",
                year, month, day, hour, minute);
    }

    private static String normalizeDigits(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            out.append(c >= '０' && c <= '９' ? (char) ('0' + (c - '０')) : c);
        }
        return out.toString();
    }

    private static String lower(Object value) {
        return value == null ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
    }

    static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    static int number(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return fallback;
        }
    }

    static boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean bool) return bool;
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return "true".equalsIgnoreCase(text) || "1".equals(text);
    }

    static List<String> stringList(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) result.add(String.valueOf(item).trim());
            }
        } else if (value instanceof String text && !text.isBlank()) {
            for (String item : text.split(",")) {
                if (!item.isBlank()) result.add(item.trim());
            }
        }
        return result;
    }
}
