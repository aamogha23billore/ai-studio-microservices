FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src src
RUN mvn -B -DskipTests package
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home-dir /app app
COPY --from=build /src/target/ai-text-service-0.0.1-SNAPSHOT.jar /app/app.jar
USER app
EXPOSE 9091
ENTRYPOINT ["java","-Duser.timezone=UTC","-jar","/app/app.jar"]
