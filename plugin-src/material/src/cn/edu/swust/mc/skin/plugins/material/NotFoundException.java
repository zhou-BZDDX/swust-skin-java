package cn.edu.swust.mc.skin.plugins.material;

/** 业务实体不存在，路由层映射为 404。 */
final class NotFoundException extends RuntimeException {
    NotFoundException(String message) {
        super(message);
    }
}
