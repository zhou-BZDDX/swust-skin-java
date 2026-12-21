package cn.edu.swust.mc.skin.plugins.mcwiki;

import com.fasterxml.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 基于官方客户端 JAR 的模型/纹理本地等轴渲染器。
 *
 * <p>采用逐像素 Z-buffer 光栅化而不是按面排序的画家算法，因而能正确处理
 * 非完整方块（栅栏、台阶、铁栏、植物交叉面）、半透明方块（水、冰、染色玻璃）
 * 与完整实体方块（贴图裁剪、重叠面、UV 旋转）。颜色与光照参考 Minecraft Wiki
 * 与 mc-assets 的背包渲染：顶面最亮、左前面次之、右面最暗。</p>
 */
final class LocalIconRenderer {
    private static final int SIZE = 256;
    /** 内部超采样倍数，输出时按面积平均降采样，得到平滑的轮廓。 */
    private static final int SS = 4;
    private static final int MARGIN = 3;
    private static final double COS30 = Math.cos(Math.toRadians(30));
    /** 投影的竖向系数：mc-assets / wiki 图标约 28° 仰角，完整方块高宽比约 1.115。 */
    private static final double SCREEN_Y = 0.46;
    /** 固定比例下，完整方块（GUI 0.625 缩放）的投影高度与竖向中心偏移。 */
    private static final double CUBE_GUI_HEIGHT = (32 * SCREEN_Y + 16) * 0.625;
    private static final double REFERENCE_CENTER_Y = 16 * SCREEN_Y - 8;
    private static final double PX_PER_UNIT = (SIZE - MARGIN * 2) / CUBE_GUI_HEIGHT;

    /** 方向光：顶面 1.0、左前面（南）0.65、右面（东）0.40，与 wiki 图标观感一致。 */
    private static final double LIGHT_X = 0.239;
    private static final double LIGHT_Y = 0.839;
    private static final double LIGHT_Z = 0.489;
    private static final double AMBIENT = 0.161;
    private static final double MIN_LIGHT = 0.30;
    /** 原版 GUI 视角比本项目的等轴投影偏航 -90°（默认方块看北/西/上三面，本项目看东/南/上三面）。 */
    private static final double BASE_GUI_YAW = -90;

    /** 只有火把类方块保留 3D 模型，其余有平面物品图标的方块按 mc-assets 使用 2D 图标。 */
    private static final Set<String> THREE_D_WHITELIST = Set.of();

    private static final int GRASS_TINT = 0x91BD59;
    private static final Map<String, Integer> DYE_COLORS = Map.ofEntries(
            Map.entry("white", 0xF9FFFE), Map.entry("orange", 0xF9801D), Map.entry("magenta", 0xC74EBD),
            Map.entry("light_blue", 0x3AB3DA), Map.entry("yellow", 0xFED83D), Map.entry("lime", 0x80C71F),
            Map.entry("pink", 0xF38BAA), Map.entry("gray", 0x474F52), Map.entry("light_gray", 0x9D9D97),
            Map.entry("cyan", 0x169C9C), Map.entry("purple", 0x8932B8), Map.entry("blue", 0x3C44AA),
            Map.entry("brown", 0x835432), Map.entry("green", 0x5E7C16), Map.entry("red", 0xB02E26),
            Map.entry("black", 0x1D1D21));
    private static final int FOLIAGE_TINT = 0x77AB2F;
    private static final int WATER_TINT = 0x3F76E4;

    private static final double[] CENTER = {8, 8, 8};
    private static final List<String> FACE_ORDER = List.of("up", "down", "north", "south", "east", "west");

    private final Map<String, JsonNode> models = new HashMap<>();
    private final Map<String, BufferedImage> images = new HashMap<>();
    private final Map<String, int[]> pixels = new HashMap<>();
    private final Map<String, TextureStats> stats = new HashMap<>();
    private final Set<String> missingImages = new LinkedHashSet<>();

    private record ModelData(Map<String, String> textures, List<Element> elements,
                             double[] guiRotation, double guiScale, double[] guiTranslation,
                             int variantX, int variantY, double yOffset, double zOffset) {
    }

    private static final double[] ZERO_TRANSLATION = {0, 0, 0};

    private record Element(double[] from, double[] to, Map<String, FaceData> faces,
                           Rotation rotation, boolean shade, String shadeOverride) {
        Element(double[] from, double[] to, Map<String, FaceData> faces, Rotation rotation, boolean shade) {
            this(from, to, faces, rotation, shade, null);
        }
    }

    private record FaceData(String texture, double[] uv, int uvRotation, int tintIndex) {
    }

    private record Rotation(String axis, double angle, double[] origin, boolean rescale) {
    }

    /** 纹理统计：平均色、可裁剪比例、是否含半透明像素、是否为灰阶贴图。 */
    private record TextureStats(int average, double opaqueRatio, boolean translucent, boolean grayscale) {
    }

    /** 已完成全部变换、可直接光栅化的面。 */
    private record Quad(double[][] points, double[] depth, double[] uv, int uvRotation, int tint,
                        float shade, String texture, boolean translucent, double fillAlpha,
                        int fillColor, double sortDepth) {
    }

    byte[] render(ZipFile zip, String namespacedId, String kind) {
        String path = stripNamespace(namespacedId);
        if ("entity".equals(kind)) {
            if (!McAssetsIndex.hasEntity(path.toUpperCase(Locale.ROOT))) return null;
            BufferedImage egg = image(zip, "assets/minecraft/textures/item/" + path + "_spawn_egg.png");
            return egg == null ? null : png(flat(egg));
        }
        // mc-assets 中没有图标的条目无需渲染（火与灵魂火例外，按用户要求渲染平面图标）。
        if (!path.equals("fire") && !path.equals("soul_fire") && mcAssetsName(path) == null) return null;
        List<Quad> quads = new ArrayList<>();
        String tintFamily = tintFamily(path);
        int bannerTint = bannerTint(path);
        for (ModelData data : modelGroup(zip, path, kind)) {
            for (Element element : data.elements()) {
                for (String key : FACE_ORDER) {
                    FaceData face = element.faces().get(key);
                    if (face == null) continue;
                    String texture = resolveTexture(data.textures(), face.texture());
                    BufferedImage image = texture == null ? null : image(zip, textureFile(texture));
                    if (image == null) continue;
                    double[][] points = facePoints(element, key);
                    double[] normal = baseNormal(key);
                    transformElement(points, normal, element.rotation());
                    // 原版方块状态（variants/multipart）的 x/y 以"自上而下顺时针"为正方向，
                    // 与这里的标准右手旋转相反；显示变换（display.gui）则沿用标准右手方向。
                    rotate(points, normal, "x", -data.variantX(), CENTER);
                    rotate(points, normal, "y", -data.variantY(), CENTER);
                    double extraYaw = extraGuiYaw(path);
                    if (extraYaw != 0) {
                        rotate(points, normal, "y", extraYaw, CENTER);
                    }
                    if (data.yOffset() != 0) {
                        for (double[] point : points) point[1] += data.yOffset();
                    }
                    if (data.zOffset() != 0) {
                        for (double[] point : points) point[2] += data.zOffset();
                    }
                    // 原版 GUI 标准视角相对本项目投影偏航 -90°，再叠加模型自身的 GUI 偏航差。
                    rotate(points, normal, "y",
                            BASE_GUI_YAW + data.guiRotation()[1] - 225, CENTER);
                    rotate(points, normal, "x", data.guiRotation()[0] - 30, CENTER);
                    rotate(points, normal, "z", data.guiRotation()[2], CENTER);
                    scale(points, data.guiScale());
                    double[] translation = data.guiTranslation();
                    if (translation != null) {
                        for (double[] point : points) {
                            point[0] += translation[0];
                            point[1] += translation[1];
                            point[2] += translation[2];
                        }
                    }
                    double[][] screen = project(points);
                    if (screenArea(screen) <= 1e-4) continue;
                    TextureStats textureStats = stats(zip, texture);
                    float faceShade = element.shadeOverride() != null
                            ? shade(baseNormal(element.shadeOverride()))
                            : element.shade() ? shade(normal) : 1f;
                    int faceTint = face.tintIndex() < 0 ? 0xFFFFFF
                            : bannerTint != 0 ? bannerTint
                            : tintColor(face.tintIndex(), tintFamily, textureStats);
                    Quad quad = new Quad(screen, vertexDepth(points), face.uv(), face.uvRotation(),
                            faceTint, faceShade,
                            texture, textureStats.translucent(),
                            fillAlpha(path, textureStats), fillColor(path, textureStats),
                            averageDepth(points));
                    quads.add(quad);
                }
            }
        }
        if (quads.isEmpty()) {
            BufferedImage flat = flatItem(zip, path, kind);
            return flat == null ? null : png(flat);
        }
        return png(rasterize(zip, quads));
    }

    // ---------------------------------------------------------------- 模型选择

    private List<ModelData> modelGroup(ZipFile zip, String path, String kind) {
        boolean block = "block".equals(kind);
        ModelData special = specialBlock(zip, path);
        if (special != null) return List.of(special);
        if (block) {
            if (isFlatSpriteBlock(path)) return List.of();
        } else {
            // 物品形态的箱子/潜影盒/床/旗帜等特殊渲染（含旧版本 id 别名）。
            String alias = legacyAlias(path);
            if (alias != null) {
                special = specialBlock(zip, alias);
                if (special != null) return List.of(special);
            }
        }
        // 1.21.11+ 的物品定义（items/<path>.json）决定背包里的实际模型：
        // 指向带几何的模型时按模型渲染，指向 item/generated 时走平面图标流程。
        ItemSpec spec = itemSpec(zip, path);
        if (spec != null) {
            ModelData data = loadModel(zip, spec.model());
            if (data != null && !data.elements().isEmpty()) return List.of(data);
            return List.of();
        }
        if (path.equals("straw_bed")) {
            List<ModelData> bed = new ArrayList<>();
            for (String part : new String[]{"block/straw_bed_head", "block/straw_bed_foot"}) {
                ModelData data = loadModel(zip, part);
                if (data == null || data.elements().isEmpty()) continue;
                bed.add(new ModelData(data.textures(), data.elements(), new double[]{30, 340, 0},
                        0.5325, new double[]{2, 3, 0}, 0, 0, 0, bed.isEmpty() ? 0 : 16));
            }
            if (!bed.isEmpty()) return bed;
        }
        List<ModelData> models = new ArrayList<>();
        if (block) {
            if (useFlatIcon(zip, path)) return models;
            if (collectBlockModels(models, zip, path)) return models;
            // 旧版本（1.12 及更早）以数据值区分变体的方块只存在拆分后的模型名（如 planks → oak_planks）。
            String alias = legacyAlias(path);
            if (alias != null) {
                special = specialBlock(zip, alias);
                if (special != null) return List.of(special);
                // 别名在现代版本有平面物品图标时优先平面图标（如 26.4 的 grass → short_grass）。
                if (itemSprite(zip, alias) != null) return models;
                if (collectBlockModels(models, zip, alias)) return models;
                String oldName = legacyResourceName(alias);
                if (oldName != null && collectBlockModels(models, zip, oldName)) return models;
            }
            addModel(models, zip, "item/" + path, 0, 0);
            return models;
        }
        // 物品类一律使用平面图标：即使没有物品模型几何，也不回退到方块模型。
        if (addModel(models, zip, "item/" + path, 0, 0)) return models;
        String alias = legacyAlias(path);
        if (alias != null) {
            if (addModel(models, zip, "item/" + alias, 0, 0)) return models;
            String oldName = legacyResourceName(alias);
            if (oldName != null && addModel(models, zip, "item/" + oldName, 0, 0)) return models;
        }
        return models;
    }

    private boolean collectBlockModels(List<ModelData> models, ZipFile zip, String path) {
        JsonNode state = json(zip, "assets/minecraft/blockstates/" + path + ".json");
        if (state != null) addStateModels(models, zip, state, path);
        if (!models.isEmpty()) return true;
        return addModel(models, zip, "block/" + path, 0, 0);
    }

    /** 没有物品定义、但按 mc-assets 约定使用平面图标的方块：火、灵魂火、红石线、墙上火把等。 */
    private boolean isFlatSpriteBlock(String path) {
        if (path.equals("fire") || path.equals("soul_fire")) return true;
        if (path.equals("redstone_wire") || path.equals("tripwire")) return true;
        return path.endsWith("wall_torch");
    }

    private record ItemSpec(String model, int[] tints) {
    }

    /** 解析物品定义中默认状态下的模型与染色表（select 取 fallback、condition 取 on_false）。 */
    private ItemSpec itemSpec(ZipFile zip, String path) {
        JsonNode definition = json(zip, "assets/minecraft/items/" + path + ".json");
        if (definition == null) return null;
        return resolveItemModel(definition.path("model"));
    }

    private ItemSpec resolveItemModel(JsonNode node) {
        if (node == null || !node.isObject()) return null;
        String type = node.path("type").asText("");
        switch (type) {
            case "minecraft:model" -> {
                String model = node.path("model").asText("");
                if (model.isBlank()) return null;
                if (model.startsWith("minecraft:")) model = model.substring("minecraft:".length());
                return new ItemSpec(model, parseTints(node.path("tints")));
            }
            case "minecraft:select" -> {
                JsonNode cases = node.path("cases");
                if (cases.isArray()) {
                    for (JsonNode entry : cases) {
                        if (matchesGuiContext(entry.path("when"))) {
                            ItemSpec gui = resolveItemModel(entry.path("model"));
                            if (gui != null) return gui;
                        }
                    }
                    // 光源方块等按数值状态分支的模型：展示最大值（如 level=15）。
                    JsonNode bestCase = null;
                    int bestValue = Integer.MIN_VALUE;
                    for (JsonNode entry : cases) {
                        String when = entry.path("when").asText("");
                        try {
                            int value = Integer.parseInt(when);
                            if (value > bestValue) {
                                bestValue = value;
                                bestCase = entry;
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    if (bestCase != null) {
                        ItemSpec spec = resolveItemModel(bestCase.path("model"));
                        if (spec != null) return spec;
                    }
                }
                JsonNode fallback = node.path("fallback");
                if (fallback.isObject()) return resolveItemModel(fallback);
                if (cases.isArray() && !cases.isEmpty()) {
                    return resolveItemModel(cases.get(cases.size() - 1).path("model"));
                }
                return null;
            }
            case "minecraft:condition" -> {
                JsonNode off = node.path("on_false");
                if (off.isObject()) return resolveItemModel(off);
                return resolveItemModel(node.path("on_true"));
            }
            default -> {
                return null;
            }
        }
    }

    /** 选择 GUI 展示上下文对应的 select 分支（长矛、望远镜等使物品图标与手持模型不同）。 */
    private boolean matchesGuiContext(JsonNode when) {
        if (when == null) return false;
        if (when.isTextual()) {
            String value = when.asText();
            return value.equals("gui") || value.endsWith(":gui");
        }
        if (when.isArray()) {
            for (JsonNode entry : when) {
                if (matchesGuiContext(entry)) return true;
            }
        }
        return false;
    }

    /** tints 与模型图层一一对应（layer i 用 tints[i]）；0 或 -1（白色）表示不染色。 */
    private int[] parseTints(JsonNode tints) {
        if (!tints.isArray() || tints.isEmpty()) return null;
        int[] result = new int[tints.size()];
        for (int i = 0; i < tints.size(); i++) {
            JsonNode tint = tints.get(i);
            if (tint.has("value")) {
                result[i] = tint.path("value").asInt(0);
            } else if (tint.has("default")) {
                result[i] = tint.path("default").asInt(0);
            }
        }
        return result;
    }

    /** 按 mc-assets 的命名规则把路径映射到 mc-assets 图标名，没有对应图标时返回 null。 */
    private String mcAssetsName(String path) {
        String name = path.toUpperCase(Locale.ROOT);
        if (McAssetsIndex.hasItem(name)) return name;
        String alias = legacyAlias(path);
        if (alias != null) {
            String aliasName = alias.toUpperCase(Locale.ROOT);
            if (McAssetsIndex.hasItem(aliasName)) return aliasName;
        }
        if (name.startsWith("WALL_") && McAssetsIndex.hasItem(name.substring(5))) return name.substring(5);
        if (name.startsWith("POTTED_") && McAssetsIndex.hasItem(name.substring(7))) return name.substring(7);
        String[] parts = name.split("_");
        if (parts.length >= 2 && parts.length <= 3) {
            for (String candidate : permutations(parts)) {
                if (!candidate.equals(name) && McAssetsIndex.hasItem(candidate)) return candidate;
            }
        }
        return null;
    }

    private static List<String> permutations(String[] values) {
        List<String> out = new ArrayList<>();
        if (values.length == 2) {
            out.add(values[0] + "_" + values[1]);
            out.add(values[1] + "_" + values[0]);
        } else {
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    if (j == i) continue;
                    int k = 3 - i - j;
                    out.add(values[i] + "_" + values[j] + "_" + values[k]);
                }
            }
        }
        return out;
    }

    /** mc-assets 对背包里有平面图标的方块直接使用 2D 贴图（门、告示牌、铁轨、花等）。 */
    /** 少数背包模型自带特殊朝向，需要额外偏航才能与 mc-assets 的展示一致。 */
    private double extraGuiYaw(String path) {
        String override = System.getProperty("icon.yaw." + path);
        if (override != null) return Double.parseDouble(override);
        // 26.x 的麦秆床物品定义用 180° 旋转 + 平移拼接两块床模型，这里等价为偏航 180°。
        if (path.equals("straw_bed")) return 180;
        return 0;
    }

    private boolean useFlatIcon(ZipFile zip, String path) {
        if (THREE_D_WHITELIST.contains(path)) return false;
        return itemSprite(zip, path) != null;
    }

    /** 流体与方块实体没有可用的方块模型，这里按官方实体贴图合成几何。 */
    private ModelData specialBlock(ZipFile zip, String path) {
        if (path.equals("water") || path.equals("bubble_column")) return fluidCube("water_still");
        if (path.equals("lava")) return fluidCube("lava_still");
        if (path.equals("shulker_box")) return shulkerModel(zip, "");
        if (path.endsWith("_shulker_box")) {
            return shulkerModel(zip, path.substring(0, path.length() - "_shulker_box".length()));
        }
        if (path.equals("banner") || path.endsWith("_banner")) return bannerModel(zip);
        if (path.endsWith("_bed")) {
            // 旧版本床是实体模型；新版本（26.x）改为普通方块模型，交给方块状态流程。
            String color = path.substring(0, path.length() - "_bed".length());
            if (bytes(zip, textureFile("entity/bed/" + color)) != null) return bedModel(path);
        }
        if (path.equals("conduit")) return conduitModel();
        if (isHeadPath(path)) return headModel(zip, path);
        String texture = switch (path) {
            case "chest" -> "entity/chest/normal";
            case "trapped_chest" -> "entity/chest/trapped";
            case "ender_chest" -> "entity/chest/ender";
            default -> {
                String name = path.startsWith("waxed_") ? path.substring("waxed_".length()) : path;
                if (name.equals("copper_chest")) yield "entity/chest/copper";
                if (name.equals("exposed_copper_chest")) yield "entity/chest/copper_exposed";
                if (name.equals("weathered_copper_chest")) yield "entity/chest/copper_weathered";
                if (name.equals("oxidized_copper_chest")) yield "entity/chest/copper_oxidized";
                yield null;
            }
        };
        return texture == null ? null : chestModel(texture);
    }

    private static boolean isHeadPath(String path) {
        return switch (path) {
            case "skeleton_skull", "wither_skeleton_skull", "zombie_head", "creeper_head", "piglin_head", "player_head" -> true;
            default -> false;
        };
    }

    /** 头颅/骷髅：8×8×8 立方体，按实体皮肤贴图左上角头部区域展开。 */
    private ModelData headModel(ZipFile zip, String path) {
        String texture = switch (path) {
            case "skeleton_skull" -> "entity/skeleton/skeleton";
            case "wither_skeleton_skull" -> "entity/skeleton/wither_skeleton";
            case "zombie_head" -> "entity/zombie/zombie";
            case "creeper_head" -> "entity/creeper/creeper";
            case "piglin_head" -> "entity/piglin/piglin";
            case "player_head" -> bytes(zip, textureFile("entity/player/wide/steve")) != null
                    ? "entity/player/wide/steve" : "entity/steve";
            default -> null;
        };
        if (texture == null || bytes(zip, textureFile(texture)) == null) return null;
        BufferedImage img = image(zip, textureFile(texture));
        if (img == null) return null;
        // 实体皮肤宽高可能不同（64×64 或 64×32），UV 单位按贴图尺寸换算。
        double ux = 16.0 / img.getWidth();
        double uy = 16.0 / img.getHeight();
        Map<String, FaceData> faces = new LinkedHashMap<>();
        faces.put("up", new FaceData("#head", new double[]{8 * ux, 0, 16 * ux, 8 * uy}, 0, -1));
        faces.put("down", new FaceData("#head", new double[]{16 * ux, 0, 24 * ux, 8 * uy}, 0, -1));
        faces.put("west", new FaceData("#head", new double[]{0, 8 * uy, 8 * ux, 16 * uy}, 0, -1));
        faces.put("north", new FaceData("#head", new double[]{8 * ux, 8 * uy, 16 * ux, 16 * uy}, 0, -1));
        faces.put("east", new FaceData("#head", new double[]{16 * ux, 8 * uy, 24 * ux, 16 * uy}, 0, -1));
        faces.put("south", new FaceData("#head", new double[]{24 * ux, 8 * uy, 32 * ux, 16 * uy}, 0, -1));
        Element head = new Element(new double[]{4, 4, 4}, new double[]{12, 12, 12}, faces, null, true);
        return new ModelData(Map.of("head", texture), List.of(head),
                new double[]{30, 45, 0}, 1.0, new double[]{0, 3, 0}, 0, 0, 0, 0);
    }

    private ModelData chestModel(String texture) {
        List<Element> elements = new ArrayList<>();
        // 箱体、箱盖、锁扣：与原版 ChestModel 的贴图偏移一致（64×64 实体贴图）。
        elements.add(boxElement(1, 0, 1, 15, 10, 15, 0, 19, 14, 10, 14));
        Element lid = boxElement(1, 9, 1, 15, 14, 15, 0, 0, 14, 5, 14);
        // 原版箱盖顶面使用贴图中较亮的木板区域，底面才是深色区域。
        Map<String, FaceData> lidFaces = new LinkedHashMap<>(lid.faces());
        FaceData lidUp = lidFaces.get("up");
        lidFaces.put("up", lidFaces.get("down"));
        lidFaces.put("down", lidUp);
        elements.add(new Element(lid.from(), lid.to(), lidFaces, lid.rotation(), lid.shade()));
        elements.add(boxElement(15, 7, 7, 16, 11, 9, 0, 0, 1, 4, 2));
        return new ModelData(Map.of("chest", texture), elements,
                new double[]{30, 315, 0}, 0.625, ZERO_TRANSLATION, 0, 0, 0, 0);
    }

    /** 潜影盒：按原版 ShulkerBoxModel 的 lid/base 两个盒体合成。 */
    private ModelData shulkerModel(ZipFile zip, String color) {
        String texture = color.isEmpty() ? "entity/shulker/shulker" : "entity/shulker/shulker_" + color;
        // 1.12 及更早版本浅灰色仍叫 silver。
        if (!color.isEmpty() && bytes(zip, textureFile(texture)) == null && color.equals("light_gray")) {
            texture = "entity/shulker/shulker_silver";
        }
        List<Element> elements = new ArrayList<>();
        elements.add(boxElement(0, 0, 0, 16, 8, 16, 0, 28, 16, 8, 16, "#shulker", -1));
        elements.add(boxElement(0, 4, 0, 16, 16, 16, 0, 0, 16, 12, 16, "#shulker", -1));
        return new ModelData(Map.of("shulker", texture), elements,
                new double[]{30, 135, 0}, 0.625, ZERO_TRANSLATION, 0, 0, 0, 0);
    }

    /** 床：按原版 BedModel 的头/脚床垫与四条床腿合成，床头在远端。 */
    private ModelData bedModel(String path) {
        String color = path.substring(0, path.length() - "_bed".length());
        String texture = "entity/bed/" + color;
        List<Element> elements = new ArrayList<>();
        Map<String, FaceData> head = new LinkedHashMap<>();
        head.put("up", uvFace("#bed", 6, 6, 22, 22, 0));
        head.put("down", uvFace("#bed", 28, 6, 44, 22, 0));
        head.put("north", uvFace("#bed", 6, 0, 22, 6, 0));
        head.put("south", uvFace("#bed", 22, 0, 38, 6, 0));
        head.put("west", uvFace("#bed", 0, 6, 6, 22, 270));
        head.put("east", uvFace("#bed", 22, 6, 28, 22, 90));
        elements.add(new Element(new double[]{0, 3, 0}, new double[]{16, 9, 16}, head, null, true));
        Map<String, FaceData> foot = new LinkedHashMap<>();
        foot.put("up", uvFace("#bed", 6, 28, 22, 44, 0));
        foot.put("down", uvFace("#bed", 28, 28, 44, 44, 0));
        foot.put("north", uvFace("#bed", 22, 0, 38, 6, 0));
        foot.put("south", uvFace("#bed", 22, 22, 38, 28, 0));
        foot.put("west", uvFace("#bed", 0, 14, 6, 22, 270));
        foot.put("east", uvFace("#bed", 22, 14, 28, 22, 90));
        elements.add(new Element(new double[]{0, 3, 16}, new double[]{16, 9, 32}, foot, null, true));
        elements.add(boxElement(0, 0, 0, 3, 3, 3, 50, 0, 3, 3, 3, "#bed", -1));
        elements.add(boxElement(13, 0, 0, 16, 3, 3, 50, 6, 3, 3, 3, "#bed", -1));
        elements.add(boxElement(0, 0, 29, 3, 3, 32, 50, 12, 3, 3, 3, "#bed", -1));
        elements.add(boxElement(13, 0, 29, 16, 3, 32, 50, 18, 3, 3, 3, "#bed", -1));
        return new ModelData(Map.of("bed", texture), elements,
                new double[]{30, 340, 0}, 0.5325, new double[]{2, 3, 0}, 0, 0, 0, 0);
    }

    /** 潮涌核心：原版特殊渲染的 6×6×6 居中壳体，按 32×16 的 base 贴图盒状展开取样。 */
    private ModelData conduitModel() {
        double unitX = 0.5;
        Map<String, FaceData> faces = new LinkedHashMap<>();
        faces.put("up", new FaceData("#conduit", new double[]{6 * unitX, 0, 12 * unitX, 6}, 0, -1));
        faces.put("down", new FaceData("#conduit", new double[]{12 * unitX, 0, 18 * unitX, 6}, 0, -1));
        faces.put("west", new FaceData("#conduit", new double[]{0, 6, 6 * unitX, 12}, 0, -1));
        faces.put("north", new FaceData("#conduit", new double[]{6 * unitX, 6, 12 * unitX, 12}, 0, -1));
        faces.put("east", new FaceData("#conduit", new double[]{12 * unitX, 6, 18 * unitX, 12}, 0, -1));
        faces.put("south", new FaceData("#conduit", new double[]{18 * unitX, 6, 24 * unitX, 12}, 0, -1));
        Element element = new Element(new double[]{5, 5, 5}, new double[]{11, 11, 11}, faces, null, true);
        return new ModelData(Map.of("conduit", "entity/conduit/base"), List.of(element),
                new double[]{30, 45, 0}, 1.0, ZERO_TRANSLATION, 0, 0, 0, 0);
    }

    /** 旗帜：白色底图 + 旗面染色（旗面 tintindex=0），由旗杆与顶横杆支撑。 */
    private ModelData bannerModel(ZipFile zip) {
        String bannerTexture = null;
        for (String candidate : new String[]{"entity/banner_base", "entity/banner/banner_base", "items/banner_base"}) {
            if (bytes(zip, textureFile(candidate)) != null) {
                bannerTexture = candidate;
                break;
            }
        }
        if (bannerTexture == null) return null;
        List<Element> elements = new ArrayList<>();
        Element cloth = boxElement(-2, 2, 9, 18, 42, 10, 0, 0, 20, 40, 1, "#banner", 0);
        elements.add(new Element(cloth.from(), cloth.to(), cloth.faces(), cloth.rotation(), false));
        elements.add(boxElement(-2, 42, 7, 18, 44, 9, 0, 42, 20, 2, 2, "#banner", -1));
        elements.add(boxElement(7, -4, 7, 9, 44, 9, 44, 0, 2, 46, 2, "#banner", -1));
        return new ModelData(Map.of("banner", bannerTexture), elements,
                new double[]{30, 340, 0}, 0.625, ZERO_TRANSLATION, 0, 0, 0, 0);
    }

    private FaceData uvFace(String textureRef, double u1, double v1, double u2, double v2, int rotation) {
        double unit = 0.25;
        return new FaceData(textureRef,
                new double[]{u1 * unit, v1 * unit, u2 * unit, v2 * unit}, rotation, -1);
    }

    /** 按 Minecraft 盒状 UV 展开为六个面，坐标单位为贴图像素（64px → 16 UV 单位）。 */
    private Element boxElement(double x1, double y1, double z1, double x2, double y2, double z2,
                               int u, int v, int width, int height, int depth) {
        return boxElement(x1, y1, z1, x2, y2, z2, u, v, width, height, depth, "#chest", -1);
    }

    private Element boxElement(double x1, double y1, double z1, double x2, double y2, double z2,
                               int u, int v, int width, int height, int depth,
                               String textureRef, int tintIndex) {
        double unit = 0.25;
        Map<String, FaceData> faces = new LinkedHashMap<>();
        faces.put("up", new FaceData(textureRef, new double[]{
                (u + depth) * unit, v * unit, (u + depth + width) * unit, (v + depth) * unit}, 0, tintIndex));
        faces.put("down", new FaceData(textureRef, new double[]{
                (u + depth + width) * unit, v * unit, (u + depth + 2 * width) * unit,
                (v + depth) * unit}, 0, tintIndex));
        faces.put("west", new FaceData(textureRef, new double[]{
                u * unit, (v + depth) * unit, (u + depth) * unit, (v + depth + height) * unit}, 0, tintIndex));
        faces.put("north", new FaceData(textureRef, new double[]{
                (u + depth) * unit, (v + depth) * unit, (u + depth + width) * unit,
                (v + depth + height) * unit}, 0, tintIndex));
        faces.put("east", new FaceData(textureRef, new double[]{
                (u + depth + width) * unit, (v + depth) * unit, (u + depth + width + depth) * unit,
                (v + depth + height) * unit}, 0, tintIndex));
        faces.put("south", new FaceData(textureRef, new double[]{
                (u + depth + width + depth) * unit, (v + depth) * unit,
                (u + depth + width + depth + width) * unit, (v + depth + height) * unit}, 0, tintIndex));
        return new Element(new double[]{x1, y1, z1}, new double[]{x2, y2, z2}, faces, null, true);
    }

    private void addStateModels(List<ModelData> models, ZipFile zip, JsonNode state, String path) {
        JsonNode variants = state.path("variants");
        if (variants.isObject() && !variants.isEmpty()) {
            JsonNode best = null;
            String bestKey = null;
            int bestScore = Integer.MIN_VALUE;
            int bestX = 0;
            int bestY = 0;
            var fields = variants.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                JsonNode value = asFirst(entry.getValue());
                if (value == null || !value.path("model").isTextual()) continue;
                int score = variantScore(entry.getKey());
                if (path.equals("hopper")) {
                    if (entry.getKey().contains("facing=down")) score += 200;
                    if (entry.getKey().contains("facing=up")) score -= 200;
                }
                if (path.equals("chorus_flower") && entry.getKey().contains("age=0")) score += 200;
                if (path.endsWith("_bed")) {
                    if (entry.getKey().contains("facing=north")) score += 200;
                    if (entry.getKey().contains("part=head")) score += 60;
                    if (entry.getKey().contains("part=foot")) score -= 60;
                }
                // 优先选择方块状态中未额外旋转的默认展示变体（模型的自然朝向）。
                if (value.path("x").asInt(0) == 0) score += 5;
                if (value.path("y").asInt(0) == 0) score += 15;
                if (score <= bestScore) continue;
                bestScore = score;
                bestKey = entry.getKey();
                best = value;
                bestX = value.path("x").asInt(0);
                bestY = value.path("y").asInt(0);
            }
            if (best != null && path.endsWith("_bed") && bestKey != null && bestKey.contains("part=")) {
                // 26.x 的床拆成 head/foot 两个方块模型：按南向并排拼接成完整床。
                addBedModel(models, zip, best.path("model").asText(), 0);
                String footKey = bestKey.replace("part=head", "part=foot");
                if (bestKey.contains("part=head") && variants.has(footKey)) {
                    JsonNode foot = asFirst(variants.get(footKey));
                    if (foot != null && foot.path("model").isTextual()) {
                        addBedModel(models, zip, foot.path("model").asText(), 16);
                    }
                }
            } else if (best != null) {
                addModel(models, zip, best.path("model").asText(), bestX, bestY);
                // 双格方块（高草、双花、门）把上、下半拼接成一个完整图标。
                if (bestKey != null && bestKey.contains("half=lower")) {
                    String upperKey = bestKey.replace("half=lower", "half=upper");
                    JsonNode upper = asFirst(variants.path(upperKey));
                    if (upper != null && upper.path("model").isTextual()) {
                        addModel(models, zip, upper.path("model").asText(),
                                upper.path("x").asInt(0), upper.path("y").asInt(0), 16);
                    }
                }
            }
        }
        JsonNode multipart = state.path("multipart");
        if (multipart.isArray() && !multipart.isEmpty()) {
            Map<String, Set<String>> properties = new LinkedHashMap<>();
            for (JsonNode part : multipart) collectProperties(part.path("when"), properties);
            Map<String, String> canonical = canonicalState(properties, path);
            for (JsonNode part : multipart) {
                if (!matches(part.path("when"), canonical)) continue;
                addApply(models, zip, part.path("apply"));
            }
        }
    }

    private void addApply(List<ModelData> models, ZipFile zip, JsonNode apply) {
        if (apply != null && apply.isArray()) {
            if (!apply.isEmpty()) addApply(models, zip, apply.get(0));
            return;
        }
        if (apply == null || !apply.path("model").isTextual()) return;
        addModel(models, zip, apply.path("model").asText(),
                apply.path("x").asInt(0), apply.path("y").asInt(0));
    }

    private JsonNode asFirst(JsonNode node) {
        if (node.isArray()) return node.isEmpty() ? null : node.get(0);
        return node;
    }

    /** 变体打分：优先竖直原木、下半台阶、直边楼梯、地面朝向等"背包展示"形态。 */
    private int variantScore(String key) {
        if (key.isBlank()) return 60;
        int score = 0;
        for (String part : key.split(",")) {
            int equals = part.indexOf('=');
            if (equals < 0) continue;
            String name = part.substring(0, equals).trim();
            String value = part.substring(equals + 1).trim();
            score += switch (name) {
                case "axis" -> value.equals("y") ? 100 : 0;
                case "snowy" -> value.equals("false") ? 60 : -60;
                case "half" -> value.equals("bottom") || value.equals("lower") ? 50 : -50;
                case "type" -> value.equals("bottom") ? 50 : value.equals("double") ? -80 : -40;
                case "shape" -> value.equals("straight") || value.equals("north_south")
                        || value.equals("east_west") ? 40 : value.contains("ascending") ? -30 : -10;
                case "face" -> value.equals("floor") ? 40 : -20;
                case "open", "powered", "extended", "triggered", "occupied", "attached",
                        "in_wall", "eyes" -> value.equals("false") ? 10 : -10;
                case "lit" -> value.equals("false") ? 6 : -6;
                case "waterlogged" -> value.equals("false") ? 4 : -4;
                case "facing" -> value.equals("east") ? 10 : value.equals("south") ? 8 : 0;
                case "tilt" -> value.equals("none") ? 30 : value.equals("unstable") ? 10 : value.equals("partial") ? 0 : -40;
                case "age", "power", "candles", "eggs", "pickles" -> {
                    try {
                        yield Integer.parseInt(value);
                    } catch (NumberFormatException ex) {
                        yield 0;
                    }
                }
                // 炼药锅/堆肥桶等展示为清空状态。
                case "level" -> {
                    try {
                        yield Math.max(0, 10 - Integer.parseInt(value));
                    } catch (NumberFormatException ex) {
                        yield 0;
                    }
                }
                // 合成器的合成网格在顶面，优先水平 orientation（无 x 旋转）的展示状态。
                case "orientation" -> value.startsWith("up") || value.startsWith("down") ? -60 : 60;
                case "bites" -> {
                    try {
                        yield Math.max(0, 10 - Integer.parseInt(value));
                    } catch (NumberFormatException ex) {
                        yield 0;
                    }
                }
                case "stage" -> {
                    try {
                        yield Math.max(0, 10 - Integer.parseInt(value));
                    } catch (NumberFormatException ex) {
                        yield 0;
                    }
                }
                default -> 0;
            };
        }
        return score;
    }

    private void collectProperties(JsonNode when, Map<String, Set<String>> out) {
        if (when == null || !when.isObject()) return;
        var fields = when.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            String name = entry.getKey();
            if (name.equals("OR") || name.equals("AND")) {
                for (JsonNode alternative : entry.getValue()) collectProperties(alternative, out);
            } else if (entry.getValue().isTextual()) {
                Set<String> values = out.computeIfAbsent(name, ignored -> new LinkedHashSet<>());
                for (String value : entry.getValue().asText().split("\\|")) values.add(value.trim());
            }
        }
    }

    /** 为 multipart 挑选一个规范的方块状态：十字连接面、满格水、最厚的植物等。 */
    private Map<String, String> canonicalState(Map<String, Set<String>> properties, String path) {
        Map<String, String> state = new LinkedHashMap<>();
        properties.forEach((name, values) -> {
            if (name.equals("level")) {
                // 堆肥桶/炼药锅展示为清空状态。
                state.put(name, "0");
                return;
            }
            if (path.equals("chorus_plant")) {
                // 紫颂植株展示为不带任何连接的独立柱体。
                state.put(name, "false");
                return;
            }
            if (path.equals("pale_moss_carpet") && name.equals("bottom")) {
                state.put(name, "true");
                return;
            }
            if (values.contains("none")) {
                state.put(name, "none");
                return;
            }
            if (name.equals("facing") && path.endsWith("_shelf")) {
                state.put(name, "east");
                return;
            }
            if (values.contains("side")) {
                state.put(name, "side");
                return;
            }
            if (name.equals("north") || name.equals("south")) {
                state.put(name, values.contains("true") ? "true" : pick(values));
                return;
            }
            if (name.equals("east") || name.equals("west") || name.equals("up") || name.equals("down")) {
                state.put(name, values.contains("false") ? "false" : pick(values));
                return;
            }
            for (String preferred : List.of("floor", "bottom", "lower", "none", "false", "0")) {
                if (values.contains(preferred)) {
                    state.put(name, preferred);
                    return;
                }
            }
            Integer max = null;
            for (String value : values) {
                try {
                    int number = Integer.parseInt(value);
                    max = max == null ? number : Math.max(max, number);
                } catch (NumberFormatException ex) {
                    max = null;
                    break;
                }
            }
            state.put(name, max == null ? pick(values) : String.valueOf(max));
        });
        return state;
    }

    private String pick(Set<String> values) {
        return values.stream().sorted().findFirst().orElse("false");
    }

    private boolean matches(JsonNode when, Map<String, String> state) {
        if (when == null || !when.isObject()) return true;
        var fields = when.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            String name = entry.getKey();
            JsonNode value = entry.getValue();
            if (name.equals("OR")) {
                boolean any = false;
                for (JsonNode alternative : value) {
                    if (matches(alternative, state)) {
                        any = true;
                        break;
                    }
                }
                if (!any) return false;
            } else if (name.equals("AND")) {
                for (JsonNode alternative : value) if (!matches(alternative, state)) return false;
            } else if (value.isArray()) {
                boolean any = false;
                for (JsonNode alternative : value) {
                    if (matchValue(state.get(name), alternative.asText())) {
                        any = true;
                        break;
                    }
                }
                if (!any) return false;
            } else if (!matchValue(state.get(name), value.asText())) {
                return false;
            }
        }
        return true;
    }

    private boolean matchValue(String actual, String expected) {
        if (actual == null || expected == null) return false;
        for (String part : expected.split("\\|")) {
            if (actual.equals(part.trim())) return true;
        }
        return false;
    }

    private boolean addModel(List<ModelData> models, ZipFile zip, String path, int rotationX, int rotationY) {
        return addModel(models, zip, path, rotationX, rotationY, 0);
    }

    private boolean addModel(List<ModelData> models, ZipFile zip, String path, int rotationX, int rotationY,
                             double yOffset) {
        ModelData data = loadModel(zip, path);
        if (data == null || data.elements().isEmpty()) return false;
        models.add(new ModelData(data.textures(), data.elements(), data.guiRotation(),
                data.guiScale(), data.guiTranslation(), rotationX, rotationY, yOffset, 0));
        return true;
    }

    /** 原版省略 uv 时按元素坐标自动生成 UV（v 轴向上翻转），盆栽仙人掌、炼药锅、堆肥桶等依赖此规则。 */
    private double[] autoUv(String face, double[] from, double[] to) {
        return switch (face) {
            case "up", "down" -> new double[]{from[0], from[2], to[0], to[2]};
            case "north", "south" -> new double[]{from[0], 16 - to[1], to[0], 16 - from[1]};
            case "east", "west" -> new double[]{from[2], 16 - to[1], to[2], 16 - from[1]};
            default -> new double[]{0, 0, 16, 16};
        };
    }

    private boolean addBedModel(List<ModelData> models, ZipFile zip, String path, double zOffset) {
        ModelData data = loadModel(zip, path);
        if (data == null || data.elements().isEmpty()) return false;
        models.add(new ModelData(data.textures(), data.elements(), data.guiRotation(),
                data.guiScale(), data.guiTranslation(), 0, 0, 0, zOffset));
        return true;
    }

    private ModelData loadModel(ZipFile zip, String path) {
        String current = normalizeModel(path);
        List<JsonNode> levels = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        while (current != null && visited.add(current)) {
            JsonNode model = models.computeIfAbsent(current, key -> json(zip, key));
            if (model == null) break;
            levels.add(model);
            current = normalizeModel(model.path("parent").asText(null));
        }
        if (levels.isEmpty()) return null;
        Map<String, String> textures = new LinkedHashMap<>();
        for (JsonNode level : levels) {
            JsonNode node = level.path("textures");
            if (!node.isObject()) continue;
            var fields = node.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String value = textureValue(entry.getValue());
                if (value != null) textures.putIfAbsent(entry.getKey(), value);
            }
        }
        List<Element> elements = List.of();
        double[] guiRotation = {30, 225, 0};
        double guiScale = 0.625;
        double[] guiTranslation = {0, 0, 0};
        boolean guiFound = false;
        for (JsonNode level : levels) {
            if (elements.isEmpty()) {
                JsonNode rawElements = level.path("elements");
                if (rawElements.isArray() && !rawElements.isEmpty()) {
                    List<Element> parsed = new ArrayList<>();
                    for (JsonNode node : rawElements) {
                        double[] from = coords(node.path("from"));
                        double[] to = coords(node.path("to"));
                        if (from == null || to == null) continue;
                        Rotation rotation = null;
                        JsonNode rawRotation = node.path("rotation");
                        if (rawRotation.isObject() && rawRotation.path("axis").isTextual()) {
                            double[] origin = coords(rawRotation.path("origin"));
                            rotation = new Rotation(rawRotation.path("axis").asText(),
                                    rawRotation.path("angle").asDouble(0),
                                    origin == null ? new double[]{8, 8, 8} : origin,
                                    rawRotation.path("rescale").asBoolean(true));
                        }
                        boolean shade = node.path("shade").asBoolean(true);
                        String shadeOverride = node.path("shade_direction_override").asText(null);
                        Map<String, FaceData> faces = new LinkedHashMap<>();
                        JsonNode rawFaces = node.path("faces");
                        if (rawFaces.isObject()) {
                            rawFaces.fields().forEachRemaining(entry -> {
                                JsonNode face = entry.getValue();
                                String texture = textureValue(face.path("texture"));
                                if (texture == null) return;
                                JsonNode uv = face.path("uv");
                                double[] bounds = uv.isArray() && uv.size() >= 4
                                        ? new double[]{uv.get(0).asDouble(), uv.get(1).asDouble(),
                                        uv.get(2).asDouble(), uv.get(3).asDouble()}
                                        : autoUv(entry.getKey(), from, to);
                                faces.put(entry.getKey(), new FaceData(texture, bounds,
                                        face.path("rotation").asInt(0), face.path("tintindex").asInt(-1)));
                            });
                        }
                        if (!faces.isEmpty()) parsed.add(new Element(from, to, faces, rotation, shade, shadeOverride));
                    }
                    if (!parsed.isEmpty()) elements = parsed;
                }
            }
            if (!guiFound) {
                JsonNode gui = level.path("display").path("gui");
                JsonNode rotation = gui.path("rotation");
                if (rotation.isArray() && rotation.size() >= 3) {
                    guiRotation = new double[]{rotation.get(0).asDouble(), rotation.get(1).asDouble(),
                            rotation.get(2).asDouble()};
                    guiFound = true;
                }
                JsonNode scale = gui.path("scale");
                if (scale.isArray() && !scale.isEmpty()) {
                    guiScale = scale.get(0).asDouble(1);
                } else if (scale.isNumber()) {
                    guiScale = scale.asDouble();
                }
                JsonNode translation = gui.path("translation");
                if (translation.isArray() && translation.size() >= 3) {
                    guiTranslation = new double[]{translation.get(0).asDouble(),
                            translation.get(1).asDouble(), translation.get(2).asDouble()};
                }
            }
        }
        return new ModelData(textures, elements, guiRotation, guiScale, guiTranslation, 0, 0, 0, 0);
    }

    private ModelData fluidCube(String texture) {
        Map<String, FaceData> faces = new LinkedHashMap<>();
        for (String face : FACE_ORDER) faces.put(face, new FaceData("#fluid", new double[]{0, 0, 16, 16}, 0, 0));
        Element element = new Element(new double[]{0, 0, 0}, new double[]{16, 16, 16},
                faces, null, true);
        return new ModelData(Map.of("fluid", "block/" + texture), List.of(element),
                new double[]{30, 225, 0}, 0.625, ZERO_TRANSLATION, 0, 0, 0, 0);
    }

    private String normalizeModel(String path) {
        if (path == null || path.isBlank() || path.startsWith("builtin/")) return null;
        if (path.startsWith("minecraft:")) path = path.substring("minecraft:".length());
        if (path.startsWith("assets/")) return path.endsWith(".json") ? path : path + ".json";
        // 1.12 及更早版本的方块状态与模型互相引用时不带目录（如 "stone"、"oak_stairs"），默认位于 block/ 下。
        if (!path.contains("/")) path = "block/" + path;
        return "assets/minecraft/models/" + path + ".json";
    }

    // ---------------------------------------------------------------- 几何变换

    private void transformElement(double[][] points, double[] normal, Rotation rotation) {
        if (rotation == null || rotation.angle() == 0) return;
        for (double[] point : points) {
            rotate(point, rotation.axis(), rotation.angle(), rotation.origin());
        }
        rotate(normal, rotation.axis(), rotation.angle(), new double[]{0, 0, 0});
        if (!rotation.rescale() || Math.abs(rotation.angle()) >= 89.9) return;
        double factor = 1 / Math.cos(Math.toRadians(rotation.angle()));
        int first;
        int second;
        switch (rotation.axis()) {
            case "x" -> {
                first = 1;
                second = 2;
            }
            case "z" -> {
                first = 0;
                second = 1;
            }
            default -> {
                first = 0;
                second = 2;
            }
        }
        for (double[] point : points) {
            point[first] = rotation.origin()[first] + (point[first] - rotation.origin()[first]) * factor;
            point[second] = rotation.origin()[second] + (point[second] - rotation.origin()[second]) * factor;
        }
    }

    private void rotate(double[][] points, double[] normal, String axis, double angle, double[] origin) {
        if (angle == 0) return;
        for (double[] point : points) rotate(point, axis, angle, origin);
        rotate(normal, axis, angle, new double[]{0, 0, 0});
    }

    private void rotate(double[] vector, String axis, double degrees, double[] origin) {
        if (degrees == 0) return;
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = vector[0] - origin[0];
        double y = vector[1] - origin[1];
        double z = vector[2] - origin[2];
        double nx = x;
        double ny = y;
        double nz = z;
        switch (axis) {
            case "x" -> {
                ny = y * cos - z * sin;
                nz = y * sin + z * cos;
            }
            case "y" -> {
                nx = x * cos + z * sin;
                nz = -x * sin + z * cos;
            }
            case "z" -> {
                nx = x * cos - y * sin;
                ny = x * sin + y * cos;
            }
            default -> {
                return;
            }
        }
        vector[0] = nx + origin[0];
        vector[1] = ny + origin[1];
        vector[2] = nz + origin[2];
    }

    private void scale(double[][] points, double factor) {
        if (factor == 1) return;
        for (double[] point : points) {
            for (int axis = 0; axis < 3; axis++) point[axis] = CENTER[axis] + (point[axis] - CENTER[axis]) * factor;
        }
    }

    private double[][] project(double[][] points) {
        double[][] screen = new double[points.length][2];
        for (int i = 0; i < points.length; i++) {
            double[] point = points[i];
            screen[i][0] = (point[0] - point[2]) * COS30;
            screen[i][1] = (point[0] + point[2]) * SCREEN_Y - point[1];
        }
        return screen;
    }

    private double screenArea(double[][] points) {
        double sum = 0;
        for (int i = 0; i < points.length; i++) {
            double[] a = points[i];
            double[] b = points[(i + 1) % points.length];
            sum += a[0] * b[1] - b[0] * a[1];
        }
        return sum / 2;
    }

    private double[] vertexDepth(double[][] points) {
        double[] depth = new double[points.length];
        for (int i = 0; i < points.length; i++) {
            depth[i] = points[i][0] + points[i][1] + points[i][2];
        }
        return depth;
    }

    private double averageDepth(double[][] points) {
        double sum = 0;
        for (double[] point : points) sum += point[0] + point[1] + point[2];
        return sum / points.length;
    }

    private float shade(double[] normal) {
        double length = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
        if (length < 1e-6) return 1;
        double dot = (normal[0] * LIGHT_X + normal[1] * LIGHT_Y + normal[2] * LIGHT_Z) / length;
        double value = AMBIENT + Math.max(0, dot);
        return (float) Math.max(MIN_LIGHT, Math.min(1, value));
    }

    private double[][] facePoints(Element element, String key) {
        double[] f = element.from();
        double[] t = element.to();
        return switch (key) {
            case "up" -> new double[][]{{f[0], t[1], f[2]}, {t[0], t[1], f[2]}, {t[0], t[1], t[2]}, {f[0], t[1], t[2]}};
            case "down" -> new double[][]{{f[0], f[1], t[2]}, {t[0], f[1], t[2]}, {t[0], f[1], f[2]}, {f[0], f[1], f[2]}};
            case "north" -> new double[][]{{t[0], t[1], f[2]}, {f[0], t[1], f[2]}, {f[0], f[1], f[2]}, {t[0], f[1], f[2]}};
            case "south" -> new double[][]{{f[0], t[1], t[2]}, {t[0], t[1], t[2]}, {t[0], f[1], t[2]}, {f[0], f[1], t[2]}};
            case "east" -> new double[][]{{t[0], t[1], t[2]}, {t[0], t[1], f[2]}, {t[0], f[1], f[2]}, {t[0], f[1], t[2]}};
            default -> new double[][]{{f[0], t[1], f[2]}, {f[0], t[1], t[2]}, {f[0], f[1], t[2]}, {f[0], f[1], f[2]}};
        };
    }

    private double[] baseNormal(String key) {
        return switch (key) {
            case "up" -> new double[]{0, 1, 0};
            case "down" -> new double[]{0, -1, 0};
            case "east" -> new double[]{1, 0, 0};
            case "west" -> new double[]{-1, 0, 0};
            case "south" -> new double[]{0, 0, 1};
            default -> new double[]{0, 0, -1};
        };
    }

    // ---------------------------------------------------------------- 染色与透明

    /** 旗帜按颜色名取染料色，旗面（tintindex=0）乘上该颜色。 */
    private int bannerTint(String path) {
        if (!path.endsWith("_banner") && !path.equals("banner")) return 0;
        if (path.equals("banner")) return 0xF9FFFE;
        String color = path.substring(0, path.length() - "_banner".length());
        if (color.endsWith("_wall")) color = color.substring(0, color.length() - "_wall".length());
        return DYE_COLORS.getOrDefault(color, 0xF9FFFE);
    }

    private String tintFamily(String path) {
        String name = path.toLowerCase(Locale.ROOT);
        if (name.contains("pale_oak")) return null;
        if (name.contains("leaves") || name.contains("vine") || name.contains("bamboo")
                || name.contains("leaf_litter")) return "foliage";
        if (name.contains("cauldron") || name.contains("water")) return "water";
        if (name.contains("grass") || name.contains("fern") || name.contains("lily")
                || name.contains("flower") || name.contains("potted_") || name.contains("bush")) return "grass";
        return null;
    }

    /** 只有灰阶贴图才应用生物群系染色，避免把樱花树叶之类的彩色贴图染成绿色。 */
    private int tintColor(int tintIndex, String family, TextureStats textureStats) {
        if (tintIndex < 0 || family == null || !textureStats.grayscale()) return 0xFFFFFF;
        return switch (family) {
            case "foliage" -> FOLIAGE_TINT;
            case "water" -> WATER_TINT;
            default -> GRASS_TINT;
        };
    }

    /** 玻璃、玻璃板等镂空贴图追加一层淡色底，避免图标在白底上只剩几条线。 */
    private double fillAlpha(String path, TextureStats textureStats) {
        String name = path.toLowerCase(Locale.ROOT);
        if (!name.contains("glass") || textureStats.translucent()) return 0;
        if (textureStats.opaqueRatio() > 0.6) return 0;
        return 0.18;
    }

    private int fillColor(String path, TextureStats textureStats) {
        String name = path.toLowerCase(Locale.ROOT);
        if (name.contains("water")) return WATER_TINT;
        int average = textureStats.average();
        int red = (average >> 16) & 0xFF;
        int green = (average >> 8) & 0xFF;
        int blue = average & 0xFF;
        red = Math.min(255, (red * 9 + 255 * 1) / 10);
        green = Math.min(255, (green * 9 + 255 * 1) / 10);
        blue = Math.min(255, (blue * 9 + 255 * 1) / 10);
        return (red << 16) | (green << 8) | blue;
    }

    private TextureStats stats(ZipFile zip, String texture) {
        TextureStats cached = stats.get(texture);
        if (cached != null) return cached;
        BufferedImage image = image(zip, textureFile(texture));
        TextureStats result = new TextureStats(0xFFFFFF, 0, false, false);
        if (image != null) {
            int[] data = pixels(zip, texture);
            int width = image.getWidth();
            int height = image.getHeight();
            int step = Math.max(1, Math.min(width, height) / 32);
            long red = 0;
            long green = 0;
            long blue = 0;
            double saturation = 0;
            int sampled = 0;
            int opaque = 0;
            int visible = 0;
            int translucent = 0;
            for (int y = 0; y < height; y += step) {
                for (int x = 0; x < width; x += step) {
                    int argb = data[y * width + x];
                    int alpha = (argb >>> 24) & 0xFF;
                    sampled++;
                    if (alpha <= 6) continue;
                    visible++;
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    if (alpha < 245) translucent++;
                    else opaque++;
                    red += r;
                    green += g;
                    blue += b;
                    int max = Math.max(r, Math.max(g, b));
                    int min = Math.min(r, Math.min(g, b));
                    if (max > 0) saturation += (double) (max - min) / max;
                }
            }
            int average = visible == 0
                    ? 0xFFFFFF
                    : ((int) (red / visible) << 16) | ((int) (green / visible) << 8) | (int) (blue / visible);
            boolean grayscale = visible > 0 && saturation / visible < 0.10;
            result = new TextureStats(average, sampled == 0 ? 0 : (double) opaque / sampled,
                    translucent > Math.max(1, sampled / 50), grayscale);
        }
        stats.put(texture, result);
        return result;
    }

    // ---------------------------------------------------------------- 光栅化

    private BufferedImage rasterize(ZipFile zip, List<Quad> quads) {
        int side = SIZE * SS;
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Quad quad : quads) {
            for (double[] point : quad.points()) {
                minX = Math.min(minX, point[0]);
                maxX = Math.max(maxX, point[0]);
                minY = Math.min(minY, point[1]);
                maxY = Math.max(maxY, point[1]);
            }
        }
        // 固定世界比例：16³ 方块（经 GUI 0.625 缩放）恰好占满画布高度，
        // 投影原点固定在画布中心，因此低矮方块自然落在底部基线上。
        double scale = PX_PER_UNIT * SS;
        double limit = (side - MARGIN * 2 * SS) / 2.0;
        double offsetX = side / 2.0;
        double offsetY = side / 2.0 - REFERENCE_CENTER_Y * scale;
        double pad = MARGIN * SS;
        double spanX = Math.max(1e-6, maxX - minX);
        double spanY = Math.max(1e-6, maxY - minY);
        double fit = Math.min(limit * 2 / spanX, limit * 2 / spanY);
        boolean overflow = offsetX + minX * scale < pad || offsetX + maxX * scale > side - pad
                || offsetY + minY * scale < pad || offsetY + maxY * scale > side - pad;
        if (overflow) {
            // 超出单方块取景框（床、旗帜、盆栽等）：按内容自适应并居中。
            scale = Math.min(scale, fit);
            offsetX = side / 2.0 - (minX + maxX) / 2 * scale;
            offsetY = side / 2.0 - (minY + maxY) / 2 * scale;
        }

        double[][][] screen = new double[quads.size()][4][2];
        for (int q = 0; q < quads.size(); q++) {
            Quad quad = quads.get(q);
            for (int i = 0; i < 4; i++) {
                screen[q][i][0] = offsetX + quad.points()[i][0] * scale;
                screen[q][i][1] = offsetY + quad.points()[i][1] * scale;
            }
        }

        float[] depthBuffer = new float[side * side];
        Arrays.fill(depthBuffer, -Float.MAX_VALUE);
        float[] red = new float[side * side];
        float[] green = new float[side * side];
        float[] blue = new float[side * side];
        float[] alpha = new float[side * side];

        for (int q = 0; q < quads.size(); q++) {
            Quad quad = quads.get(q);
            if (quad.translucent()) continue;
            drawQuad(zip, quads.get(q), screen[q], side, depthBuffer, red, green, blue, alpha, false);
        }

        Integer[] order = new Integer[quads.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingDouble(index -> quads.get(index).sortDepth()));
        for (int index : order) {
            Quad quad = quads.get(index);
            if (quad.fillAlpha() > 0) {
                drawFill(quad, screen[index], side, depthBuffer, red, green, blue, alpha);
            }
            if (!quad.translucent()) continue;
            drawQuad(zip, quad, screen[index], side, depthBuffer, red, green, blue, alpha, true);
        }

        return downsample(side, red, green, blue, alpha);
    }

    private void drawQuad(ZipFile zip, Quad quad, double[][] screen, int side, float[] depthBuffer,
                          float[] red, float[] green, float[] blue, float[] alpha, boolean blended) {
        BufferedImage image = image(zip, textureFile(quad.texture()));
        if (image == null) return;
        int[] data = pixels(zip, quad.texture());
        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();
        int tint = quad.tint();
        double tintRed = ((tint >> 16) & 0xFF) / 255.0;
        double tintGreen = ((tint >> 8) & 0xFF) / 255.0;
        double tintBlue = (tint & 0xFF) / 255.0;
        double shade = quad.shade();
        double[] sa = {0, 0};
        for (int triangle = 0; triangle < 2; triangle++) {
            int a = 0;
            int b = triangle == 0 ? 1 : 2;
            int c = triangle == 0 ? 2 : 3;
            double[] sb = triangle == 0 ? new double[]{1, 0} : new double[]{1, 1};
            double[] sc = triangle == 0 ? new double[]{1, 1} : new double[]{0, 1};
            rasterTriangle(screen, quad, a, b, c, sa, sb, sc, data, imageWidth, imageHeight,
                    tintRed, tintGreen, tintBlue, shade, blended, side, depthBuffer, red, green, blue, alpha);
        }
    }

    private void drawFill(Quad quad, double[][] screen, int side, float[] depthBuffer,
                          float[] red, float[] green, float[] blue, float[] alpha) {
        int fill = quad.fillColor();
        // 玻璃底色代表透射光，不随表面明暗一起压暗，否则玻璃板内侧会发黑。
        double shade = 1.0;
        double fr = ((fill >> 16) & 0xFF) / 255.0 * shade;
        double fg = ((fill >> 8) & 0xFF) / 255.0 * shade;
        double fb = (fill & 0xFF) / 255.0 * shade;
        double fa = quad.fillAlpha();
        for (int triangle = 0; triangle < 2; triangle++) {
            int a = 0;
            int b = triangle == 0 ? 1 : 2;
            int c = triangle == 0 ? 2 : 3;
            double x0 = screen[a][0];
            double y0 = screen[a][1];
            double x1 = screen[b][0];
            double y1 = screen[b][1];
            double x2 = screen[c][0];
            double y2 = screen[c][1];
            double area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
            if (Math.abs(area) < 1e-9) continue;
            int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            int maxX = Math.min(side - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
            int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            int maxY = Math.min(side - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
            for (int py = minY; py <= maxY; py++) {
                for (int px = minX; px <= maxX; px++) {
                    double cx = px + 0.5;
                    double cy = py + 0.5;
                    double w0 = (x2 - x1) * (cy - y1) - (y2 - y1) * (cx - x1);
                    double w1 = (x0 - x2) * (cy - y2) - (y0 - y2) * (cx - x2);
                    double w2 = (x1 - x0) * (cy - y0) - (y1 - y0) * (cx - x0);
                    if (area > 0 ? (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6)
                            : (w0 > 1e-6 || w1 > 1e-6 || w2 > 1e-6)) continue;
                    double depth = (w0 * quad.depth()[a] + w1 * quad.depth()[b] + w2 * quad.depth()[c]) / area;
                    int index = py * side + px;
                    if (depth < depthBuffer[index] - 1e-4) continue;
                    alpha[index] = (float) (fa + alpha[index] * (1 - fa));
                    red[index] = (float) (fr * fa + red[index] * (1 - fa));
                    green[index] = (float) (fg * fa + green[index] * (1 - fa));
                    blue[index] = (float) (fb * fa + blue[index] * (1 - fa));
                }
            }
        }
    }

    private void rasterTriangle(double[][] screen, Quad quad, int a, int b, int c,
                                double[] sa, double[] sb, double[] sc,
                                int[] data, int imageWidth, int imageHeight,
                                double tintRed, double tintGreen, double tintBlue, double shade,
                                boolean blended, int side, float[] depthBuffer,
                                float[] red, float[] green, float[] blue, float[] alpha) {
        double[] p0 = screen[a];
        double[] p1 = screen[b];
        double[] p2 = screen[c];
        double area = (p1[0] - p0[0]) * (p2[1] - p0[1]) - (p2[0] - p0[0]) * (p1[1] - p0[1]);
        if (Math.abs(area) < 1e-9) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(p0[0], Math.min(p1[0], p2[0]))));
        int maxX = Math.min(side - 1, (int) Math.ceil(Math.max(p0[0], Math.max(p1[0], p2[0]))));
        int minY = Math.max(0, (int) Math.floor(Math.min(p0[1], Math.min(p1[1], p2[1]))));
        int maxY = Math.min(side - 1, (int) Math.ceil(Math.max(p0[1], Math.max(p1[1], p2[1]))));
        double[] uv = quad.uv();
        for (int py = minY; py <= maxY; py++) {
            for (int px = minX; px <= maxX; px++) {
                double cx = px + 0.5;
                double cy = py + 0.5;
                double w0 = (p2[0] - p1[0]) * (cy - p1[1]) - (p2[1] - p1[1]) * (cx - p1[0]);
                double w1 = (p0[0] - p2[0]) * (cy - p2[1]) - (p0[1] - p2[1]) * (cx - p2[0]);
                double w2 = (p1[0] - p0[0]) * (cy - p0[1]) - (p1[1] - p0[1]) * (cx - p0[0]);
                if (area > 0 ? (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6)
                        : (w0 > 1e-6 || w1 > 1e-6 || w2 > 1e-6)) continue;
                double l0 = w0 / area;
                double l1 = w1 / area;
                double l2 = w2 / area;
                double depth = l0 * quad.depth()[a] + l1 * quad.depth()[b] + l2 * quad.depth()[c];
                int index = py * side + px;
                if (depth < depthBuffer[index] - 1e-4) continue;
                double s = l0 * sa[0] + l1 * sb[0] + l2 * sc[0];
                double t = l0 * sa[1] + l1 * sb[1] + l2 * sc[1];
                double sv = s;
                double tv = t;
                switch (quad.uvRotation()) {
                    case 90 -> {
                        sv = t;
                        tv = 1 - s;
                    }
                    case 180 -> {
                        sv = 1 - s;
                        tv = 1 - t;
                    }
                    case 270 -> {
                        sv = 1 - t;
                        tv = s;
                    }
                    default -> {
                    }
                }
                double u = uv[0] + sv * (uv[2] - uv[0]);
                double v = uv[1] + tv * (uv[3] - uv[1]);
                int tx = (int) Math.floor(u * imageWidth / 16.0);
                int ty = (int) Math.floor(v * imageHeight / 16.0);
                tx = ((tx % imageWidth) + imageWidth) % imageWidth;
                ty = ((ty % imageHeight) + imageHeight) % imageHeight;
                int argb = data[ty * imageWidth + tx];
                double sourceAlpha = ((argb >>> 24) & 0xFF) / 255.0;
                if (sourceAlpha <= 0.02) continue;
                if (blended) {
                    if (sourceAlpha > 0.99) sourceAlpha = 1;
                } else if (sourceAlpha < 0.1) {
                    continue;
                }
                double r = ((argb >> 16) & 0xFF) / 255.0 * tintRed * shade;
                double g = ((argb >> 8) & 0xFF) / 255.0 * tintGreen * shade;
                double blueChannel = (argb & 0xFF) / 255.0 * tintBlue * shade;
                if (blended) {
                    alpha[index] = (float) (sourceAlpha + alpha[index] * (1 - sourceAlpha));
                    red[index] = (float) (r * sourceAlpha + red[index] * (1 - sourceAlpha));
                    green[index] = (float) (g * sourceAlpha + green[index] * (1 - sourceAlpha));
                    blue[index] = (float) (blueChannel * sourceAlpha + blue[index] * (1 - sourceAlpha));
                } else {
                    depthBuffer[index] = (float) depth;
                    alpha[index] = 1;
                    red[index] = (float) r;
                    green[index] = (float) g;
                    blue[index] = (float) blueChannel;
                }
            }
        }
    }

    private BufferedImage downsample(int side, float[] red, float[] green, float[] blue, float[] alpha) {
        BufferedImage output = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        int[] argb = new int[SIZE * SIZE];
        double samples = SS * SS;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double r = 0;
                double g = 0;
                double b = 0;
                double a = 0;
                for (int sy = 0; sy < SS; sy++) {
                    int row = (y * SS + sy) * side + x * SS;
                    for (int sx = 0; sx < SS; sx++) {
                        r += red[row + sx];
                        g += green[row + sx];
                        b += blue[row + sx];
                        a += alpha[row + sx];
                    }
                }
                double outAlpha = a / samples;
                if (outAlpha < 1e-4) {
                    argb[y * SIZE + x] = 0;
                    continue;
                }
                int cr = clampChannel(r / a);
                int cg = clampChannel(g / a);
                int cb = clampChannel(b / a);
                int ca = clampChannel(outAlpha);
                argb[y * SIZE + x] = (ca << 24) | (cr << 16) | (cg << 8) | cb;
            }
        }
        output.setRGB(0, 0, SIZE, SIZE, argb, 0, SIZE);
        return output;
    }

    private int clampChannel(double value) {
        int channel = (int) Math.round(value * 255);
        return Math.max(0, Math.min(255, channel));
    }

    // ---------------------------------------------------------------- 平面回退

    private BufferedImage flatItem(ZipFile zip, String path, String kind) {
        BufferedImage composed = flatFromDefinition(zip, path);
        if (composed != null) {
            ItemSpec spec = itemSpec(zip, path);
            boolean tinted = spec != null && spec.tints() != null && spec.tints().length > 0 && spec.tints()[0] != 0
                    && (spec.tints()[0] & 0xFFFFFF) != 0xFFFFFF;
            BufferedImage flat = flat(composed);
            return tinted ? flat : familyTint(flat, composed, path, kind);
        }
        BufferedImage image = flatSprite(zip, path, kind);
        if (image == null && path.contains("_wall_")) {
            // 墙上的挂牌/告示牌没有单独物品贴图，回退到对应物品的平面图标。
            image = flatSprite(zip, path.replace("_wall_", "_"), "item");
        }
        if (image == null && path.startsWith("wall_")) {
            image = flatSprite(zip, path.substring("wall_".length()), "item");
        }
        if (image == null) return null;
        return familyTint(flat(image), image, path, kind);
    }

    /** 方块平面图标按群系染色（草、蕨、藤蔓、睡莲等贴图本身是灰阶的）。 */
    private BufferedImage familyTint(BufferedImage flat, BufferedImage source, String path, String kind) {
        String family = "block".equals(kind) ? tintFamily(path) : null;
        if ("water".equals(family)) family = null;
        if (family == null) return flat;
        int tint = flatTint(family, source);
        return tint == 0xFFFFFF ? flat : tintImage(flat, tint);
    }

    /** 旧版本（1.12 及更早）没有物品定义时，少数平面物品的贴图组合。 */
    private static final Map<String, String[]> LEGACY_FLAT_LAYERS = Map.of(
            "potion", new String[]{"items/potion_overlay", "items/potion_bottle_drinkable"},
            "splash_potion", new String[]{"items/potion_overlay", "items/potion_bottle_splash"},
            "lingering_potion", new String[]{"items/potion_overlay", "items/potion_bottle_lingering"},
            "empty_potion", new String[]{"items/potion_bottle_empty"},
            "dye_powder", new String[]{"items/dye_powder_black"});

    /** 按物品定义把 layer0、layer1… 依次叠合并按 tints 染色，返回贴图分辨率的合成图。 */
    private BufferedImage flatFromDefinition(ZipFile zip, String path) {
        ItemSpec spec = itemSpec(zip, path);
        ModelData data;
        int[] tints = null;
        if (spec != null) {
            data = loadModel(zip, spec.model());
            tints = spec.tints();
        } else {
            // 1.20 及更早版本没有 items 定义：直接读取 item/<path> 模型，平面模型按图层叠合并处理药水类默认染色。
            ModelData legacy = loadModel(zip, "item/" + path);
            if (legacy != null && !legacy.elements().isEmpty()) return null;
            if (legacy == null || !legacy.textures().containsKey("layer0")) {
                String[] hardcoded = LEGACY_FLAT_LAYERS.get(path);
                if (hardcoded == null) return null;
                Map<String, String> textures = new LinkedHashMap<>();
                for (int index = 0; index < hardcoded.length; index++) {
                    textures.put("layer" + index, hardcoded[index]);
                }
                legacy = new ModelData(textures, List.of(), new double[]{30, 225, 0}, 0.625,
                        new double[]{0, 0, 0}, 0, 0, 0, 0);
            }
            data = legacy;
            if (path.equals("potion") || path.equals("splash_potion") || path.equals("lingering_potion")
                    || path.equals("tipped_arrow")) {
                tints = new int[]{0xFF385DC6};
            }
        }
        if (data == null || !data.elements().isEmpty()) return null;
        List<String> layers = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            String value = data.textures().get("layer" + index);
            if (value == null) break;
            String texture = resolveTexture(data.textures(), value);
            if (texture == null) break;
            layers.add(texture);
        }
        if (layers.isEmpty()) return null;
        BufferedImage first = image(zip, textureFile(layers.get(0)));
        if (first == null) return null;
        int width = first.getWidth();
        int height = first.getHeight();
        int[] out = new int[width * height];
        for (int layer = 0; layer < layers.size(); layer++) {
            BufferedImage image = image(zip, textureFile(layers.get(layer)));
            if (image == null) continue;
            int lw = image.getWidth();
            int lh = image.getHeight();
            int[] src = readPixels(image);
            int tint = tints != null && layer < tints.length ? tints[layer] : 0;
            boolean tinted = tint != 0 && (tint & 0xFFFFFF) != 0xFFFFFF;
            double tr = tinted ? ((tint >> 16) & 0xFF) / 255.0 : 1;
            double tg = tinted ? ((tint >> 8) & 0xFF) / 255.0 : 1;
            double tb = tinted ? (tint & 0xFF) / 255.0 : 1;
            for (int y = 0; y < height; y++) {
                int sy = Math.min(lh - 1, y * lh / height);
                for (int x = 0; x < width; x++) {
                    int sx = Math.min(lw - 1, x * lw / width);
                    int argb = src[sy * lw + sx];
                    int sa = (argb >>> 24) & 0xFF;
                    if (sa == 0) continue;
                    double sr = (argb >> 16) & 0xFF;
                    double sg = (argb >> 8) & 0xFF;
                    double sb = argb & 0xFF;
                    if (tinted) {
                        sr *= tr;
                        sg *= tg;
                        sb *= tb;
                    }
                    int index = y * width + x;
                    int dst = out[index];
                    int da = (dst >>> 24) & 0xFF;
                    if (da == 0) {
                        out[index] = (sa << 24) | ((int) Math.round(sr) << 16)
                                | ((int) Math.round(sg) << 8) | (int) Math.round(sb);
                        continue;
                    }
                    double fa = sa / 255.0;
                    double fb = da / 255.0 * (1 - fa);
                    double oa = fa + fb;
                    if (oa <= 0) continue;
                    int or = (int) Math.round((sr * fa + ((dst >> 16) & 0xFF) * fb) / oa);
                    int og = (int) Math.round((sg * fa + ((dst >> 8) & 0xFF) * fb) / oa);
                    int ob = (int) Math.round((sb * fa + (dst & 0xFF) * fb) / oa);
                    out[index] = ((int) Math.round(oa * 255) << 24) | (or << 16) | (og << 8) | ob;
                }
            }
        }
        BufferedImage composed = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        composed.setRGB(0, 0, width, height, out, 0, width);
        return composed;
    }

    private BufferedImage flatSprite(ZipFile zip, String path, String kind) {
        BufferedImage image = null;
        if (path.equals("fire")) {
            image = image(zip, "assets/minecraft/textures/block/fire_0.png");
            if (image == null) image = image(zip, "assets/minecraft/textures/blocks/fire_layer_0.png");
        }
        if (path.equals("soul_fire")) {
            image = image(zip, "assets/minecraft/textures/block/soul_fire_0.png");
            if (image == null) image = image(zip, "assets/minecraft/textures/blocks/soul_fire_layer_0.png");
        }
        if (image == null && "item".equals(kind)) image = itemSprite(zip, path);
        if (image == null) {
            String alias = legacyAlias(path);
            if (alias != null) {
                image = image(zip, "assets/minecraft/textures/item/" + alias + ".png");
                if (image == null) image = itemSprite(zip, alias);
                if (image == null) image = image(zip, "assets/minecraft/textures/items/" + alias + ".png");
                if (image == null) image = image(zip, "assets/minecraft/textures/blocks/" + alias + ".png");
                if (image == null) image = image(zip, "assets/minecraft/textures/item/" + alias + "_00.png");
                String oldName = legacyResourceName(alias);
                if (image == null && oldName != null) {
                    image = itemSprite(zip, oldName);
                    if (image == null) image = image(zip, "assets/minecraft/textures/items/" + oldName + ".png");
                    if (image == null) image = image(zip, "assets/minecraft/textures/blocks/" + oldName + ".png");
                }
            }
        }
        if (image == null) image = image(zip, "assets/minecraft/textures/item/" + path + ".png");
        if (image == null) image = itemSprite(zip, path);
        if (image == null) image = image(zip, "assets/minecraft/textures/block/" + path + ".png");
        // 1.12 及更早版本的贴图目录为 textures/blocks 与 textures/items。
        if (image == null) image = image(zip, "assets/minecraft/textures/items/" + path + ".png");
        if (image == null) image = image(zip, "assets/minecraft/textures/blocks/" + path + ".png");
        if (image == null && path.equals("shield")) image = shieldIcon(zip);
        if (image == null) image = image(zip, "assets/minecraft/textures/item/" + path + "_00.png");
        return image;
    }

    /** 旧版本（1.8~1.12）语言键名与现代资源名的特殊对应关系。 */
    private static final Map<String, String> LEGACY_EXTRA = Map.ofEntries(
            Map.entry("clay_hardened", "terracotta"), Map.entry("clay_hardened_stained", "white_terracotta"),
            Map.entry("cloth", "white_wool"), Map.entry("wool_carpet", "white_carpet"),
            Map.entry("cobble_wall", "cobblestone_wall"), Map.entry("fence_iron", "iron_bars"),
            Map.entry("thin_glass", "glass_pane"), Map.entry("thin_stained_glass", "white_stained_glass_pane"),
            Map.entry("deadbush", "dead_bush"), Map.entry("hellrock", "netherrack"), Map.entry("hellsand", "soul_sand"),
            Map.entry("lightgem", "glowstone"), Map.entry("ice_packed", "packed_ice"), Map.entry("white_stone", "end_stone"),
            Map.entry("mycel", "mycelium"), Map.entry("mob_spawner", "spawner"), Map.entry("monster_stone_egg", "infested_stone"),
            Map.entry("piston_base", "piston"), Map.entry("piston_sticky_base", "sticky_piston"),
            Map.entry("not_gate", "redstone_torch"), Map.entry("redstone_light", "redstone_lamp"),
            Map.entry("redstone_dust", "redstone"), Map.entry("trip_wire", "string"), Map.entry("trip_wire_source", "tripwire_hook"),
            Map.entry("litpumpkin", "jack_o_lantern"), Map.entry("music_block", "note_block"), Map.entry("chest_trap", "trapped_chest"),
            Map.entry("nether_stalk", "nether_wart"), Map.entry("nether_stalk_seeds", "nether_wart"),
            Map.entry("nether_fence", "nether_brick_fence"), Map.entry("stone_moss", "mossy_cobblestone"),
            Map.entry("stonebricksmooth", "stone_bricks"), Map.entry("stone_slab2", "red_sandstone_slab"),
            Map.entry("wood", "oak_planks"), Map.entry("wood_slab", "oak_slab"), Map.entry("stairs_wood", "oak_stairs"),
            Map.entry("sand_stone", "sandstone"), Map.entry("red_sand_stone", "red_sandstone"),
            Map.entry("stairs_stone", "cobblestone_stairs"), Map.entry("stairs_stone_brick_smooth", "stone_brick_stairs"),
            Map.entry("stairs_sand_stone", "sandstone_stairs"), Map.entry("stairs_red_sand_stone", "red_sandstone_stairs"),
            Map.entry("stairs_brick", "brick_stairs"), Map.entry("stairs_nether_brick", "nether_brick_stairs"),
            Map.entry("stairs_quartz", "quartz_stairs"), Map.entry("stairs_purpur", "purpur_stairs"),
            Map.entry("door_wood", "oak_door"),
            Map.entry("pressure_plate_stone", "stone_pressure_plate"), Map.entry("pressure_plate_wood", "oak_pressure_plate"),
            Map.entry("weighted_plate_light", "light_weighted_pressure_plate"), Map.entry("weighted_plate_heavy", "heavy_weighted_pressure_plate"),
            Map.entry("button", "stone_button"), Map.entry("flower1", "poppy"), Map.entry("flower2", "blue_orchid"),
            Map.entry("red_nether_brick", "red_nether_bricks"), Map.entry("grass_path", "dirt_path"),
            Map.entry("crops", "wheat"), Map.entry("beetroots", "beetroot"), Map.entry("potatoes", "potato"),
            Map.entry("carrots", "carrot"),
            Map.entry("apple_gold", "golden_apple"), Map.entry("carrot_golden", "golden_carrot"),
            Map.entry("beef_cooked", "cooked_beef"), Map.entry("beef_raw", "beef"),
            Map.entry("chicken_cooked", "cooked_chicken"), Map.entry("chicken_raw", "chicken"),
            Map.entry("mutton_cooked", "cooked_mutton"), Map.entry("mutton_raw", "mutton"),
            Map.entry("rabbit_cooked", "cooked_rabbit"), Map.entry("rabbit_raw", "rabbit"),
            Map.entry("porkchop_cooked", "cooked_porkchop"), Map.entry("porkchop_raw", "porkchop"),
            Map.entry("potato_baked", "baked_potato"), Map.entry("potato_poisonous", "poisonous_potato"),
            Map.entry("chorus_fruit_popped", "popped_chorus_fruit"),
            Map.entry("ingot_iron", "iron_ingot"), Map.entry("ingot_gold", "gold_ingot"),
            Map.entry("bucket_water", "water_bucket"), Map.entry("bucket_lava", "lava_bucket"),
            Map.entry("leash", "lead"), Map.entry("milk", "milk_bucket"), Map.entry("netherquartz", "quartz"),
            Map.entry("slimeball", "slime_ball"), Map.entry("sulphur", "gunpowder"), Map.entry("frame", "item_frame"),
            Map.entry("empty_map", "map"), Map.entry("empty_potion", "potion"), Map.entry("exp_bottle", "experience_bottle"),
            Map.entry("eye_of_ender", "ender_eye"), Map.entry("writing_book", "writable_book"),
            Map.entry("fireworks_charge", "firework_star"), Map.entry("diode", "repeater"),
            Map.entry("totem", "totem_of_undying"), Map.entry("yellow_dust", "glowstone_dust"),
            Map.entry("dye_powder", "ink_sac"), Map.entry("seeds", "wheat_seeds"), Map.entry("seeds_melon", "melon_seeds"),
            Map.entry("seeds_pumpkin", "pumpkin_seeds"), Map.entry("record", "music_disc_13"),
            Map.entry("horsearmormetal", "iron_horse_armor"), Map.entry("horsearmorgold", "golden_horse_armor"),
            Map.entry("horsearmordiamond", "diamond_horse_armor"),
            Map.entry("minecart_chest", "chest_minecart"), Map.entry("minecart_furnace", "furnace_minecart"),
            Map.entry("minecart_hopper", "hopper_minecart"), Map.entry("minecart_tnt", "tnt_minecart"),
            Map.entry("minecart_command_block", "command_block_minecart"));

    static String legacyAlias(String path) {
        String known = switch (path) {
            case "scute" -> "turtle_scute";
            case "sign" -> "oak_sign";
            case "smithing_template" -> "netherite_upgrade_smithing_template";
            case "harness" -> "white_harness";
            case "lodestone_compass" -> "compass";
            case "redstone_wire" -> "redstone";
            case "tripwire" -> "string";
            case "chain" -> "iron_chain";
            case "grass" -> "short_grass";
            case "potted_azalea_bush" -> "azalea";
            case "potted_flowering_azalea_bush" -> "flowering_azalea";
            case "abandoned_campsite_map" -> "abandoned_camp_map";
            case "ancient_city_map" -> "buried_ancient_city_map";
            case "jungle_explorer_map" -> "jungle_pyramid_map";
            case "mineshaft_map" -> "buried_mineshaft_map";
            case "ocean_explorer_map" -> "ocean_monument_map";
            case "swamp_explorer_map" -> "swamp_hut_map";
            case "trial_explorer_map" -> "buried_trial_chambers_map";
            case "woodland_explorer_map" -> "woodland_mansion_map";
            default -> {
                if (path.endsWith("_pottery_shard")) {
                    yield path.substring(0, path.length() - "_pottery_shard".length()) + "_pottery_sherd";
                }
                if (path.startsWith("pottery_shard_")) {
                    yield path.substring("pottery_shard_".length()) + "_pottery_sherd";
                }
                yield null;
            }
        };
        if (known != null) return known;
        String extra = LEGACY_EXTRA.get(path);
        if (extra != null) return extra;
        String derived = deriveLegacyAlias(path);
        if (derived != null) return derived;
        String oldAlias = RenderAssets.LEGACY_ALIASES.get(path);
        return oldAlias != null ? oldAlias.toLowerCase(Locale.ROOT) : null;
    }

    /** 旧版本命名规律：前缀类别倒装（ore_gold → gold_ore）、工具/装备材料倒装（shovel_iron → iron_shovel）等。 */
    private static String deriveLegacyAlias(String path) {
        String[] parts = path.split("_");
        List<String> candidates = new ArrayList<>();
        if (parts.length >= 2) {
            String joined = String.join("_", java.util.Arrays.copyOfRange(parts, 1, parts.length));
            if (parts[0].equals("block") || parts[0].equals("ore")) candidates.add(joined + "_" + parts[0]);
            if (parts[0].equals("stairs") && parts[1].equals("wood") && parts.length >= 3) {
                candidates.add(String.join("_", java.util.Arrays.copyOfRange(parts, 2, parts.length)) + "_stairs");
            }
            if (parts[0].equals("door") && parts.length == 2) candidates.add(parts[1] + "_door");
            if (parts[0].equals("shulker") && parts[1].equals("box") && parts.length >= 3) {
                candidates.add(colorName(String.join("_", java.util.Arrays.copyOfRange(parts, 2, parts.length))) + "_shulker_box");
            }
            if (parts[0].equals("glazed") && parts[1].equals("terracotta") && parts.length >= 3) {
                candidates.add(colorName(String.join("_", java.util.Arrays.copyOfRange(parts, 2, parts.length))) + "_glazed_terracotta");
            }
            String tool = switch (parts[0]) {
                case "shovel", "pickaxe", "sword", "hoe", "helmet", "chestplate", "leggings", "boots" -> parts[0];
                case "hatchet" -> "axe";
                default -> null;
            };
            if (tool != null && parts.length == 2) candidates.add(materialName(parts[1]) + "_" + tool);
        }
        for (String candidate : candidates) {
            if (McAssetsIndex.hasItem(candidate.toUpperCase(Locale.ROOT))) return candidate;
        }
        return null;
    }

    /** 现代资源名在 1.12 及更早版本里使用的旧文件名（如 oak_pressure_plate → wooden_pressure_plate）。 */
    private static String legacyResourceName(String name) {
        return switch (name) {
            case "note_block" -> "noteblock";
            case "jack_o_lantern" -> "lit_pumpkin";
            case "cobblestone_stairs" -> "stone_stairs";
            case "oak_pressure_plate" -> "wooden_pressure_plate";
            case "oak_button" -> "wooden_button";
            case "oak_door" -> "wooden_door";
            case "oak_trapdoor" -> "trapdoor";
            case "oak_fence" -> "fence";
            case "oak_fence_gate" -> "fence_gate";
            case "stone_bricks" -> "stonebrick";
            case "terracotta" -> "hardened_clay";
            case "white_terracotta" -> "white_stained_hardened_clay";
            case "infested_stone" -> "stone_monster_egg";
            default -> {
                if (name.startsWith("music_disc_")) yield "record_" + name.substring("music_disc_".length());
                if (name.endsWith("_terracotta") && !name.equals("terracotta")) {
                    yield name.substring(0, name.length() - "_terracotta".length()) + "_stained_hardened_clay";
                }
                yield null;
            }
        };
    }

    private static String materialName(String material) {
        return switch (material) {
            case "wood" -> "wooden";
            case "gold" -> "golden";
            case "cloth" -> "leather";
            case "chain" -> "chainmail";
            default -> material;
        };
    }

    private static String colorName(String color) {
        return color.equals("silver") ? "light_gray" : color;
    }

    /** 盾牌的物品图标取实体贴图中盾面的那一块（其余是背面与把手）。 */
    private BufferedImage shieldIcon(ZipFile zip) {
        BufferedImage sheet = image(zip, "assets/minecraft/textures/entity/shield_base_nopattern.png");
        if (sheet == null || sheet.getWidth() < 14 || sheet.getHeight() < 23) return null;
        return sheet.getSubimage(0, 0, 14, 23);
    }

    /** 平面图标同样需要群系染色（草、蕨、藤蔓、睡莲等贴图本身是灰阶的）。 */
    private int flatTint(String family, BufferedImage texture) {
        int[] data = readPixels(texture);
        int width = texture.getWidth();
        int height = texture.getHeight();
        int step = Math.max(1, Math.min(width, height) / 32);
        double saturation = 0;
        int visible = 0;
        for (int y = 0; y < height; y += step) {
            for (int x = 0; x < width; x += step) {
                int argb = data[y * width + x];
                if (((argb >>> 24) & 0xFF) <= 6) continue;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int max = Math.max(r, Math.max(g, b));
                int min = Math.min(r, Math.min(g, b));
                if (max > 0) saturation += (double) (max - min) / max;
                visible++;
            }
        }
        if (visible == 0 || saturation / visible >= 0.10) return 0xFFFFFF;
        return switch (family) {
            case "foliage" -> FOLIAGE_TINT;
            case "water" -> WATER_TINT;
            default -> GRASS_TINT;
        };
    }

    private BufferedImage tintImage(BufferedImage image, int tint) {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] data = image.getRGB(0, 0, width, height, null, 0, width);
        double red = ((tint >> 16) & 0xFF) / 255.0;
        double green = ((tint >> 8) & 0xFF) / 255.0;
        double blue = (tint & 0xFF) / 255.0;
        int[] out = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            int argb = data[i];
            int a = (argb >>> 24) & 0xFF;
            int r = (int) Math.round(((argb >> 16) & 0xFF) * red);
            int g = (int) Math.round(((argb >> 8) & 0xFF) * green);
            int b = (int) Math.round((argb & 0xFF) * blue);
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        result.setRGB(0, 0, width, height, out, 0, width);
        return result;
    }

    private BufferedImage itemSprite(ZipFile zip, String path) {
        ModelData data = loadModel(zip, "item/" + path);
        if (data == null) return null;
        String value = data.textures().get("layer0");
        if (value == null) value = data.textures().get("texture");
        String texture = resolveTexture(data.textures(), value);
        return texture == null ? null : image(zip, textureFile(texture));
    }

    private BufferedImage flat(BufferedImage texture) {
        BufferedImage canvas = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        int width = texture.getWidth();
        int height = texture.getHeight();
        int factor = Math.max(1, SIZE / Math.max(1, Math.max(width, height)));
        width *= factor;
        height *= factor;
        if (width > SIZE || height > SIZE) {
            double scale = Math.min((double) SIZE / width, (double) SIZE / height);
            width = Math.max(1, (int) Math.round(width * scale));
            height = Math.max(1, (int) Math.round(height * scale));
        }
        int offsetX = (SIZE - width) / 2;
        int offsetY = (SIZE - height) / 2;
        int[] source = readPixels(texture);
        int[] dest = new int[SIZE * SIZE];
        for (int y = 0; y < height; y++) {
            int sourceY = Math.min(texture.getHeight() - 1, y * texture.getHeight() / height);
            for (int x = 0; x < width; x++) {
                int sourceX = Math.min(texture.getWidth() - 1, x * texture.getWidth() / width);
                dest[(offsetY + y) * SIZE + offsetX + x] = source[sourceY * texture.getWidth() + sourceX];
            }
        }
        canvas.setRGB(0, 0, SIZE, SIZE, dest, 0, SIZE);
        return canvas;
    }

    // ---------------------------------------------------------------- 资源访问

    private String textureFile(String texture) {
        if (texture.startsWith("assets/")) return texture.endsWith(".png") ? texture : texture + ".png";
        if (texture.startsWith("textures/")) texture = texture.substring("textures/".length());
        return "assets/minecraft/textures/" + texture + ".png";
    }

    private String resolveTexture(Map<String, String> textures, String reference) {
        Set<String> seen = new LinkedHashSet<>();
        String current = reference;
        while (current != null) {
            boolean hash = current.startsWith("#");
            String key = hash ? current.substring(1) : current;
            String mapped = textures.get(key);
            if (mapped == null) {
                if (hash) return null;
                return current.startsWith("minecraft:") ? current.substring("minecraft:".length()) : current;
            }
            if (!seen.add(key)) return null;
            current = mapped;
        }
        return null;
    }

    private String textureValue(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isTextual()) return node.asText();
        if (node.isObject() && node.path("sprite").isTextual()) return node.path("sprite").asText();
        return null;
    }

    private double[] coords(JsonNode node) {
        if (!node.isArray() || node.size() < 3) return null;
        return new double[]{node.get(0).asDouble(), node.get(1).asDouble(), node.get(2).asDouble()};
    }

    private String stripNamespace(String id) {
        return id == null ? "" : id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
    }

    private JsonNode json(ZipFile zip, String path) {
        byte[] bytes = bytes(zip, path);
        if (bytes == null) return null;
        try {
            return WikiStore.MAPPER.readTree(bytes);
        } catch (IOException ex) {
            return null;
        }
    }

    private byte[] bytes(ZipFile zip, String path) {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.isDirectory()) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        } catch (IOException ex) {
            return null;
        }
    }

    private BufferedImage image(ZipFile zip, String path) {
        if (missingImages.contains(path)) return null;
        BufferedImage cached = images.get(path);
        if (cached != null) return cached;
        byte[] bytes = bytes(zip, path);
        if (bytes == null) {
            missingImages.add(path);
            return null;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                missingImages.add(path);
                return null;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            if (height > width && height % width == 0) image = image.getSubimage(0, 0, width, width);
            images.put(path, image);
            return image;
        } catch (IOException ex) {
            missingImages.add(path);
            return null;
        }
    }

    private int[] pixels(ZipFile zip, String texture) {
        int[] cached = pixels.get(texture);
        if (cached != null) return cached;
        BufferedImage image = image(zip, textureFile(texture));
        if (image == null) return new int[0];
        int[] data = readPixels(image);
        pixels.put(texture, data);
        return data;
    }

    /**
     * 直接读取栅格原始值。ImageIO 会把灰度 PNG 解码为线性灰色彩色模型，
     * getRGB 再做一次线性→sRGB 伽马转换，会让石头、树叶、水等灰阶贴图整体提亮；
     * 这里绕过颜色模型转换，保持贴图原始亮度。
     */
    private int[] readPixels(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        ColorModel colorModel = image.getColorModel();
        if (colorModel.getColorSpace().getType() == ColorSpace.TYPE_GRAY) {
            Raster raster = image.getRaster();
            boolean alpha = colorModel.hasAlpha();
            boolean wide = raster.getTransferType() == DataBuffer.TYPE_USHORT;
            int[] out = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int gray = raster.getSample(x, y, 0);
                    int a = 255;
                    if (alpha) a = raster.getSample(x, y, 1);
                    if (wide) {
                        gray >>= 8;
                        a >>= 8;
                    }
                    gray = Math.max(0, Math.min(255, gray));
                    a = Math.max(0, Math.min(255, a));
                    out[y * width + x] = (a << 24) | (gray << 16) | (gray << 8) | gray;
                }
            }
            return out;
        }
        return image.getRGB(0, 0, width, height, null, 0, width);
    }

    private byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException ex) {
            return null;
        }
    }
}
