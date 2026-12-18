# Mesajlaşma: teslimat garantileri ve tasarım

Bu belge sohbetin hangi koşulda neyi garanti ettiğini ve hangi testin bunu kanıtladığını açıklar.

## Veri modeli

| Alan | Anlamı |
|---|---|
| `conversation.lastMessageSeq` | Sohbetteki son sıra numarası. Her mesajda `findAndModify` + `$inc` ile **atomik** artırılır. |
| `message.seq` | Sohbet içi **toplam sıra**. Sıralama ve "şundan sonrasını ver" sorguları bunun üzerinedir; saat (createdAt) değil. |
| `(conversationId, senderId, clientMessageId)` benzersiz indeksi | İstemci üretimli UUID ile **idempotent gönderim**: aynı mesaj yeniden gönderilirse (WS + REST yedeği, ağ tekrarı) ikinci kayıt oluşmaz, ilki döner. |
| `conversation.readSeq[userId]`, `deliveredSeq[userId]` | Okundu / iletildi **filigranları**. Yalnızca `max` ile ilerler (geri gitmez); geç gelen eski bir bildirim durumu bozmaz. |
| `directKey` benzersiz indeksi | Aynı iki kişi arasında yarışsız tek birebir sohbet. |

Okunmamış sayısı `lastMessageSeq - readSeq[me]` ile hesaplanır; ayrı sayaç tutulmaz, dolayısıyla sayaç kayması olmaz.

**Bilinen sapma:** `$inc` ile sıra alındıktan sonra ekleme başarısız olursa (ör. idempotent tekrar yarışı) o `seq` boş kalır. İstemci bunu boşluk olarak görür ve sunucudan doğrular (aşağıda); veri kaybı olmaz, ancak okunmamış sayısı boşluk kadar fazla görünebilir.

## Gerçek zamanlı iletim (at-most-once) + yakalama (exactly-once görünüm)

```
SEND /app/chat.send ──▶ MessagingService.save (Mongo) ──▶ Redis pub/sub "realtime:messaging"
                                                              │ (her instance dinler)
                                                              ▼
                                          ilgili kullanıcının yerel oturumları ──▶ /user/queue/messages
```

- Redis pub/sub **en fazla bir kez**dir: o anda bağlı olmayan, yavaş ya da başka bir instance'a geç bağlanan istemci bir çerçeveyi kaçırabilir; çerçeveler sırasız da gelebilir (yük testinde 50 çift / 5.900 mesajda 138 sırasız çerçeve gözlendi).
- Bu yüzden istemci gerçek zamanlı akışa **güvenmez, yalnızca hızlandırıcı** olarak kullanır:
  1. Sunucudan sayfa olarak alınan aralıklar "doğrulanmış" kabul edilir (`markVerified`).
  2. Her gelen mesajda `contiguousSeq` (boşluksuz ulaşılan en yüksek seq) hesaplanır. Boşluk varsa 1,5 sn beklenir (sırasız gelen çerçeve kendiliğinden kapatabilir), kapanmazsa `GET /conversations/{id}/messages?after=<contiguousSeq>` ile doldurulur.
  3. Yeniden bağlanınca tüm açık sohbetler aynı yoldan yakalanır.
  4. Mesajlar `id` (veya aynı gönderen + `clientMessageId`) ile birleştirilir: tekrar gelen çerçeve çift görünmez.
- Gönderim: önce WebSocket; 6 sn içinde sunucu yankısı gelmezse **aynı `clientMessageId`** ile REST'e düşülür (idempotent olduğundan çift mesaj oluşmaz). Başarısızsa mesaj "Tekrar dene" ile işaretlenir.

## Olay yayını (Kafka, at-least-once)

`message.sent` olayı mesaj belgesindeki `published=false` bayrağı üzerinden **gömülü outbox** ile yayınlanır (`MessageEventRelay`): Mongo'da çok belgeli işlem gerektirmez, Kafka onayı gelmeden bayrak çevrilmez, aynı anda tek instance yayınlar (kiralama belgesi, 15 sn). Olay kimliği mesaj kimliğinden türetilir; tüketiciler bu kimlikle tekrarları ayıklar.

## Yetkilendirme

- STOMP `CONNECT` JWT ister; SEND yalnızca `/app/**`, SUBSCRIBE yalnızca `/user/queue/**`. Başka kullanıcının kuyruğuna abone olmak ya da broker hedefine doğrudan yazmak engellenir (`ChatWebSocketIT`, `NotificationFlowIT`).
- Her işlemde sohbet katılımcılığı sunucuda denetlenir; üye olmayana **404** döner (varlık ifşa edilmez; E2E `IDOR` testi).
- Token süresi dolan ya da `logout-all` ile iptal edilen **dinlemedeki** oturum, bir sonraki itmede `SESSION_EXPIRED` ERROR çerçevesiyle kapatılır (iptal denetimi oturum başına en çok 15 sn'de bir Redis'e gider). İstemci token'ı yenileyip yeniden bağlanır.

## Bunu kanıtlayan testler

| Davranış | Test |
|---|---|
| Eşzamanlı gönderimde benzersiz, boşluksuz seq; idempotent tekrar | `messaging-service` `MessagingServiceIT` |
| Gerçek zamanlı iletim, alındı/okundu, yetkisiz abonelik/enjeksiyon reddi, oturum iptali | `ChatWebSocketIT` |
| Kesinti sırasında gelen mesajların yeniden bağlanınca alınması | `frontend/e2e/messaging.spec.ts` "outage" |
| Düşürülen bir çerçevenin boşluk tespitiyle doldurulması (devre dışı bırakılınca test başarısız oluyor) | `frontend/e2e/messaging.spec.ts` "gap" |
| İstemci önbellek birleştirme, filigran ve boşluk hesabı | `frontend/src/lib/__tests__/chat-cache.test.ts` |
