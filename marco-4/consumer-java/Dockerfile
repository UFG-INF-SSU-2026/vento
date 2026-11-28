# compilação do backend
FROM maven:3.9-eclipse-temurin-17 AS construcao
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -q package -DskipTests

# execução (o openssl é usado pela preparação dos certificados)
FROM eclipse-temurin:17-jre
RUN apt-get update && apt-get install -y --no-install-recommends openssl && rm -rf /var/lib/apt/lists/*
COPY --from=construcao /app/target/consumer.jar /app/consumer.jar
WORKDIR /app/execucao
CMD ["java", "-jar", "/app/consumer.jar"]
