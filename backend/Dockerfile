# --- build ---
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

# --- run ---
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app/target/learning-hub-*.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
