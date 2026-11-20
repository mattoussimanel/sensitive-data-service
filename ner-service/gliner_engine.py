"""GLiNER (zero-shot, multilingual): the labels are plain-language descriptions."""
import os
import re
import threading
from concurrent.futures import ThreadPoolExecutor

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
# How many windows are answered at the same time, for ALL the requests together, and the torch threads each one
# uses. Measured: 4 x 1 is the best on 4 cores; more torch threads per window do not help (see the README).
WORKERS = int(os.environ.get("NER_WORKERS", "4"))
TORCH_THREADS = int(os.environ.get("NER_TORCH_THREADS", "1"))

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
        import torch
        from gliner import GLiNER

        # Measured on the real model (a 4000-character chunk, 4 cores): one torch thread per window, several
        # windows at the same time, is 1.4 times faster than the default torch threads on one window after the
        # other, with the same result; torch itself gains nothing above 2 threads, and 8 threads were 8 times
        # slower (85 s for 10 s). The windows go through ONE pool shared by every request, so several requests
        # at once never use more than WORKERS cores.
        torch.set_num_threads(TORCH_THREADS)
        self._model = GLiNER.from_pretrained(MODEL)

    def extract(self, text, should_stop=None):
        labels = list(DESCRIPTIONS)
        pool = _shared_pool()
        jobs = [(start, text[start:end], pool.submit(self._model.predict_entities, text[start:end], labels,
                                                     threshold=THRESHOLD))
                for start, end in _windows(text)]
        found = {}
        for start, window, future in jobs:
            if should_stop is not None and should_stop():
                # Nobody waits for the answer: do not start the windows that have not begun.
                for _, _, pending in jobs:
                    pending.cancel()
                break
            for e in future.result():
                label = DESCRIPTIONS.get(e["label"])
                if label is None or float(e["score"]) < MIN_SCORE.get(label, THRESHOLD):
                    continue
                if label == "TRADE_UNION" and NOT_A_UNION.search(window[e["start"]:e["end"]]):
                    continue
                key = (label, start + e["start"], start + e["end"])
                found[key] = max(found.get(key, 0.0), float(e["score"]))
        return [{"label": k[0], "start": k[1], "end": k[2], "score": s} for k, s in sorted(found.items(),
                key=lambda item: item[0][1])]


def _windows(text):
    """The (start, end) of each window: WINDOW characters, each one starting OVERLAP before the previous one ends."""
    start = 0
    while start < len(text):
        end = min(len(text), start + WINDOW)
        yield start, end
        if end == len(text):
            return
        start = end - OVERLAP


_POOL = None
_POOL_LOCK = threading.Lock()


def _shared_pool():
    global _POOL
    with _POOL_LOCK:
        if _POOL is None:
            _POOL = ThreadPoolExecutor(max_workers=WORKERS, thread_name_prefix="ner")
        return _POOL
