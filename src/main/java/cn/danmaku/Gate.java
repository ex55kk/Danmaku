package cn.danmaku;

import java.util.*;

final class Gate {
    private final Map<UUID, Long> last = new HashMap<>();
    private final ArrayDeque<Long> recent = new ArrayDeque<>();

    void admit(UUID id, long now, int cooldown, int rate) {
        Long before = last.get(id);
        if (before != null) {
            long remaining = cooldown * 1000L - (now - before);
            if (remaining > 0) throw new IllegalArgumentException("发送冷却中，还需 " + ((remaining + 999) / 1000) + " 秒");
        }
        while (!recent.isEmpty() && now - recent.getFirst() >= 1000) recent.removeFirst();
        if (recent.size() >= rate) throw new IllegalArgumentException("弹幕过于密集，请稍后再试");
        recent.addLast(now);
        last.put(id, now);
    }

    void prune(long now) { last.values().removeIf(t -> now - t >= 3_600_000L); }
}
