FROM postgres:17-alpine@sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325
# The upstream entrypoint only uses gosu to exec as the postgres user.
RUN apk upgrade --no-cache && apk add --no-cache su-exec \
    && ln -sf "$(command -v su-exec)" /usr/local/bin/gosu
