FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew bootJar -x test --no-daemon

FROM eclipse-temurin:25-jre
COPY --from=build /src/build/libs/*.jar /app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
