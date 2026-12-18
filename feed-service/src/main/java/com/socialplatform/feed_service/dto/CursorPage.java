package com.socialplatform.feed_service.dto;

import java.util.List;

/** Sonsuz kaydırma için cursor tabanlı sayfa. {@code nextCursor == null} ise son sayfadır. */
public record CursorPage<T>(List<T> items, String nextCursor) {}
