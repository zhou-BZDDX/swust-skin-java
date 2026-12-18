package cn.edu.swust.mc.report;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** ISO-8601 UTC 时间格式化，兼容 Java 7（不依赖 java.time）。 */
final class IsoTime {
    private static final String PATTERN = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'";

    private IsoTime() {
    }

    static String now() {
        return format(System.currentTimeMillis());
    }

    static String format(long millis) {
        SimpleDateFormat format = new SimpleDateFormat(PATTERN, Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }
}
