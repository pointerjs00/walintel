# Servidor da wishlist do WalIntel. Construir a partir da raiz do repositório:
#   docker build -f server/Dockerfile .
# A versão do Playwright da imagem final tem de ser a mesma de gradle/libs.versions.toml (playwright).

# O build é JVM puro: corre na plataforma de quem constrói (sem QEMU); só a imagem final muda de arquitetura.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
# Só :core e :server entram na imagem: sem a app (e sem o Android Gradle Plugin) na construção.
RUN sed -i 's/, *":app"//' settings.gradle.kts \
    && printf '' > build.gradle.kts \
    && chmod +x gradlew \
    && ./gradlew --no-daemon -q :server:installDist

FROM mcr.microsoft.com/playwright/java:v1.65.2-noble
LABEL org.opencontainers.image.source="https://github.com/pointerjs00/walintel"
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 \
    TZ=Europe/Lisbon \
    WALINTEL_DATA=/data \
    WALINTEL_PORT=8787
COPY --from=build /src/server/build/install/walintel-server /app
# As jars vêm da cache do Gradle com modo 600 (dono root): o pwuser tem de as poder ler.
RUN chmod -R a+rX /app && mkdir -p /data && chown pwuser:pwuser /data \
    && ln -s /app/bin/walintel-server /usr/local/bin/walintel-server
USER pwuser
VOLUME /data
ENTRYPOINT ["/app/bin/walintel-server"]
