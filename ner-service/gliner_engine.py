"""GLiNER (zero-shot, multilingual): the labels are plain-language descriptions."""
from engines import Engine

MODEL = "urchade/gliner_multi-v2.1"
THRESHOLD = 0.4
# GLiNER keeps at most 384 tokens and silently drops the rest: with 1000 characters a CSV export
# lost most of its names (25 of 200 found), with 400 characters 189 of 200 (measured, same time).
WINDOW = 400
OVERLAP = 40

DESCRIPTIONS = {
    "nom et prénom d'une personne": "PERSON",
    "adresse postale": "ADDRESS",
    "date de naissance": "BIRTH_DATE",
    "salaire ou rémunération": "SALARY",
    "maladie, diagnostic ou traitement médical": "HEALTH",
    "numéro de passeport ou de pièce d'identité": "ID_NUMBER",
}


class GlinerEngine(Engine):
    name = "gliner"

    def __init__(self):
        from gliner import GLiNER

        self._model = GLiNER.from_pretrained(MODEL)

    def extract(self, text):
        found = {}
        start = 0
        while start < len(text):
            end = min(len(text), start + WINDOW)
            window = text[start:end]
            for e in self._model.predict_entities(window, list(DESCRIPTIONS), threshold=THRESHOLD):
                label = DESCRIPTIONS.get(e["label"])
                if label is None:
                    continue
                key = (label, start + e["start"], start + e["end"])
                found[key] = max(found.get(key, 0.0), float(e["score"]))
            if end == len(text):
                break
            start = end - OVERLAP
        return [{"label": k[0], "start": k[1], "end": k[2], "score": s} for k, s in sorted(found.items(),
                key=lambda item: item[0][1])]
