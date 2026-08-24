FROM gradle:8.14-jdk21 AS build
WORKDIR /workspace
COPY . .
RUN gradle --no-daemon installDist

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home --uid 10001 appuser
WORKDIR /app
COPY --from=build /workspace/build/install/url-shortener-mcp/ ./
RUN chown -R appuser:appuser /app
USER 10001
EXPOSE 3000
ENTRYPOINT ["/app/bin/url-shortener-mcp"]
