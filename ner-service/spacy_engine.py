"""spaCy French pipeline. It only knows persons among our six types (PER); the other types are
left to the other detectors, which the comparison makes visible."""
from engines import Engine

MODEL = "fr_core_news_md"
MAPPING = {"PER": "PERSON"}


class SpacyEngine(Engine):
    name = "spacy"

    def __init__(self):
        import spacy

        self._nlp = spacy.load(MODEL, disable=["lemmatizer"])
        self._nlp.max_length = 2_000_000

    def extract(self, text, should_stop=None):
        doc = self._nlp(text)
        return [{"label": MAPPING[e.label_], "start": e.start_char, "end": e.end_char, "score": 1.0}
                for e in doc.ents if e.label_ in MAPPING]
