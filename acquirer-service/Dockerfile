# Le service est compilé et testé avant (mvn verify), l'image prend seulement le résultat.
# En local : mvn -pl acquirer-service package, puis docker build -t acquirer-service acquirer-service
FROM eclipse-temurin:21-jre

# Le service ne tourne pas en administrateur
RUN useradd --system --no-create-home cartati
USER cartati

COPY target/acquirer-service-*.jar /app.jar

# Réglages pour une petite machine de 512 Mo
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"

EXPOSE 8070
ENTRYPOINT ["java", "-jar", "/app.jar"]
