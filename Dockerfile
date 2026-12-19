FROM eclipse-temurin:21-jre-alpine
ARG MODULE
COPY ${MODULE}/target/${MODULE}-*.jar /app.jar
USER 10001
ENTRYPOINT ["java","-XX:ActiveProcessorCount=2","-XX:+UseSerialGC","-XX:TieredStopAtLevel=1","-Xmx160m","-jar","/app.jar"]
