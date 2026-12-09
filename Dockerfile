FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /workspace
COPY pom.xml .
COPY .mvn/settings.xml .mvn/settings.xml
RUN mvn -s /workspace/.mvn/settings.xml -B -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -s /workspace/.mvn/settings.xml -B -DskipTests package && \
    cp "$(find target -maxdepth 1 -name '*.jar' ! -name '*.original' | head -n 1)" app.jar

FROM eclipse-temurin:17-jre

WORKDIR /app
ENV SERVER_PORT=9000 \
    API_CONTEXT_PATH=/mapi

COPY --from=build /workspace/app.jar /app/app.jar

EXPOSE 9000

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
