# Build the application artifacts on the host with `mvn clean package`, then
# package the selected module without downloading Maven dependencies again.
FROM dockerproxy.net/library/eclipse-temurin:21-jre
WORKDIR /app
ARG MODULE
COPY ${MODULE}/target/${MODULE}-1.0.0-SNAPSHOT.jar /app/app.jar
EXPOSE 8081 8082 8083 8084
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
