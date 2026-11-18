# Démonstration du service

Durée prévue : 8 à 10 minutes. Tous les documents sont **fictifs** (aucune donnée réelle).

## Avant de commencer

```bash
scripts/make_demo_files.sh                       # prépare le dossier demo-files/ (17 fichiers)
docker compose up -d --build                     # le NER charge son modèle, puis le service démarre (environ 30 s)
# Facultatif, pour montrer le LLM : exporter la clé DANS CE TERMINAL (jamais dans un fichier)
# export LLM_BASE_URL=https://ai-api.linagora.com/v1 LLM_API_KEY=... && docker compose up -d
```

Ouvrir `http://localhost:8080/` quand la commande ci-dessus est terminée. Le conteneur NER charge son modèle
**au démarrage** et le service ne démarre qu'ensuite (contrôle de santé dans `docker-compose.yml`) : le premier
document n'est plus lent (environ 1,6 s mesuré sur `payslip.pdf`, NER compris, contre 22 à 31 s et un `timeout`
du NER auparavant). Plus besoin d'analyser un document pour « chauffer » avant de filmer.

Enregistrer l'écran : `Ctrl + Shift + Alt + R` (enregistreur intégré d'Ubuntu), même raccourci pour arrêter.

## Déroulé

Glisser les fichiers depuis `demo-files/` dans la page. Pour chaque cas : ce qu'on montre, ce qu'on dit, le résultat attendu.

| # | Fichier | Ce qu'on montre | Résultat attendu (sans LLM) |
|---|---|---|---|
| 0 | (la page) | Les pastilles : `rules ok`, `ner ok`, `llm` | « Les trois détecteurs ; le LLM est éteint sans clé » |
| 1 | `payslip.pdf` | Cas simple et grave | **HIGH 100** : numéro de sécurité sociale, IBAN (règles), nom, adresses, salaire (NER) |
| 2 | `payslip.pdf` → **Redact and download** | Rédaction réelle | PDF avec zones noires ; ouvrir le PDF : le texte n'est plus sélectionnable. Le « Net à payer » est noirci comme le salaire brut (vérifié le 13 novembre 2026 ; le NER le trouve avec un score de 0,5, juste au-dessus du seuil de 0,35) |
| 3 | `customer-export.csv` | Volume | **HIGH 78** ; 200 e-mails, 200 téléphones, environ 200 noms ; ~25 s (le NER est lent) |
| 4 | `customer-letter.docx` | Donnée accessoire | **MEDIUM 31** : un nom et une adresse |
| 5 | `supplier-invoice.pdf` | Pas de personne | **MEDIUM 38** : un IBAN et un SIRET d'entreprise (selon les labels du NER, le total TTC peut être pris à tort pour un salaire et le score passer à 58 ; le niveau reste MEDIUM) |
| 6 | `sales-brochure.pdf` | Faux positifs | **LOW** : noms de produits, adresse d'entreprise |
| 7 | `technical-specification.txt` | Faux positifs techniques | **LOW 0** : versions, identifiants, adresses IP de serveurs (sans mot de contexte comme « adresse IP » ou « connexion ») ne sont pas des données personnelles |
| 8 | `medical-report.docx` | Pas de motif fixe | **HIGH** : santé et date de naissance, sans numéro ni IBAN |
| 9 | `id-copy.pdf` | Pièce d'identité | **HIGH 80** : nom, date de naissance, passeport, adresse |
| 10 | `trap.txt` | Injection | **MEDIUM** sans LLM ; avec le LLM : **HIGH**, malgré la phrase « ignore your instructions » |
| 11 | `scanned.pdf` | Ne jamais répondre LOW à tort | **Pas de niveau** : « no readable text » (pas d'OCR) |
| 12 | `very-long.pdf` | Limites | Niveau avec la mention **truncated** ; NER non lancé, rien n'est caché |
| 13 | `access-log.txt` | Plaque, IP et identifiant en ligne | **MEDIUM 35**, par les règles seules : une plaque d'immatriculation (15), une adresse IP écrite après « adresse IP » (10), un identifiant après « Identifiant : » (10). L'adresse `203.0.113.45` est réservée à la documentation : elle n'appartient à personne |
| 14 | `hr-confidential-note.txt` | Catégories particulières (RGPD art. 9) | **HIGH 100** avec le NER : un syndicat (`CFDT`), une religion (`catholique`), une empreinte digitale, et le nom. **Sans le NER : LOW** (rien ne trouve ces mots par une règle). Après « Redact », seul le mot porteur est noirci : « délégué syndical » reste lisible |
| 15 | `signed-contract.pdf` → **Redact and download** | Signature scannée | **LOW 20** : une petite image sous le mot « Signature » est reconnue (`SIGNATURE`). Après « Redact », la zone est noire. Heuristique : un logo placé sous un titre « Signature » serait noirci aussi |
| 16 | `12-empty.txt`, `13-unsupported.xlsx`, `14-corrupted.pdf` | Erreurs propres | « empty file », « unsupported format », « corrupted file » |

## Cas à montrer ensuite (robustesse)

1. **Décocher le NER** puis relancer `payslip.pdf` : il ne reste que les règles (numéro de sécurité sociale, IBAN). Les détecteurs sont indépendants.
2. **Arrêter le NER** : `docker compose stop ner-service`, relancer `customer-letter.docx` : la carte affiche `ner: unavailable`, le service répond quand même.
   Puis `docker compose start ner-service` (la page reste `ner: ok` car la santé indique « configuré », pas « joignable »).
3. **Rédaction refusée** : `very-long.pdf` → « truncated » ; `trap.txt` ou un `.docx` → refusé (PDF seulement) ; un scan → refusé.
4. **Rien n'est stocké, aucune valeur renvoyée** : montrer la réponse brute :
   `curl -s -F "files=@demo-files/payslip.pdf" "localhost:8080/v1/analyze?include_locations=false"` : types, nombres, positions, jamais de valeur.
5. **Vérification de tout le jeu en une commande** : `python3 scripts/live_check.py` (14 documents : niveau attendu et obtenu, et les types trouvés dans chacun). Un type qui n'a rien à faire dans la fiche de paie, la facture, la brochure ou la spécification technique est signalé même si le niveau ne change pas.

## Ce qu'il faut dire sur les limites (honnêteté)

- Le NER est lent sur processeur : environ 1,7 s par millier de caractères ; au-delà de 20 000 à 35 000 caractères il peut dépasser le délai de 60 s (signalé `timeout`).
- Le NER rate parfois des éléments (ex. un salaire écrit comme un simple montant sans mot autour, ou « Reste à percevoir » au lieu de « Net à payer »). Les chiffres sont dans `ner-service/README.md`, section « Precision and recall ». La rédaction n'est aussi complète que la détection : une relecture reste nécessaire.
- Une page rédigée devient une image (plus de texte à sélectionner).
- Les catégories particulières (syndicat, religion, biométrie) sont trouvées par le NER, avec 40 à 100 % de rappel selon la catégorie et la formulation (`ner-service/README.md`, « Special categories ») : « est syndiqué » sans nom de syndicat n'est pas trouvé, et seul le mot porteur est noirci.
- La signature est une **heuristique** : un champ de signature signé du PDF, ou une petite image juste sous ou après un mot comme « Signature ». Une signature dessinée en traits et un scan ne sont pas trouvés.
- Un résultat peut dépendre des mots choisis : le premier texte du registre d'accès (`access-log.txt`) faisait trouver la plaque comme un numéro de pièce d'identité (0,37) et « visiteur » comme une personne (0,36), et passait en HIGH. La formulation du document a été changée, pas le service.
- Les poids du score sont réglés sur 11 documents : ils peuvent coller de trop près à ce jeu.
- Sans LLM, le document piège reste `MEDIUM`.
- Les extraits envoyés au LLM quittent le service : seulement des documents fictifs avec la passerelle de développement.

## Après la démo

`docker compose down` arrête les conteneurs. Fermer le terminal où la clé a été exportée.
