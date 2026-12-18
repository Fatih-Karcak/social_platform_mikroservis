# syntax=docker/dockerfile:1.7
# Tüm Spring Boot servisleri için ortak, çok aşamalı imaj. Bağlam depo köküdür (servisler platform-common'a bağlı).
# Kullanım: docker build -f docker/service.Dockerfile --build-arg SERVICE=user-service --build-arg PORT=8081 .

# İsteğe bağlı yerel Maven deposu tohumu. Varsayılanı boştur; derleme yine Maven Central'dan çözer.
# CI (ya da ~/.m2'si dolu bir geliştirici) bunu adlandırılmış bağlamla ezebilir:
#   docker build --build-context m2-seed=$HOME/.m2/repository ...   (compose: build.additional_contexts)
# Neden: paylaşımlı CI IP'lerinden imaj içinde toplu indirme Maven Central'ın oran sınırına takılır (429/404).
FROM scratch AS m2-seed

FROM maven:3.9-eclipse-temurin-25 AS build
ARG SERVICE
WORKDIR /src
# Reactor tüm modül pom'larını okur; kaynak olarak yalnızca platform-common ve hedef servis kopyalanır
COPY pom.xml .
COPY platform-common/pom.xml platform-common/
COPY eureka-server/pom.xml eureka-server/
COPY api-gateway/pom.xml api-gateway/
COPY user-service/pom.xml user-service/
COPY feed-service/pom.xml feed-service/
COPY media-service/pom.xml media-service/
COPY messaging-service/pom.xml messaging-service/
COPY notification-service/pom.xml notification-service/
COPY platform-common/src platform-common/src
COPY ${SERVICE}/src ${SERVICE}/src
# Testler CI'da (mvn verify) koşar; imaj derlemesi yalnızca paketler. ~/.m2 önbelleği (cache mount) tüm servis
# imajları arasında paylaşılır: servisler sırayla derlenirse bağımlılıklar yalnızca bir kez indirilir.
# -U: önbellekte "indirilemedi" olarak işaretlenmiş eserler (ör. geçici 429) bir sonraki derlemede yeniden denenir.
RUN --mount=type=cache,target=/root/.m2 --mount=type=bind,from=m2-seed,target=/m2-seed \
    test -n "${SERVICE}" \
 && mkdir -p /root/.m2/repository && cp -Rn /m2-seed/. /root/.m2/repository/ \
 && mvn -B -q -U -DskipTests -pl "${SERVICE}" -am package \
 && cp "${SERVICE}"/target/*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination /layers

FROM eclipse-temurin:25-jre-alpine
ARG PORT=8080
ENV PORT=${PORT} \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/urandom"
# root olmayan kullanıcı; dosyalar root'a ait ve salt okunur kalır
RUN addgroup -S app && adduser -S -G app -H -s /sbin/nologin app
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER app
EXPOSE ${PORT}
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/actuator/health/liveness" > /dev/null || exit 1
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "org.springframework.boot.loader.launch.JarLauncher"]
