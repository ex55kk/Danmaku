package cn.danmaku;

import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

final class Profile {
    boolean enabled = true, gradient, reverse, names, chat;
    int color = 0xFFFFFF;
    double size = 1, speed = 1;
    Region region = Region.TOP;
    enum SizeMode { ORIGINAL, MULTIPLY, FIXED }
    SizeMode sizeMode = SizeMode.ORIGINAL;
    double multiplier = 1, fixedSize = 1;

    String viewingLabel() {
        return switch (sizeMode) {
            case ORIGINAL -> "跟随发送者";
            case MULTIPLY -> "按比例 ×" + multiplier;
            case FIXED -> "固定字号 " + fixedSize;
        };
    }

    void setViewingSize(SizeMode mode, String value) {
        switch (mode) {
            case MULTIPLY -> multiplier = number(value, .1, 5);
            case FIXED -> fixedSize = number(value, .05, 5);
            case ORIGINAL -> { }
        }
        sizeMode = mode;
    }
    // Fixed point, 100 units = half the screen height at FOV 70.
    static final int MAX_Y = 300, MIN_GAP = 40, DEFAULT_Y = 94;
    int upper = DEFAULT_Y, lower = -DEFAULT_Y, start = 10, end = 50;
    Region.Anchor anchor = Region.Anchor.TOP;

    String range() { return start + "% – " + end + "%  ·  " + anchor.title; }

    private static int integer(ConfigurationSection data, String key, int fallback, int low, int high) {
        if (!data.contains(key)) return fallback;
        int n = data.getInt(key);
        if (!data.isInt(key) || n < low || n > high)
            throw new IllegalArgumentException(key + " 应为 " + low + " 到 " + high + " 的整数");
        return n;
    }
    final List<Integer> stops = new ArrayList<>(List.of(0xFF577B, 0xFFB347, 0x69ECD1, 0x82A4FF));

    static double number(String input, double low, double high) {
        try {
            double d = Double.parseDouble(input);
            if (d >= low && d <= high) return d;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException("请输入 " + low + " 至 " + high + " 的数值");
    }

    Renderer.View view() {
        return new Renderer.View(enabled, region.band(this), speed, names, sizeMode,
            sizeMode == SizeMode.FIXED ? fixedSize : multiplier);
    }
    List<Integer> palette() { return gradient ? stops : List.of(color); }

    static Profile read(ConfigurationSection data) {
        Profile p = new Profile();
        p.size = number(data.getString("size", "1"), .5, 2);
        p.sizeMode = SizeMode.valueOf(data.getString("view-size-mode", "ORIGINAL").toUpperCase(Locale.ROOT));
        p.multiplier = number(data.getString("view-multiplier", "1"), .1, 5);
        p.fixedSize = number(data.getString("view-fixed-size", "1"), .05, 5);
        p.speed = number(data.getString("speed", "1"), .25, 3);
        p.color = Barrage.rgb(data.getString("color", "#FFFFFF"));
        p.region = Region.valueOf(data.getString("region", "TOP").toUpperCase(Locale.ROOT));
        p.upper = integer(data, "upper-y", DEFAULT_Y, -MAX_Y + MIN_GAP, MAX_Y);
        p.lower = integer(data, "lower-y", -DEFAULT_Y, -MAX_Y, MAX_Y - MIN_GAP);
        p.start = integer(data, "custom-start", 10, 0, 99);
        p.end = integer(data, "custom-end", 50, 1, 100);
        if (p.upper - p.lower < MIN_GAP || p.start >= p.end)
            throw new IllegalArgumentException("上下边界间距应至少为 40，自定义起点应小于终点");
        p.anchor = Region.Anchor.valueOf(data.getString("custom-anchor", "TOP").toUpperCase(Locale.ROOT));
        p.enabled = flag(data, "enabled");
        p.gradient = flag(data, "gradient");
        p.names = flag(data, "names");
        p.chat = flag(data, "chat");
        p.reverse = flag(data, "reverse");
        if (data.contains("stops")) {
            var list = data.getStringList("stops");
            if (list.size() < 2 || list.size() > 7) throw new IllegalArgumentException("渐变需要 2 至 7 个色标");
            p.stops.clear();
            for (String s : list) p.stops.add(Barrage.rgb(s));
        }
        return p;
    }

    private static boolean flag(ConfigurationSection data, String key) {
        if (data.contains(key) && !data.isBoolean(key)) throw new IllegalArgumentException(key + " 必须为 true 或 false");
        return data.getBoolean(key, key.equals("enabled"));
    }

    String yaml(UUID id) {
        var y = new YamlConfiguration();
        y.set("uuid", id.toString());
        y.set("enabled", enabled);
        y.set("size", size);
        y.set("view-size-mode", sizeMode.name());
        y.set("view-multiplier", multiplier);
        y.set("view-fixed-size", fixedSize);
        y.set("color", Barrage.hex(color));
        y.set("gradient", gradient);
        y.set("stops", stops.stream().map(Barrage::hex).toList());
        y.set("reverse", reverse);
        y.set("region", region.name());
        y.set("upper-y", upper);
        y.set("lower-y", lower);
        y.set("custom-start", start);
        y.set("custom-end", end);
        y.set("custom-anchor", anchor.name());
        y.set("speed", speed);
        y.set("names", names);
        y.set("chat", chat);
        return y.saveToString();
    }
}
