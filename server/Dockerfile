FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY --chmod=755 mvnw pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package -DskipTests && cp target/ledger-dompet-*.jar app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 app
COPY --from=build /src/app.jar app.jar
USER app
EXPOSE 8090
# Image JRE tidak membawa curl atau wget, jadi cek kesehatan memakai /dev/tcp milik bash.
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8090 && printf "GET /actuator/health/readiness HTTP/1.0\r\n\r\n" >&3 && grep -q "\"UP\"" <&3'
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
