FROM eclipse-temurin:25-jdk

WORKDIR /app

# Create an unprivileged user for safer sandboxed code evaluation
RUN useradd --create-home --shell /bin/bash codebat

COPY src/main/java ./src/main/java
COPY web ./web

RUN mkdir -p out/main data \
    && javac -encoding UTF-8 -d out/main $(find src/main/java -name "*.java") \
    && chown -R codebat:codebat /app

USER codebat

ENV CODEBAT_HOST=0.0.0.0
ENV CODEBAT_PORT=8080

EXPOSE 8080

CMD ["sh", "-c", "exec java -Xmx256m -cp out/main com.codebat.Main --host ${CODEBAT_HOST} --port ${PORT:-$CODEBAT_PORT}"]
