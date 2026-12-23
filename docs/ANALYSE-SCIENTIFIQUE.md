# Analyse scientifique — lot 06

Moteur d'analyse scientifique des campagnes MIRAGE, construit sur
**Hipparchus 3.1** (statistiques descriptives, régression, résolution
numérique). Les calculs vivent dans `mirage-common`
(`fr.mirage.common.stat`), sont exposés par l'API REST du backend et
affichés dans l'onglet « Analyse » de MIRAGE Desktop.

## Modules

| Classe | Rôle |
|---|---|
| `StatSummary` | descriptives (n, min, max, moyenne, écart-type, variance, médiane, quartiles) — `DescriptiveStatistics` |
| `WorkersStatsAnalyzer` | descriptives par outil (rtgen/rtsort/rcrack) sur les workers : temps, CPU, mémoire, débit |
| `RcrackLogStats` | lecture des journaux `crack/worker-*/rcrack.log` : sommes des blocs « statistics » par lot (cryptanalyse, marches, fausses alarmes) — validée contre le check-report du moteur |
| `CrackEfficiency` | taux de réussite, fausses alarmes/ligne, s/ligne, produit temps × mémoire par ligne |
| `EffectiveSpaceEstimator` | **espace effectif** des tables : résolution de `u = N(1 − e^(−t/N))` par encadrement (Brent) |
| `CryptanalysisCost` | coût moyen d'un pas de marche (Σ temps / Σ pas) + régression par worker |
| `LinearFit` | régression linéaire simple (`SimpleRegression`) : pente, ordonnée, R² |
| `CampaignStatistics` | agrégat complet d'une campagne |
| `CampaignComparison` | comparaison intercampagnes (métriques alignées) |

## Endpoints

```
GET /api/campaigns/{id}/statistics            statistiques complètes
GET /api/analysis/compare?campaigns=id1,id2   comparaison scientifique
```

## Résultats sur les campagnes réelles

### Espace effectif (sha256)

L'espace déclaré est 2²⁸ = 268 435 456. L'estimation par worker
(7/7) donne :

```
moyenne = 217 109 128  (σ = 17 467)   →  80,9 % de l'espace déclaré
```

La fonction de réduction de la table couvre donc **~81 % de l'espace
théorique** : ~19 % du domaine n'est jamais atteint par les chaînes
(corrélation de la fonction de réduction). Métrique scientifique
directement exploitable pour dimensionner les prochaines campagnes.

### Coût de la cryptanalyse

| Campagne | Coût moyen d'un pas de marche | Cryptanalyse totale |
|---|---|---|
| sha256 (ℓ=16) | **1,72 µs** | 44,5 s pour 100 000 cibles |
| argon2id (ℓ=100, m=256 Mio) | **≈ 1,1 s** | 46 014 s (12,8 h) pour 16 cibles |

La régression temps/pas par worker a un R² faible (~0,15) : les workers
d'une campagne sont volontairement homogènes, la dispersion est du bruit —
résultat honnête, documenté.

### Compromis temps–mémoire (comparaison sha256 vs argon2id)

| Métrique | sha256 | argon2id | Ratio |
|---|---|---|---|
| Cibles retrouvées | 98,028 % | 50,0 % | ×0,51 |
| Temps de cryptanalyse par ligne | 445 µs | 2 876 s | **×6,46 M** |
| Fausses alarmes par ligne | 36,27 | 2,25 | ×0,062 |
| Mémoire vive maximale | 330 Mio | 1 083 Mio | ×3,28 |
| Produit temps × mémoire par ligne | 146 832 o·s | 3,11×10¹² o·s | **×21,2 M** |

L'argon2idm256t6p1 coûte ~6,5 millions de fois plus de temps par ligne
pour un taux de réussite deux fois moindre sur ce corpus : la protection
mémoire d'Argon2 remplit son rôle, au prix d'un produit temps–mémoire
21 millions de fois supérieur.

### Efficacité du crackage (sha256)

- 98 028 / 100 000 cibles retrouvées (98,028 %) ;
- 3 626 726 fausses alarmes au total (36,27 par ligne) ;
- 7 workers homogènes : 60 427–60 652 trouvés par worker, σ ≈ 80.

## Tests

`CampaignStatisticsTest`, `CampaignComparatorTest`, `RcrackLogStatsTest`,
`StatSummaryTest` (les valeurs attendues sont issues des campagnes réelles
et du check-report embarqué du moteur).
