package cn.edu.swust.mc.skin.plugins.material;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 插件私有文件存储：临时上传暂存 + 物料文件/缩略图落盘 + 封面生成。
 * 目录布局与 @/api/plugins/material 路由解耦，objectKey 相对 files 根目录。
 */
final class MaterialFiles {
    static final long MAX_UPLOAD_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_EDGE = 400;
    private static final float JPEG_QUALITY = 0.82f;
    private static final Set<String> RASTERIZABLE = Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "tif", "tiff");

    private final Path filesRoot;
    private final Path tmpDir;
    private final Path exportsDir;
    private final Map<String, Staged> staged = new ConcurrentHashMap<>();

    record Staged(String token, Path path, String filename, long size, String contentType) {
    }

    MaterialFiles(Path dataDir) throws IOException {
        filesRoot = dataDir.resolve("files").toAbsolutePath().normalize();
        tmpDir = dataDir.resolve("tmp").resolve("uploads").toAbsolutePath().normalize();
        exportsDir = dataDir.resolve("tmp").resolve("exports").toAbsolutePath().normalize();
        Files.createDirectories(filesRoot);
        Files.createDirectories(tmpDir);
        Files.createDirectories(exportsDir);
        cleanupTmp();
        cleanupExports();
    }

    Path newExportPath(String materialId) {
        cleanupExports();
        return exportsDir.resolve(materialId + "-" + System.currentTimeMillis() + ".zip").normalize();
    }

    private void cleanupExports() {
        long cutoff = System.currentTimeMillis() - 3600_000L;
        try (var stream = Files.list(exportsDir)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                try {
                    if (Files.getLastModifiedTime(path).toMillis() < cutoff) Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private void cleanupTmp() {
        long cutoff = System.currentTimeMillis() - 24L * 3600_000L;
        try (var stream = Files.list(tmpDir)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                try {
                    if (Files.getLastModifiedTime(path).toMillis() < cutoff) Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    // ---------- 文件对象键 ----------

    String objectKey(String materialId, int version) {
        return "materials/" + materialId + "/v" + version + "/file";
    }

    String coverKey(String materialId, int version) {
        return "materials/" + materialId + "/v" + version + "/cover.jpg";
    }

    String itemObjectKey(String materialId, String itemId, int version) {
        return "materials/" + materialId + "/items/" + itemId + "/v" + version + "/file";
    }

    String itemCoverKey(String materialId, String itemId, int version) {
        return "materials/" + materialId + "/items/" + itemId + "/v" + version + "/cover.jpg";
    }

    Path pathOf(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) throw new NotFoundException("文件对象不存在");
        Path target = filesRoot.resolve(objectKey).normalize();
        if (!target.startsWith(filesRoot)) throw new IllegalArgumentException("文件路径不合法");
        return target;
    }

    boolean exists(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) return false;
        try {
            return Files.isRegularFile(pathOf(objectKey));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    long sizeOf(String objectKey) {
        try {
            return exists(objectKey) ? Files.size(pathOf(objectKey)) : 0L;
        } catch (IOException e) {
            return 0L;
        }
    }

    void deleteQuietly(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) return;
        try {
            Files.deleteIfExists(pathOf(objectKey));
        } catch (Exception ignored) {
        }
    }

    // ---------- 暂存上传（浏览器先上传文件拿 fileId，再提交物料/版本元数据） ----------

    Staged accept(InputStream input, String rawFilename, String contentType) throws IOException {
        String filename = sanitizeFilename(rawFilename);
        String token = UUID.randomUUID().toString().replace("-", "");
        Path target = tmpDir.resolve(token + ".bin").normalize();
        if (!target.startsWith(tmpDir)) throw new IllegalArgumentException("上传路径不合法");
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        try (OutputStream output = Files.newOutputStream(target)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_UPLOAD_BYTES) {
                    throw new IllegalArgumentException("单个文件不能超过 2GB");
                }
                output.write(buffer, 0, read);
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
            }
            throw e;
        }
        String type = contentType == null || contentType.isBlank()
                ? MaterialType.mimeOf(MaterialType.extOf(filename)) : contentType;
        Staged entry = new Staged(token, target, filename, total, type);
        staged.put(token, entry);
        return entry;
    }

    Staged require(String token) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("请先上传文件");
        Staged entry = staged.get(token.trim());
        if (entry == null || !Files.isRegularFile(entry.path())) {
            throw new IllegalArgumentException("上传文件不存在或已过期，请重新上传");
        }
        return entry;
    }

    /** 把暂存文件移动到最终对象键位置；成功后移除暂存记录。 */
    void place(Staged entry, String objectKey) {
        Path target = pathOf(objectKey);
        try {
            Files.createDirectories(target.getParent());
            try {
                Files.move(entry.path(), target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(entry.path(), target, StandardCopyOption.REPLACE_EXISTING);
            }
            staged.remove(entry.token());
        } catch (IOException e) {
            throw new IllegalStateException("文件落盘失败：" + e.getMessage(), e);
        }
    }

    void discard(String token) {
        Staged entry = staged.remove(token);
        if (entry == null) return;
        try {
            Files.deleteIfExists(entry.path());
        } catch (IOException ignored) {
        }
    }

    // ---------- 缩略图 ----------

    /** 从已落盘原图生成 JPEG 缩略图；不可栅格化或解码失败返回 null，不影响原文件。 */
    String writeCover(String coverKey, String ext, String sourceObjectKey) {
        if (!rasterizable(ext)) return null;
        SysSource source = sourceOf(sourceObjectKey);
        if (source == null) return null;
        try (InputStream input = Files.newInputStream(source.path())) {
            byte[] jpeg = thumbnailJpeg(input);
            if (jpeg == null || jpeg.length == 0) return null;
            Path target = pathOf(coverKey);
            Files.createDirectories(target.getParent());
            Files.write(target, jpeg);
            return coverKey;
        } catch (Exception e) {
            return null;
        }
    }

    private record SysSource(Path path) {
    }

    private SysSource sourceOf(String objectKey) {
        if (!exists(objectKey)) return null;
        try {
            return new SysSource(pathOf(objectKey));
        } catch (Exception e) {
            return null;
        }
    }

    static boolean rasterizable(String ext) {
        if (ext == null || ext.isBlank()) return false;
        return RASTERIZABLE.contains(ext.toLowerCase(Locale.ROOT));
    }

    static byte[] thumbnailJpeg(InputStream input) {
        if (input == null) return null;
        ImageReader reader = null;
        try (ImageInputStream imageInput = new MemoryCacheImageInputStream(input)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) return null;
            reader = readers.next();
            reader.setInput(imageInput, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0 || height <= 0) return null;
            ImageReadParam readParam = reader.getDefaultReadParam();
            int subsample = Math.max(1, (int) Math.ceil((double) Math.max(width, height) / MAX_EDGE));
            if (subsample > 1) readParam.setSourceSubsampling(subsample, subsample, 0, 0);
            BufferedImage source = reader.read(0, readParam);
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
            BufferedImage fitted = fitRgb(source, MAX_EDGE);
            return encodeJpeg(fitted);
        } catch (Exception e) {
            return null;
        } finally {
            if (reader != null) reader.dispose();
        }
    }

    private static BufferedImage fitRgb(BufferedImage source, int maxEdge) {
        int width = source.getWidth();
        int height = source.getHeight();
        double scale = Math.min(1.0, (double) maxEdge / Math.max(width, height));
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage rgb = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, targetWidth, targetHeight);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
            if (source != rgb) source.flush();
        }
        return rgb;
    }

    private static byte[] encodeJpeg(BufferedImage image) throws Exception {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) return null;
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        if (param.canWriteCompressed()) {
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(buffer)) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(image, null, null), param);
            output.flush();
        } finally {
            writer.dispose();
            image.flush();
        }
        byte[] bytes = buffer.toByteArray();
        return bytes.length == 0 ? null : bytes;
    }

    static String sanitizeFilename(String filename) {
        if (filename == null || filename.isBlank()) throw new IllegalArgumentException("文件名不能为空");
        String cleaned = filename.replace('\\', '/');
        cleaned = cleaned.substring(cleaned.lastIndexOf('/') + 1).replaceAll("[\\x00-\\x1f]", "").trim();
        if (cleaned.isEmpty() || cleaned.length() > 200) throw new IllegalArgumentException("文件名不合法");
        return cleaned;
    }
}
