"""Entity-recognition engines behind one interface.

An engine returns dicts ``{"label", "start", "end", "score"}``: positions in the received text,
never the matched string. Labels are types of the Java service: PERSON, ADDRESS, BIRTH_DATE,
SALARY, HEALTH, ID_NUMBER and the special categories TRADE_UNION, RELIGION, BIOMETRIC.
"""
import os

LABELS = ("PERSON", "ADDRESS", "BIRTH_DATE", "SALARY", "HEALTH", "ID_NUMBER",
          "TRADE_UNION", "RELIGION", "BIOMETRIC")


class Engine:
    name = "base"

    def extract(self, text, should_stop=None):
        """Entities of ``text``. ``should_stop`` (a function without argument, or None) says that nobody waits
        for the answer any more: an engine that works window by window may then stop early and return what it
        has, the caller discards it."""
        raise NotImplementedError


class FakeEngine(Engine):
    """Deterministic engine for tests: finds the fictitious name 'Camille Moreau'."""

    name = "fake"
    _NAME = "Camille Moreau"

    def extract(self, text, should_stop=None):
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
