import asyncio
import logging
import os
import re
import time

import pytest

os.environ["NER_ENGINE"] = "fake"

from fastapi.testclient import TestClient  # noqa: E402

import app as ner  # noqa: E402
from app import _clean, app  # noqa: E402
from engines import Engine  # noqa: E402

client = TestClient(app)

TEXT = "Salarie Camille Moreau, adresse 12 rue des Lilas."


def test_health_reports_the_engine():
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok", "engine": "fake"}


def test_entities_have_positions_and_never_the_matched_text():
    response = client.post("/entities", json={"text": TEXT})

    assert response.status_code == 200
    entities = response.json()["entities"]
    assert entities == [{"label": "PERSON", "start": 8, "end": 22, "score": 1.0}]
    assert TEXT[8:22] == "Camille Moreau"
    assert all(set(e) == {"label", "start", "end", "score"} for e in entities)


def test_special_categories_are_kept_and_other_labels_dropped():
    for label in ("TRADE_UNION", "RELIGION", "BIOMETRIC"):
        assert _clean({"label": label, "start": 2, "end": 6, "score": 0.9}, 10) == {
            "label": label, "start": 2, "end": 6, "score": 0.9}
    assert _clean({"label": "EMAIL", "start": 2, "end": 6, "score": 0.9}, 10) is None
    assert _clean({"label": "RELIGION", "start": 2, "end": 60, "score": 0.9}, 10) is None


def test_the_model_is_loaded_when_the_app_starts_not_at_the_first_request(monkeypatch):
    # The first document used to wait for the model (about 20 s) and the service gave up first.
    monkeypatch.setattr(ner, "_engine", None)

    with TestClient(app):
        assert ner._engine is not None


def test_the_engine_is_warmed_up_with_one_extraction_of_its_own_text(monkeypatch):
    seen = []

    class Recorder(Engine):
        name = "recorder"

        def extract(self, text):
            seen.append(text)
            return []

    monkeypatch.setattr(ner, "_engine", None)
    monkeypatch.setattr(ner, "load_engine", Recorder)

    with TestClient(app):
        assert seen == ["warm up"], "one constant text, never a document"


def test_a_model_that_cannot_load_stops_the_start(monkeypatch):
    def broken():
        raise RuntimeError("model missing")

    monkeypatch.setattr(ner, "_engine", None)
    monkeypatch.setattr(ner, "load_engine", broken)

    with pytest.raises(RuntimeError):
        with TestClient(app):
            pass


def test_empty_text_gives_no_entity():
    response = client.post("/entities", json={"text": ""})

    assert response.status_code == 200
    assert response.json() == {"entities": []}


def test_a_body_without_text_is_refused():
    assert client.post("/entities", json={"text": 12}).status_code == 422
    assert client.post("/entities", json={}).status_code == 422


def test_the_ner_logger_shows_its_counts_and_timings():
    # The logger had no level and no handler of its own: it inherited the root level (WARNING), so every
    # log.info was dropped and the container showed none of the counts and timings its README promises.
    assert logging.getLogger("ner").isEnabledFor(logging.INFO)
    assert ner.log.handlers, "a handler of its own: under uvicorn the root logger has none"


def test_a_request_logs_only_numbers(caplog):
    with caplog.at_level(logging.INFO, logger="ner"):
        client.post("/entities", json={"text": TEXT})

    lines = [record.getMessage() for record in caplog.records if record.name == "ner"]
    assert len(lines) == 1
    assert re.fullmatch(r"entities=\d+ chars=\d+ ms=\d+", lines[0]), lines[0]


def test_the_start_logs_only_a_duration(monkeypatch, caplog):
    monkeypatch.setattr(ner, "_engine", None)

    with caplog.at_level(logging.INFO, logger="ner"):
        with TestClient(app):
            pass

    lines = [record.getMessage() for record in caplog.records if record.name == "ner"]
    assert len(lines) == 1
    assert re.fullmatch(r"model ready ms=\d+", lines[0]), lines[0]


class GoneClient:
    """The HTTP request of a client that closed the connection (the Java service gave up)."""

    async def is_disconnected(self):
        return True


def test_a_request_abandoned_by_its_client_stops_the_work_and_logs_only_numbers(monkeypatch, caplog):
    # D5: after a timeout the Java service closes the connection; the container used to go on computing.
    seen = {}

    class Waiting(Engine):
        name = "waiting"

        def extract(self, text, should_stop=None):
            for _ in range(500):  # up to 5 s
                if should_stop():
                    break
                time.sleep(0.01)
            seen["stopped"] = should_stop()
            return [{"label": "PERSON", "start": 0, "end": 3, "score": 0.9}]

    monkeypatch.setattr(ner, "_engine", Waiting())

    with caplog.at_level(logging.INFO, logger="ner"):
        answer = asyncio.run(ner.entities(ner.EntitiesRequest(text="Camille Moreau " * 100), GoneClient()))

    assert seen["stopped"] is True, "the engine was told to stop"
    assert answer == {"entities": []}, "nothing is sent to a client that is gone"
    lines = [record.getMessage() for record in caplog.records if record.name == "ner"]
    assert len(lines) == 1
    assert re.fullmatch(r"abandoned chars=\d+ ms=\d+", lines[0]), lines[0]
    assert "Camille" not in caplog.text


def test_a_client_that_stays_is_never_told_to_stop(monkeypatch):
    seen = {}

    class Quick(Engine):
        name = "quick"

        def extract(self, text, should_stop=None):
            seen["stop"] = should_stop()
            return []

    class Present:
        async def is_disconnected(self):
            return False

    monkeypatch.setattr(ner, "_engine", Quick())

    answer = asyncio.run(ner.entities(ner.EntitiesRequest(text="texte"), Present()))

    assert seen["stop"] is False
    assert answer == {"entities": []}


def test_logs_never_contain_the_text_or_the_entities(caplog):
    with caplog.at_level(logging.DEBUG):
        client.post("/entities", json={"text": TEXT})

    assert "Camille" not in caplog.text
    assert "Lilas" not in caplog.text
