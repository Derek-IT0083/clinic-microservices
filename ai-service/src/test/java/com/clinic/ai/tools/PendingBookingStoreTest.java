package com.clinic.ai.tools;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PendingBookingStoreTest {

    private final PendingBookingStore store = new PendingBookingStore();

    @Test
    void ownerCanTakeOnlyOnce() {
        var p = store.create("u1", 6L, "摘要");
        assertThat(store.take(p.pendingId(), "u1")).isPresent();
        assertThat(store.take(p.pendingId(), "u1")).isEmpty();
    }

    @Test
    void otherUserCannotTakeOrConsumeIt() {
        var p = store.create("u1", 6L, "摘要");
        assertThat(store.take(p.pendingId(), "u2")).isEmpty();
        assertThat(store.take(p.pendingId(), "u1")).isPresent();   // 別人的嘗試沒有毀掉紀錄
    }

    @Test
    void unknownIdIsEmpty() {
        assertThat(store.take("nope", "u1")).isEmpty();
    }
}