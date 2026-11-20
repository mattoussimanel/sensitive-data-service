"""Tests of the filtering done by GlinerEngine, with a fake model: the real model is not loaded, so
these tests are fast and run in the CI. They check OUR code (minimum score per label, mapping of the
label descriptions, offsets), not the quality of the detection: that is measured by eval/benchmark.py.
"""
import threading
import time

import gliner_engine
from gliner_engine import DESCRIPTIONS, MIN_SCORE, THRESHOLD, WINDOW, GlinerEngine

UNION = "centrale syndicale"
RELIGION = "religion"
SALARY = "salaire ou rémunération"


class FakeModel:
    """Answers the same entities for every window and remembers the labels it was asked for."""

    def __init__(self, entities):
        self.entities = entities
        self.asked = []

    def predict_entities(self, window, labels, threshold):
        self.asked.append((list(labels), threshold))
        return [dict(e) for e in self.entities]


def engine_with(entities):
    engine = GlinerEngine.__new__(GlinerEngine)  # no model download
    engine._model = FakeModel(entities)
    return engine


def entity(description, start, end, score):
    return {"label": description, "start": start, "end": end, "score": score}


def test_a_union_below_its_minimum_score_is_dropped():
    # "Atelier Exemple SAS" was tagged as a union at 0.59 on the fictitious invoice.
    found = engine_with([entity(UNION, 0, 19, 0.59)]).extract("Atelier Exemple SAS")

    assert found == []


def test_a_union_at_or_above_its_minimum_score_is_kept():
    assert MIN_SCORE["TRADE_UNION"] == 0.65
    found = engine_with([entity(UNION, 0, 4, 0.65), entity(UNION, 10, 14, 0.97)]).extract("CFDT ...... CGT.")

    assert [(e["label"], e["start"], e["end"]) for e in found] == [("TRADE_UNION", 0, 4), ("TRADE_UNION", 10, 14)]


def test_the_word_syndicat_in_another_sense_is_not_a_union():
    for sentence in ("Le syndicat d'initiative de Lyon", "Le syndicat des copropriétaires", "Le syndicat de copropriété",
                     "Le syndicat mixte du bassin", "Le syndicat intercommunal"):
        found = engine_with([entity(UNION, 0, len(sentence), 0.95)]).extract(sentence)

        assert found == [], sentence


def test_a_real_union_next_to_the_word_syndicat_is_kept():
    for sentence in ("délégué du syndicat CFDT", "adhérent au syndicat des salariés de l'entreprise"):
        found = engine_with([entity(UNION, 0, len(sentence), 0.9)]).extract(sentence)

        assert [e["label"] for e in found] == ["TRADE_UNION"], sentence


def test_the_exclusion_only_concerns_the_union_label():
    sentence = "Le syndicat des copropriétaires"

    found = engine_with([entity("religion", 0, len(sentence), 0.9)]).extract(sentence)

    assert [e["label"] for e in found] == ["RELIGION"]


def test_the_union_label_names_the_thing_and_not_the_acronyms():
    # Union acronyms in the label attracted company names ("Employeur: Atelier Exemple SAS" at 0.80).
    union_labels = [d for d, label in DESCRIPTIONS.items() if label == "TRADE_UNION"]

    assert union_labels == ["centrale syndicale"]


def test_other_labels_use_the_general_threshold():
    kept = engine_with([entity(RELIGION, 0, 10, THRESHOLD)]).extract("catholique")
    dropped = engine_with([entity(RELIGION, 0, 10, THRESHOLD - 0.01)]).extract("catholique")

    assert [e["label"] for e in kept] == ["RELIGION"]
    assert dropped == []


def test_salary_has_no_special_minimum():
    # 0.40 would drop two real salaries of the fictitious sets: see the README.
    assert "SALARY" not in MIN_SCORE
    assert len(engine_with([entity(SALARY, 0, 10, 0.37)]).extract("576,00 EUR")) == 1


def test_an_unknown_description_is_ignored():
    assert engine_with([entity("something else", 0, 3, 0.99)]).extract("abc") == []


def test_every_description_maps_to_a_known_label():
    from engines import LABELS

    assert set(DESCRIPTIONS.values()) <= set(LABELS)
    assert {"TRADE_UNION", "RELIGION", "BIOMETRIC"} <= set(DESCRIPTIONS.values())


def test_the_model_is_asked_for_every_description_with_the_general_threshold():
    engine = engine_with([])

    engine.extract("texte")

    assert engine._model.asked == [(list(DESCRIPTIONS), THRESHOLD)]


class SlowModel:
    """Remembers the threads that answered, and takes a little time so that windows overlap in time."""

    def __init__(self, delay=0.05):
        self.delay = delay
        self.threads = set()
        self.calls = 0
        self._lock = threading.Lock()

    def predict_entities(self, window, labels, threshold):
        with self._lock:
            self.threads.add(threading.get_ident())
            self.calls += 1
        time.sleep(self.delay)
        return [{"label": RELIGION, "start": 5, "end": 9, "score": 0.9}]


def engine_with_model(model):
    engine = GlinerEngine.__new__(GlinerEngine)
    engine._model = model
    return engine


def windows_of(count):
    return "x" * (WINDOW + (count - 1) * (WINDOW - gliner_engine.OVERLAP))


def test_the_windows_are_answered_by_several_threads_and_the_result_is_the_same_as_in_order():
    # D5: measured on the real model, 4 threads of one torch thread each take 1.4 times less time than one
    # sequential loop, with the same result (the model is thread-safe for inference).
    model = SlowModel()
    text = windows_of(12)

    found = engine_with_model(model).extract(text)

    assert model.calls == 12
    assert len(model.threads) > 1, "the windows were not answered in parallel"
    expected = [5 + k * (WINDOW - gliner_engine.OVERLAP) for k in range(12)]
    assert [e["start"] for e in found] == expected
    assert all(e["label"] == "RELIGION" and e["end"] == e["start"] + 4 for e in found)


def test_the_number_of_threads_is_bounded_by_one_pool_shared_by_every_request():
    # Several requests at once must not multiply the threads: eight torch threads on this machine were 8 times
    # slower than four (85 s for 10 s), so the CPU is shared through one pool.
    model = SlowModel()
    engine = engine_with_model(model)
    errors = []

    def request():
        try:
            engine.extract(windows_of(8))
        except Exception as error:  # noqa: BLE001
            errors.append(error)

    callers = [threading.Thread(target=request) for _ in range(4)]
    for caller in callers:
        caller.start()
    for caller in callers:
        caller.join()

    assert not errors
    assert model.calls == 32
    assert len(model.threads) <= gliner_engine.WORKERS, model.threads


def test_the_work_stops_when_the_caller_says_so_and_what_is_done_is_returned():
    # D5: when the Java service gives up on a request, the container used to go on computing for nothing.
    model = SlowModel(delay=0.1)
    text = windows_of(60)

    found = engine_with_model(model).extract(text, should_stop=lambda: True)

    assert model.calls < 60, "the windows not yet started were not skipped: %d" % model.calls
    assert isinstance(found, list)


def test_without_a_stop_function_everything_is_answered():
    model = SlowModel(delay=0.0)

    engine_with_model(model).extract(windows_of(20), should_stop=None)

    assert model.calls == 20


def test_positions_of_a_later_window_are_shifted():
    text = "x" * (WINDOW + 100)
    found = engine_with([entity(RELIGION, 5, 9, 0.9)]).extract(text)

    # The same answer in every window: one position per window, the second one shifted.
    starts = sorted(e["start"] for e in found)
    assert starts[0] == 5
    assert starts[1] == WINDOW - gliner_engine.OVERLAP + 5
