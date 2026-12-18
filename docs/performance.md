# Performans ölçümleri

**Ortam ve dürüstlük notu:** Tüm ölçümler tek bir paylaşımlı 4 vCPU / 15 GB Linux sanal makinesinde, tüm yığın (13 konteyner) **ve** yük üreteci (k6 1.4.2) aynı makinedeyken alındı. Mutlak sayılar üretim kapasitesi değildir; regresyon karşılaştırması için temel çizgidir. Gecikmeler web (nginx) → gateway → servis yolunun tamamını içerir.

## HTTP karışık yük — `loadtest/http-mixed.js`

40 sanal kullanıcı, 60 sn; zaman akışı okuma, gönderi oluşturma, beğeni (PUT), gönderi detayı.

| Metrik | Değer |
|---|---|
| İstek | 4.832, **0 hata** |
| Ortalama / p95 / p99 | 11,4 ms / 18,1 ms / 128,9 ms |
| p95 — zaman akışı / gönderi / beğeni / oluşturma | 16,5 / 15,4 / 20 / 15,7 ms |

## Sohbet uçtan uca gecikmesi — `loadtest/chat-latency.js`

Her çift iki WebSocket (STOMP) kullanıcısı; A gönderir, B'nin aldığı ana kadar ölçülür (kalıcı yazma + Redis fanout dahil).

| Senaryo | Gönderilen = alınan | Gecikme ort / p95 / p99 / maks | Çift | Hata |
|---|---|---|---|---|
| 25 çift (50 WS) | 2.950 = 2.950 | — / 99 ms / 171,5 ms / — | 0 | 0 |
| 50 çift (100 WS) | 5.900 = 5.900 | 31,6 / 76 / 113 / 137 ms | 0 | 0 |

`ws_connecting` p95 = 140 ms. 50 çiftte 138 çerçeve sırasız geldi; bu ölçüm istemcideki boşluk tespitinin (docs/messaging.md) gerekçesidir ve eşik olarak kullanılmaz.

Yük sonrası: üç PostgreSQL outbox'ında ve messaging'de **yayınlanmamış olay 0**, Kafka tüketici grubu gecikmesi 0 (messaging 8.902 mesaj, feed 1.616 olay, users 337 olay).

## Yeniden çalıştırma

```bash
K6_NO_USAGE_REPORT=true k6 run -e BASE_URL=http://localhost:3000 loadtest/http-mixed.js
```

```bash
K6_NO_USAGE_REPORT=true k6 run -e BASE_URL=http://localhost:3000 -e PAIRS=50 loadtest/chat-latency.js
```

Betikler eşik (threshold) tanımlar; aşılırsa k6 sıfırdan farklı çıkış kodu döner.

## Ölçülmeyenler

- Yatay ölçek (birden çok instance): gerçek zamanlı iletim tüm instance'ların dinlediği Redis kanalı üzerinden yapılır ve entegrasyon testleri bu yoldan geçer, ancak **iki instance ile test edilmedi ve yük altında ölçülmedi**.
- Uzun süreli (soak) test, bellek sızıntısı izleme, önyüz Web Vitals (LCP/INP) ölçümü.
