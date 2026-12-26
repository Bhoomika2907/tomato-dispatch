FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
# Measured under load: about 400 MB in total. Render's free plan stops the app at 512 MB.
ENV JAVA_TOOL_OPTIONS="-Xmx160m -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1"
CMD ["java", "-jar", "app.jar"]