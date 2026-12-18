package com.socialplatform.feed_service.dto;

import com.socialplatform.feed_service.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CursorTest {

    @Test
    void roundTrips() {
        Cursor c = new Cursor(Instant.parse("2026-01-02T03:04:05.123456Z"), UUID.randomUUID());
        assertThat(Cursor.decode(c.encode())).isEqualTo(c);
    }

    @Test
    void blankMeansFirstPage() {
        assertThat(Cursor.decode(null)).isEqualTo(Cursor.START);
        assertThat(Cursor.decode("")).isEqualTo(Cursor.START);
    }

    @Test
    void rejectsTamperedCursor() {
        assertThatThrownBy(() -> Cursor.decode("%%%")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Cursor.decode("bm90LWEtY3Vyc29y")).isInstanceOf(BadRequestException.class);
    }
}
