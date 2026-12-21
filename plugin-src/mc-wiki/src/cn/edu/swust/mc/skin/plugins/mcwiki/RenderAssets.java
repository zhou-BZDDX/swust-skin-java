package cn.edu.swust.mc.skin.plugins.mcwiki;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 共享渲染资产：从 Owen1212055/mc-assets 拉取 256px 背包渲染图，所有版本共用。
 * 渲染图写入插件目录 assets/renders 下，由宿主 /plugin-assets/<id>/... 静态托管。
 */
final class RenderAssets {
    static final String JOB_VERSION = "__renders__";

    /** 是否为图标渲染任务（全部版本 "__renders__" 或单版本 "__renders__:<version>"）。 */
    static boolean isRenderJob(String jobVersion) {
        return jobVersion != null && (jobVersion.equals(JOB_VERSION)
                || jobVersion.startsWith(JOB_VERSION + ":"));
    }

    /** 单版本重建任务的目标版本；全部版本重建任务返回 null。 */
    static String renderTarget(String jobVersion) {
        if (jobVersion == null || !jobVersion.startsWith(JOB_VERSION + ":")) return null;
        String target = jobVersion.substring(JOB_VERSION.length() + 1).trim();
        return target.isEmpty() ? null : target;
    }
    private static final String SOURCE_URL = "https://codeload.github.com/Owen1212055/mc-assets/zip/refs/heads/main";
    private static final Pattern GAME_VERSION = Pattern.compile("Last updated:\\s*Minecraft\\s*<!--MC TOKEN-->(.*?)<!--MC TOKEN-->");

    /** 旧版本物品 id → 现代渲染名，未覆盖的旧 id 自然回退到缺图。 */
    static final Map<String, String> LEGACY_ALIASES = Map.ofEntries(
            Map.entry("planks", "OAK_PLANKS"), Map.entry("log", "OAK_LOG"), Map.entry("log2", "ACACIA_LOG"),
            Map.entry("leaves", "OAK_LEAVES"), Map.entry("leaves2", "ACACIA_LEAVES"), Map.entry("sapling", "OAK_SAPLING"),
            Map.entry("grass", "GRASS_BLOCK"), Map.entry("tallgrass", "SHORT_GRASS"), Map.entry("double_plant", "SUNFLOWER"),
            Map.entry("red_flower", "POPPY"), Map.entry("yellow_flower", "DANDELION"),
            Map.entry("wool", "WHITE_WOOL"), Map.entry("carpet", "WHITE_CARPET"), Map.entry("banner", "WHITE_BANNER"), Map.entry("bed", "RED_BED"),
            Map.entry("concrete", "WHITE_CONCRETE"), Map.entry("concrete_powder", "WHITE_CONCRETE_POWDER"),
            Map.entry("stained_glass", "WHITE_STAINED_GLASS"), Map.entry("stained_glass_pane", "WHITE_STAINED_GLASS_PANE"),
            Map.entry("stained_hardened_clay", "WHITE_TERRACOTTA"), Map.entry("hardened_clay", "TERRACOTTA"),
            Map.entry("silver_shulker_box", "LIGHT_GRAY_SHULKER_BOX"), Map.entry("silver_glazed_terracotta", "LIGHT_GRAY_GLAZED_TERRACOTTA"),
            Map.entry("stonebrick", "STONE_BRICKS"), Map.entry("stone_slab", "STONE_SLAB"), Map.entry("wooden_slab", "OAK_SLAB"),
            Map.entry("double_stone_slab", "SMOOTH_STONE_SLAB"), Map.entry("double_wooden_slab", "OAK_SLAB"),
            Map.entry("fence", "OAK_FENCE"), Map.entry("fence_gate", "OAK_FENCE_GATE"), Map.entry("trapdoor", "OAK_TRAPDOOR"),
            Map.entry("wooden_door", "OAK_DOOR"), Map.entry("sign", "OAK_SIGN"), Map.entry("boat", "OAK_BOAT"),
            Map.entry("wooden_pressure_plate", "OAK_PRESSURE_PLATE"), Map.entry("wooden_button", "OAK_BUTTON"),
            Map.entry("workbench", "CRAFTING_TABLE"), Map.entry("enchantment_table", "ENCHANTING_TABLE"),
            Map.entry("snow_layer", "SNOW"), Map.entry("snow", "SNOW_BLOCK"), Map.entry("web", "COBWEB"), Map.entry("waterlily", "LILY_PAD"),
            Map.entry("noteblock", "NOTE_BLOCK"), Map.entry("quartz_ore", "NETHER_QUARTZ_ORE"), Map.entry("nether_brick", "NETHER_BRICKS"),
            Map.entry("netherbrick", "NETHER_BRICK"), Map.entry("end_bricks", "END_STONE_BRICKS"), Map.entry("slime", "SLIME_BLOCK"),
            Map.entry("magma", "MAGMA_BLOCK"), Map.entry("monster_egg", "INFESTED_STONE"), Map.entry("skull", "SKELETON_SKULL"),
            Map.entry("golden_rail", "POWERED_RAIL"), Map.entry("reeds", "SUGAR_CANE"), Map.entry("dye", "INK_SAC"),
            Map.entry("fish", "COD"), Map.entry("cooked_fish", "COOKED_COD"), Map.entry("clownfish", "TROPICAL_FISH"),
            Map.entry("speckled_melon", "GLISTERING_MELON_SLICE"), Map.entry("fireworks", "FIREWORK_ROCKET"), Map.entry("firework_charge", "FIREWORK_STAR"),
            Map.entry("record_13", "MUSIC_DISC_13"), Map.entry("record_cat", "MUSIC_DISC_CAT"), Map.entry("record_blocks", "MUSIC_DISC_BLOCKS"),
            Map.entry("record_chirp", "MUSIC_DISC_CHIRP"), Map.entry("record_far", "MUSIC_DISC_FAR"), Map.entry("record_mall", "MUSIC_DISC_MALL"),
            Map.entry("record_mellohi", "MUSIC_DISC_MELLOHI"), Map.entry("record_stal", "MUSIC_DISC_STAL"), Map.entry("record_strad", "MUSIC_DISC_STRAD"),
            Map.entry("record_ward", "MUSIC_DISC_WARD"), Map.entry("record_11", "MUSIC_DISC_11"), Map.entry("record_wait", "MUSIC_DISC_WAIT"),
            Map.entry("redstone_wire", "REDSTONE"), Map.entry("tripwire", "STRING"),
            Map.entry("chain", "IRON_CHAIN"));

    private final WikiStore store;
    private final MojangClient mojang;
    private volatile List<AssetSet> sets;

    private record Index(Set<String> items, Set<String> flat, Set<String> iso) {
    }

    private record AssetSet(String key, String dir, String gameVersion, String commit, long updatedAt,
                            int items, int flat, int iso, Index index,
                            Map<String, String> itemFiles, Map<String, String> flatFiles) {
    }

    RenderAssets(WikiStore store, MojangClient mojang) {
        this.store = store;
        this.mojang = mojang;
    }

    boolean available() {
        return store.rendersDir() != null;
    }

    Map<String, Object> meta() {
        List<AssetSet> all = sets();
        int topRank = all.stream().mapToInt(RenderAssets::sourceRank).max().orElse(0);
        AssetSet latest = all.stream().filter(set -> sourceRank(set) == topRank)
                .max(java.util.Comparator.comparingLong(AssetSet::updatedAt))
                .orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("updated", latest != null && latest.updatedAt() > 0);
        result.put("commit", latest == null ? "" : latest.commit());
        result.put("gameVersion", latest == null ? "" : latest.gameVersion());
        result.put("items", latest == null ? 0 : latest.items());
        result.put("entitiesFlat", latest == null ? 0 : latest.flat());
        result.put("entitiesIsometric", latest == null ? 0 : latest.iso());
        result.put("updatedAt", latest == null ? 0 : latest.updatedAt());
        result.put("setCount", all.size());
        result.put("sets", all.stream()
                .sorted(java.util.Comparator.comparingLong(AssetSet::updatedAt).reversed())
                .map(this::summary).toList());
        return result;
    }

    private Map<String, Object> summary(AssetSet set) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", set.key());
        row.put("gameVersion", set.gameVersion());
        row.put("commit", set.commit());
        row.put("updatedAt", set.updatedAt());
        row.put("items", set.items());
        row.put("flat", set.flat());
        row.put("iso", set.iso());
        return row;
    }

    /** 某个物品在各渲染资产版本中的图标，供详情弹窗切换与下载；图标相同且版本号连续的资产集合并为区间。 */
    List<Map<String, Object>> variants(String wikiVersion, String namespacedId, String kind,
                                       java.util.Collection<String> publishedVersions) {
        AssetSet active = select(wikiVersion);
        java.util.Set<String> published = new java.util.HashSet<>();
        if (publishedVersions != null) {
            for (String version : publishedVersions) published.add(normalizeKey(version));
        }
        List<AssetSet> sorted = new java.util.ArrayList<>();
        for (AssetSet set : sets()) {
            // 未发布的版本不展示在渲染资产版本列表中。
            if (publishedVersions != null
                    && !published.contains(normalizeKey(versionLabel(set)))
                    && !published.contains(normalizeKey(set.key()))) continue;
            sorted.add(set);
        }
        sorted.sort((left, right) -> compareVersions(versionLabel(left), versionLabel(right)));
        List<List<AssetSet>> groups = new java.util.ArrayList<>();
        List<String> icons = new java.util.ArrayList<>();
        for (AssetSet set : sorted) {
            String relative = iconRelative(set, namespacedId, kind);
            if (!groups.isEmpty() && relative != null && relative.equals(icons.get(icons.size() - 1))) {
                groups.get(groups.size() - 1).add(set);
            } else {
                groups.add(new java.util.ArrayList<>(List.of(set)));
                icons.add(relative);
            }
        }
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (int index = groups.size() - 1; index >= 0; index--) {
            List<AssetSet> group = groups.get(index);
            AssetSet first = group.getFirst();
            AssetSet last = group.getLast();
            String relative = icons.get(index);
            // 没有该物品图标的版本不再展示。
            if (relative == null) continue;
            String icon = assetUrl(relative, first);
            String key;
            String label;
            if (group.size() == 1) {
                key = first.key();
                label = versionLabel(first);
            } else {
                key = first.key() + "~" + last.key();
                label = versionLabel(first) + "~" + versionLabel(last);
            }
            Map<String, Object> row = new LinkedHashMap<>(summary(first));
            row.put("key", key);
            row.put("gameVersion", label);
            row.put("keys", group.stream().map(AssetSet::key).toList());
            row.put("icon", icon);
            row.put("active", group.contains(active) && icon != null);
            rows.add(row);
        }
        return rows;
    }

    private static String versionLabel(AssetSet set) {
        return set.gameVersion() == null || set.gameVersion().isBlank() ? set.key() : set.gameVersion();
    }

    /** 版本号排序：按点分数字段比较，同一数字前缀下预发布版排在正式版之前。 */
    private static int compareVersions(String left, String right) {
        String leftBase = baseVersion(left);
        String rightBase = baseVersion(right);
        List<Long> a = numericParts(leftBase);
        List<Long> b = numericParts(rightBase);
        int length = Math.min(a.size(), b.size());
        for (int i = 0; i < length; i++) {
            int compare = Long.compare(a.get(i), b.get(i));
            if (compare != 0) return compare;
        }
        if (a.size() != b.size()) return Integer.compare(a.size(), b.size());
        boolean leftPre = isPrerelease(left);
        boolean rightPre = isPrerelease(right);
        if (leftPre != rightPre) return leftPre ? -1 : 1;
        List<Long> preA = numericParts(left.substring(leftBase.length()));
        List<Long> preB = numericParts(right.substring(rightBase.length()));
        length = Math.min(preA.size(), preB.size());
        for (int i = 0; i < length; i++) {
            int compare = Long.compare(preA.get(i), preB.get(i));
            if (compare != 0) return compare;
        }
        if (preA.size() != preB.size()) return Integer.compare(preA.size(), preB.size());
        return left.compareTo(right);
    }

    private static String baseVersion(String value) {
        int end = 0;
        while (end < value.length()) {
            char ch = value.charAt(end);
            if (!Character.isDigit(ch) && ch != '.' && ch != '_') break;
            end++;
        }
        return value.substring(0, end);
    }

    private static List<Long> numericParts(String value) {
        List<Long> parts = new java.util.ArrayList<>();
        for (String part : value.split("[^0-9]+")) {
            if (part.isEmpty()) continue;
            try {
                parts.add(Long.parseLong(part));
            } catch (NumberFormatException ignored) {
                break;
            }
        }
        return parts;
    }

    private static boolean isPrerelease(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("snapshot") || lower.contains("pre") || lower.contains("-rc");
    }

    String renderName(String namespacedId) {
        String path = namespacedId == null ? "" : namespacedId.substring(namespacedId.indexOf(':') + 1);
        String name = path.toUpperCase(Locale.ROOT);
        // mc-assets 中存在同名图标时直接使用；旧版 id 才回退到别名（如 redstone_wire → REDSTONE、ore_gold → GOLD_ORE）。
        if (McAssetsIndex.hasItem(name)) return name;
        String alias = LocalIconRenderer.legacyAlias(path);
        return alias != null ? alias.toUpperCase(Locale.ROOT) : name;
    }

    /** 返回插件目录内的相对路径（assets/renders/...），前端拼 /plugin-assets/<id>/ 使用；缺图返回 null。 */
    String iconPath(String wikiVersion, String namespacedId, String kind) {
        AssetSet set = select(wikiVersion);
        return set == null ? null : iconInSet(set, namespacedId, kind);
    }

    String iconPath(String namespacedId, String kind) {
        List<AssetSet> all = sets();
        AssetSet latest = all.stream().max(java.util.Comparator.comparingLong(AssetSet::updatedAt)).orElse(null);
        return latest == null ? null : iconInSet(latest, namespacedId, kind);
    }

    private String iconInSet(AssetSet set, String namespacedId, String kind) {
        String relative = iconRelative(set, namespacedId, kind);
        return relative == null ? null : assetUrl(relative, set);
    }

    /** 返回该资产集中此物品对应的相对文件路径（共享哈希路径或旧版目录）；缺图返回 null。 */
    private String iconRelative(AssetSet set, String namespacedId, String kind) {
        if (!available() || namespacedId == null) return null;
        String name = renderName(namespacedId);
        Index current = set.index();
        String base = set.dir() + "/";
        if ("entity".equals(kind)) {
            if (current.iso().contains(name)) return base + "entity/isometric/" + name + ".png";
            if (current.flat().contains(name)) return itemUrl(set.flatFiles(), name, base + "entity/flat/");
            return null;
        }
        if (current.items().contains(name)) return itemUrl(set.itemFiles(), name, base + "item/");
        String legacy = legacyCandidate(name, current.items());
        if (legacy != null) return itemUrl(set.itemFiles(), legacy, base + "item/");
        if (name.startsWith("WALL_") && current.items().contains(name.substring(5))) {
            return itemUrl(set.itemFiles(), name.substring(5), base + "item/");
        }
        if (name.startsWith("POTTED_") && current.items().contains(name.substring(7))) {
            return itemUrl(set.itemFiles(), name.substring(7), base + "item/");
        }
        return null;
    }

    /** 本地渲染的图标按内容哈希存放在共享目录中，不同版本一致的图标共用同一文件。 */
    private String itemUrl(Map<String, String> files, String name, String fallbackDir) {
        String shared = files.get(name);
        return shared != null ? shared : fallbackDir + name + ".png";
    }

    private static int sourceRank(AssetSet set) {
        if ("local".equals(set.commit())) return 2;
        if ("mojang".equals(set.commit())) return 0;
        return 1;
    }

    private static String assetUrl(String relative, AssetSet set) {
        return "render?path=" + java.net.URLEncoder.encode(relative, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20") + "&v=" + set.updatedAt();
    }

    /** 优先使用与 wiki 版本对应的资产集；没有精确版本时使用同主版本，再回退到最新。 */
    private AssetSet select(String wikiVersion) {
        List<AssetSet> all = sets();
        if (all.isEmpty()) return null;
        int topRank = all.stream().mapToInt(RenderAssets::sourceRank).max().orElse(0);
        List<AssetSet> preferred = all.stream().filter(set -> sourceRank(set) == topRank).toList();
        if (!preferred.isEmpty()) all = preferred;
        String target = normalizeKey(wikiVersion);
        if (!target.isBlank()) {
            for (AssetSet set : all) {
                if (target.equals(normalizeKey(set.key())) || target.equals(normalizeKey(set.gameVersion()))) {
                    return set;
                }
            }
            String base = baseKey(target);
            AssetSet matched = null;
            for (AssetSet set : all) {
                String setBase = baseKey(normalizeKey(set.key()));
                String gameBase = baseKey(normalizeKey(set.gameVersion()));
                if (base.equals(setBase) || base.equals(gameBase)) {
                    if (matched == null || set.updatedAt() > matched.updatedAt()) matched = set;
                }
            }
            if (matched != null) return matched;
        }
        return all.stream().max(java.util.Comparator.comparingLong(AssetSet::updatedAt)).orElse(all.getFirst());
    }

    private static String normalizeKey(String value) {
        if (value == null) return "";
        return value.toLowerCase(Locale.ROOT)
                .replace("minecraft", "")
                .replaceAll("[^a-z0-9.]+", "-")
                .replaceAll("-+", "-")
                .replaceAll("(^-|-$)", "");
    }

    private static String baseKey(String value) {
        return value == null ? "" : value.replaceAll("-(?:snapshot|pre|rc)-?\\d+$", "");
    }

    private String legacyCandidate(String name, Set<String> names) {
        String[] parts = name.toLowerCase(Locale.ROOT).split("_");
        if (parts.length < 2 || parts.length > 3) return null;
        java.util.List<String[]> permutations = new java.util.ArrayList<>();
        permute(parts, 0, permutations);
        for (String[] parts2 : permutations) {
            String candidate = String.join("_", parts2).toUpperCase(Locale.ROOT);
            if (!candidate.equals(name) && names.contains(candidate)) return candidate;
        }
        return null;
    }

    private static void permute(String[] values, int index, List<String[]> out) {
        if (index == values.length) {
            out.add(values.clone());
            return;
        }
        for (int i = index; i < values.length; i++) {
            String temp = values[index];
            values[index] = values[i];
            values[i] = temp;
            permute(values, index + 1, out);
            temp = values[index];
            values[index] = values[i];
            values[i] = temp;
        }
    }

    private List<AssetSet> sets() {
        List<AssetSet> current = sets;
        if (current != null) return current;
        synchronized (this) {
            current = sets;
            if (current != null) return current;
            List<AssetSet> loaded = new java.util.ArrayList<>();
            Map<String, Object> raw = store.rendersMeta();
            Object rawSets = raw.get("sets");
            if (rawSets instanceof List<?> list) {
                for (Object value : list) {
                    if (!(value instanceof Map<?, ?> map)) continue;
                    String key = map.get("key") == null ? "assets" : String.valueOf(map.get("key"));
                    String dir = map.get("dir") == null ? "renders/" + key : String.valueOf(map.get("dir"));
                    loaded.add(new AssetSet(key, dir,
                            map.get("gameVersion") == null ? "" : String.valueOf(map.get("gameVersion")),
                            map.get("commit") == null ? "" : String.valueOf(map.get("commit")),
                            number(map.get("updatedAt")),
                            (int) number(map.get("items")), (int) number(map.get("flat")),
                            (int) number(map.get("iso")),
                            new Index(Set.copyOf(strings(map.get("itemNames"))),
                                    Set.copyOf(strings(map.get("flatNames"))),
                                    Set.copyOf(strings(map.get("isoNames")))),
                            stringMap(map.get("itemFiles")), stringMap(map.get("flatFiles"))));
                }
            } else if (raw.get("updatedAt") != null) {
                loaded.add(new AssetSet("legacy", "renders",
                        String.valueOf(raw.getOrDefault("gameVersion", "")),
                        String.valueOf(raw.getOrDefault("commit", "")),
                        number(raw.get("updatedAt")),
                        (int) number(raw.get("items")), (int) number(raw.get("flat")),
                        (int) number(raw.get("iso")),
                        new Index(Set.copyOf(strings(raw.get("itemNames"))),
                                Set.copyOf(strings(raw.get("flatNames"))),
                                Set.copyOf(strings(raw.get("isoNames")))),
                        stringMap(raw.get("itemFiles")), stringMap(raw.get("flatFiles"))));
            }
            boolean hasExternal = loaded.stream().anyMatch(set -> !"mojang".equals(set.commit()));
            if (!hasExternal) {
                List<String> itemNames = store.assetNames("renders/item");
                List<String> flatNames = store.assetNames("renders/entity/flat");
                List<String> isoNames = store.assetNames("renders/entity/isometric");
                if (!itemNames.isEmpty() || !flatNames.isEmpty() || !isoNames.isEmpty()) {
                    long updatedAt = store.assetModified("renders");
                    loaded.add(new AssetSet("legacy", "renders", "mc-assets 旧版", "main", updatedAt,
                            itemNames.size(), flatNames.size(), isoNames.size(),
                            new Index(Set.copyOf(itemNames), Set.copyOf(flatNames), Set.copyOf(isoNames)),
                            Map.of(), Map.of()));
                }
            }
            sets = List.copyOf(loaded);
            return sets;
        }
    }

    /** 从 Mojang 官方客户端 JAR 构建该版本的图标资产集：物品/方块使用官方纹理，生物使用刷怪蛋纹理。 */
    void buildOfficial(String wikiVersion, Path clientJar, JobService.Control control) {
        if (!available()) throw new IllegalStateException("无法定位数据目录，不能写入渲染资产");
        if (clientJar == null || !java.nio.file.Files.isRegularFile(clientJar)) {
            throw new IllegalStateException("客户端 JAR 不存在，无法构建官方图标");
        }
        control.progress("RENDER_SCAN", 0, 3, "正在解析官方客户端模型");
        List<Map<String, Object>> items = store.items(wikiVersion);
        String key = normalizeKey(wikiVersion);
        if (key.isBlank()) key = "official-" + System.currentTimeMillis();
        String dir = "renders/" + key + "-local";
        String newDir = dir;
        Set<String> itemNames = new LinkedHashSet<>();
        Set<String> flatNames = new LinkedHashSet<>();
        Map<String, String> itemFiles = new LinkedHashMap<>();
        Map<String, String> flatFiles = new LinkedHashMap<>();
        LocalIconRenderer renderer = new LocalIconRenderer();
        int written = 0;
        int missing = 0;
        int failed = 0;
        int failureSamples = 0;
        int entityIcons = 0;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(clientJar.toFile())) {
            for (Map<String, Object> item : items) {
                String id = String.valueOf(item.get("namespacedId"));
                String kind = String.valueOf(item.getOrDefault("kind", "item"));
                byte[] icon;
                try {
                    icon = renderer.render(zip, id, kind);
                } catch (Throwable error) {
                    failed++;
                    if (failureSamples < 5) {
                        failureSamples++;
                        control.log("WARN", "渲染失败 " + id + "：" + error);
                    }
                    continue;
                }
                boolean entity = "entity".equals(kind);
                if (icon == null) {
                    missing++;
                    continue;
                }
                String name = renderName(id);
                String relative = storeSharedIcon(entity ? "renders/shared/entity/" : "renders/shared/item/", icon);
                if (entity) {
                    flatNames.add(name);
                    flatFiles.put(name, relative);
                    entityIcons++;
                } else {
                    itemNames.add(name);
                    itemFiles.put(name, relative);
                }
                written++;
                if (written % 100 == 0) {
                    control.checkpoint();
                    control.progress("RENDER_WRITE", 1, 3, "已渲染本地图标 " + written + " 个");
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("官方客户端 JAR 读取失败", ex);
        }

        if (written == 0 && failed > 0) {
            throw new IllegalStateException("本地图标渲染全部失败（" + failed + " 项），请重新打包并重启服务端后再试");
        }
        control.checkpoint();
        control.progress("RENDER_META", 2, 3, "正在保存本地渲染图标");
        AssetSet next = new AssetSet(key, dir, wikiVersion, "local", System.currentTimeMillis(),
                itemNames.size(), flatNames.size(), 0,
                new Index(Set.copyOf(itemNames), Set.copyOf(flatNames), Set.of()),
                Map.copyOf(itemFiles), Map.copyOf(flatFiles));
        List<AssetSet> merged = new java.util.ArrayList<>();
        for (AssetSet old : sets()) {
            if (!sameGame(old, key)) merged.add(old);
        }
        merged.add(next);
        List<Map<String, Object>> metaSets = new java.util.ArrayList<>();
        for (AssetSet set : merged) metaSets.add(fullMeta(set));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sets", metaSets);
        store.writeRendersMeta(meta);
        for (AssetSet old : sets()) {
            if (sameGame(old, key) && !"renders".equals(old.dir())) {
                store.deleteAssetDirectory(old.dir());
            }
        }
        sets = List.copyOf(merged);
        pruneSharedIcons();
        control.progress("RENDER_DONE", 3, 3, "本地图标渲染完成");
        control.log("INFO", "本地图标渲染完成：" + wikiVersion + "，图标 " + written + " 个（生物 " + entityIcons
                + "），缺图 " + missing + " 个" + (failed > 0 ? "，失败 " + failed + " 个" : ""));
    }

    /** 按内容哈希写入共享图标目录，多个版本中完全一致的图标只保存一份。 */
    private String storeSharedIcon(String dir, byte[] bytes) throws java.io.IOException {
        String hash = sha256(bytes);
        String relative = dir + hash + ".png";
        if (store.assetFile(relative) == null) store.writeAsset(relative, bytes);
        return relative;
    }

    /** 删除没有任何资产集再引用的共享图标文件。 */
    private void pruneSharedIcons() {
        Set<String> referenced = new java.util.HashSet<>();
        for (AssetSet set : sets()) {
            referenced.addAll(set.itemFiles().values());
            referenced.addAll(set.flatFiles().values());
        }
        for (String dir : new String[]{"renders/shared/item", "renders/shared/entity"}) {
            for (String name : store.assetNames(dir)) {
                String relative = dir + "/" + name + ".png";
                if (!referenced.contains(relative)) store.deleteAsset(relative);
            }
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte value : digest) out.append(String.format("%02x", value));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private byte[] zipTexture(java.util.zip.ZipFile zip, String path) {
        java.util.zip.ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.isDirectory()) return null;
        try (java.io.InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        } catch (java.io.IOException ex) {
            return null;
        }
    }

    private String blockstateModel(java.util.zip.ZipFile zip, String path) {
        com.fasterxml.jackson.databind.JsonNode root = readJson(zip, "assets/minecraft/blockstates/" + path + ".json");
        if (root == null) return null;
        com.fasterxml.jackson.databind.JsonNode variants = root.path("variants");
        if (variants.isObject()) {
            var fields = variants.fields();
            if (fields.hasNext()) return firstModel(fields.next().getValue());
        }
        com.fasterxml.jackson.databind.JsonNode multipart = root.path("multipart");
        if (multipart.isArray() && !multipart.isEmpty()) {
            com.fasterxml.jackson.databind.JsonNode apply = multipart.get(0).path("apply");
            return firstModel(apply);
        }
        return null;
    }

    private String firstModel(com.fasterxml.jackson.databind.JsonNode node) {
        if (node.isArray() && !node.isEmpty()) return firstModel(node.get(0));
        if (node.isObject() && node.path("model").isTextual()) return node.path("model").asText();
        return null;
    }

    private String modelTexture(java.util.zip.ZipFile zip, String modelPath,
            Map<String, com.fasterxml.jackson.databind.JsonNode> cache) {
        String current = normalizeModelPath(modelPath);
        Map<String, String> textures = new LinkedHashMap<>();
        Set<String> visited = new LinkedHashSet<>();
        while (current != null && !current.isBlank() && visited.add(current)) {
            com.fasterxml.jackson.databind.JsonNode model = cache.computeIfAbsent(current,
                    path -> readJson(zip, path));
            if (model == null) break;
            com.fasterxml.jackson.databind.JsonNode tex = model.path("textures");
            if (tex.isObject()) {
                tex.fields().forEachRemaining(entry -> textures.putIfAbsent(entry.getKey(), entry.getValue().asText()));
            }
            current = modelParent(model.path("parent").asText(null));
        }
        for (String keyName : List.of("layer0", "texture", "all", "side", "front", "top", "particle", "bottom", "end")) {
            String ref = resolveTexture(textures, textures.get(keyName), new LinkedHashSet<>());
            if (ref != null) return ref;
        }
        for (String value : textures.values()) {
            String ref = resolveTexture(textures, value, new LinkedHashSet<>());
            if (ref != null) return ref;
        }
        return null;
    }

    private String resolveTexture(Map<String, String> textures, String value, Set<String> seen) {
        if (value == null || value.isBlank() || !seen.add(value)) return null;
        if (value.startsWith("#")) {
            return resolveTexture(textures, textures.get(value.substring(1)), seen);
        }
        if (value.startsWith("minecraft:")) value = value.substring("minecraft:".length());
        return value;
    }

    private String modelParent(String parent) {
        return normalizeModelPath(parent);
    }

    private String normalizeModelPath(String path) {
        if (path == null || path.isBlank() || "builtin/generated".equals(path)
                || "builtin/entity".equals(path) || path.startsWith("builtin/")) return null;
        if (path.startsWith("minecraft:")) path = path.substring("minecraft:".length());
        if (path.startsWith("assets/")) return path.endsWith(".json") ? path : path + ".json";
        return "assets/minecraft/models/" + path + (path.endsWith(".json") ? "" : ".json");
    }

    private com.fasterxml.jackson.databind.JsonNode readJson(java.util.zip.ZipFile zip, String path) {
        byte[] bytes = zipTexture(zip, path);
        if (bytes == null) return null;
        try {
            return WikiStore.MAPPER.readTree(bytes);
        } catch (java.io.IOException ex) {
            return null;
        }
    }

    /** 下载最新 mc-assets，按 Minecraft 游戏版本保存为独立资产集，旧版本集保留。 */
    void update(JobService.Control control) {
        if (!available()) throw new IllegalStateException("无法定位插件目录，不能写入渲染资产");
        control.progress("DOWNLOAD", 0, 4, "正在下载 mc-assets 渲染资产包");
        byte[] zip = mojang.download(SOURCE_URL, control);
        control.log("INFO", "渲染资产包 " + (zip.length / 1024 / 1024) + " MB");
        control.checkpoint();

        String commit = "";
        String gameVersion = "";
        try (ZipInputStream scan = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = scan.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash < 0) continue;
                if (commit.isEmpty()) commit = name.substring(0, slash)
                        .replace("Owen1212055-mc-assets-", "").replace("mc-assets-", "");
                String path = name.substring(slash + 1);
                if ("README.md".equals(path)) {
                    Matcher matcher = GAME_VERSION.matcher(new String(scan.readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8));
                    if (matcher.find()) gameVersion = matcher.group(1).trim();
                    break;
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("mc-assets 资产包解包失败", ex);
        }
        String key = normalizeKey(gameVersion);
        if (key.isBlank()) key = "assets-" + System.currentTimeMillis();
        String dir = "renders/" + key;
        for (AssetSet old : sets()) {
            if (old.key().equals(key)) {
                store.deleteAssetDirectory(old.dir());
                break;
            }
        }
        control.progress("WRITE", 1, 4, "正在写入渲染图");
        int items = 0;
        int flat = 0;
        int iso = 0;
        int written = 0;
        Set<String> itemNames = new LinkedHashSet<>();
        Set<String> flatNames = new LinkedHashSet<>();
        Set<String> isoNames = new LinkedHashSet<>();
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash < 0) continue;
                String path = name.substring(slash + 1);
                String relative = null;
                if (path.startsWith("item-assets/") && path.endsWith(".png")) {
                    relative = dir + "/item/" + path.substring("item-assets/".length());
                } else if (path.startsWith("entity-assets/flat/") && path.endsWith(".png")) {
                    relative = dir + "/entity/flat/" + path.substring("entity-assets/flat/".length());
                } else if (path.startsWith("entity-assets/isometric/") && path.endsWith(".png")) {
                    relative = dir + "/entity/isometric/" + path.substring("entity-assets/isometric/".length());
                }
                if (relative == null) continue;
                byte[] bytes = in.readAllBytes();
                store.writeAsset(relative, bytes);
                String base = path.substring(path.lastIndexOf('/') + 1, path.length() - 4);
                if (relative.startsWith(dir + "/item/")) {
                    itemNames.add(base);
                    items++;
                } else if (relative.contains("/flat/")) {
                    flatNames.add(base);
                    flat++;
                } else {
                    isoNames.add(base);
                    iso++;
                }
                if (++written % 200 == 0) {
                    control.checkpoint();
                    control.progress("WRITE", 1, 4, "已写入 " + written + " 个渲染图");
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("mc-assets 资产包解包失败", ex);
        }

        control.checkpoint();
        control.progress("META", 2, 4, "正在保存渲染资产版本");
        AssetSet next = new AssetSet(key, dir, gameVersion, commit, System.currentTimeMillis(),
                items, flat, iso,
                new Index(Set.copyOf(itemNames), Set.copyOf(flatNames), Set.copyOf(isoNames)),
                Map.of(), Map.of());
        List<Map<String, Object>> metaSets = new java.util.ArrayList<>();
        for (AssetSet old : sets()) {
            if (!sameGame(old, key)) metaSets.add(fullMeta(old));
        }
        metaSets.add(fullMeta(next));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sets", metaSets);
        store.writeRendersMeta(meta);
        List<AssetSet> merged = new java.util.ArrayList<>();
        for (AssetSet old : sets()) {
            if (!sameGame(old, key)) merged.add(old);
        }
        merged.add(next);
        sets = List.copyOf(merged);
        control.progress("DONE", 3, 4, "渲染资产更新完成");
        control.log("INFO", "渲染资产更新完成：物品 " + items + "、生物平面 " + flat + "、生物等轴 " + iso
                + (gameVersion.isBlank() ? "" : "（Minecraft " + gameVersion + "）"));
    }

    private static boolean sameGame(AssetSet set, String key) {
        return set.key().equals(key) || normalizeKey(set.gameVersion()).equals(key);
    }

    private Map<String, Object> fullMeta(AssetSet set) {
        Map<String, Object> row = new LinkedHashMap<>(summary(set));
        row.put("dir", set.dir());
        row.put("itemNames", List.copyOf(set.index().items()));
        row.put("flatNames", List.copyOf(set.index().flat()));
        row.put("isoNames", List.copyOf(set.index().iso()));
        if (!set.itemFiles().isEmpty()) row.put("itemFiles", new LinkedHashMap<>(set.itemFiles()));
        if (!set.flatFiles().isEmpty()) row.put("flatFiles", new LinkedHashMap<>(set.flatFiles()));
        return row;
    }

    private Map<String, String> stringMap(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.isEmpty()) return Map.of();
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                result.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
            }
        }
        return Map.copyOf(result);
    }

    private List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<String> result = new java.util.ArrayList<>();
        for (Object item : list) result.add(String.valueOf(item));
        return result;
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
