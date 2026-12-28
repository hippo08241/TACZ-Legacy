package com.tacz.legacy.client.sound;

import net.minecraft.util.ResourceLocation;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 同一实体、同一音效的同时播放数量限制（上游 1.2.0 SoundPlayManager 的 TRACKED_GUN_SOUNDS）。
 * 达到上限时停掉最早开始的那个，再播放新的。
 */
final class SoundConcurrencyLimiter<H> {
    private final Map<Key, ArrayDeque<H>> tracked = new HashMap<>();
    private final Predicate<H> isActive;
    private final Consumer<H> stop;

    SoundConcurrencyLimiter(Predicate<H> isActive, Consumer<H> stop) {
        this.isActive = isActive;
        this.stop = stop;
    }

    /** 播放新音效前调用：清掉已结束的，并停掉超出 {@code limit - 1} 的最早音效。 */
    void beforePlay(int entityId, ResourceLocation soundId, int limit) {
        Key key = new Key(entityId, soundId);
        ArrayDeque<H> sounds = tracked.get(key);
        if (sounds == null) {
            return;
        }
        sounds.removeIf(handle -> !isActive.test(handle));
        int toStop = sounds.size() - limit + 1;
        Iterator<H> iterator = sounds.iterator();
        while (toStop > 0 && iterator.hasNext()) {
            stop.accept(iterator.next());
            iterator.remove();
            toStop--;
        }
        if (sounds.isEmpty()) {
            tracked.remove(key);
        }
    }

    void track(int entityId, ResourceLocation soundId, H handle) {
        tracked.computeIfAbsent(new Key(entityId, soundId), key -> new ArrayDeque<>()).addLast(handle);
    }

    /** 移除已结束的音效。 */
    void prune() {
        Iterator<Map.Entry<Key, ArrayDeque<H>>> entries = tracked.entrySet().iterator();
        while (entries.hasNext()) {
            ArrayDeque<H> sounds = entries.next().getValue();
            sounds.removeIf(handle -> !isActive.test(handle));
            if (sounds.isEmpty()) {
                entries.remove();
            }
        }
    }

    /** 停止并清空全部（离开世界时）。 */
    void stopAll() {
        for (ArrayDeque<H> sounds : tracked.values()) {
            sounds.forEach(stop);
        }
        tracked.clear();
    }

    boolean isEmpty() {
        return tracked.isEmpty();
    }

    int size() {
        int count = 0;
        for (ArrayDeque<H> sounds : tracked.values()) {
            count += sounds.size();
        }
        return count;
    }

    private static final class Key {
        private final int entityId;
        private final ResourceLocation soundId;

        private Key(int entityId, ResourceLocation soundId) {
            this.entityId = entityId;
            this.soundId = soundId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            Key that = (Key) o;
            return entityId == that.entityId && soundId.equals(that.soundId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(entityId, soundId);
        }
    }
}
