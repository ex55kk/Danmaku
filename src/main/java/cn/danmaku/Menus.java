package cn.danmaku;

import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;
import static org.bukkit.Material.*;

final class Menus implements Listener {
    interface Host {
        Profile get(Player p);
        void changed(Player p);
        void reset(Player p);
        void prompt(Player p, Input input);
    }
    record Input(Page page, Consumer<String> accept) {}
    enum Page {
        HOME("弹幕中心"), STYLE("发送样式"), WATCH("观看设置"), SIZE("字体大小"),
        COLOR("纯色画板"), GRADIENT("渐变编辑"), SPEED("滚动速度"), REGION("展示区域"),
        VIEW_SIZE("观看大小"), BOUNDS("上下边界"), CUSTOM("自定义区域"), RESET("恢复默认");
        final String label;
        Page(String label) { this.label = label; }
    }
    private static final int SKY = 0x7EE6FF, GOLD = 0xFFD580, FADE = 0xB4BED4, GREEN = 0x80EDBE;
    private final Plugin plugin;
    private final Host host;
    private final Renderer renderer;
    Menus(Plugin plugin, Host host, Renderer renderer) {
        this.plugin = plugin;
        this.host = host;
        this.renderer = renderer;
    }

    static Component text(String str, int rgb) {
        return Component.text(str, TextColor.color(rgb)).decoration(TextDecoration.ITALIC, false);
    }

    private static String status(boolean yes) { return yes ? "已开启" : "已关闭"; }

    void open(Player p, Page page) {
        if (!p.isOnline() || !p.hasPermission("danmaku.use")) return;
        Board b = new Board(p, page);
        b.draw();
        p.openInventory(b.inv);
        if (p.getOpenInventory().getTopInventory().getHolder(false) == b) b.guides();
    }

    @EventHandler
    public void closed(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof Board b && b.calibrating())
            renderer.hideGuides(b.player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Board b)) return;
        event.setCancelled(true);
        if (event.getWhoClicked() != b.player || b.pending) return;
        Consumer<ClickType> action = b.buttons.get(event.getRawSlot());
        ClickType click = event.getClick();
        if (action == null || (click != ClickType.LEFT && click != ClickType.RIGHT && click != ClickType.SHIFT_LEFT)) return;
        b.pending = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            b.pending = false;
            if (b.player.isOnline() && b.player.hasPermission("danmaku.use")
                    && b.player.getOpenInventory().getTopInventory().getHolder(false) == b
                    && host.get(b.player) == b.p) action.accept(click);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Board) e.setCancelled(true);
    }

    void close(Player p) {
        if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Board) p.closeInventory();
    }

    private final class Board implements InventoryHolder {
        final Player player;
        final Profile p;
        final Page page;
        final Inventory inv;
        final Map<Integer, Consumer<ClickType>> buttons = new HashMap<>();
        boolean pending;

        Board(Player player, Page page) {
            this.player = player;
            p = host.get(player);
            this.page = page;
            inv = Bukkit.createInventory(this, 54,
                text("◆ ", 0x147989).append(text("弹幕  /  " + page.label, 0x27304A)));
        }

        @Override public Inventory getInventory() { return inv; }

        void icon(int slot, Material type, Component name, boolean selected,
                  Consumer<ClickType> action, Component... lore) {
            ItemStack item = ItemStack.of(type);
            item.editMeta(meta -> {
                meta.customName(name);
                meta.lore(List.of(lore));
                meta.setEnchantmentGlintOverride(selected);
            });
            inv.setItem(slot, item);
            if (action != null) buttons.put(slot, action);
        }

        void button(int slot, Material type, String name, String value, String tip, Runnable action) {
            icon(slot, type, text(name, SKY), false, click -> action.run(), text(value, FADE), text("› " + tip, GOLD));
        }

        void toggle(int slot, Material type, String label, boolean state, Runnable action) {
            icon(slot, type, text(label, SKY), state, click -> edit(action),
                text("当前  ·  " + status(state), state ? GREEN : FADE), text("› 点击切换", GOLD));
        }

        void go(Page next) { open(player, next); }
        void edit(Runnable change) { change.run(); host.changed(player); go(page); }
        void ask(String hint, Consumer<String> accept) {
            player.closeInventory();
            host.prompt(player, new Input(page, accept));
            player.sendMessage(text("◆ " + hint + "  ·  输入「取消」返回，60 秒内有效", SKY));
        }

        void draw() {
            for (int i = 0; i < 54; i++) {
                if (i < 9 || i > 44 || i % 9 == 0 || i % 9 == 8)
                    icon(i, (i % 9 == 0 || i % 9 == 8) ? CYAN_STAINED_GLASS_PANE : GRAY_STAINED_GLASS_PANE,
                        Component.empty(), false, null);
            }
            icon(4, NETHER_STAR, text("✦  " + page.label, GOLD), false, null,
                text("仅修改你的个人偏好  ·  自动保存", FADE));
            if (page != Page.HOME) {
                Page parent = switch (page) {
                    case COLOR, GRADIENT, SIZE -> Page.STYLE;
                    case SPEED, REGION, BOUNDS, VIEW_SIZE -> Page.WATCH;
                    case CUSTOM -> Page.REGION;
                    default -> Page.HOME;
                };
                button(45, ARROW, "返回", parent.label, "返回上一级", () -> go(parent));
            }
            button(53, BARRIER, "关闭", "设置已自动应用", "退出界面", player::closeInventory);
            switch (page) {
                case HOME -> {
                    toggle(11, ENDER_EYE, "弹幕显示", p.enabled, () -> p.enabled = !p.enabled);
                    button(13, GLOW_INK_SAC, "发送样式", "大小 ×" + p.size + "  ·  " + colorLabel(),
                        "调整字号、纯色与渐变", () -> go(Page.STYLE));
                    button(15, SPYGLASS, "观看设置", p.region.title + "  ·  速度 ×" + p.speed,
                        "调整区域、速度、大小与署名", () -> go(Page.WATCH));
                    icon(30, WRITABLE_BOOK, text("聊天框弹幕模式", SKY), p.chat, c -> edit(() -> p.chat = !p.chat),
                        text(status(p.chat), p.chat ? GREEN : FADE), text("开启后普通聊天只发弹幕，指令照常执行", FADE),
                        text("› 点击切换", GOLD));
                    button(32, CLOCK, "恢复默认设置", "仅重置个人档案", "进入确认页", () -> go(Page.RESET));
                }
                case RESET -> {
                    button(21, LIME_CONCRETE, "确认重置", "覆盖当前全部偏好", "恢复服务器默认值",
                        () -> { host.reset(player); go(Page.HOME); });
                    button(23, RED_CONCRETE, "保留设置", "放弃重置", "返回", () -> go(Page.HOME));
                }
                case STYLE -> {
                    button(11, NAME_TAG, "字体大小", "当前 ×" + p.size, "选择预设或输入数值", () -> go(Page.SIZE));
                    button(13, PAINTING, "纯色画板", Barrage.hex(p.color), "选择纯色并停用渐变", () -> go(Page.COLOR));
                    button(15, AMETHYST_SHARD, "渐变色设置", status(p.gradient) + "  ·  " + p.stops.size() + " 色",
                        "编辑色标与方向", () -> go(Page.GRADIENT));
                    custom(30);
                    preview(32, p.palette());
                }
                case COLOR -> colors();
                case GRADIENT -> gradient();
                case WATCH -> {
                    button(20, MAP, "展示区域", p.region.title, "选择滚动范围", () -> go(Page.REGION));
                    button(22, FEATHER, "滚动速度", "当前 ×" + p.speed, "选择速度", () -> go(Page.SPEED));
                    button(33, NAME_TAG, "观看大小", p.viewingLabel(),
                        "调整全部弹幕的倍率或固定字号", () -> go(Page.VIEW_SIZE));
                    button(31, SPECTRAL_ARROW, "上下边界", "上 Y " + p.upper + "  ·  下 Y " + p.lower,
                        "用两条固定横线校准", () -> go(Page.BOUNDS));
                    toggle(24, PLAYER_HEAD, "显示发送者 ID", p.names, () -> p.names = !p.names);
                }
                case SIZE, SPEED -> numbers();
                case VIEW_SIZE -> viewingSize();
                case BOUNDS -> bounds();
                case CUSTOM -> customRegion();
                case REGION -> {
                    Material[] types = {SUNFLOWER, COMPASS, HOPPER, FILLED_MAP};
                    for (Region r : Region.values()) {
                        if (r == Region.CUSTOM) continue;
                        boolean selected = r == p.region;
                        icon(19 + 2 * r.ordinal(), types[r.ordinal()], text(r.title, selected ? GREEN : SKY), selected,
                            c -> edit(() -> p.region = r), text(r.hint, FADE),
                            text(selected ? "✓ 当前区域" : "› 点击切换到此区域", GOLD));
                    }
                    icon(31, WRITABLE_BOOK, text("自定义区域", SKY), p.region == Region.CUSTOM,
                        c -> go(Page.CUSTOM), text(p.range(), FADE), text("› 设置百分比和首选位置", GOLD));
                }
            }
        }

        boolean calibrating() { return page == Page.BOUNDS || page == Page.CUSTOM; }

        void guides() {
            if (page == Page.BOUNDS) renderer.showGuides(player, p.upper / 100.0, p.lower / 100.0);
            if (page == Page.CUSTOM) {
                Region.Band band = Region.CUSTOM.band(p);
                renderer.showGuides(player, band.top(), band.bottom());
            }
        }

        // Redraw in place so the two guide entities survive repeated button presses.
        void update() {
            host.changed(player);
            buttons.clear();
            inv.clear();
            draw();
            guides();
        }

        void bounds() {
            adjust(13, true, true);
            adjust(31, false, true);
            button(40, CLOCK, "重置上下边界", "上 +94  ·  下 −94", "仅重置两条横线", () -> {
                p.upper = Profile.DEFAULT_Y;
                p.lower = -Profile.DEFAULT_Y;
                update();
            });
            icon(49, SPYGLASS, text("校准视野", SKY), false, null,
                text("准星 Y = 0  ·  向上为正  ·  间距至少 40", FADE),
                text("青线上沿，金线下沿。观察箱子两侧", GOLD),
                text("横线在屏幕外时向中心调，或点重置", FADE));
        }

        void customRegion() {
            adjust(13, true, false);
            adjust(22, false, false);
            Material[] icons = {SUNFLOWER, COMPASS, HOPPER};
            for (Region.Anchor anchor : Region.Anchor.values()) {
                boolean selected = anchor == p.anchor;
                icon(29 + anchor.ordinal() * 2, icons[anchor.ordinal()], text("优先 · " + anchor.title, SKY),
                    selected, c -> { p.anchor = anchor; p.region = Region.CUSTOM; update(); },
                    text(selected ? "✓ 当前首选轨道" : "› 选择并启用此区域", GOLD));
            }
            button(40, EMERALD, p.region == Region.CUSTOM ? "已启用 · 返回" : "启用自定义区域",
                p.range(), "0% 在最上方，100% 在最下方", () -> {
                    p.region = Region.CUSTOM;
                    host.changed(player);
                    go(Page.REGION);
                });
            icon(49, MAP, text("百分比预览", SKY), false, null,
                text("两条线标记自定义区域的起点和终点", FADE),
                text("修改即启用  ·  保留个人校准边界", GOLD));
        }

        void adjust(int center, boolean first, boolean yMode) {
            int value = yMode ? (first ? p.upper : p.lower) : (first ? p.start : p.end);
            String name = yMode ? (first ? "上边界 Y" : "下边界 Y") : (first ? "起点" : "终点");
            String suffix = yMode ? "" : "%";
            int color = first ? SKY : GOLD;
            icon(center, first ? CYAN_CONCRETE : ORANGE_CONCRETE, text(name + "  " + value + suffix, color),
                false, null, text(yMode ? "左减右加  ·  Y 越大位置越高" : "从上向下计算  ·  起点须小于终点", FADE));
            for (int delta : new int[]{-10, -1, 1, 10}) {
                int slot = center + Integer.signum(delta) * (Math.abs(delta) == 10 ? 2 : 1);
                String label = (delta > 0 ? "+" : "") + delta + suffix;
                icon(slot, delta > 0 ? LIME_DYE : RED_DYE, text(name + "  " + label, color), false, click -> {
                    int step = click == ClickType.SHIFT_LEFT ? 5 * delta : delta;
                    int next = value + step;
                    if (yMode) {
                        if (first) p.upper = Math.clamp(next, p.lower + Profile.MIN_GAP, Profile.MAX_Y);
                        else p.lower = Math.clamp(next, -Profile.MAX_Y, p.upper - Profile.MIN_GAP);
                    } else {
                        if (first) p.start = Math.clamp(next, 0, p.end - 1);
                        else p.end = Math.clamp(next, p.start + 1, 100);
                        p.region = Region.CUSTOM;
                    }
                    update();
                }, text("当前  ·  " + value + suffix, FADE), text("点击调整  ·  Shift + 左键调 5 倍", GOLD));
            }
        }

        String colorLabel() { return p.gradient ? p.stops.size() + " 色渐变" : Barrage.hex(p.color); }
        void preview(int slot, List<Integer> palette) {
            icon(slot, GLOW_ITEM_FRAME, text("样式预览", SKY), false, null,
                Barrage.paint("星光越过山海  Danmaku  123", palette, p.reverse).decoration(TextDecoration.ITALIC, false),
                text("发送字号 ×" + p.size + "  ·  箱子内仅预览颜色", FADE));
        }
        void solid(int color) { p.color = color; p.gradient = false; }
        void custom(int slot) {
            button(slot, INK_SAC, "自定义 RGB", Barrage.hex(p.color), "输入 #RRGGBB，切换到纯色",
                () -> ask("输入纯色，例如 #23A6FF", s -> solid(Barrage.rgb(s))));
        }
        void colors() {
            String[] labels = {"白色","红色","橙色","黄色","绿色","青色","蓝色","紫色","粉色","金色"};
            int[] values = {0xFFFFFF,0xFF4444,0xFF8822,0xFFEE45,0x53EE79,0x45F2EF,0x558BFF,0xBE6AFF,0xFF82BE,0xFFBB22};
            Material[] icons = {WHITE_DYE,RED_DYE,ORANGE_DYE,YELLOW_DYE,LIME_DYE,CYAN_DYE,BLUE_DYE,PURPLE_DYE,PINK_DYE,GOLD_INGOT};
            for (int i = 0; i < labels.length; i++) {
                int color = values[i];
                icon(11 + i % 5 + i / 5 * 9, icons[i], text(labels[i], color), !p.gradient && p.color == color,
                    c -> edit(() -> solid(color)), text(Barrage.hex(color), FADE), text("› 设为发送颜色", GOLD));
            }
            custom(31);
            preview(40, p.palette());
        }

        void viewingSize() {
            var multiply = Profile.SizeMode.MULTIPLY;
            var fixed = Profile.SizeMode.FIXED;
            var original = Profile.SizeMode.ORIGINAL;
            icon(4, ENDER_EYE, text("观看大小  ·  " + p.viewingLabel(), GOLD), false, null,
                text("只影响你看到的文字，不修改发送样式", FADE),
                text("示例  ·  小 / 正常 / 特大", SKY),
                text(String.format(Locale.ROOT, "%.3f  /  %.3f  /  %.3f",
                    p.view().viewingSize(.75), p.view().viewingSize(1), p.view().viewingSize(2)), GREEN));
            icon(11, PAPER, text("跟随发送者", SKY), p.sizeMode == original,
                c -> edit(() -> p.sizeMode = original),
                text("沿用原始字号，窄区域自动适配", FADE), text("› 恢复默认观看方式", GOLD));
            icon(13, REPEATER, text("按比例缩放", SKY), p.sizeMode == multiply,
                c -> edit(() -> p.sizeMode = multiply),
                text("发送字号 × " + p.multiplier, FADE), text("› 启用上次倍率", GOLD));
            icon(15, NAME_TAG, text("固定大小", SKY), p.sizeMode == fixed,
                c -> edit(() -> p.sizeMode = fixed),
                text("所有发送者统一为 " + p.fixedSize, FADE), text("› 启用上次固定字号", GOLD));
            button(20, WRITABLE_BOOK, "输入观看倍率", "已记住 ×" + p.multiplier,
                "输入 0.1–5，保留大小差异", () -> ask("输入观看倍率 0.1 至 5", s -> p.setViewingSize(multiply, s)));
            button(24, BOOK, "自定义固定大小", "已记住 " + p.fixedSize,
                "输入 0.05–5，统一大小", () -> ask("输入固定大小 0.05 至 5", s -> p.setViewingSize(fixed, s)));
            icon(31, GLOW_ITEM_FRAME, text("固定大小 · 五档预设", GOLD), false, null,
                text("点选下方任意一档即可启用", FADE), text("字号过大时可能超出上下边界", GOLD));
            for (int i = 0; i < SIZES.length; i++) {
                double value = SIZES[i];
                boolean selected = p.sizeMode == fixed && p.fixedSize == value;
                icon(38 + i, SIZE_ICONS[i], text(SIZE_LABELS[i], selected ? GREEN : SKY), selected,
                    c -> edit(() -> p.setViewingSize(fixed, Double.toString(value))),
                    text("固定大小  ·  " + value, FADE), text(selected ? "✓ 当前选择" : "› 对所有弹幕应用", GOLD));
            }
        }

        private static final String[] SIZE_LABELS = {"极小","小","正常","大","特大"};
        private static final double[] SIZES = {.5,.75,1,1.4,2};
        private static final Material[] SIZE_ICONS = {COPPER_NUGGET, IRON_NUGGET, GOLD_NUGGET, EMERALD, DIAMOND};

        void numbers() {
            boolean size = page == Page.SIZE;
            String[] labels = size ? SIZE_LABELS : new String[]{"极慢","慢速","正常","快速","极快"};
            double[] values = size ? SIZES : new double[]{.35,.65,1,1.6,2.5};
            Material[] icons = SIZE_ICONS;
            double current = size ? p.size : p.speed;
            for (int i = 0; i < 5; i++) {
                double v = values[i];
                icon(20 + i, icons[i], text(labels[i], SKY), current == v,
                    c -> edit(() -> { if (size) p.size = v; else p.speed = v; }),
                    text("倍率 ×" + v, FADE), text(current == v ? "✓ 当前选择" : "› 点击应用", GOLD));
            }
            String hint = size ? "输入大小倍率 0.5 至 2" : "输入速度倍率 0.25 至 3";
            button(31, WRITABLE_BOOK, "自定义" + page.label, "当前 ×" + current, hint,
                () -> ask(hint, s -> { if (size) p.size = Profile.number(s,.5,2); else p.speed = Profile.number(s,.25,3); }));
        }

        void gradient() {
            toggle(10, BEACON, "渐变色", p.gradient, () -> p.gradient = !p.gradient);
            preview(13, p.stops);
            button(16, REPEATER, "渐变方向", p.reverse ? "从右向左 ←" : "从左向右 →", "反转方向",
                () -> edit(() -> p.reverse = !p.reverse));
            for (int i = 0; i < p.stops.size(); i++) {
                int index = i, color = p.stops.get(i);
                String label = i == 0 ? "起点" : i + 1 == p.stops.size() ? "终点" : "色标 " + (i + 1);
                icon(19 + i, FIREWORK_STAR, text(label + "  " + Barrage.hex(color), color), false, click -> {
                    if (click == ClickType.RIGHT) edit(() -> Collections.swap(p.stops, index, (index + 1) % p.stops.size()));
                    else if (click == ClickType.SHIFT_LEFT) {
                        if (p.stops.size() > 2) edit(() -> p.stops.remove(index));
                        else player.sendMessage(text("至少保留两个色标", GOLD));
                    } else ask("输入色标 #RRGGBB", s -> p.stops.set(index, Barrage.rgb(s)));
                }, text("左键修改  ·  右键与下一个交换", FADE), text("Shift + 左键删除  ·  至少保留两个", GOLD));
            }
            button(30, LIME_DYE, "添加颜色", p.stops.size() + " / 7", "追加 RGB 色标", () -> {
                if (p.stops.size() < 7) ask("输入新色标 #RRGGBB", s -> p.stops.add(Barrage.rgb(s)));
                else player.sendMessage(text("最多 7 个色标，请先删除一个", GOLD));
            });
            button(32, RED_DYE, "删除末尾颜色", "最少 2 色", "也可 Shift + 左键删除指定色标",
                () -> { if (p.stops.size() > 2) edit(p.stops::removeLast); });
            button(49, EMERALD, "保存并返回", "渐变" + status(p.gradient), "保留当前开关状态", () -> {
                host.changed(player); go(Page.STYLE);
            });
        }
    }
}
