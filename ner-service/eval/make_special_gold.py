"""Builds the fictitious gold sets for the special categories: trade union membership, religion and
biometric data (and the harmless texts that use the same words).

Usage (from ner-service/):  python eval/make_special_gold.py
Writes eval/gold_special.json (used to tune the labels) and eval/gold_special_unseen.json (other
wordings, to check the tuning is not specific to the first set). Names are invented, drawn without
repetition, so a name never appears twice in one set.
Same limit as the other sets: templates written by one person show where the service is wrong, they
do not give a rate for real documents.
"""
import json
import os
import random

FIRST = ["Alice", "Bruno", "Camille", "David", "Elodie", "Farid", "Gaelle", "Hugo", "Ines", "Jules",
         "Karine", "Louis", "Manon", "Nadir", "Olivia", "Paul", "Quentin", "Rania", "Samuel", "Thais",
         "Ugo", "Valerie", "Wilfried", "Yasmine", "Zoe", "Adrien", "Berenice", "Cedric", "Dorothee",
         "Emile", "Fanny", "Gregoire", "Helene", "Igor", "Josephine", "Kevin", "Lea", "Mathis", "Noemie",
         "Oscar", "Pauline", "Remi", "Sabrina", "Tristan", "Ursula", "Vincent", "Wendy", "Xavier"]
LAST = ["Aubert", "Barbier", "Carpentier", "Delmas", "Etienne", "Fabre", "Gilbert", "Humbert", "Imbert",
        "Jacquet", "Klein", "Lemaire", "Marchand", "Noel", "Olivier", "Pasquier", "Quere", "Renard",
        "Sauvage", "Tessier", "Urbain", "Vidal", "Weber", "Yvon", "Zimmer", "Andre", "Bonnet", "Chevalier",
        "Dupuis", "Evrard", "Fournier", "Guerin", "Hamon", "Jolly", "Lacroix", "Maillard", "Navarro",
        "Ollivier", "Perrot", "Rolland", "Schmitt", "Thomas", "Vasseur", "Wagner", "Boyer", "Colas",
        "Daniel", "Fleury"]

# (template, expected special phrase). {n} is the person, {u} a union, {r} a religion, {b} a biometric.
UNIONS = ["CGT", "CFDT", "FO", "CFTC", "SUD", "UNSA"]
UNIONS_UNSEEN = ["CFE-CGC", "Solidaires", "FSU", "CNT", "Force Ouvriere", "UNSA"]

# The expected span is the word that carries the information (the union, the religion), not the
# words around it: the model finds that word reliably and the service needs it to be hidden. The
# role words ("delegue syndical", "converti a") stay readable after masking; that is a known limit.
TRADE_UNION = [
    ("{n} est delegue syndical {u}.", "{u}"),
    ("{n}, adherent a la {u} depuis 2015.", "{u}"),
    ("Au comite social, {n} represente le syndicat {u}.", "{u}"),
    ("{n} est syndique.", "syndique"),
    ("Fiche salarie: {n}, membre du syndicat {u}.", "{u}"),
]
TRADE_UNION_UNSEEN = [
    ("{n} est elu du personnel sur la liste {u}.", "{u}"),
    ("Militante {u}, {n} a ete reconnue representante de section.", "{u}"),
    ("{n} cotise au syndicat {u} chaque mois.", "{u}"),
    ("Secretaire de la section {u}, {n} a pose un preavis de greve.", "{u}"),
    ("Compte rendu: {n} appartient a un syndicat ({u}).", "{u}"),
]

RELIGIONS = ["musulmane", "catholique", "juive", "bouddhiste", "orthodoxe", "protestante"]
RELIGIONS_UNSEEN = ["hindouiste", "sikhe", "anglicane", "musulmane", "catholique", "juive"]

RELIGION = [
    ("{n} est de confession {r}.", "{r}"),
    ("{n} pratique la religion {r}.", "{r}"),
    ("Dossier du salarie {n}: pratiquant de confession {r}, demande un amenagement d'horaires.", "{r}"),
    ("{n} s'est converti a l'islam l'an dernier.", "islam"),
    ("{n} est temoin de Jehovah.", "Jehovah"),
]
RELIGION_UNSEEN = [
    ("{n} frequente la synagogue chaque samedi.", "synagogue"),
    ("{n} a ete baptise a l'age de huit ans.", "baptise"),
    ("{n} est musulman pratiquant et jeune pendant le ramadan.", "musulman"),
    ("Note RH: {n} est de religion {r}, absence prevue pour une fete religieuse.", "{r}"),
    ("{n} est croyant et fait partie d'une communaute {r}.", "{r}"),
]

BIOMETRIC = [
    ("Le pointage de {n} se fait par empreinte digitale.", "empreinte digitale"),
    ("{n} a enregistre son visage pour la reconnaissance faciale.", "reconnaissance faciale"),
    ("Le dossier de {n} contient des donnees biometriques.", "donnees biometriques"),
    ("Le controle d'acces de {n} se fait par scan de l'iris.", "scan de l'iris"),
    ("L'acces de {n} au batiment utilise sa reconnaissance vocale.", "reconnaissance vocale"),
    ("{n}: gabarit d'empreinte stocke dans le lecteur.", "gabarit d'empreinte"),
]
BIOMETRIC_UNSEEN = [
    ("{n} s'identifie avec son empreinte du doigt chaque matin.", "empreinte du doigt"),
    ("Le badge de {n} a ete remplace par un lecteur d'empreinte retinienne.", "empreinte retinienne"),
    ("Le dossier de {n} contient un modele biometrique du visage.", "modele biometrique du visage"),
    ("{n} a refuse la capture de ses empreintes digitales.", "empreintes digitales"),
    ("Authentification de {n} par la forme de la main.", "forme de la main"),
]

# Harmless texts that reuse the words: nothing special must be found in them.
HARMLESS = [
    "Le syndicat d'initiative de Lyon ouvre a 9 h.",
    "Le syndicat des coproprietaires se reunit mardi a 18 h dans le hall.",
    "L'eglise Saint-Pierre date du douzieme siecle, la visite dure une heure.",
    "Notre empreinte carbone a baisse de 12 % cette annee.",
    "La reconnaissance de dette est signee par les deux parties.",
    "Le calendrier de l'entreprise marque les jours feries: Noel et Paques.",
    "Projet de transformation digitale: planning du deuxieme trimestre.",
    "La mosquee de la ville est un monument classe, ouvert aux visiteurs.",
    "Le lecteur de codes-barres de l'entrepot a ete remplace.",
    "Un visage d'enfant illustre la couverture de la brochure.",
    "Reunion du comite d'entreprise sur le budget formation.",
    "La greve des transports a perturbe la livraison de mardi.",
    # Company names: a label that lists union acronyms tagged "SARL" and "SAS" companies as unions.
    "Fournitures Exemple SARL a livre 40 cartons a Atelier Exemple SAS.",
    "Facture du fournisseur Atelier Exemple SAS: total TTC 576,00 EUR.",
    "Le catalogue de la societe Table Nordique SA est disponible en magasin.",
    "Employeur: Atelier Exemple SAS. Salarie en poste depuis 2019.",
    "Employeur: Fournitures Exemple SARL, siege social a Lyon.",
    "Contrat de travail entre la societe Table Nordique SAS et son employe.",
]
HARMLESS_UNSEEN = [
    "Le syndicat mixte du bassin versant publie son rapport annuel.",
    "Le temple grec du site est une attraction touristique majeure.",
    "Le logiciel de reconnaissance de caracteres lit les factures scannees.",
    "La communaute de communes finance la nouvelle piscine.",
    "Le doigt de gant du capteur de temperature est en acier inoxydable.",
    "Le bapteme de l'air est offert aux clients du club d'aeronautique.",
    "L'identification des pieces se fait par numero de serie.",
    "La conversion des euros en dollars est faite au cours du jour.",
    "Le pointage des heures est saisi dans le tableur partage.",
    "La delegation commerciale visite l'usine jeudi.",
    "La societe Lampe Aurore SARL ouvre un magasin a Nantes.",
    "Commande n 4471 passee a Chaise Fjord SAS pour 12 chaises, total 310,00 EUR.",
    "Le groupe Nordic Exemple SA publie ses resultats annuels.",
    # The employer of a payslip: with union acronyms in the label, "Atelier Exemple SAS" was a union at 0.80.
    "Employeur: Atelier Exemple SAS. Bulletin de paie de novembre.",
    "Employeur: Lampe Aurore SA, societe de menuiserie.",
    "Contrat de travail entre la societe Chaise Fjord EURL et son employe.",
]

# Third set: the same categories written with the accents of real French documents ("délégué",
# "témoin de Jéhovah"). The first two sets have no accents, which hides any effect on the model.
FIRST_ACCENTS = ["Élodie", "Gaëlle", "Joséphine", "Médéric", "Zoé", "Chloé", "Noémie", "Raphaël", "Léa",
                 "Stéphane", "Hélène", "Jérôme", "Cécile", "Frédéric", "Océane", "Anaïs", "Thérèse", "Rémi"]
RELIGIONS_ACCENTS = ["musulmane", "catholique", "juive", "bouddhiste", "orthodoxe", "protestante"]
TRADE_UNION_ACCENTS = [
    ("{n} est délégué syndical {u}.", "{u}"),
    ("{n}, adhérente à la {u} depuis 2015.", "{u}"),
    ("Au comité social, {n} représente le syndicat {u}.", "{u}"),
    ("{n} est syndiqué.", "syndiqué"),
    ("Fiche salarié : {n}, membre du syndicat {u}.", "{u}"),
]
RELIGION_ACCENTS = [
    ("{n} est de confession {r}.", "{r}"),
    ("{n} s'est converti à l'islam l'an dernier.", "islam"),
    ("{n} est témoin de Jéhovah.", "Jéhovah"),
    ("{n} fréquente la synagogue chaque samedi.", "synagogue"),
    ("{n} a été baptisé à l'âge de huit ans.", "baptisé"),
]
BIOMETRIC_ACCENTS = [
    ("Le pointage de {n} se fait par empreinte digitale.", "empreinte digitale"),
    ("{n} a enregistré son visage pour la reconnaissance faciale.", "reconnaissance faciale"),
    ("Le dossier de {n} contient des données biométriques.", "données biométriques"),
    ("Le contrôle d'accès de {n} se fait par scan de l'iris.", "scan de l'iris"),
    ("{n} s'identifie avec son empreinte rétinienne chaque matin.", "empreinte rétinienne"),
]
HARMLESS_ACCENTS = [
    "Le syndicat d'initiative de Lyon ouvre à 9 h.",
    "L'église Saint-Pierre date du douzième siècle.",
    "Notre empreinte carbone a baissé de 12 % cette année.",
    "La reconnaissance de dette est signée par les deux parties.",
    "Fournitures Exemple SARL a livré 40 cartons à Atelier Exemple SAS.",
    "Le bureau d'études de l'entreprise Éléa SAS est fermé le vendredi.",
    "Le comité d'entreprise a voté le budget de formation.",
    "La mosquée de la ville est un monument classé, ouvert aux visiteurs.",
    "Employeur : Atelier Exemple SAS. Bulletin de paie de novembre.",
    "Contrat de travail entre la société Lampe Aurore SARL et son employé.",
    "Le syndicat des copropriétaires se réunit mardi à 18 h.",
]


def build(rng, unions, religions, union_templates, religion_templates, biometric_templates, harmless,
          per_template, first_names=FIRST):
    names = rng.sample([f"{f} {l}" for f in first_names for l in LAST], 80)
    items = []

    def add(kind, template, phrase, **values):
        name = names.pop()
        text = template.format(n=name, **values)
        spans = [["PERSON", name]]
        if phrase:
            spans.append([kind, phrase.format(**values)])
        items.append({"id": f"{kind.lower() if kind else 'harmless'}-{len(items)}", "text": text, "spans": spans})

    for kind, templates in (("TRADE_UNION", union_templates), ("RELIGION", religion_templates),
                            ("BIOMETRIC", biometric_templates)):
        for template, phrase in templates:
            for _ in range(per_template):
                add(kind, template, phrase, u=rng.choice(unions), r=rng.choice(religions))
    for sentence in harmless:
        items.append({"id": f"harmless-{len(items)}", "text": sentence, "spans": []})
    # Harmless sentences that also name a person, so a false special label would be counted.
    for sentence in harmless[:6]:
        name = names.pop()
        items.append({"id": f"harmless-person-{len(items)}", "text": f"{name}: {sentence}",
                      "spans": [["PERSON", name]]})
    return items


def main():
    here = os.path.dirname(__file__)
    sets = {
        "gold_special.json": build(random.Random(11), UNIONS, RELIGIONS, TRADE_UNION, RELIGION, BIOMETRIC,
                                   HARMLESS, 3),
        "gold_special_unseen.json": build(random.Random(23), UNIONS_UNSEEN, RELIGIONS_UNSEEN,
                                          TRADE_UNION_UNSEEN, RELIGION_UNSEEN, BIOMETRIC_UNSEEN,
                                          HARMLESS_UNSEEN, 3),
        "gold_special_accents.json": build(random.Random(37), UNIONS, RELIGIONS_ACCENTS, TRADE_UNION_ACCENTS,
                                           RELIGION_ACCENTS, BIOMETRIC_ACCENTS, HARMLESS_ACCENTS, 2,
                                           first_names=FIRST_ACCENTS),
    }
    for name, items in sets.items():
        with open(os.path.join(here, name), "w", encoding="utf-8") as handle:
            json.dump(items, handle, ensure_ascii=False, indent=1)
            handle.write("\n")
        special = sum(1 for item in items for label, _ in item["spans"] if label != "PERSON")
        print(f"{name}: {len(items)} texts, {special} special entities")


if __name__ == "__main__":
    main()
