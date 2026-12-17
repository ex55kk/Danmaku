package cn.danmaku;

import java.io.IOException;
import java.nio.file.Path;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

record Rules(int cooldown, int length, int rate, Renderer.Limits limits, YamlConfiguration config) {
    static Rules load(Path path) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.load(path.toFile());
        if (!yaml.isConfigurationSection("defaults")) throw new IllegalArgumentException("缺少 defaults");
        Profile.read(yaml.getConfigurationSection("defaults"));
        return new Rules(value(yaml,"cooldown",0,3600), value(yaml,"maxlength",1,256),
            value(yaml,"messages-per-second",1,200),
            new Renderer.Limits(value(yaml,"render.max-per-viewer",1,24),value(yaml,"render.max-total",1,2000),
                value(yaml,"render.interval-ticks",1,5), value(yaml,"render.spawns-per-frame",1,128)), yaml);
    }

    Profile defaults() { return Profile.read(config.getConfigurationSection("defaults")); }

    Rules change(Path path, String key, String input) throws IOException, InvalidConfigurationException {
        Rules next = load(path);
        int n;
        try { n = Integer.parseInt(input); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("参数必须为整数"); }
        var yaml = next.config();
        yaml.set(key, n);
        int cd = value(yaml, "cooldown", 0, 3600);
        int len = value(yaml, "maxlength", 1, 256);
        Profiles.atomic(path, yaml.saveToString());
        return new Rules(cd, len, next.rate(), next.limits(), yaml);
    }

    private static int value(YamlConfiguration y, String key, int min, int max) {
        int n = y.getInt(key);
        if (!y.isInt(key) || n < min || n > max)
            throw new IllegalArgumentException(key + " 需为 " + min + " 至 " + max + " 的整数");
        return n;
    }
}
