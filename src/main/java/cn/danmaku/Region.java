package cn.danmaku;

enum Region {
    TOP("屏幕上方", "0% – 25%  ·  上沿优先"),
    MIDDLE("屏幕中央", "30% – 70%  ·  中央优先"),
    BOTTOM("屏幕下方", "75% – 100%  ·  下沿优先"),
    FULL("全屏", "0% – 100%  ·  随机分布"),
    CUSTOM("自定义区域", "按个人百分比显示");

    final String title, hint;
    Region(String title, String hint) { this.title = title; this.hint = hint; }

    enum Anchor {
        TOP("上边界"), CENTER("中央"), BOTTOM("下边界");
        final String title;
        Anchor(String title) { this.title = title; }
    }

    // Coordinates increase upwards; percentages increase downwards.
    record Band(double top, double bottom, Anchor anchor, boolean random) {
        double center() { return (top + bottom) / 2; }
        double radius() { return (top - bottom) / 2; }
    }

    Band band(Profile p) {
        double top = p.upper / 100.0, bottom = p.lower / 100.0;
        double unit = (top - bottom) / 100;
        return switch (this) {
            case TOP -> new Band(top, top - 25 * unit, Anchor.TOP, false);
            case MIDDLE -> new Band(top - 30 * unit, top - 70 * unit, Anchor.CENTER, false);
            case BOTTOM -> new Band(top - 75 * unit, bottom, Anchor.BOTTOM, false);
            case FULL -> new Band(top, bottom, Anchor.CENTER, true);
            case CUSTOM -> new Band(top - p.start * unit, top - p.end * unit, p.anchor, false);
        };
    }
}
