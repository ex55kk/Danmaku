package cn.danmaku;

import java.util.*;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One synchronous scheduler drives all displays. */
final class Renderer {
    record View(boolean enabled, Region.Band band, double speed, boolean names,
                Profile.SizeMode sizeMode, double sizeValue) {
        double viewingSize(double original) {
            return switch (sizeMode) {
                case ORIGINAL -> original;
                case MULTIPLY -> original * sizeValue;
                case FIXED -> sizeValue;
            };
        }
    }
    record Limits(int max, int total, int interval, int spawns) {}
    private record Pending(Barrage message, long expires) {}
    private static final float DEPTH = 12, HALF = (float) (DEPTH * Math.tan(Math.toRadians(35)));
    private final Plugin plugin;
    private final Map<UUID, Screen> screens = new LinkedHashMap<>();
    private final Map<UUID, Guides> guides = new HashMap<>();
    private int total, cursor;
    private long ticks;
    private Limits limits;
    private long nextWarning;

    Renderer(Plugin plugin, Limits limits) { this.plugin = plugin; this.limits = limits; }

    void configure(Limits next) {
        if (!limits.equals(next)) {
            screens.values().forEach(Screen::clear);
            limits = next;
        }
    }

    void watch(Player player, View view) {
        if (!view.enabled()) {
            Screen old = screens.remove(player.getUniqueId());
            if (old != null) old.clear();
            return;
        }
        Screen s = screens.computeIfAbsent(player.getUniqueId(), key -> new Screen(player, view));
        if (!s.view.band().equals(view.band()) || s.view.names() != view.names()
                || s.view.sizeMode() != view.sizeMode() || s.view.sizeValue() != view.sizeValue()) s.reflow();
        s.view = view;
    }

    void forget(Player player) {
        hideGuides(player);
        Screen s = screens.remove(player.getUniqueId());
        if (s != null) s.clear();
    }

    void stop() {
        screens.values().forEach(Screen::clear);
        screens.clear();
        guides.values().forEach(Guides::clear);
        guides.clear();
    }

    void hideGuides(Player player) {
        Guides pair = guides.remove(player.getUniqueId());
        if (pair != null) pair.clear();
    }

    void showGuides(Player player, double upper, double lower) {
        if (!player.isOnline() || player.isDead()) return;
        UUID id = player.getUniqueId();
        Guides pair = guides.get(id);
        if (pair == null && total + 2 > limits.total()) {
            player.sendMessage(Menus.text("展示实体已达上限，请稍后重试预览", 0xFFAA85));
            return;
        }
        if (pair == null) {
            pair = new Guides(player);
            guides.put(id, pair);
        }
        try {
            pair.set(upper, lower);
        } catch (RuntimeException e) {
            hideGuides(player);
            plugin.getLogger().log(java.util.logging.Level.WARNING, "边界预览创建失败", e);
        }
    }

    // Two stationary camera-space strips. They never enter a message queue.
    private final class Guides {
        final Player player;
        final List<TextDisplay> lines = new ArrayList<>(2);
        Location last;
        Guides(Player player) { this.player = player; }

        void set(double upper, double lower) {
            if (lines.isEmpty()) {
                last = player.getEyeLocation();
                add(upper, 0x43E6FF);
                add(lower, 0xFFBE52);
            } else {
                move(lines.get(0), upper);
                move(lines.get(1), lower);
            }
        }

        void add(double y, int rgb) {
            TextDisplay d = last.getWorld().spawn(last, TextDisplay.class, line -> {
                line.setVisibleByDefault(false);
                line.setPersistent(false);
                line.setGravity(false);
                line.setInvulnerable(true);
                line.setBillboard(Display.Billboard.CENTER);
                line.setTeleportDuration(1);
                line.setLineWidth(8192);
                line.setDefaultBackground(false);
                line.setBackgroundColor(Color.fromRGB(rgb));
                line.setSeeThrough(true);
                line.setBrightness(new Display.Brightness(15, 15));
                line.text(Menus.text("━".repeat(128), rgb));
                move(line, y);
            });
            lines.add(d);
            total++;
            player.showEntity(plugin, d);
        }

        void move(TextDisplay d, double y) {
            float thickness = .34f;
            d.setTransformation(new Transformation(
                new Vector3f(0, (float)y * HALF - .125f * thickness, -DEPTH),
                new Quaternionf(), new Vector3f(9, thickness, 1), new Quaternionf()));
        }

        boolean follow() {
            if (!player.isOnline() || player.isDead()) return false;
            Location eye = player.getEyeLocation();
            if (eye.getWorld() != last.getWorld()) return false;
            boolean moved = eye.distanceSquared(last) > .0001;
            for (TextDisplay d : lines)
                if (!d.isValid() || (moved && !d.teleport(eye))) return false;
            if (moved) last = eye;
            return true;
        }

        void clear() {
            total -= lines.size();
            lines.forEach(TextDisplay::remove);
            lines.clear();
        }
    }

    void publish(Barrage b) {
        Pending p = new Pending(b, ticks + 200);
        for (Screen s : screens.values()) {
            if (s.queue.size() >= limits.max() * 3) s.queue.removeFirst();
            s.queue.addLast(p);
        }
    }

    void tick() {
        if (!guides.isEmpty()) guides.values().removeIf(pair -> {
            if (pair.follow()) return false;
            pair.clear();
            return true;
        });
        if (++ticks % limits.interval() != 0 || screens.isEmpty()) return;
        var order = new ArrayList<>(screens.values());
        int budget = limits.spawns();
        for (int i = 0; i < order.size(); i++) {
            Screen s = order.get((cursor + i) % order.size());
            if (s.queue.isEmpty() && s.live.isEmpty()) continue;
            try {
                if (s.frame(budget > 0 && total < limits.total())) budget--;
            } catch (RuntimeException e) {
                s.clear();
                if (ticks >= nextWarning) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "弹幕渲染失败，已清理该观看实例", e);
                    nextWarning = ticks + 100;
                }
            }
        }
        // Keep rotating even when the active audience divides the spawn budget.
        cursor = (cursor + Math.max(1, limits.spawns() % order.size())) % order.size();
    }

    private final class Screen {
        final Player owner;
        View view;
        final ArrayDeque<Pending> queue = new ArrayDeque<>();
        final Map<Tracks.Flight, TextDisplay> live = new LinkedHashMap<>();
        Location last;

        Screen(Player owner, View view) { this.owner = owner; this.view = view; }

        void clear() {
            queue.clear();
            removeDisplays();
        }

        void reflow() {
            var previous = new ArrayList<>(live.keySet());
            for (var f : previous.reversed()) {
                if (queue.size() >= limits.max() * 3) queue.removeLast();
                queue.addFirst(new Pending(f.message, ticks + 200));
            }
            removeDisplays();
        }

        void removeDisplays() {
            total -= live.size();
            live.values().forEach(TextDisplay::remove);
            live.clear();
            last = null;
        }

        boolean frame(boolean allowSpawn) {
            if (!owner.isOnline() || owner.isDead()) { clear(); return false; }
            Location eye = owner.getEyeLocation();
            eye.setPitch(0);
            eye.setYaw(0);
            if (last != null && last.getWorld() != eye.getWorld()) { clear(); return false; }
            boolean moved = last == null || eye.distanceSquared(last) > .0001;
            if (moved) last = eye;
            var iter = live.entrySet().iterator();
            while (iter.hasNext()) {
                var entry = iter.next();
                var f = entry.getKey();
                var d = entry.getValue();
                f.distance += Tracks.STEP * view.speed() * limits.interval();
                if (f.done() || !d.isValid() || (moved && !d.teleport(eye))) {
                    d.remove();
                    total--;
                    iter.remove();
                } else position(d, f);
            }
            while (!queue.isEmpty() && queue.getFirst().expires() <= ticks) queue.removeFirst();
            if (!allowSpawn || queue.isEmpty() || live.size() >= limits.max()) return false;
            var flight = Tracks.place(queue.getFirst().message(), view, live.keySet());
            if (flight == null) return false;
            queue.removeFirst();
            TextDisplay d = eye.getWorld().spawn(eye, TextDisplay.class, display -> {
                display.setVisibleByDefault(false);
                display.setPersistent(false);
                display.setGravity(false);
                display.setInvulnerable(true);
                display.setBillboard(Display.Billboard.CENTER);
                display.setTeleportDuration(limits.interval());
                display.setInterpolationDuration(limits.interval());
                display.setLineWidth(8192);
                display.setDefaultBackground(false);
                display.setBackgroundColor(Color.fromARGB(0));
                display.setShadowed(true);
                display.setSeeThrough(true);
                display.setBrightness(new Display.Brightness(15, 15));
                display.text(flight.line.text());
                position(display, flight);
            });
            live.put(flight, d);
            total++;
            owner.showEntity(plugin, d);
            return true;
        }
    }

    private static void position(TextDisplay display, Tracks.Flight f) {
        // CENTER applies the actual client's camera orientation before our translation.
        // Keep the server-side anchor inside the viewer's chunk, even for very long text.
        var box = f.at();
        float scale = (float) (HALF * Tracks.PIXEL * box.scale() / .025);
        var offset = new Vector3f((float) box.x() * HALF, (float) box.y() * HALF - .125f * scale, -DEPTH);
        display.setTransformation(new Transformation(offset, new Quaternionf(), new Vector3f(scale), new Quaternionf()));
        display.setInterpolationDelay(0);
    }
}
