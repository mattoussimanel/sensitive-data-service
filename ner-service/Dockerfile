# NER container. The engine is chosen at build time: docker build --build-arg NER_ENGINE=spacy .
# The model is downloaded during the build, never at start, so the container needs no network.
FROM python:3.12-slim

ARG NER_ENGINE=gliner
ENV NER_ENGINE=${NER_ENGINE} \
    HF_HOME=/opt/hf \
    PIP_NO_CACHE_DIR=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app
COPY requirements.txt requirements-gliner.txt requirements-spacy.txt ./
RUN pip install -r requirements.txt \
 && if [ "$NER_ENGINE" = "gliner" ]; then \
      pip install torch --index-url https://download.pytorch.org/whl/cpu \
      && pip install -r requirements-gliner.txt; \
    fi \
 && if [ "$NER_ENGINE" = "spacy" ]; then \
      pip install -r requirements-spacy.txt \
      && python -m spacy download fr_core_news_md; \
    fi

COPY app.py engines.py gliner_engine.py spacy_engine.py ./
RUN if [ "$NER_ENGINE" = "gliner" ]; then \
      python -c "from gliner import GLiNER; GLiNER.from_pretrained('urchade/gliner_multi-v2.1')"; \
    fi \
 && mkdir -p /opt/hf \
 && chmod -R a+rX /opt/hf

# Non-root, and no network access to the model hub at run time.
RUN useradd --system --no-create-home --uid 10001 ner
USER ner
ENV HF_HUB_OFFLINE=1 TRANSFORMERS_OFFLINE=1
EXPOSE 8000
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8000", "--no-access-log"]
