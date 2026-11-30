# Arquivo criado pela IA para empacotar a agencia Java em um container.

# Etapa 1: compila o jar com Maven (a imagem final nao leva o Maven nem o codigo-fonte)
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /app
COPY pom.xml ./
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q package -DskipTests

# Etapa 2: imagem de execucao
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/agencia-1.0.0.jar agencia.jar
ENV DATA_DIR=/dados
VOLUME /dados
CMD ["java", "-jar", "agencia.jar"]
