package cn.edu.swust.mc.report;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** 兼容 Forge 1.6–1.17 不同映射名称的反射辅助（含 1.6/1.7 的 SRG 字段与方法名）。 */
public final class LegacyReflect {
    private LegacyReflect() {
    }

    public static Object serverFromEvent(Object event) {
        Object value = invoke(event, "getServer");
        return value != null ? value : field(event, "server");
    }

    public static Object playerFromEvent(Object event) {
        Object value = invoke(event, "getPlayer", "getEntity");
        return value != null ? value : field(event, "player", "entity");
    }

    /** 1.6/1.7 FMLCommonHandler#getMinecraftServerInstance；统一下放到这里避免旧版 FML 编译依赖。 */
    public static Object fmlServerInstance() {
        try {
            Class<?> handlerType = Class.forName("cpw.mods.fml.common.FMLCommonHandler");
            Object handler = handlerType.getMethod("instance").invoke(null);
            return handlerType.getMethod("getMinecraftServerInstance").invoke(handler);
        } catch (Exception ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public static List<Object> players(Object server) {
        if (server == null) return Collections.emptyList();
        Object list = invoke(server, "getPlayerList", "getConfigurationManager", "func_71203_ab");
        if (list == null) list = field(server, "playerList", "playerEntityList", "field_71318_t");
        if (list instanceof Collection<?>) {
            return (List<Object>) new java.util.ArrayList<Object>((Collection<?>) list);
        }
        Object players = invoke(list, "getPlayers", "getPlayerList", "getPlayersOnline");
        if (players == null) players = field(list, "playerEntityList", "players", "onlinePlayers", "field_72404_b");
        if (players instanceof Collection<?>) {
            return (List<Object>) new java.util.ArrayList<Object>((Collection<?>) players);
        }
        return Collections.emptyList();
    }

    public static String name(Object player) {
        Object value = invoke(player, "getName", "getCommandSenderName", "func_70005_c_");
        if (value == null) {
            Object profile = invoke(player, "getGameProfile", "func_146103_bH");
            value = invoke(profile, "getName");
        }
        if (value == null) value = field(player, "name", "username");
        if (value == null) return "Player";
        String name = String.valueOf(value);
        return name.length() > 64 ? name.substring(0, 64) : name;
    }

    public static String uuid(Object player) {
        Object value = invoke(player, "getUniqueID", "getUUID", "getUuid");
        if (value == null) {
            // 1.7.10：EntityPlayer#getGameProfile()；1.6.4 没有 GameProfile，返回空由名字兜底。
            Object profile = invoke(player, "getGameProfile", "func_146103_bH");
            value = invoke(profile, "getId");
        }
        if (value == null) value = field(player, "uniqueId", "uuid");
        if (value == null) return "";
        String uuid = String.valueOf(value).replace("-", "").toLowerCase(Locale.ROOT);
        return uuid.matches("^[0-9a-f]{32}$") ? uuid : "";
    }

    public static double[] position(Object player) {
        Object x = invoke(player, "getPosX", "getX");
        Object y = invoke(player, "getPosY", "getY");
        Object z = invoke(player, "getPosZ", "getZ");
        if (x == null) x = field(player, "posX", "field_70165_t");
        if (y == null) y = field(player, "posY", "field_70163_u");
        if (z == null) z = field(player, "posZ", "field_70161_v");
        if (x == null || y == null || z == null) {
            Object position = invoke(player, "getPosition", "position");
            if (position != null) {
                if (x == null) x = field(position, "x");
                if (y == null) y = field(position, "y");
                if (z == null) z = field(position, "z");
            }
        }
        return new double[]{number(x), number(y), number(z)};
    }

    public static float yaw(Object player) {
        Object value = invoke(player, "getYaw", "getRotationYaw");
        if (value == null) value = field(player, "rotationYaw", "yaw", "field_70177_z");
        return (float) number(value);
    }

    public static float pitch(Object player) {
        Object value = invoke(player, "getPitch", "getRotationPitch");
        if (value == null) value = field(player, "rotationPitch", "pitch", "field_70125_A");
        return (float) number(value);
    }

    public static int maxPlayers(Object server) {
        Object value = invoke(server, "getMaxPlayers", "func_71275_y");
        return (int) number(value);
    }

    public static String minecraftVersion() {
        try {
            Class<?> minecraftForge = Class.forName("net.minecraftforge.common.MinecraftForge");
            Object value = minecraftForge.getField("MC_VERSION").get(null);
            if (value != null) return String.valueOf(value);
        } catch (Exception ignored) {
        }
        try {
            Class<?> dataClass = Class.forName("cpw.mods.fml.relauncher.FMLInjectionData");
            Object dataObj = dataClass.getMethod("data").invoke(null);
            if (dataObj instanceof Object[]) {
                Object[] data = (Object[]) dataObj;
                // FMLInjectionData.data() = {major, minor, rev, build, mcVersion, mcpVersion, ...}
                if (data.length > 4 && data[4] != null) return String.valueOf(data[4]);
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    private static Object invoke(Object target, String... names) {
        if (target == null) return null;
        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);
                if (method.getParameterTypes().length == 0) return method.invoke(target);
            } catch (Exception ignored) {
            }
            try {
                Method method = findMethod(target.getClass(), name);
                if (method != null) return method.invoke(target);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterTypes().length == 0) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        return null;
    }

    private static Object field(Object target, String... names) {
        if (target == null) return null;
        for (String name : names) {
            for (Class<?> current = target.getClass(); current != null; current = current.getSuperclass()) {
                try {
                    Field field = current.getDeclaredField(name);
                    field.setAccessible(true);
                    return field.get(target);
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static double number(Object value) {
        return value instanceof Number ? ((Number) value).doubleValue() : 0d;
    }
}
