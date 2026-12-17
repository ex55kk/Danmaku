package cn.danmaku;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.*;
import org.bukkit.configuration.file.YamlConfiguration;

final class Profiles implements AutoCloseable {
    private final Path directory;
    private final Logger log;
    private final Map<UUID, String> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor();

    Profiles(Path directory, Logger log) throws IOException {
        this.directory = Files.createDirectories(directory);
        this.log = log;
        writer.scheduleWithFixedDelay(this::flush, 250, 250, TimeUnit.MILLISECONDS);
    }

    Profile load(UUID id, Profile fallback) {
        var file = directory.resolve(id + ".yml");
        try {
            String snapshot = pending.get(id);
            if (snapshot == null && Files.notExists(file)) {
                save(id, fallback);
                return fallback;
            }
            var y = new YamlConfiguration();
            y.loadFromString(snapshot != null ? snapshot : Files.readString(file));
            if (!id.toString().equals(y.getString("uuid"))) throw new IOException("UUID 不一致");
            return Profile.read(y);
        } catch (Exception e) {
            log.log(Level.WARNING, "无法读取 " + file + "，本次使用默认值", e);
            try {
                if (Files.isRegularFile(file)) Files.copy(file,
                    file.resolveSibling(id + ".invalid-" + System.currentTimeMillis() + ".yml"));
            } catch (IOException backup) {
                log.log(Level.WARNING, "无法备份损坏的档案 " + id, backup);
            }
            return fallback;
        }
    }

    void save(UUID id, Profile profile) {
        pending.put(id, profile.yaml(id));
    }

    static void atomic(Path target, String value) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), "dm-", ".tmp");
        try {
            Files.writeString(temp, value);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void flush() {
        pending.forEach((id, data) -> {
            try {
                atomic(directory.resolve(id + ".yml"), data);
                pending.remove(id, data);
            } catch (IOException e) {
                log.log(Level.SEVERE, "玩家配置写入失败 " + id, e);
            }
        });
    }

    @Override public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                log.severe("玩家配置写入超时");
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        flush();
    }
}
