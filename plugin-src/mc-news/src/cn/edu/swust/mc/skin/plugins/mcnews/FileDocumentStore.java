package cn.edu.swust.mc.skin.plugins.mcnews;

import cn.edu.swust.mc.skin.Json;
import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 插件私有文档存储：每个集合一个 JSON 文件，按 id 覆盖写入，写入使用临时文件 + 原子替换。
 * 宿主只提供键值 plugin_data，新闻缓存与推送日志需要分页和按字段查询，因此单独落盘。
 */
final class FileDocumentStore {
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_LOG_ROWS = 1000;

    private final Path dir;

    FileDocumentStore(Path dir) {
        this.dir = dir;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建新闻插件数据目录", e);
        }
    }

    Path dir() {
        return dir;
    }

    /** 集合文件是否已经存在（用于区分首次安装与已有配置，避免重载时重复播种）。 */
    synchronized boolean exists(String collection) {
        return Files.isRegularFile(file(collection));
    }

    synchronized Optional<Map<String, Object>> findById(String collection, String id) {
        for (Map<String, Object> row : load(collection)) {
            if (id.equals(str(row, "id"))) {
                return Optional.of(new LinkedHashMap<>(row));
            }
        }
        return Optional.empty();
    }

    synchronized void save(String collection, String id, Map<String, Object> doc) {
        List<Map<String, Object>> rows = load(collection);
        Map<String, Object> clean = new LinkedHashMap<>(doc);
        clean.put("id", id);
        rows.removeIf(row -> id.equals(str(row, "id")));
        rows.add(clean);
        if (McNewsStore.COL_LOGS.equals(collection) && rows.size() > MAX_LOG_ROWS) {
            rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row, "id")).reversed());
            rows = new ArrayList<>(rows.subList(0, MAX_LOG_ROWS));
        }
        write(collection, rows);
    }

    synchronized List<Map<String, Object>> findAll(String collection, int page, int size) {
        List<Map<String, Object>> rows = new ArrayList<>(load(collection));
        // 日志 id 前缀编码了时间，按 id 倒序即最新在前；其它集合由服务层按 createdAt 再排序。
        rows.sort(Comparator.comparing((Map<String, Object> row) -> str(row, "id")).reversed());
        return slice(rows, page, size);
    }

    /** 不分页读取整集合；日志数量上限 1000，调用方自行按 createdAt 排序与分页。 */
    synchronized List<Map<String, Object>> findAllRows(String collection) {
        return new ArrayList<>(load(collection));
    }

    synchronized List<Map<String, Object>> findByField(String collection, String field, Object value,
                                                       int page, int size) {
        List<Map<String, Object>> matched = new ArrayList<>();
        for (Map<String, Object> row : load(collection)) {
            if (value == null ? row.get(field) == null : value.equals(row.get(field))) {
                matched.add(row);
            }
        }
        matched.sort(Comparator.comparing((Map<String, Object> row) -> str(row, "id")).reversed());
        return slice(matched, page, size);
    }

    synchronized long count(String collection) {
        return load(collection).size();
    }

    synchronized void delete(String collection, String id) {
        List<Map<String, Object>> rows = load(collection);
        if (rows.removeIf(row -> id.equals(str(row, "id")))) {
            write(collection, rows);
        }
    }

    synchronized void deleteAll(String collection) {
        write(collection, new ArrayList<>());
    }

    private List<Map<String, Object>> slice(List<Map<String, Object>> rows, int page, int size) {
        int safeSize = Math.max(1, Math.min(size <= 0 ? 20 : size, MAX_PAGE_SIZE));
        int safePage = Math.max(1, page);
        int from = Math.min((safePage - 1) * safeSize, rows.size());
        int to = Math.min(from + safeSize, rows.size());
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows.subList(from, to)) {
            result.add(new LinkedHashMap<>(row));
        }
        return result;
    }

    private List<Map<String, Object>> load(String collection) {
        Path file = file(collection);
        if (!Files.isRegularFile(file)) {
            return new ArrayList<>();
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.isBlank()) {
                return new ArrayList<>();
            }
            List<Map<String, Object>> rows = Json.MAPPER.readValue(text,
                    new TypeReference<List<Map<String, Object>>>() {
                    });
            return rows == null ? new ArrayList<>() : new ArrayList<>(rows);
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private void write(String collection, List<Map<String, Object>> rows) {
        Path target = file(collection);
        try {
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(tmp, Json.MAPPER.writeValueAsString(rows), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("新闻插件数据写入失败：" + collection, e);
        }
    }

    private Path file(String collection) {
        String name = collection == null ? "data" : collection.replaceAll("[^a-z0-9_-]", "_");
        return dir.resolve(name + ".json");
    }

    private static String str(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? "" : String.valueOf(value);
    }
}
