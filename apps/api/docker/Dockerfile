# Stage 1: Build da aplicação
FROM eclipse-temurin:25.0.5.1_2-jdk-alpine-3.24@sha256:22edbb1021420ae6e248519d1af07577742314d67d4c60fcbb2e285b7e47fa78 AS builder
WORKDIR /app

# Este Dockerfile é usado com o contexto da raiz do monorepo
# (docker build -f apps/api/docker/Dockerfile .).
# Copia o wrapper e os dois projetos Gradle para manter o build configurado.
COPY gradlew settings.gradle build.gradle ./
COPY gradle/ gradle/
COPY apps/api/build.gradle apps/api/build.gradle
COPY apps/api/gradle.lockfile apps/api/gradle.lockfile
COPY apps/security/build.gradle apps/security/build.gradle

# Baixa o Gradle e as dependências do bootJar. O Maven Central às vezes responde 429;
# cada nova tentativa aproveita o que já foi baixado. Sem sucesso, o build para aqui.
RUN chmod +x gradlew && \
    for wait in 10 20 40 0; do \
        ./gradlew :apps:api:downloadBootJarDependencies --no-daemon -PskipSpotless && exit 0; \
        [ "$wait" -eq 0 ] || { echo "Download falhou; nova tentativa em ${wait}s" >&2; sleep "$wait"; }; \
    done; \
    echo "Não foi possível baixar as dependências após 4 tentativas" >&2; \
    exit 1

# Copia apenas o código fonte principal da API
COPY apps/api/src/main apps/api/src/main

# Compila o JAR executável da aplicação e separa o Boot JAR do artefato
# `-plain`, sem acoplar a imagem a uma versão específica. A mesma versão de
# service.version (estágio final) vai para app.version e para os logs.
# --offline: tudo já foi baixado na camada anterior.
ARG SERVICE_VERSION=unknown
RUN ./gradlew :apps:api:bootJar --no-daemon --offline -PskipSpotless -x test -PappVersion="${SERVICE_VERSION}" && \
    boot_jar="$(find apps/api/build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' -print -quit)" && \
    test -n "$boot_jar" && cp "$boot_jar" /app/workshop.jar

# Stage 2: OpenTelemetry Java Agent, baixado do Maven Central com checksum fixado.
# Usa wget/sha256sum do busybox para funcionar com o builder legado e com BuildKit.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS otel-agent
RUN mkdir -p /otel && \
    for wait in 10 20 40 0; do \
        wget -q -O /otel/opentelemetry-javaagent.jar \
            https://repo1.maven.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.32.0/opentelemetry-javaagent-2.32.0.jar && break; \
        [ "$wait" -ne 0 ] || exit 1; \
        echo "Download do agente falhou; nova tentativa em ${wait}s" >&2; \
        sleep "$wait"; \
    done && \
    echo "f787eb6c7f3d18e69a431e108a15278d25ee37f83d68b678f621e063f3988f82  /otel/opentelemetry-javaagent.jar" | sha256sum -c - && \
    chmod 644 /otel/opentelemetry-javaagent.jar

# Stage 3: Runtime seguro e enxuto
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS runtime
WORKDIR /app

# Aplica patches de segurança do Alpine e adiciona tzdata/ca-certificates.
# v3.24/main/aarch64 ainda está em busybox 1.37.0-r32; puxa os pacotes corrigidos do v3.25.
RUN apk --no-cache upgrade && \
    apk --no-cache add --upgrade --repository=https://dl-cdn.alpinelinux.org/alpine/v3.25/main busybox busybox-binsh ssl_client && \
    apk --no-cache add tzdata ca-certificates

# Cria usuário e grupo não-privilegiados para execução da aplicação
RUN addgroup -g 1001 -S appgroup && \
    adduser -u 1001 -S appuser -G appgroup

# Garante a existência dos diretórios esperados pelos volumes de chaves
RUN mkdir -p /app/config/keys /app/config/qa_keys && \
    chown -R appuser:appgroup /app

# Copia o JAR do estágio de build com permissão do appuser
COPY --from=builder --chown=appuser:appgroup /app/workshop.jar app.jar

# Java Agent e configuração ficam na imagem, mas só são ativados pelo compose
# (-javaagent em JAVA_TOOL_OPTIONS); o ENTRYPOINT não muda.
COPY --from=otel-agent /otel/opentelemetry-javaagent.jar /otel/opentelemetry-javaagent.jar
COPY apps/api/otel/javaagent.properties /otel/javaagent.properties

# Versão do build vai para service.version na cópia da imagem (nunca no arquivo do repo).
# Só [A-Za-z0-9._-] para não quebrar o formato key=value do .properties.
ARG SERVICE_VERSION=unknown
RUN if ! printf '%s' "${SERVICE_VERSION}" | grep -Eq '^[A-Za-z0-9._-]+$'; then \
        echo "SERVICE_VERSION inválido: use somente letras, dígitos, '.', '_' e '-'" >&2; \
        exit 1; \
    fi && \
    sed -i "s|^otel.resource.attributes=service.namespace=workshop\$|otel.resource.attributes=service.namespace=workshop,service.version=${SERVICE_VERSION}|" /otel/javaagent.properties && \
    grep -Fqx "otel.resource.attributes=service.namespace=workshop,service.version=${SERVICE_VERSION}" /otel/javaagent.properties

# Define a execução como usuário não-root
USER appuser

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
