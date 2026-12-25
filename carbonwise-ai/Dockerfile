# Production Dockerfile for CarbonWise AI Flask Inference Service
# Uses pinned runtime-only dependencies verified on Python 3.12 against saved_models/*.pkl.
FROM python:3.12-slim AS runtime

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PORT=5000 \
    WEB_CONCURRENCY=1 \
    GUNICORN_THREADS=2

WORKDIR /app

# Create non-root runtime user
RUN groupadd --system app && useradd --system --gid app --home-dir /app app

COPY requirements-runtime.txt .
RUN pip install --no-cache-dir -r requirements-runtime.txt

COPY api ./api
COPY prediction ./prediction
COPY preprocessing ./preprocessing
COPY recommendation ./recommendation
COPY utils ./utils
COPY datasets/carbon_intensity_hourly.csv ./datasets/carbon_intensity_hourly.csv
COPY saved_models ./saved_models

RUN chown -R app:app /app
USER app

EXPOSE 5000

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD python -c "import os, urllib.request; urllib.request.urlopen('http://127.0.0.1:' + os.getenv('PORT','5000') + '/health', timeout=4).read()"

# Single worker by default: measured RSS peak is ~445 MB with all 5 RF models loaded.
# Increase WEB_CONCURRENCY only on instances with >= 1.5 GB RAM per 2 workers.
CMD ["sh", "-c", "exec gunicorn --bind 0.0.0.0:${PORT:-5000} --workers ${WEB_CONCURRENCY:-1} --threads ${GUNICORN_THREADS:-2} --timeout 60 --access-logfile - --error-logfile - api.app:app"]
