"""GLiNER (zero-shot, multilingual): the labels are plain-language descriptions."""
import re

from engines import Engine

MODEL = "urchade/gliner_multi-v2.1"
THRESHOLD = 0.35
# A label that needs a higher score. Real unions score 0.84 or more on one fictitious set and 0.47
# to 0.91 on another, so 0.65 keeps most of them and drops the weak false detections. SALARY is not
# here on purpose: 0.40 would drop the total of an invoice (0.37, a harmless false detection) but
# also two real salaries.
MIN_SCORE = {"TRADE_UNION": 0.65}
# The word "syndicat" in other senses: a tourist office, a block of flats, a joint authority. The
# model reads the word, not the sense, so these are dropped from TRADE_UNION by the text itself.
NOT_A_UNION = re.compile(
    r"syndicat\s+(?:d['’]initiative|mixte|intercommunal|(?:de\s+|des\s+)?(?:la\s+)?copropri)",
    re.IGNORECASE)
# GLiNER keeps at most 384 tokens and silently drops the rest: with 1000 characters a CSV export
# lost most of its names (25 of 200 found), with 400 characters 189 of 200 (measured, same time).
WINDOW = 400
OVERLAP = 40

DESCRIPTIONS = {
    "nom et prénom d'une personne": "PERSON",
    "adresse postale": "ADDRESS",
    "date de naissance": "BIRTH_DATE",
    "salaire ou rémunération": "SALARY",
    # The label words compete with each other: "montant net à payer" finds the net of a payslip
    # (0 of 12 missed instead of 12), but a generic "montant d'une rémunération en euros" made
    # salaries and health worse, so it is not here. See eval/benchmark.py and the README.
    "montant net à payer sur un bulletin de paie": "SALARY",
    "maladie, diagnostic ou traitement médical": "HEALTH",
    "maladie": "HEALTH",
    "blessure, pathologie ou traitement": "HEALTH",
    "numéro de passeport ou de pièce d'identité": "ID_NUMBER",
    # Special categories. Name the thing, not the person: "délégué syndical" made the model tag
    # names instead (person recall 51/51 -> 34/51). Do not list union acronyms in the label: with
    # "(CGT, CFDT, FO)" the model tagged company forms, "Employeur: Atelier Exemple SAS" at 0.80.
    # See the README, "Special categories".
    "centrale syndicale": "TRADE_UNION",
    "religion": "RELIGION",
    "empreinte digitale": "BIOMETRIC",
    "reconnaissance faciale ou vocale": "BIOMETRIC",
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
                if label is None or float(e["score"]) < MIN_SCORE.get(label, THRESHOLD):
                    continue
                if label == "TRADE_UNION" and NOT_A_UNION.search(window[e["start"]:e["end"]]):
                    continue
                key = (label, start + e["start"], start + e["end"])
                found[key] = max(found.get(key, 0.0), float(e["score"]))
            if end == len(text):
                break
            start = end - OVERLAP
        return [{"label": k[0], "start": k[1], "end": k[2], "score": s} for k, s in sorted(found.items(),
                key=lambda item: item[0][1])]
