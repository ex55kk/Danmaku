package cn.danmaku;

import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/** Immutable, shared across viewers. No entity, world or session references. */
record Barrage(Line plain, Line named, double size, Motion motion) {
    enum Motion { SCROLL, WAVE, ARC, ZOOM }
    record Line(Component text, int pixels) {}
    private static final Pattern CLUSTER = Pattern.compile("\\X");
    private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");

    static int rgb(String s) {
        if (s == null || !HEX.matcher(s).matches()) throw new IllegalArgumentException("请使用 #RRGGBB 格式");
        return Integer.parseInt(s.substring(1), 16);
    }

    static String hex(int c) { return "#%06X".formatted(c); }

    static String check(String input, int max) {
        if (input.length() > max * 2) throw tooLong(max);
        String value = input.strip();
        if (value.codePointCount(0, value.length()) > max) throw tooLong(max);
        if (value.isBlank() || value.codePoints().noneMatch(c -> !Character.isWhitespace(c)
                && !Character.isSpaceChar(c) && Character.getType(c) != Character.FORMAT))
            throw new IllegalArgumentException("弹幕内容不能为空");
        if (value.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0xA7
                || c == 0x2028 || c == 0x2029 || Character.getType(c) == Character.SURROGATE
                || (Character.getType(c) == Character.FORMAT && c != 0x200D && c != 0x200C)))
            throw new IllegalArgumentException("请移除控制字符、换行或格式代码");
        return value;
    }

    private static IllegalArgumentException tooLong(int n) {
        return new IllegalArgumentException("弹幕最多允许 " + n + " 个字符");
    }

    static Barrage make(String author, String value, double size, List<Integer> colors, boolean reverse, Motion motion) {
        Component body = paint(value, colors, reverse);
        String prefix = author + "：";
        int width = pixels(value);
        return new Barrage(new Line(body, width),
            new Line(Component.text(prefix, TextColor.color(0xACDFFF)).append(body), pixels(prefix) + width),
            size, motion);
    }

    static Component paint(String text, List<Integer> colors, boolean reverse) {
        if (colors.size() == 1) return Component.text(text, TextColor.color(colors.getFirst()));
        // Keep combining marks and joined emoji in the same component.
        var parts = CLUSTER.matcher(text).results().map(m -> m.group()).toList();
        var builder = Component.text();
        for (int i = 0; i < parts.size(); i++) {
            double t = i / (double) Math.max(1, parts.size() - 1);
            double at = (reverse ? 1 - t : t) * (colors.size() - 1);
            int j = Math.min((int) at, colors.size() - 2);
            builder.append(Component.text(parts.get(i), TextColor.lerp((float) (at - j),
                TextColor.color(colors.get(j)), TextColor.color(colors.get(j + 1)))));
        }
        return builder.build();
    }

    private static int pixels(String text) {
        return text.codePoints().map(c -> c == ' ' ? 4 : c < 128 ? (c == '@' ? 8 : 6) : 10).sum() + 3;
    }
}
