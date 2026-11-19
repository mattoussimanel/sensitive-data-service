"""HTTP face of the NER container.

The service stores nothing. It logs counts and timings only: never the request text and never
the text of an entity.
"""
import logging
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI
from pydantic import BaseModel

from engines import LABELS, load_engine

log = logging.getLogger("ner")
# Under uvicorn the root logger has no handler and keeps its WARNING level, and uvicorn only
# configures its own loggers: without this, every log.info below was dropped and the container
# showed none of the counts and timings this module promises. The lines hold numbers only.
if not log.handlers:
    _handler = logging.StreamHandler()
    _handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s %(message)s"))
    log.addHandler(_handler)
log.setLevel(logging.INFO)

_engine = None


def get_engine():
    global _engine
    if _engine is None:
        _engine = load_engine()
    return _engine


@asynccontextmanager
async def lifespan(_app):
    """Loads the model and runs one extraction before the first request is accepted.

    The first document used to wait for the model (about 20 s) and the service gave up after its
    timeout, so the demonstration needed a warming call. A model that cannot be loaded now stops the
    start (the container exits) instead of failing request after request. The text is a constant.
    """
    begin = time.perf_counter()
    get_engine().extract("warm up")
    log.info("model ready ms=%d", (time.perf_counter() - begin) * 1000)
    yield


app = FastAPI(title="NER service", docs_url=None, redoc_url=None, lifespan=lifespan)


class EntitiesRequest(BaseModel):
    text: str


def _clean(entity, length):
    """Keeps only the four public fields, and only valid ones."""
    label = entity.get("label")
    start, end = entity.get("start"), entity.get("end")
    if label not in LABELS or not isinstance(start, int) or not isinstance(end, int):
        return None
    if not 0 <= start < end <= length:
        return None
    return {"label": label, "start": start, "end": end, "score": float(entity.get("score", 0.0))}


@app.get("/health")
def health():
    return {"status": "ok", "engine": get_engine().name}


@app.post("/entities")
def entities(request: EntitiesRequest):
    begin = time.perf_counter()
    found = get_engine().extract(request.text) if request.text else []
    cleaned = [e for e in (_clean(entity, len(request.text)) for entity in found) if e]
    log.info("entities=%d chars=%d ms=%d", len(cleaned), len(request.text),
             (time.perf_counter() - begin) * 1000)
    return {"entities": cleaned}
