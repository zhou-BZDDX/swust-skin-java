package cn.edu.swust.mc.skin.plugins.mcserverpanel;

import cn.edu.swust.mc.skin.Authz;
import cn.edu.swust.mc.skin.Json;
import cn.edu.swust.mc.skin.Security;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 实例定时计划：按间隔/每天/每周执行面板动作或控制台指令。
 * 面板动作包括启动、停止、重启、强制停止和执行备份。
 */
final class ScheduleService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private static final int MAX_PER_INSTANCE = 50;
    private static final int HISTORY_LIMIT = 50;

    private final PluginContext context;
    private final InstanceStore store;
    private final ProcessManager processes;
    private final BackupService backups;
    private final Path file;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, Schedule> schedules = new LinkedHashMap<>();
    private final Map<String, List<Map<String, Object>>> history = new LinkedHashMap<>();
    private final java.util.Set<String> inFlight = ConcurrentHashMap.newKeySet();

    ScheduleService(PluginContext context, InstanceStore store, ProcessManager processes, BackupService backups)
            throws IOException {
        this.context = context;
        this.store = store;
        this.processes = processes;
        this.backups = backups;
        this.file = context.dataDir().resolve("schedules.json");
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "mc-panel-schedules");
            thread.setDaemon(true);
            return thread;
        });
        read();
        // 面板重启期间错过的执行不补跑，直接计算下一次。
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        boolean changed = false;
        for (Schedule schedule : schedules.values()) {
            if (!schedule.enabled || "startup".equals(schedule.trigger)) continue;
            ZonedDateTime next = null;
            try {
                if (!schedule.nextRunAt.isBlank()) next = ZonedDateTime.parse(schedule.nextRunAt, STAMP);
            } catch (DateTimeParseException ignored) {
            }
            if (next == null || !next.isAfter(now)) {
                schedule.nextRunAt = computeNext(schedule, now).format(STAMP);
                changed = true;
            }
        }
        if (changed) save();
    }

    void start() {
        scheduler.scheduleWithFixedDelay(this::tick, 15, 30, TimeUnit.SECONDS);
        scheduler.schedule(this::runStartup, 8, TimeUnit.SECONDS);
        context.info("定时计划已启动");
    }

    /** 面板/皮肤站启动后执行一次“启动时”计划。 */
    private void runStartup() {
        try {
            List<Schedule> startup = new ArrayList<>();
            synchronized (this) {
                for (Schedule schedule : schedules.values()) {
                    if (schedule.enabled && "startup".equals(schedule.trigger)) startup.add(schedule);
                }
            }
            for (Schedule schedule : startup) workers.submit(() -> execute(schedule, false));
        } catch (Exception e) {
            context.warn("启动时计划提交失败：" + e.getMessage());
        }
    }

    void shutdown() {
        scheduler.shutdownNow();
        workers.shutdownNow();
    }

    synchronized List<Map<String, Object>> list(String instanceId) {
        List<Schedule> items = schedules.values().stream()
                .filter(schedule -> schedule.instanceId.equals(instanceId))
                .sorted(Comparator.comparing((Schedule schedule) -> {
                    String next = schedule.nextRunAt == null ? "" : schedule.nextRunAt;
                    return next.isEmpty() ? "9999" : next;
                }).thenComparing(schedule -> schedule.name))
                .toList();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Schedule schedule : items) out.add(view(schedule));
        return out;
    }

    synchronized List<Map<String, Object>> history(String instanceId) {
        List<Map<String, Object>> items = history.get(instanceId);
        return items == null ? List.of() : new ArrayList<>(items);
    }

    synchronized Map<String, Object> create(InstanceStore.Instance instance, Map<String, Object> body, String user)
            throws IOException {
        long count = schedules.values().stream().filter(s -> s.instanceId.equals(instance.id())).count();
        if (count >= MAX_PER_INSTANCE) throw Web.badRequest("每个实例最多 " + MAX_PER_INSTANCE + " 个定时计划");
        Schedule schedule = new Schedule();
        schedule.id = "sch_" + Security.randomHex(6);
        schedule.instanceId = instance.id();
        schedule.createdAt = now();
        schedule.updatedAt = schedule.createdAt;
        schedule.createdBy = user == null ? "" : user;
        apply(schedule, body, true);
        schedule.nextRunAt = "startup".equals(schedule.trigger)
                ? "" : computeNext(schedule, ZonedDateTime.now(ZONE)).format(STAMP);
        schedules.put(schedule.id, schedule);
        save();
        context.info("新增定时计划：" + instance.name() + " / " + schedule.name);
        return view(schedule);
    }

    synchronized Map<String, Object> update(InstanceStore.Instance instance, Map<String, Object> body)
            throws IOException {
        String id = text(body.get("id"));
        Schedule schedule = id.isEmpty() ? null : schedules.get(id);
        if (schedule == null || !schedule.instanceId.equals(instance.id())) {
            throw Web.notFound("定时计划不存在");
        }
        apply(schedule, body, false);
        schedule.updatedAt = now();
        schedule.nextRunAt = "startup".equals(schedule.trigger)
                ? "" : computeNext(schedule, ZonedDateTime.now(ZONE)).format(STAMP);
        save();
        context.info("更新定时计划：" + instance.name() + " / " + schedule.name);
        return view(schedule);
    }

    synchronized void delete(InstanceStore.Instance instance, String id) throws IOException {
        Schedule schedule = schedules.get(id);
        if (schedule == null || !schedule.instanceId.equals(instance.id())) {
            throw Web.notFound("定时计划不存在");
        }
        if (inFlight.contains(id)) throw Web.conflict("计划正在执行，请稍后再删除");
        schedules.remove(id);
        save();
        context.info("删除定时计划：" + instance.name() + " / " + schedule.name);
    }

    Map<String, Object> runNow(InstanceStore.Instance instance, String id) {
        Schedule schedule;
        synchronized (this) {
            schedule = schedules.get(id);
            if (schedule == null || !schedule.instanceId.equals(instance.id())) {
                throw Web.notFound("定时计划不存在");
            }
        }
        workers.submit(() -> execute(schedule, true));
        return Map.of("queued", true);
    }

    private void apply(Schedule schedule, Map<String, Object> body, boolean creating) {
        String name = text(body.get("name"));
        if (name.isBlank()) throw Web.badRequest("计划名称不能为空");
        if (name.length() > 60) throw Web.badRequest("计划名称不能超过 60 字");
        schedule.name = name;
        schedule.enabled = creating || body.containsKey("enabled")
                ? (body.containsKey("enabled") ? Authz.bool(body.get("enabled")) : true)
                : schedule.enabled;
        schedule.kind = text(body.get("kind")).equals("action") ? "action" : "console";
        schedule.action = text(body.get("action")).toLowerCase();
        schedule.command = cleanCommand(body.get("command"));
        if ("action".equals(schedule.kind)) {
            if (!Set.of("start", "stop", "restart", "kill", "backup").contains(schedule.action)) {
                throw Web.badRequest("不支持的定时动作：" + schedule.action);
            }
            schedule.command = "";
        } else {
            if (schedule.command.isEmpty()) throw Web.badRequest("控制台指令不能为空");
            if (schedule.command.equalsIgnoreCase("stop") || schedule.command.equalsIgnoreCase("/stop")) {
                throw Web.badRequest("定时计划请使用「停止实例」动作，不要发送 stop 指令");
            }
            schedule.action = "";
        }
        String trigger = text(body.get("trigger"));
        if (!Set.of("interval", "daily", "weekly", "startup").contains(trigger)) {
            throw Web.badRequest("触发方式不合法");
        }
        schedule.trigger = trigger;
        if ("interval".equals(trigger)) {
            int minutes = (int) Math.max(1, Math.min(10080, Authz.num(body.get("intervalMinutes"))));
            schedule.intervalMinutes = minutes;
        } else if ("startup".equals(trigger)) {
            schedule.intervalMinutes = 30;
            schedule.time = "04:00";
            schedule.days = new ArrayList<>();
        } else {
            String time = text(body.get("time"));
            if (!time.matches("^(?:[01]\\d|2[0-3]):[0-5]\\d$")) throw Web.badRequest("执行时间格式应为 HH:mm");
            schedule.time = time;
            if ("weekly".equals(trigger)) {
                List<Integer> days = new ArrayList<>();
                if (body.get("days") instanceof List<?> list) {
                    for (Object item : list) {
                        int day = Authz.num(item);
                        if (day >= 1 && day <= 7 && !days.contains(day)) days.add(day);
                    }
                }
                if (days.isEmpty()) throw Web.badRequest("每周计划至少选择一个星期");
                days.sort(Integer::compareTo);
                schedule.days = days;
            }
        }
    }

    private static String cleanCommand(Object value) {
        String command = text(value).replace("\r", "").replace("\n", " ");
        if (command.length() > 500) throw Web.badRequest("指令不能超过 500 字");
        return command;
    }

    private void tick() {
        try {
            List<Schedule> due = new ArrayList<>();
            synchronized (this) {
                ZonedDateTime now = ZonedDateTime.now(ZONE);
                for (Schedule schedule : schedules.values()) {
                    if (!schedule.enabled || "startup".equals(schedule.trigger)) continue;
                    if (schedule.nextRunAt == null || schedule.nextRunAt.isBlank()) {
                        schedule.nextRunAt = computeNext(schedule, now).format(STAMP);
                        continue;
                    }
                    ZonedDateTime next;
                    try {
                        next = ZonedDateTime.parse(schedule.nextRunAt, STAMP);
                    } catch (DateTimeParseException e) {
                        schedule.nextRunAt = computeNext(schedule, now).format(STAMP);
                        continue;
                    }
                    if (!next.isAfter(now)) {
                        schedule.nextRunAt = computeNext(schedule, now).format(STAMP);
                        due.add(schedule);
                    }
                }
                if (!due.isEmpty()) save();
            }
            for (Schedule schedule : due) workers.submit(() -> execute(schedule, false));
        } catch (Exception e) {
            context.warn("定时计划调度失败：" + e.getMessage());
        }
    }

    private void execute(Schedule schedule, boolean manual) {
        if (!inFlight.add(schedule.id)) {
            record(schedule.id, "skipped", "任务正在执行，本次跳过", manual);
            return;
        }
        ReentrantLock lock = processes.operationLock(schedule.instanceId);
        if (!lock.tryLock()) {
            inFlight.remove(schedule.id);
            record(schedule.id, "skipped", "实例正在执行其他操作，本次跳过", manual);
            return;
        }
        try {
            InstanceStore.Instance instance = store.find(schedule.instanceId);
            if (instance == null) {
                record(schedule.id, "failed", "实例不存在", manual);
                return;
            }
            String status = "success";
            String message;
            if ("console".equals(schedule.kind)) {
                processes.send(instance.id(), schedule.command);
                message = "已发送指令：" + schedule.command;
            } else {
                switch (schedule.action) {
                    case "start" -> {
                        if (processes.isRunning(instance.id())) {
                            status = "skipped";
                            message = "实例已在运行";
                        } else {
                            processes.start(instance);
                            message = "实例已启动";
                        }
                    }
                    case "stop" -> {
                        if (!processes.isRunning(instance.id())) {
                            status = "skipped";
                            message = "实例已停止";
                        } else {
                            Map<String, Object> result = processes.stop(instance.id());
                            if (Boolean.TRUE.equals(result.get("stopping"))) {
                                status = "failed";
                                message = "停止超时，实例可能仍在运行";
                            } else {
                                message = "实例已停止";
                            }
                        }
                    }
                    case "restart" -> {
                        if (!processes.isRunning(instance.id())) {
                            processes.start(instance);
                            message = "实例原为停止状态，已启动";
                        } else {
                            processes.restart(instance);
                            message = "实例已重启";
                        }
                    }
                    case "kill" -> {
                        if (!processes.isRunning(instance.id())) {
                            status = "skipped";
                            message = "实例已停止";
                        } else {
                            processes.kill(instance.id());
                            message = "实例已强制停止";
                        }
                    }
                    case "backup" -> {
                        backups.run(instance);
                        message = "实例备份已完成";
                    }
                    default -> {
                        status = "failed";
                        message = "不支持的定时动作";
                    }
                }
            }
            record(schedule.id, status, message, manual);
        } catch (Web.HttpError e) {
            record(schedule.id, "failed", e.getMessage(), manual);
        } catch (Exception e) {
            record(schedule.id, "failed", "执行失败：" + e.getMessage(), manual);
            context.warn("定时计划执行失败：" + schedule.name + "：" + e.getMessage());
        } finally {
            lock.unlock();
            inFlight.remove(schedule.id);
        }
    }

    private synchronized void record(String id, String status, String message, boolean manual) {
        Schedule schedule = schedules.get(id);
        if (schedule == null) return;
        String at = now();
        schedule.lastRunAt = at;
        schedule.lastStatus = status;
        schedule.lastMessage = message;
        List<Map<String, Object>> items = history.computeIfAbsent(schedule.instanceId, key -> new ArrayList<>());
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("at", at);
        item.put("scheduleId", schedule.id);
        item.put("name", schedule.name);
        item.put("kind", schedule.kind);
        item.put("action", schedule.action);
        item.put("command", schedule.command);
        item.put("status", status);
        item.put("message", message);
        item.put("manual", manual);
        items.add(0, item);
        while (items.size() > HISTORY_LIMIT) items.remove(items.size() - 1);
        save();
        if ("failed".equals(status)) {
            context.warn("定时计划执行失败：" + schedule.name + "：" + message);
        }
    }

    private ZonedDateTime computeNext(Schedule schedule, ZonedDateTime now) {
        if ("startup".equals(schedule.trigger)) return now;
        if ("interval".equals(schedule.trigger)) {
            int minutes = Math.max(1, Math.min(10080, schedule.intervalMinutes));
            return now.plusMinutes(minutes);
        }
        LocalTime time;
        try {
            time = LocalTime.parse(schedule.time, TIME);
        } catch (Exception e) {
            time = LocalTime.of(4, 0);
        }
        if ("daily".equals(schedule.trigger)) {
            ZonedDateTime candidate = now.toLocalDate().atTime(time).atZone(ZONE);
            if (!candidate.isAfter(now)) candidate = candidate.plusDays(1);
            return candidate;
        }
        for (int offset = 0; offset <= 7; offset++) {
            ZonedDateTime candidate = now.toLocalDate().plusDays(offset).atTime(time).atZone(ZONE);
            if (!candidate.isAfter(now)) continue;
            int day = candidate.getDayOfWeek().getValue();
            if (schedule.days.contains(day)) return candidate;
        }
        return now.plusDays(1).toLocalDate().atTime(time).atZone(ZONE);
    }

    private Map<String, Object> view(Schedule schedule) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", schedule.id);
        item.put("instanceId", schedule.instanceId);
        item.put("name", schedule.name);
        item.put("kind", schedule.kind);
        item.put("action", schedule.action);
        item.put("command", schedule.command);
        item.put("trigger", schedule.trigger);
        item.put("intervalMinutes", schedule.intervalMinutes);
        item.put("time", schedule.time);
        item.put("days", schedule.days);
        item.put("enabled", schedule.enabled);
        item.put("nextRunAt", schedule.nextRunAt);
        item.put("lastRunAt", schedule.lastRunAt);
        item.put("lastStatus", schedule.lastStatus);
        item.put("lastMessage", schedule.lastMessage);
        item.put("createdBy", schedule.createdBy);
        item.put("createdAt", schedule.createdAt);
        item.put("updatedAt", schedule.updatedAt);
        return item;
    }

    private void read() throws IOException {
        if (!Files.isRegularFile(file)) return;
        try {
            Object raw = Json.MAPPER.readValue(file.toFile(), Object.class);
            if (!(raw instanceof Map<?, ?> map)) return;
            if (map.get("schedules") instanceof List<?> list) {
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> row)) continue;
                    Schedule schedule = fromMap(row);
                    if (!schedule.id.isEmpty() && !schedule.instanceId.isEmpty()) {
                        schedules.put(schedule.id, schedule);
                    }
                }
            }
            if (map.get("history") instanceof Map<?, ?> historyMap) {
                for (Map.Entry<?, ?> entry : historyMap.entrySet()) {
                    if (!(entry.getValue() instanceof List<?> list)) continue;
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> row) {
                            Map<String, Object> out = new LinkedHashMap<>();
                            row.forEach((key, value) -> out.put(String.valueOf(key), value));
                            items.add(out);
                        }
                    }
                    history.put(String.valueOf(entry.getKey()), items);
                }
            }
        } catch (Exception e) {
            context.warn("读取定时计划失败：" + e.getMessage());
        }
    }

    private void save() {
        Map<String, Object> data = new LinkedHashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Schedule schedule : schedules.values()) list.add(view(schedule));
        data.put("schedules", list);
        data.put("history", history);
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(data),
                    StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            context.warn("保存定时计划失败：" + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static Schedule fromMap(Map<?, ?> row) {
        Schedule schedule = new Schedule();
        schedule.id = text(row.get("id"));
        schedule.instanceId = text(row.get("instanceId"));
        schedule.name = text(row.get("name"));
        schedule.kind = text(row.get("kind")).equals("action") ? "action" : "console";
        schedule.action = text(row.get("action"));
        schedule.command = text(row.get("command"));
        schedule.trigger = text(row.get("trigger"));
        schedule.intervalMinutes = Authz.num(row.get("intervalMinutes"));
        schedule.time = text(row.get("time"));
        if (row.get("days") instanceof List<?> list) {
            for (Object item : list) {
                int day = Authz.num(item);
                if (day >= 1 && day <= 7) schedule.days.add(day);
            }
        }
        schedule.enabled = row.containsKey("enabled") ? Authz.bool(row.get("enabled")) : true;
        schedule.nextRunAt = text(row.get("nextRunAt"));
        schedule.lastRunAt = text(row.get("lastRunAt"));
        schedule.lastStatus = text(row.get("lastStatus"));
        schedule.lastMessage = text(row.get("lastMessage"));
        schedule.createdBy = text(row.get("createdBy"));
        schedule.createdAt = text(row.get("createdAt"));
        schedule.updatedAt = text(row.get("updatedAt"));
        return schedule;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String now() {
        return ZonedDateTime.now(ZONE).format(STAMP);
    }

    private static final class Schedule {
        String id = "";
        String instanceId = "";
        String name = "";
        String kind = "console";
        String action = "";
        String command = "";
        String trigger = "interval";
        int intervalMinutes = 30;
        String time = "04:00";
        List<Integer> days = new ArrayList<>();
        boolean enabled = true;
        String nextRunAt = "";
        String lastRunAt = "";
        String lastStatus = "";
        String lastMessage = "";
        String createdBy = "";
        String createdAt = "";
        String updatedAt = "";
    }
}
