FROM eclipse-temurin:21-jre

ARG JAR_FILE=server/build/libs/gympro-server-all.jar

RUN groupadd --system --gid 1001 gympro \
    && useradd --system --uid 1001 --gid gympro --create-home --home-dir /home/gympro gympro \
    && mkdir -p /opt/gympro /data/backups \
    && chown -R gympro:gympro /opt/gympro /data

WORKDIR /opt/gympro
COPY ${JAR_FILE} /opt/gympro/gympro-server-all.jar
RUN chown gympro:gympro /opt/gympro/gympro-server-all.jar

USER gympro:gympro

ENV GYM_ENV=production \
    GYM_HOST=0.0.0.0 \
    GYM_PORT=8080 \
    GYM_DB_URL=jdbc:sqlite:/data/gym-pro.db \
    GYM_BACKUP_DIR=/data/backups \
    GYM_BACKUP_SCHEDULER=true

EXPOSE 8080
VOLUME ["/data"]

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/health || exit 1

ENTRYPOINT ["java", "-Xms128m", "-Xmx512m", "-jar", "/opt/gympro/gympro-server-all.jar"]
