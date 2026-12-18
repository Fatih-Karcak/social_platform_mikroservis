package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.UUID;

/**
 * user-service'in {@code user.registered} olaylarından beslenen yerel kullanıcı dizini.
 * Sohbet oluştururken katılımcıların gerçek kullanıcılar olduğu doğrulanır (rastgele UUID'lerle
 * "hayalet" sohbet/grup oluşturma engellenir) — senkron servis çağrısı ve bağımlılığı olmadan.
 */
@Document(collection = "known_users")
public record KnownUser(@Id UUID id, String username) {}
