# syntax=docker/dockerfile:1

# ---------- build ----------
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /workspace

# 의존성 레이어를 소스와 분리해 캐싱한다. src가 바뀌어도 이 레이어는 재사용된다.
COPY gradlew ./
COPY gradle gradle
COPY settings.gradle build.gradle ./
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies

COPY src src
RUN ./gradlew --no-daemon bootJar \
 && cp build/libs/deployment-lab-*.jar app.jar

# Boot 4의 layered jar 추출. 예전 `-Djarmode=layertools`가 아니라 `-Djarmode=tools`다.
# 결과: application/app.jar (Main-Class가 앱 클래스, Class-Path가 lib/ 참조) + dependencies/lib/*.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# ---------- runtime ----------
# JDK가 아니라 JRE. 이미지 크기 때문이다.
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN groupadd --system --gid 1001 spring \
 && useradd --system --uid 1001 --gid spring --no-create-home spring

# 각 레이어의 *내용물*을 같은 디렉터리에 푼다.
# dependencies/lib/ -> /app/lib/, application/app.jar -> /app/app.jar 가 되어야
# jar 매니페스트의 Class-Path(lib/...)가 맞아떨어진다.
# 변경 빈도가 낮은 레이어부터 복사해서 캐시 적중률을 높인다.
COPY --from=builder --chown=spring:spring /workspace/extracted/dependencies/ ./
COPY --from=builder --chown=spring:spring /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=spring:spring /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=spring:spring /workspace/extracted/application/ ./

USER spring:spring
EXPOSE 8080

# 컨테이너 메모리 limit 기준으로 힙을 잡는다. 이게 없으면 JVM이 노드 전체 메모리를 보고
# 힙을 과하게 잡아 OOMKilled로 죽는다.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

# exec를 써서 java가 PID 1이 되게 한다. 그래야 SIGTERM이 JVM에 직접 전달되어
# graceful shutdown이 동작한다.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
