package cn.danmaku;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;

public final class Danmaku extends JavaPlugin implements Listener, Menus.Host, BasicCommand {
    private static final String USE = "danmaku.use", ADMIN = "danmaku.admin";
    private static final List<String> EFFECTS = List.of("wave","arc","zoom");
    private final Gate gate = new Gate();
    private final Map<UUID, Profile> users = new HashMap<>();
    private final Map<Player, Route> routes = new ConcurrentHashMap<>();
    private final AtomicInteger scheduled = new AtomicInteger();
    private record Route(Menus.Input input) {}
    private Renderer renderer;
    private Menus menus;
    private Profiles store;
    private Rules rules;
    private Path path;

    @Override public void onEnable() {
        saveDefaultConfig();
        path = getDataFolder().toPath().resolve("config.yml");
        try {
            rules = Rules.load(path);
            store = new Profiles(path.getParent().resolve("players"), getLogger());
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "配置初始化失败，请检查 config.yml 和目录权限", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        renderer = new Renderer(this, rules.limits());
        menus = new Menus(this, this, renderer);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(menus, this);
        registerCommand("barrage", "发送弹幕和打开个人设置", List.of("dm"), this);
        Bukkit.getOnlinePlayers().forEach(this::join);
        Bukkit.getScheduler().runTaskTimer(this, renderer::tick, 1, 1);
        Bukkit.getScheduler().runTaskTimer(this, () -> gate.prune(now()), 1200, 1200);
    }

    @Override public void onDisable() {
        routes.clear();
        if (menus != null) Bukkit.getOnlinePlayers().forEach(menus::close);
        if (renderer != null) renderer.stop();
        if (store != null) store.close();
        users.clear();
    }

    private static long now() { return System.nanoTime() / 1_000_000; }
    private static void say(CommandSender to, String s) { to.sendMessage(Menus.text("◆ " + s, 0x7EE6FF)); }
    private static void error(CommandSender to, String s) { to.sendMessage(Menus.text("◆ " + s, 0xFFAA85)); }

    @EventHandler public void onJoin(PlayerJoinEvent e) { join(e.getPlayer()); }
    private void join(Player p) {
        users.put(p.getUniqueId(), store.load(p.getUniqueId(), rules.defaults()));
        apply(p);
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        routes.remove(p);
        renderer.forget(p);
        users.remove(p.getUniqueId());
    }

    @EventHandler public void death(PlayerDeathEvent e) { renderer.forget(e.getEntity()); }
    @EventHandler public void respawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (p.isOnline() && get(p) != null) renderer.watch(p, get(p).view());
        });
    }
    @EventHandler public void world(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        renderer.forget(p);
        if (get(p) != null) renderer.watch(p, get(p).view());
    }

    @Override public Profile get(Player p) { return users.get(p.getUniqueId()); }
    @Override public void reset(Player p) {
        users.put(p.getUniqueId(), rules.defaults());
        changed(p);
    }
    @Override public void changed(Player p) {
        apply(p);
        store.save(p.getUniqueId(), get(p));
    }
    private void apply(Player p) {
        Profile profile = get(p);
        renderer.watch(p, profile.view());
        if (profile.chat) routes.put(p, new Route(null)); else routes.remove(p);
    }
    @Override public void prompt(Player p, Menus.Input input) {
        Route route = new Route(input);
        routes.put(p, route);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (routes.get(p) == route) {
                apply(p);
                say(p, "已结束输入，原设置保留");
            }
        }, 1200);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void chat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Route route = routes.get(p);
        if (route == null) return;
        String value = PlainTextComponentSerializer.plainText().serialize(e.originalMessage());
        if (value.startsWith("/")) return;
        e.setCancelled(true);
        if (scheduled.incrementAndGet() > 512) { scheduled.decrementAndGet(); return; }
        Bukkit.getScheduler().runTask(this, () -> {
            scheduled.decrementAndGet();
            if (!p.isOnline() || routes.get(p) != route) return;
            if (!p.hasPermission(USE)) {
                routes.remove(p);
                error(p, "没有弹幕权限，已恢复普通聊天");
                return;
            }
            Menus.Input input = route.input();
            if (input == null) {
                send(p, value, Barrage.Motion.SCROLL);
                return;
            }
            String text = value.strip();
            if (!text.equals("取消") && !text.equalsIgnoreCase("cancel")) {
                try {
                    if (text.length() > 32) throw new IllegalArgumentException("输入过长");
                    input.accept().accept(text);
                } catch (IllegalArgumentException ex) {
                    error(p, ex.getMessage() + "，请重新输入或发送「取消」");
                    return;
                }
            }
            changed(p);
            menus.open(p, input.page());
        });
    }

    private void send(Player player, String raw, Barrage.Motion effect) {
        try {
            String value = Barrage.check(raw, rules.length());
            gate.admit(player.getUniqueId(), now(), rules.cooldown(), rules.rate());
            Profile p = get(player);
            renderer.publish(Barrage.make(player.getName(), value, p.size, p.palette(), p.reverse, effect));
            if (!p.enabled) say(player, "已发送，当前已关闭观看");
        } catch (IllegalArgumentException e) {
            error(player, e.getMessage());
        }
    }

    @Override public boolean canUse(CommandSender sender) {
        return sender.hasPermission(USE) || sender.hasPermission(ADMIN);
    }

    @Override public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("admin") || sub.equals("super")) {
            if (!sender.hasPermission(ADMIN)) { error(sender, "需要管理员权限"); return; }
            if (sub.equals("admin")) admin(sender, args);
            else if (sender instanceof Player p && args.length >= 3 && EFFECTS.contains(args[1].toLowerCase(Locale.ROOT)))
                send(p, String.join(" ", Arrays.copyOfRange(args, 2, args.length)),
                    Barrage.Motion.valueOf(args[1].toUpperCase(Locale.ROOT)));
            else error(sender, "管理员玩家用法 /dm super <wave|arc|zoom> <内容>");
            return;
        }
        if (!sender.hasPermission(USE)) { error(sender, "没有弹幕权限"); return; }
        if (sub.equals("help") && args.length <= 1) {
            say(sender, "/dm <内容>  发送弹幕  ·  /dm gui  打开设置");
            say(sender, "/dm on | off | toggle  控制观看  ·  /dm help  帮助");
            if (sender.hasPermission(ADMIN)) {
                say(sender, "/dm admin cooldown <秒> | maxlength <字数> | info | reload");
                say(sender, "/dm super wave | arc | zoom <内容>");
            }
            return;
        }
        if (!(sender instanceof Player p) || get(p) == null) { error(sender, "仅在线玩家可以使用此操作"); return; }
        Profile profile = get(p);
        if (args.length == 1 && sub.equals("gui")) {
            Route route = routes.get(p);
            if (route != null && route.input() != null) apply(p);
            menus.open(p, Menus.Page.HOME);
        } else if (args.length == 1 && List.of("on", "off", "toggle").contains(sub)) {
            profile.enabled = sub.equals("on") || (sub.equals("toggle") && !profile.enabled);
            renderer.watch(p, profile.view());
            store.save(p.getUniqueId(), profile);
            say(p, profile.enabled ? "弹幕显示已开启" : "弹幕显示已关闭");
        } else send(p, String.join(" ", args), Barrage.Motion.SCROLL);
    }

    private void admin(CommandSender sender, String[] args) {
        String key = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        try {
            if (args.length == 2 && key.equals("reload")) {
                rules = Rules.load(path);
                renderer.configure(rules.limits());
                say(sender, "已重载配置");
            } else if (args.length == 3 && (key.equals("cooldown") || key.equals("maxlength"))) {
                rules = rules.change(path, key, args[2]);
                renderer.configure(rules.limits());
                say(sender, "已保存并生效");
            } else if (!key.equals("info") || args.length != 2) {
                error(sender, "/dm admin cooldown <0–3600> | maxlength <1–256> | reload | info");
                return;
            }
            var l = rules.limits();
            var d = rules.defaults();
            say(sender, "冷却 " + rules.cooldown() + " 秒  ·  最多 " + rules.length() + " 字符  ·  全服 " + rules.rate() + " 条/秒");
            say(sender, "每人 " + l.max() + " 条  ·  全服 " + l.total() + " 个实体  ·  每 " + l.interval()
                + " tick 更新  ·  每次新建上限 " + l.spawns());
            say(sender, "默认 " + d.region.title + "  ·  速度 ×" + d.speed + "  ·  大小 ×" + d.size + "  ·  " + Barrage.hex(d.color));
            say(sender, "默认显示 " + d.enabled + "  ·  署名 " + d.names + "  ·  聊天模式 " + d.chat + "  ·  渐变 " + d.gradient);
        } catch (IllegalArgumentException ex) {
            error(sender, ex.getMessage());
        } catch (Exception ex) {
            getLogger().log(Level.WARNING, "配置操作失败", ex);
            error(sender, "读写失败，请检查配置格式和文件权限，原规则仍有效");
        }
    }

    @Override public Collection<String> suggest(CommandSourceStack source, String[] args) {
        var sender = source.getSender();
        boolean admin = sender.hasPermission(ADMIN);
        List<String> options = new ArrayList<>();
        if (args.length <= 1) {
            if (sender.hasPermission(USE)) options.addAll(List.of("gui","on","off","toggle","help"));
            if (admin) options.addAll(List.of("admin","super"));
        } else if (admin && args[0].equalsIgnoreCase("admin")) {
            if (args.length == 2) options.addAll(List.of("cooldown","maxlength","info","reload"));
            else if (args.length == 3 && args[1].equalsIgnoreCase("cooldown")) options.addAll(List.of("0","1","3","5","10","30"));
            else if (args.length == 3 && args[1].equalsIgnoreCase("maxlength")) options.addAll(List.of("25","50","100","128","256"));
        } else if (admin && args.length == 2 && args[0].equalsIgnoreCase("super")) options.addAll(EFFECTS);
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}
