FROM eclipse-temurin:21-jre-alpine
ARG MODULE
COPY ${MODULE}/target/${MODULE}-*.jar /app.jar
USER 10001
ENTRYPOINT ["java","-Xmx192m","-jar","/app.jar"]
