import logging
import os

os.environ["NER_ENGINE"] = "fake"

from fastapi.testclient import TestClient  # noqa: E402

from app import _clean, app  # noqa: E402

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


def test_empty_text_gives_no_entity():
    response = client.post("/entities", json={"text": ""})

    assert response.status_code == 200
    assert response.json() == {"entities": []}


def test_a_body_without_text_is_refused():
    assert client.post("/entities", json={"text": 12}).status_code == 422
    assert client.post("/entities", json={}).status_code == 422


def test_logs_never_contain_the_text_or_the_entities(caplog):
    with caplog.at_level(logging.DEBUG):
        client.post("/entities", json={"text": TEXT})

    assert "Camille" not in caplog.text
    assert "Lilas" not in caplog.text
