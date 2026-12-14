FROM europe-north1-docker.pkg.dev/cgr-nav/pull-through/nav.no/jre:openjdk-25

WORKDIR /app

COPY build/libs/pensjon-opptjening-godkjenner.jar /app/app.jar

ENV TZ="Europe/Oslo"
ENTRYPOINT ["java", "-XX:+UseG1GC", "-XX:MaxRAMPercentage=75.0", "-XX:InitialRAMPercentage=50.0", "-XX:+HeapDumpOnOutOfMemoryError", "-XX:HeapDumpPath=/tmp/", "-Xmx256m", "-Djdk.tls.client.protocols=TLSv1.2", "-jar", "/app/app.jar"]
