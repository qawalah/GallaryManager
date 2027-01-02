# Gallery Manager for the NAS, built and published by DevStore (see CLAUDE.md).
# The code is baked in; only /config and your photo folders are mounted.
FROM python:3.12-slim
ARG VERSION=dev
LABEL org.opencontainers.image.version=$VERSION

RUN pip install --no-cache-dir pillow==12.3.0 pi-heif==1.4.0

WORKDIR /app
COPY app ./app
COPY core ./core
COPY nas ./nas

ENV PORT=8080 \
    PM_DATA=/config \
    PYTHONUNBUFFERED=1
VOLUME /config
EXPOSE 8080

# Asks on PORT, because on the NAS the app listens on the port you open. Once a
# password is set the answer is 401, or 429 after too many wrong tries; either
# one is the app answering, so both are healthy.
HEALTHCHECK --interval=2s --timeout=3s --start-period=5s --retries=30 \
  CMD python -c "import os,sys,http.client as h; c=h.HTTPConnection('127.0.0.1',int(os.environ.get('PORT','8080')),timeout=2); c.request('GET','/api/health'); sys.exit(0 if c.getresponse().status in (200,401,429) else 1)"

CMD ["sh", "/app/nas/start.sh"]
