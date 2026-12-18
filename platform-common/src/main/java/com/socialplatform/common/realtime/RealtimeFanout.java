package com.socialplatform.common.realtime;

import java.util.Collection;
import java.util.UUID;

/**
 * Kullanıcılara gerçek zamanlı olay iletimi. Uygulama birden fazla instance ile çalıştığında kullanıcının
 * WebSocket'i HERHANGİ bir instance'a bağlı olabilir; bu yüzden iletim tüm instance'lara dağıtılır ve
 * her biri yalnızca kendi yerel oturumlarına teslim eder.
 * <p>Teslim "en fazla bir kez"dir: kalıcı veri önce veritabanına yazılır, bağlantısı kopan istemci
 * yeniden bağlandığında eksikleri REST üzerinden senkronize eder.
 */
public interface RealtimeFanout {

    void sendToUsers(Collection<UUID> userIds, String destination, Object payload);
}
