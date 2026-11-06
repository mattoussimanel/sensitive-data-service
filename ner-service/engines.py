"""Entity-recognition engines behind one interface.

An engine returns dicts ``{"label", "start", "end", "score"}``: positions in the received text,
never the matched string. Labels are the six types of the Java service:
PERSON, ADDRESS, BIRTH_DATE, SALARY, HEALTH, ID_NUMBER.
"""
import os

LABELS = ("PERSON", "ADDRESS", "BIRTH_DATE", "SALARY", "HEALTH", "ID_NUMBER")


class Engine:
    name = "base"

    def extract(self, text):
        raise NotImplementedError


class FakeEngine(Engine):
    """Deterministic engine for tests: finds the fictitious name 'Camille Moreau'."""

    name = "fake"
    _NAME = "Camille Moreau"

    def extract(self, text):
        entities = []
        start = text.find(self._NAME)
        while start != -1:
            entities.append({"label": "PERSON", "start": start, "end": start + len(self._NAME), "score": 1.0})
            start = text.find(self._NAME, start + len(self._NAME))
        return entities


def load_engine(name=None):
    name = (name or os.environ.get("NER_ENGINE", "gliner")).lower()
    if name == "fake":
        return FakeEngine()
    if name == "gliner":
        from gliner_engine import GlinerEngine
        return GlinerEngine()
    if name == "spacy":
        from spacy_engine import SpacyEngine
        return SpacyEngine()
    raise ValueError("unknown NER_ENGINE")
