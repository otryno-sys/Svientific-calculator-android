# Calcolatrice scientifica Android — Specifica architetturale v2.5

> **Nota di prevalenza:** per le decisioni **B1–B4** (e per la decisione parziale su **Q10** relativa al package Kotlin base) prevale l'allegato [`v2.5-allegato-decisioni.md`](v2.5-allegato-decisioni.md).

**Stato:** CANDIDATA AL CONGELAMENTO — integrata da `v2.5-allegato-decisioni.md` per B1–B4.
**Incarico:** 003G — Revisione finale.
**Repository:** `https://github.com/otryno-sys/Svientific-calculator-android` (nome invariato, refuso `Svientific` compreso).
**Data:** 29 dicembre 2026.

### Fonti utilizzate e limiti delle fonti

| Fonte | Disponibilità | Uso |
|---|---|---|
| Specifica v2.4 (Incarico 003) | Disponibile integralmente (ultima consegna in conversazione) | Base del presente documento |
| Specifica v2.3 (Incarico 002E) | **NON disponibile integralmente.** Il testo completo non è più accessibile nel contesto né presente su disco. Sono disponibili solo: riepilogo di lavoro interno, descrizione in `calcolatrice.md` §3.4, e le criticità dell'audit 002F che ne citano il contenuto | La colonna v2.3 della Sezione 3 è compilata **solo** da queste fonti indirette e marcata di conseguenza. **Il contenuto della v2.3 non è stato ricostruito.** |
| `calcolatrice.md` (stato del progetto, 595 righe) | Disponibile, letto integralmente | Decisioni §3.3, criticità EC/EI, piano di verifica |
| Incarico 003G | Disponibile | Decisioni 1–22 e correzioni obbligatorie |

Le affermazioni marcate *“riportato da v2.4, non riverificato in 003G”* (tabella API Android, dati su `big-math`) erano state verificate su fonti primarie durante l'Incarico 003 e non sono state ricontrollate in questo incarico.

---

## 1. Scopo e principi

1. **Scopo.** Base verificabile per lo sviluppo della prima versione (MVP) di una calcolatrice scientifica Android nativa (Kotlin, Jetpack Compose, Material 3), con motore matematico proprietario, distribuibile su Google Play.
2. **Motore proprietario.** Kotlin Standard Library e Java Standard Library compatibili con Android API 24; nessuna libreria matematica esterna a runtime.
3. **Esatto e approssimato sono distinti** in tipo, in metadati di provenienza e in visualizzazione (`=` / `≈`). Nessuna conversione silenziosa da esatto ad approssimato in caso di limite.
4. **Contratto, obiettivo e risultato verificato sono distinti.** Un obiettivo di accuratezza o prestazione non è una garanzia finché non è misurato da test riproducibili.
5. **Robustezza contro input patologici:** limiti verificati **prima** di allocare; budget per esecuzione; cancellazione cooperativa.
6. **Separazione logica in nove componenti**, indipendente dal numero di moduli Gradle (tre).
7. **Non-promesse esplicite.** Non si promettono:
   - un CAS generale;
   - una precisione universale di 1–2 ULP;
   - il rilevamento di tutte le discontinuità nei grafici;
   - l'assenza garantita di `OutOfMemoryError`.

---

## 2. Decisioni approvate

Le decisioni seguenti sono riportate testualmente nella sostanza e **non sono modificabili** da questo documento. Sostituiscono le alternative ancora aperte nella v2.4.

### 2.1 Numeri e semantica

| # | Decisione |
|---:|---|
| D1 | `0^0 = 1` nel calcolo numerico; nel CAS dipende dal contesto. |
| D2 | Precisione decimale predefinita 34 cifre significative, massimo 100. |
| D3 | Base negativa con esponente razionale ridotto `p/q`: risultato reale solo con `q` dispari; il segno dipende dalla parità di `p`. |
| D4 | Un decimale finito digitato è un razionale esatto: `0.2 = 1/5`, `2e-3 = 1/500`. |
| D5 | `mod` è il resto euclideo, `0 <= r < \|b\|`; con `b = 0` errore. |
| D6 | Un risultato matematicamente irrazionale, come `sqrt(2)`, si calcola direttamente in forma approssimata e si mostra con `≈`. I risultati esatti restano esatti (`sqrt(4) = 2`). |
| D7 | Il superamento dei limiti del calcolo esatto produce un errore esplicito (`STRICT_ERROR`); l'approssimazione si ottiene solo con un'azione separata dell'utente. |
| D8 | `ComplexRational` è rinviato. `ComplexDouble` conserva `-0.0`; `equals` distingue `-0.0` da `+0.0`, mentre `numericEquals` esegue il confronto matematico. |
| D9 | Trigonometria in radianti: argomenti con `\|x\| <= 1e100`, oltre errore esplicito. π memorizzato con cifre sufficienti (almeno 250, da verificare con test). |

### 2.2 Grammatica

| # | Decisione |
|---:|---|
| D10 | `1/2x = 1/(2*x)`; `sin 2x = sin(2*x)`. |
| D11 | L'argomento senza parentesi di una funzione si ferma prima di un'altra funzione: `sin x cos x = sin(x)*cos(x)`. Resta `sin cos x = sin(cos(x))`. |
| D12 | `sin^n(x)` e `sin^n x` solo con `n` intero positivo. `sin^-1` è un errore; l'inversa è `asin(x)`. |
| D13 | `xy` è un solo identificatore; `x y` è `x*y`. |
| D14 | `π` è sempre un token a sé: `πx = π*x`, `xπ = x*π`. |
| D15 | `2e-3` e `2E-3` sono notazione scientifica. Una `e`/`E` isolata attaccata a un numero senza esponente valido (`2e`) è un errore; `2 e` è `2*e`; `2exp(x)` è `2*exp(x)`. |
| D16 | Un numero non può essere l'operando destro di una moltiplicazione implicita: `x 2` e `2^3 4` sono errori. |
| D17 | `2^-3x`, `2^-3^2`, `2^sin 2x` e `2^sin^2(x)` sono errori. `2^sin(x)` è ammesso. `2^-3`, `(2^-3)*x` e `2^(-3x)` sono validi. |
| D18 | Valore assoluto solo con `abs(x)`. |

### 2.3 Architettura

| # | Decisione |
|---:|---|
| D19 | `minSdk = 24`. |
| D20 | Motore proprietario in Kotlin, nessuna libreria matematica esterna a runtime. `big-math` ammessa solo in `testImplementation` come oracolo di confronto. |
| D21 | Tre moduli Gradle: `numeri` (kernel, number, scientific, algebra, statistics, calculus), `espressioni` (expression, graphing, cas e orchestratore come package senza Android), `app`. I nove componenti restano separati logicamente in package. |
| D22 | I tipi numerici stanno in `number`; costanti ed espressioni simboliche in `cas`. Nessuna dipendenza da `numeri` verso `espressioni`. |

### 2.4 Decisioni precedenti confermate (da `calcolatrice.md` §3.3 e v2.4), non in conflitto con D1–D22

- `sin^-1(x)` e `sin^(-1)(x)` → `AmbiguousInverseTrigNotation`; reciproco `1/sin(x)` o `(sin(x))^-1`; `sin^0(x)`, `sin^(1/2)(x)` → `UnsupportedFunctionPowerShorthand` (insieme abilitato: `sin, cos, tan, cot, sec, csc, sinh, cosh, tanh`).
- `ExactOverflowPolicy.STRICT_ERROR` predefinita; azione UI **«Calcola approssimazione»**; nessuna modifica retroattiva dei risultati precedenti.
- Nel CAS, `0^0` vale `1` in contesto polinomiale/algebrico/combinatorio ed è forma indeterminata in limiti e asintotica, gestita prima delle riscritture che cancellano informazione.

---

## 3. Confronto v2.3 → v2.4 → v2.5

**Legenda.** Presenza: **Sì** / **No** / **Parz.** (parziale) / **n.v.** (non verificabile: testo integrale v2.3 non disponibile). Colonna v2.3 compilata solo da fonti indirette (riepilogo interno, `calcolatrice.md`, audit 002F).
Tipo di modifica: **INV** invariato · **CORR** corretto · **NUOVO** · **SOST** sostituito · **ABBR** abbreviato · **RINV** rinviato oltre l'MVP · **RIMOSSO**.

| # | Requisito | v2.3 | v2.4 | v2.5 | Modifica | Motivazione |
|---:|---|---|---|---|---|---|
| 1 | Nove componenti logici (`kernel` … `cas`) | Sì | Sì | Sì | INV | Separazione delle responsabilità confermata (D21) |
| 2 | Nove moduli Gradle `core:*` + `:app` | Sì | Sì (con confronto 3 vs 9) | **No** | **SOST** | D21: tre moduli Gradle; i nove componenti diventano package |
| 3 | DAG dei componenti `A → B` | Sì | Sì | Sì | INV | Il DAG logico resta identico; cambia solo la mappatura Gradle |
| 4 | Orchestratore puro JVM | No (problema EI-08) | Alternative A/B aperte | Package in `espressioni` | **SOST** (decisione) | D21 |
| 5 | Pratt Parser con binding power | Sì | Sì | Sì | INV + CORR | Aggiunta regola dell'argomento nudo (D11) |
| 6 | `2^-3x` | Dichiarato `(2^-3)*x`, non coerente con i binding power (EC-01) | Errore | Errore | INV | D17 |
| 7 | `2^-3^2` | n.v. | Da decidere | **Errore** | **SOST** (decisione) | D17 |
| 8 | `2^sin 2x`, `2^sin^2(x)`, `2^sin(x)` | n.v. | `2^sin 2x` errore; altri aperti | Errori / `2^sin(x)` ammesso | CORR | D17 |
| 9 | Funzioni adiacenti (`sin x cos x`) | n.v. | **No** | Sì (regola formale + AST) | **NUOVO** | D11, correzione obbligatoria 1 |
| 10 | `x y`, `sin x y` | `sin x y` presente, legame con `x y` non formalizzato | Da decidere | `x*y`, `sin(x*y)` | **SOST** (decisione) | D13 |
| 11 | Numero come operando destro implicito (`x 2`, `2^3 4`) | n.v. | Da decidere | Errore | **SOST** (decisione) | D16 |
| 12 | `2e` / `2 e` / `2exp(x)` | n.v. | `2e` da decidere | Errore / `2*e` / `2*exp(x)` | **SOST** (decisione) | D15 |
| 13 | `π` token autonomo | Parz. (π ammesso nella classe identificatore) | Parz. (stessa regola) | Sì | **CORR** | D14: π escluso dalla regola degli identificatori |
| 14 | Barre `\|x\|` | Sì (problema EC-02) | Rimosse | Rimosse | INV | D18 |
| 15 | Limite di altezza AST + visite iterative | No (solo profondità di parsing, EC-03) | Sì | Sì, con strutture e complessità | CORR (ampliato su richiesta) | Correzione obbligatoria 4 |
| 16 | `equals`/`hashCode`/`toString` non ricorsivi | No | Sì | Sì, con algoritmo e costo | CORR | Correzione obbligatoria 4 |
| 17 | `removeFirst`/`removeLast` vietati su `MutableList` | Sì (tabella API) | Sì, sostituiti da `removeAt(0)` | Vietati; **`ArrayDeque` Kotlin per code/pile; mai `removeAt(0)` ripetuto** | **SOST** | `removeAt(0)` su lista basata su array costa O(n) per chiamata: O(n²) in un ciclo |
| 18 | Esponente razionale `p/q` preservato anche in `Double` (`POW_RATIONAL`) | No (EC-04) | Sì | Sì | INV | — |
| 19 | Limiti `p`, `q` in bit su `BigInteger` | No | Sì | Sì | INV | — |
| 20 | `-0.0` in `ComplexDouble`; differenza con `ComplexDecimal` | No (EC-05) | Sì | Sì + `equals`/`numericEquals` | CORR, **RINV** | D8; complessi rinviati oltre l'MVP |
| 21 | Limiti di scala/esponente prima di costruire `BigDecimal`/`ExactRational` | No (EC-06) | Sì | Sì | INV | — |
| 22 | Divieto di `toPlainString()` incontrollato | No | Sì | Sì | INV | — |
| 23 | Metriche di accuratezza `BigDecimal` (no ULP binario) | Parz. (contratti `BigDecimal` primitivi) | Sì | Sì | INV | — |
| 24 | Decimale digitato = razionale esatto | No (EI-03 aperto) | Sì | Sì | INV | D4 |
| 25 | Matrice delle promozioni | No | Parz. (manca `ApproxDecimal` × `ApproxDouble`, confronti, rifiuti) | Completa | CORR | Correzione obbligatoria 3 |
| 26 | Irrazionale → approssimato diretto con `≈` | No | Parz. (solo potenze razionali) | Sì, con tabella dei valori esatti | **NUOVO** | D6 |
| 27 | Classificazione esiti (approssimazioni ed errori) e comunicazione UI | No | Parz. | Completa | **NUOVO** | Correzione obbligatoria 2 |
| 28 | Riduzione trigonometrica per argomenti enormi | No | Analisi comparativa senza decisione | Limite `\|x\| <= 1e100`, π ≥ 250 cifre + verifica cifre sufficienti | **SOST** (decisione) | D9 |
| 29 | Analisi `big-math` | No | Sì (vantaggi, licenza, API 24) | Solo `testImplementation`; analisi **ABBR** | **ABBR** | D20 rende superflua l'analisi comparativa; conservati licenza e vincoli |
| 30 | Licenze MIT nell'APK vs test | No | **Formulazione imprecisa** (“nessun obbligo … se utilizzata esclusivamente offline”) | Corretta | **CORR** | Correzione obbligatoria 5: l'obbligo dipende dalla distribuzione, non dall'uso offline dell'app |
| 31 | Confronto 3 vs 9 moduli Gradle | No | Sì | Rimosso (decisione presa); restano i rischi residui | **ABBR** | D21 |
| 32 | Budget immutabile / contesto per esecuzione | No (EI-05) | Sì | Sì | INV | — |
| 33 | Esito tipizzato di valutazione per i grafici (EI-04) | No | Sì | Sì, marcato post-MVP | **RINV** | Grafici fuori dall'MVP |
| 34 | CAS: domini, forme indeterminate, perimetro | Parz. | Sì | Sì, marcato post-MVP | **RINV** | CAS fuori dall'MVP |
| 35 | Tabella API Android 24 e regole Lint/emulatore | Sì | Sì | Sì | INV (+ verifica `stripTrailingZeros`) | — |
| 36 | `StrictMath` 18 metodi, bit-identità non assunta | Sì | Sì | Sì | INV | Rilevante soprattutto per il percorso `Double` post-MVP |
| 37 | Interfaccia `ScalarFunction` in `kernel` | Sì | Sì | Sì, post-MVP | **RINV** | Usata da calculus/graphing |
| 38 | Percorso rapido `Double` per l'utente | Sì | Sì | Rinviato (componente presente, nessun percorso utente nell'MVP) | **RINV** | Derivazione da D2/D9; vedi Q5 |
| 39 | Definizione MVP | No | No | Sì | **NUOVO** | Richiesta dell'incarico |
| 40 | Matrice test e criteri di accettazione | Parz. | Parz. (solo parser) | Completa | **NUOVO** | Richiesta dell'incarico |
| 41 | Non-promesse (CAS generale, 1–2 ULP, discontinuità, OOM) | Parz. | Sì | Sì | INV | — |
| 42 | `mod` euclideo | No | Sì | Sì | INV | D5 |
| 43 | `ComplexRational` | n.v. | Rinviato | Rinviato | INV | D8 |
| 44 | `-Xjdk-release=8` da valutare; `minSdk` Compose/M3 da verificare | No | Sì | Sì | INV | — |

**Requisiti persi:** nessuno senza decisione esplicita. **Sostituiti:** righe 2, 4, 7, 10, 11, 12, 17, 28 (per decisione del committente o correzione obbligatoria). **Abbreviati:** righe 29 e 31 (analisi comparative superate da D20/D21). **Rinviati oltre l'MVP:** righe 20, 33, 34, 37, 38 (restano nell'architettura futura).

---

## 4. Architettura logica, DAG e moduli Gradle

### 4.1 Componenti logici e DAG (`A → B`: A dipende da B)

| Componente | Responsabilità | Dipende da |
|---|---|---|
| `kernel` | Contratti comuni, `MathResult`, `MathError`, `Provenance`, precisione, `ComputationBudget`, `ExecutionContext`, `CancellationToken`, `ScalarFunction` | — |
| `number` | `ExactInteger`, `ExactRational`, `ApproxDecimal`, `ApproxDouble`; post-MVP `ComplexDecimal`, `ComplexDouble`; parsing numerico con limiti | `kernel` |
| `scientific` | Funzioni elementari su `ExactRational`/`ApproxDecimal` (e `Double` post-MVP), π memorizzato, tabella dei valori esatti | `kernel`, `number` |
| `algebra` *(post-MVP)* | Matrici, sistemi lineari | `kernel`, `number`, `scientific` |
| `statistics` *(post-MVP)* | Statistica, distribuzioni, regressione | `kernel`, `number`, `scientific`, `algebra` |
| `calculus` *(post-MVP)* | Zeri, derivate/integrali numerici, ODE | `kernel`, `number`, `scientific`, `algebra` |
| `expression` | Lexer, Pratt parser, `SyntaxNode`, valutatore | `kernel`, `number`, `scientific` |
| `graphing` *(post-MVP)* | Campionamento adattivo | `kernel`, `calculus` |
| `cas` *(post-MVP)* | `SymExpr`, costanti simboliche, trasformazioni | `kernel`, `number`, `scientific`, `algebra`, `expression` |
| `orchestrator` | Sessione, modalità DEG/RAD, `Ans`, memoria, cronologia, smistamento richieste, creazione di `ExecutionContext` | `kernel`, `number`, `scientific`, `expression` (MVP); post-MVP anche `algebra`, `statistics`, `calculus`, `graphing`, `cas` |

Il DAG è aciclico; nessun componente numerico dipende da `cas` o da `orchestrator`.

### 4.2 Mappatura sui moduli Gradle (D21)

| Modulo Gradle | Tipo | Package (componenti) | Dipendenze Gradle |
|---|---|---|---|
| `numeri` | Kotlin/JVM puro | `kernel`, `number`, `scientific`, `algebra`, `statistics`, `calculus` | nessuna interna; `testImplementation`: framework di test, `big-math` (D20) |
| `espressioni` | Kotlin/JVM puro | `expression`, `graphing`, `cas`, `orchestrator` | `numeri` |
| `app` | Android (Compose, Material 3) | UI, ViewModel, persistenza della cronologia | `espressioni`, `numeri` |

- **Imposti dal compilatore:** `numeri` non può dipendere da `espressioni` (D22); nessun package dei due moduli JVM può usare API Android.
- **Non imposti dal compilatore (rischio residuo R1):** i vincoli tra package **interni** allo stesso modulo (es. `number` non deve importare `scientific`; `expression` non deve importare `cas`). Vanno verificati con test di architettura automatici sugli import (strumento da scegliere: Q8).
- **Package non ancora necessari** (`algebra`, `statistics`, `calculus`, `graphing`, `cas`) **non vengono creati nell'MVP**: si crea codice solo per ciò che è incluso.

### 4.3 Architettura futura: valutazione puntuale per i grafici (post-MVP, invariato da v2.4)

- Esito di un punto, prodotto in **una sola valutazione** conteggiata e cancellabile: `FINITE(y)`, `INFINITY(sign)` (segno `+1`, `-1` o `0` indeterminato), `OUT_OF_DOMAIN`, `NUMERICAL_ERROR`. Codifica a bassa allocazione da scegliere in implementazione (array paralleli `DoubleArray` + `ByteArray`, oppure tipo sigillato per chiamate singole).
- Nessun metodo separato di classificazione che rivaluti il punto fuori budget.
- Bisezione adattiva (conteggiata) sulle transizioni `FINITE ↔ OUT_OF_DOMAIN`; interruzione della polilinea su `INFINITY` o divergenza con cambio di segno; viewport interamente non valido → `ViewportOutOfDomain` / `ViewportNumericalFailure`, distinti da `Cancelled` e `BudgetExceeded`.

---

## 5. Grammatica, parser e test

### 5.1 Lessico

| Token | Regola | Note |
|---|---|---|
| Spazio | Separa i token; non genera token | Rilevante solo per `2e` (attaccato) vs `2 e` (separato) |
| `NUMBER` | `cifre [ . cifre ]` oppure `. cifre`, seguito facoltativamente da esponente `[eE][+-]?cifre` **attaccato e completo** | Valore = razionale esatto (D4), dopo i controlli di scala/esponente (Sezione 9.3) |
| `e`/`E` dopo un numero | Se forma un esponente valido → parte del `NUMBER`. Altrimenti si considera la sequenza massima di caratteri identificatore che inizia con `e`/`E`: se è lunga **un solo carattere** → errore `MalformedScientificLiteral` (`2e`, `2E`, `2e+`, `2e-x`); se è più lunga → il numero termina e segue un identificatore (`2exp` → `2`, `exp`; `2ex` → `2`, `ex`) | D15 |
| `PI` | Carattere `π`, sempre token autonomo, mai parte di un identificatore | D14 |
| `IDENT` | `[A-Za-z_][A-Za-z0-9_]*`, corrispondenza massima | `xy` = un identificatore (D13). Classificato da un **registro statico** dei nomi (vedi sotto). Il comportamento con cifre interne (`x2`, `mod3`) è la questione Q3 |
| Operatori | `+ - * / ^ ! ( ) ,` e parola chiave `mod` | `mod` è riconosciuto come operatore infisso solo come identificatore completo `mod` |
| `\|` | Errore `UnsupportedDelimiter("\|")` | D18 |
| Altro carattere | Errore `UnexpectedCharacter` | — |

**Registro statico dei nomi** (nessuna euristica dipendente dai valori): ogni `IDENT` è classificato, solo in base al nome, come `FUNCTION` (insieme fisso; elenco MVP: B1), `CONSTANT` (`e`), `KEYWORD` (`mod`), `SESSION_NAME` (`Ans`, nomi di memoria: B3) oppure `UNKNOWN` (ammesso dal parser, errore `UnknownSymbol` in valutazione). Nell'MVP non esistono funzioni definite dall'utente.

### 5.2 Binding power (invariati da v2.4)

| Costrutto | Ruolo | `lbp` | `rbp` / regola | Associatività |
|---|---|---:|---|---|
| `+`, `-` binari | infisso | 10 | 11 | sinistra |
| `*`, `/`, `mod` | infisso | 20 | 21 | sinistra |
| `+`, `-` unari | prefisso | — | 25 | prefisso |
| funzione senza parentesi (`f x`, `f^n x`) | prefisso | — | argomento letto con soglia 25 in **contesto di argomento nudo** | — |
| moltiplicazione implicita | giustapposizione | 30 | 31 | sinistra |
| `^` | infisso | 50 | regola `parseExponent` (5.4) | destra sugli esponenti ammessi |
| `!` | postfisso | 60 | — | — |

### 5.3 Moltiplicazione implicita e funzioni adiacenti (D11, D13, D14, D16)

**Stato del parser:** un indicatore booleano `argomentoNudo`.
- Diventa **vero** quando si legge l'argomento senza parentesi di una funzione (`f x`, `f^n x`).
- Viene **conservato** nelle chiamate annidate di prefissi, operandi destri impliciti ed esponenti non parentesizzati.
- Viene **riportato a falso** all'interno di qualsiasi parentesi (gruppo `( … )` o argomenti di chiamata `f( … )`) e ripristinato all'uscita.

**Regola di giustapposizione.** Dopo un'espressione completa `L`, con soglia corrente `minBp`, si esamina il token successivo `T`:

| `T` | Esito |
|---|---|
| `NUMBER` | **Errore** `NumberAfterOperand` (D16), indipendentemente da `minBp` |
| `FUNCTION` con `argomentoNudo = vero` | **Arresto**: si restituisce `L` al chiamante senza consumare `T` (D11) |
| `IDENT` (non `KEYWORD`), `PI`, `(`, `FUNCTION` (con `argomentoNudo = falso`) | Se `30 > minBp`: `Mul(L, parseExpr(31))`; altrimenti arresto |
| Altro | Nessuna giustapposizione |

**Primo token dell'argomento nudo.** Se il primo token dell'argomento di `f` è a sua volta una funzione, viene letta come prefisso (composizione): `sin cos x = sin(cos(x))`. La regola di arresto riguarda solo la **giustapposizione** dopo un operando già letto.

**Funzione seguita da `(`.** `f( args )` è una chiamata il cui argomento è esattamente il contenuto delle parentesi; dopo la chiamata il parsing prosegue normalmente (postfissi, `^`, giustapposizione): `sin(x)cos(x) = sin(x)*cos(x)`, `sin(x+1)^2 = (sin(x+1))^2`.

**AST attesi per i casi della correzione obbligatoria 1:**

| Input | AST | Spiegazione |
|---|---|---|
| `sin x cos x` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | L'argomento di `sin` si ferma prima di `cos`; poi giustapposizione al livello esterno |
| `sin x * cos x` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | `*` (lbp 20) < 25 chiude l'argomento |
| `sin(x)cos(x)` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | Chiamate con parentesi, poi giustapposizione |
| `sin 2x cos 3x` | `Mul(Call(sin,[Mul(Num 2, Id x)]), Call(cos,[Mul(Num 3, Id x)]))` | `2x` resta nell'argomento; arresto prima di `cos` |
| `sin x + cos x` | `Add(Call(sin,[Id x]), Call(cos,[Id x]))` | `+` (lbp 10) chiude l'argomento |
| `sin cos x` | `Call(sin,[Call(cos,[Id x])])` | `cos` è il primo token dell'argomento |
| `sin x y` | `Call(sin,[Mul(Id x, Id y)])` | `y` non è una funzione: giustapposizione nell'argomento (D13) |

### 5.4 Esponenti: `parseExponent` (D17)

Dopo `base ^`:

1. **Esponente con segno non parentesizzato** (`+`/`-` subito dopo `^`): si legge **un primario atomico** — `NUMBER`, `IDENT` non funzione, `PI`, gruppo `( … )` — con eventuali postfissi `!`. L'ammissibilità di una chiamata `f( … )` in questa posizione (`2^-sin(x)`) è la questione Q1. Poi, sul token successivo:
   - `^` → errore `ParenthesesRequiredInExponent` (`2^-3^2`);
   - un token che avvierebbe una giustapposizione (`IDENT`, `PI`, `(`, `FUNCTION`) o un `NUMBER` → errore `ParenthesesRequiredInExponent` (`2^-3x`);
   - un secondo segno (`2^--3`) → errore `ParenthesesRequiredInExponent` (il primario atomico non comprende segni);
   - altrimenti (fine, `)`, `,`, operatore binario esplicito) → `Pow(base, Neg(operando))`.
2. **Funzione subito dopo `^`:**
   - `f( … )` → chiamata ammessa (`2^sin(x)`), seguita da postfissi ed eventuale catena `^`;
   - `f^…` (forma abbreviata, `2^sin^2(x)`) → errore `ParenthesesRequiredInExponent`;
   - `f` senza parentesi (`2^sin 2x`, `2^sin x`) → errore `ParenthesesRequiredInExponent`.
3. **Altrimenti:** primario (`NUMBER`, `IDENT`, `PI`, `( … )`) con postfissi ed eventuale catena destra `^` (`2^3^2 = 2^(3^2)`).

Al ritorno al ciclo esterno si applicano le regole ordinarie: `2^3x = (2^3)*x`, `2^3 4` errore (D16), `2^sin(x)cos(x) = (2^sin(x))*cos(x)`.

### 5.5 Potenze abbreviate di funzione (invariato)

`f^n` con `f` nell'insieme abilitato: `-1`/`(-1)` → `AmbiguousInverseTrigNotation`; letterale intero positivo senza segno `n >= 1` → `Pow(Call(f,[arg]), Num n)`, con `arg` tra parentesi oppure argomento nudo (5.3); ogni altro esponente → `UnsupportedFunctionPowerShorthand`.

### 5.6 Tabella di test del parser

Notazione: `Num`, `Id`, `Pi`, `Neg`, `Add`, `Sub`, `Mul`, `Div`, `Mod`, `Pow`, `Fact`, `Call`. Fonte: D = decisione approvata; R = regola derivata dalle regole 5.1–5.5; Q = questione aperta.

| # | Input | Esito atteso | Fonte |
|---:|---|---|---|
| 1 | `1/2x` | `Div(Num 1, Mul(Num 2, Id x))` | D10 |
| 2 | `1/2*x` | `Mul(Div(Num 1, Num 2), Id x)` | R |
| 3 | `-1/2x` | `Div(Neg(Num 1), Mul(Num 2, Id x))` | R |
| 4 | `a/-2x` | `Div(Id a, Neg(Mul(Num 2, Id x)))` | R |
| 5 | `-2^2` | `Neg(Pow(Num 2, Num 2))` | R |
| 6 | `(-2)^2` | `Pow(Neg(Num 2), Num 2)` | R |
| 7 | `-2x` | `Neg(Mul(Num 2, Id x))` | R |
| 8 | `2^3x` | `Mul(Pow(Num 2, Num 3), Id x)` | R |
| 9 | `2^3^2` | `Pow(Num 2, Pow(Num 3, Num 2))` | R |
| 10 | `2^-3` | `Pow(Num 2, Neg(Num 3))` | D17 |
| 11 | `(2^-3)*x` | `Mul(Pow(Num 2, Neg(Num 3)), Id x)` | D17 |
| 12 | `2^(-3x)` | `Pow(Num 2, Neg(Mul(Num 3, Id x)))` | D17 |
| 13 | `2^-3x` | Errore `ParenthesesRequiredInExponent` | D17 |
| 14 | `2^-3^2` | Errore `ParenthesesRequiredInExponent` | D17 |
| 15 | `2^--3` | Errore `ParenthesesRequiredInExponent` | R |
| 16 | `2^-sin(x)` | **Da decidere** | Q1 |
| 17 | `2^sin 2x` | Errore `ParenthesesRequiredInExponent` | D17 |
| 18 | `2^sin^2(x)` | Errore `ParenthesesRequiredInExponent` | D17 |
| 19 | `2^sin(x)` | `Pow(Num 2, Call(sin,[Id x]))` | D17 |
| 20 | `2^sin(x)cos(x)` | `Mul(Pow(Num 2, Call(sin,[Id x])), Call(cos,[Id x]))` | R (vedi R6) |
| 21 | `2^(sin(2*x))` | `Pow(Num 2, Call(sin,[Mul(Num 2, Id x)]))` | R |
| 22 | `2^3!` | `Pow(Num 2, Fact(Num 3))` | R (invariato v2.4) |
| 23 | `e^-x` | `Pow(Id e, Neg(Id x))` | R |
| 24 | `e^-2x` | Errore `ParenthesesRequiredInExponent` | R (conseguenza di D17; vedi R5) |
| 25 | `sin 2x` | `Call(sin,[Mul(Num 2, Id x)])` | D10 |
| 26 | `sin 2*x` | `Mul(Call(sin,[Num 2]), Id x)` | R |
| 27 | `sin x/2` | `Div(Call(sin,[Id x]), Num 2)` | R |
| 28 | `sin 2x^2` | `Call(sin,[Mul(Num 2, Pow(Id x, Num 2))])` | R |
| 29 | `sin x cos x` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | D11 |
| 30 | `sin x * cos x` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | R |
| 31 | `sin(x)cos(x)` | `Mul(Call(sin,[Id x]), Call(cos,[Id x]))` | R |
| 32 | `sin 2x cos 3x` | `Mul(Call(sin,[Mul(Num 2, Id x)]), Call(cos,[Mul(Num 3, Id x)]))` | D11 |
| 33 | `sin x + cos x` | `Add(Call(sin,[Id x]), Call(cos,[Id x]))` | R |
| 34 | `sin cos x` | `Call(sin,[Call(cos,[Id x])])` | D11 |
| 35 | `sin x y` | `Call(sin,[Mul(Id x, Id y)])` | D13 + R |
| 36 | `tan sin x cos x` | `Mul(Call(tan,[Call(sin,[Id x])]), Call(cos,[Id x]))` | R |
| 37 | `sin(x cos x)` | `Call(sin,[Mul(Id x, Call(cos,[Id x]))])` | R (parentesi azzerano `argomentoNudo`) |
| 38 | `2 sin x cos x` | `Mul(Mul(Num 2, Call(sin,[Id x])), Call(cos,[Id x]))` | R |
| 39 | `sin -x cos x` | `Mul(Call(sin,[Neg(Id x)]), Call(cos,[Id x]))` | R |
| 40 | `sin x 2` | Errore `NumberAfterOperand` | D16 |
| 41 | `sin(x+1)^2` | `Pow(Call(sin,[Add(Id x, Num 1)]), Num 2)` | R |
| 42 | `-sin 2x` | `Neg(Call(sin,[Mul(Num 2, Id x)]))` | R |
| 43 | `sin^2 2x` | `Pow(Call(sin,[Mul(Num 2, Id x)]), Num 2)` | D12 |
| 44 | `sin^2 2*x` | `Mul(Pow(Call(sin,[Num 2]), Num 2), Id x)` | R |
| 45 | `sin^2(x)` | `Pow(Call(sin,[Id x]), Num 2)` | D12 |
| 46 | `sin^2 x cos x` | `Mul(Pow(Call(sin,[Id x]), Num 2), Call(cos,[Id x]))` | D11 + D12 |
| 47 | `sin^1(x)` | `Pow(Call(sin,[Id x]), Num 1)` | D12 |
| 48 | `sin^0(x)` | Errore `UnsupportedFunctionPowerShorthand` | D12 |
| 49 | `sin^-1(x)` | Errore `AmbiguousInverseTrigNotation` | D12 |
| 50 | `sin^(-1)(x)` | Errore `AmbiguousInverseTrigNotation` | D12 |
| 51 | `sin^(1/2)(x)` | Errore `UnsupportedFunctionPowerShorthand` | D12 |
| 52 | `asin(x)` | `Call(asin,[Id x])` | D12 |
| 53 | `(sin(x))^-1` | `Pow(Call(sin,[Id x]), Neg(Num 1))` | R |
| 54 | `abs(x)` | `Call(abs,[Id x])` | D18 |
| 55 | `\|x\|` | Errore `UnsupportedDelimiter("\|")` | D18 |
| 56 | `xy` | `Id xy` (valutazione: `UnknownSymbol` se non definito) | D13 |
| 57 | `x y` | `Mul(Id x, Id y)` | D13 |
| 58 | `x 2` | Errore `NumberAfterOperand` | D16 |
| 59 | `2^3 4` | Errore `NumberAfterOperand` | D16 |
| 60 | `(2)3` | Errore `NumberAfterOperand` | D16 |
| 61 | `2 3` | Errore `NumberAfterOperand` | D16 |
| 62 | `2(3)` | `Mul(Num 2, Num 3)` (operando destro = gruppo, non numero) | R |
| 63 | `x(2)` con `x` non funzione | `Mul(Id x, Num 2)` | R |
| 64 | `πx` | `Mul(Pi, Id x)` | D14 |
| 65 | `xπ` | `Mul(Id x, Pi)` | D14 |
| 66 | `2π` | `Mul(Num 2, Pi)` | D14 |
| 67 | `π2` | Errore `NumberAfterOperand` | D14 + D16 |
| 68 | `sinπ` | `Call(sin,[Pi])` | D14 |
| 69 | `2e-3` | `Num(1/500)` | D4, D15 |
| 70 | `2E-3` | `Num(1/500)` | D15 |
| 71 | `2e3`, `2e+3` | `Num 2000` | R (vedi R4) |
| 72 | `2e` | Errore `MalformedScientificLiteral` | D15 |
| 73 | `2E` | Errore `MalformedScientificLiteral` | R |
| 74 | `2e-x` | Errore `MalformedScientificLiteral` | R |
| 75 | `2 e` | `Mul(Num 2, Id e)` | D15 |
| 76 | `2exp(x)` | `Mul(Num 2, Call(exp,[Id x]))` | D15 |
| 77 | `7 mod 3` | `Mod(Num 7, Num 3)` → 1 | D5 |
| 78 | `-7 mod 3` | `Mod(Neg(Num 7), Num 3)` → 2 | D5 + R |
| 79 | `7 mod 0` | AST valido; valutazione `DivisionByZero` | D5 |
| 80 | Altezza AST > `maxAstHeight` (es. `((((…))))` o `1+1+…+1`) | Errore `AstHeightExceeded` | Sezione 6 |
| 81 | `1E+1000000000` | Errore `ExponentLimitExceeded` prima di costruire il valore | Sezione 9.3 |
| 82 | `x2`, `7mod3` | **Da decidere** | Q3 |

---

## 6. AST e strutture dati

### 6.1 Requisiti

- Nodi immutabili, classi ordinarie (**non** `data class`): nessun `equals`/`hashCode`/`toString`/`copy`/`componentN` generato ricorsivamente.
- Ogni nodo memorizza alla costruzione, in O(1) dai figli: `height = 1 + max(height figli)`, `size = 1 + somma size figli`, `hash` combinato dai hash dei figli.
- Se `height > maxAstHeight` o il totale dei nodi supera `maxAstNodes` → `AstHeightExceeded` / `BudgetExceeded(AST_NODES)` **alla costruzione**.
- Il parser ricorsivo (Pratt) ha profondità di ricorsione limitata da `maxParserRecursionDepth <= maxAstHeight`: la ricorsione avviene solo su parentesi, prefissi, operandi destri ed esponenti, ognuno dei quali aumenta l'altezza dell'albero. Le catene associative a sinistra (`1+1+…`) sono gestite con un ciclo, ma aumentano l'altezza e sono quindi fermate da `maxAstHeight`.

### 6.2 Strutture e complessità

| Uso | Struttura | Motivazione | Complessità |
|---|---|---|---|
| Sequenza dei token | `ArrayList<Token>` con indice di lettura | Accesso indicizzato e `peek` senza rimozioni | O(1) per accesso; O(n) totale |
| Nodi AST | Campi finali (nodi unari/binari); array immutabile per gli argomenti di chiamata | Nessuna allocazione superflua | Costruzione O(1) per nodo |
| `hashCode` | Valore precalcolato nel nodo | Nessuna visita | O(1) |
| `equals` | Visita iterativa con **`kotlin.collections.ArrayDeque`** di coppie di nodi; uscita anticipata se differiscono tipo, `hash`, `height` o `size` | Nessuna ricorsione | O(n) caso peggiore, O(1) nei casi di differenza rilevata subito |
| `toString` / formattazione | Visita iterativa con `ArrayDeque` di frame; `StringBuilder` con controllo di `maxFormattedChars` prima di ogni aggiunta | Nessuna ricorsione; output limitato | O(n + lunghezza output), con output limitato |
| Valutazione | Visita post-ordine iterativa con `ArrayDeque` di frame e pila dei valori (`ArrayDeque`), oppure compilazione in programma lineare postfisso (`ArrayList` di istruzioni) eseguito con pila | Nessuna ricorsione; punto di controllo del budget per istruzione | O(n) istruzioni + costo aritmetico |
| Pile e code di lavoro (visite, campionamento grafico post-MVP) | `kotlin.collections.ArrayDeque` | Inserimento/rimozione alle estremità in O(1) ammortizzato | O(1) ammortizzato |
| Cronologia | `ArrayDeque` con capacità massima: aggiunta in coda, rimozione in testa oltre la capacità | Buffer circolare | O(1) ammortizzato |
| Contatori del budget | Campi `Long` in `ExecutionContext` (una esecuzione = un thread) | Nessuna sincronizzazione | O(1) |
| Cancellazione | Indicatore `@Volatile` o `AtomicBoolean` (API 1) | Unico stato condiviso tra thread | O(1) |

### 6.3 Regole sulle collezioni

- Code e pile: **solo** `kotlin.collections.ArrayDeque`.
- **Mai** `removeAt(0)` ripetuto su `ArrayList`/`MutableList` basate su array: ogni chiamata sposta tutti gli elementi (O(n)), in un ciclo O(n²).
- `removeFirst()`/`removeLast()` solo su riferimenti con tipo statico `kotlin.collections.ArrayDeque` (metodi membri della classe Kotlin, inclusi nella libreria standard distribuita con l'app). Su riferimenti di tipo `MutableList`/`List` sono vietati: possono risolversi verso i metodi di `java.util.SequencedCollection` (Android API 35) e fallire su API 24–34. Alternative sicure: `removeFirstOrNull()`/`removeLastOrNull()` (estensioni Kotlin) o `removeAt(lastIndex)` per l'ultimo elemento.
- Il controllo Lint `NewApi` bloccante (Sezione 11) è la verifica automatica di questa regola.

---

## 7. Modello numerico, promozioni e precisione

### 7.1 Tipi e invarianti

| Tipo | Rappresentazione | Invariante |
|---|---|---|
| `ExactInteger` | `BigInteger` | `bitLength <= maxExactIntegerBits` |
| `ExactRational` | numeratore/denominatore `BigInteger` | `den > 0`, `gcd(\|num\|, den) = 1`, zero unico `0/1`; con `den = 1` si normalizza a `ExactInteger`; limite `maxExactRationalBits` |
| `ApproxDecimal` | `BigDecimal` + precisione `p` (34 predefinita, max 100) + `Provenance` | Valore arrotondato a `p` cifre significative; esponente entro `maxAbsExponent` |
| `ApproxDouble` | `Double` + `Provenance` | Solo valori **finiti**: mai `NaN` né `±Infinity` memorizzati (overflow → errore) |

**Percorso dell'MVP (derivazione da D2 e D9, da confermare: Q5):** il percorso approssimato visibile all'utente è `ApproxDecimal` alla precisione attiva. `ApproxDouble` esiste in `number` con i suoi contratti e test, ma nell'MVP nessun input dell'utente lo produce (i decimali digitati sono esatti, D4).

### 7.2 Esattezza, approssimazione ed errori (correzione obbligatoria 2)

**Rappresentazione interna** (`kernel`):

- `MathResult.Success(value, provenance)` con `provenance = { exactness: EXACT | APPROXIMATE, reasons: insieme di ApproxReason, effectiveDigits }`.
- `MathResult.Failure(error: MathError)`.

| Categoria | Rappresentazione | Quando | Comunicazione all'interfaccia |
|---|---|---|---|
| Risultato esatto | `Success`, `EXACT` | Operazioni razionali; valori esatti della tabella 7.4 | `= valore` (intero o frazione; formato: B4) |
| Approssimazione intrinseca | `Success`, `APPROXIMATE`, `IRRATIONAL_RESULT` | Risultato irrazionale (D6), es. `sqrt(2)`, `ln(2)`, `sin(1)` | `≈ valore` |
| Approssimazione da operando approssimato | `Success`, `APPROXIMATE`, `APPROXIMATE_INPUT` | Un operando era già approssimato (es. `Ans` approssimato) | `≈ valore` |
| Approssimazione richiesta dopo limite | `Success`, `APPROXIMATE`, `USER_REQUESTED` | L'utente preme «Calcola approssimazione» dopo `ExactLimitExceeded` | `≈ valore` + etichetta «Approssimazione richiesta» |
| Precisione limitata dal binario64 (post-MVP) | `Success`, `APPROXIMATE`, `BINARY64_LIMITED`, `effectiveDigits <= 17` | Conversione da `ApproxDouble` | `≈ valore` + indicazione di precisione ridotta |
| Limite del calcolo esatto | `Failure(ExactLimitExceeded(resource, approximationAvailable = true))` | Superamento di bit/scala nel percorso esatto (D7) | Messaggio + pulsante «Calcola approssimazione» |
| Errore di dominio | `Failure(DomainError(kind))`, `DivisionByZero` | `sqrt(-1)` in reale, `ln(0)`, `asin(2)`, `tan(90)` in DEG, base negativa con `q` pari, `mod 0`, `0^-1` | Messaggio specifico («Fuori dominio: …»); nessun valore |
| Errore numerico | `Failure(NumericalError(kind))`: `NON_CONVERGENCE`, `OVERFLOW`, `UNDERFLOW` (Q6), `PRECISION_LIMIT` | Mancata convergenza; esponente risultante oltre i limiti; cifre di π insufficienti (7.6) | «Errore numerico: …» |
| Limiti di input/risorse | `Failure(ExponentLimitExceeded | NumberScaleExceeded | AstHeightExceeded | TrigArgumentRangeExceeded | BudgetExceeded(resource))` | Sezione 9 | «Calcolo troppo oneroso» / «Argomento fuori intervallo» con indicazione del limite |
| Tempo esaurito | `Failure(TimeoutExceeded)` | Superamento di `timeoutMillis` | «Tempo di calcolo superato» |
| Annullamento | `Failure(Cancelled)` | L'utente annulla o la richiesta è sostituita | **Nessun messaggio d'errore**; stato precedente ripristinato; non registrato in cronologia |
| Errore sintattico / simbolo | `Failure(SyntaxError(code, position))`, `UnknownSymbol(name)` | Sezione 5 | Messaggio con posizione e suggerimento (es. «Aggiungere parentesi: (2^-3)*x oppure 2^(-3x)») |

**Regole:**
- Nessuna operazione trasforma un operando `APPROXIMATE` in risultato `EXACT` (vedi Q7 per `x^0` con `x` approssimato).
- «Calcola approssimazione» **rivaluta l'intera espressione** in modalità approssimata con un nuovo `ExecutionContext`; non converte risultati parziali. Anche questa rivalutazione può fallire (es. `ExponentLimitExceeded`).
- Cronologia e `Ans` conservano valore e `Provenance`.

### 7.3 Matrice delle promozioni (correzione obbligatoria 3)

**Modalità di valutazione.** Ogni esecuzione ha un'unica modalità approssimata, scelta dall'orchestratore: `DECIMAL` (MVP) oppure `DOUBLE` (post-MVP, grafici/calcolo numerico). Gli operandi approssimati vengono convertiti nel tipo della modalità all'ingresso della valutazione; non esistono promozioni implicite tra `ApproxDecimal` e `ApproxDouble` all'interno delle operazioni.

#### 7.3.1 Operazioni binarie `+ - * /`

| A \ B | `ExactInteger` | `ExactRational` | `ApproxDecimal` | `ApproxDouble` |
|---|---|---|---|---|
| **`ExactInteger`** | `+ - *` → `ExactInteger`; `/` → `ExactRational` (o `ExactInteger` se divisibile). `EXACT` | `ExactRational`, `EXACT` | `ApproxDecimal`: A convertito esattamente a `BigDecimal`, operazione con `MathContext(p + g)`. `APPROXIMATE` (`APPROXIMATE_INPUT`) | `ApproxDouble` (solo modalità `DOUBLE`): A convertito con arrotondamento; fuori intervallo → `NumericalError(OVERFLOW)` |
| **`ExactRational`** | `ExactRational`, `EXACT` | `ExactRational`, `EXACT` | `ApproxDecimal`: conversione di A con `MathContext(p + g)` (arrotondata se lo sviluppo è periodico). `APPROXIMATE` | `ApproxDouble`: conversione di A tramite `BigDecimal` a 17+ cifre, errore di conversione ≤ 1 ULP (non garantito correttamente arrotondato) |
| **`ApproxDecimal`** | come sopra (simmetrico) | come sopra | `ApproxDecimal`, `MathContext(p + g)`, arrotondamento finale a `p` | **Nessuna promozione implicita.** In modalità `DECIMAL`: B convertito esattamente con il costruttore `BigDecimal(double)`, risultato `ApproxDecimal` con `BINARY64_LIMITED` ed `effectiveDigits <= 17`. In modalità `DOUBLE`: A convertito a `Double` (arrotondato), risultato `ApproxDouble`. Una combinazione fuori da queste due modalità è un errore interno `MixedApproximationPaths` |
| **`ApproxDouble`** | come sopra | come sopra | come sopra | `ApproxDouble`; risultato non finito → `NumericalError(OVERFLOW)` o `DomainError` |

Divisione per zero esatto → `DivisionByZero`. Superamento dei limiti di bit nel percorso esatto → `ExactLimitExceeded` (D7), mai degradazione silenziosa.

#### 7.3.2 Operazioni speciali

| Operazione | Esatto (`Int`/`Rat`) | `ApproxDecimal` / `ApproxDouble` | Rifiuti |
|---|---|---|---|
| `mod` (D5) | `r = a − \|b\|·floor(a/\|b\|)`, `0 <= r < \|b\|`, `EXACT` | Stessa formula nel tipo approssimato | `b = 0` → `DivisionByZero` |
| `x^n`, `n` intero | `n >= 0` → esatto; `n < 0` → `ExactRational`; stima preventiva dei bit risultanti | Potenza nel tipo approssimato | `0^n`, `n < 0` → `DivisionByZero`; bit oltre limite → `ExactLimitExceeded` |
| `0^0` | `1`, `EXACT` (D1) | Vedi Q7 | — |
| `x^(p/q)`, `p/q` ridotto (D3, `POW_RATIONAL`) | Esatto se `\|x\|` è potenza `q`-esima perfetta entro budget; altrimenti `ApproxDecimal` con `IRRATIONAL_RESULT` | `(-1)^p·\|x\|^(p/q)` se `x < 0` e `q` dispari | `x < 0` con `q` pari → `DomainError`; `p`, `q` oltre `maxRationalExponentBits` → `ExactLimitExceeded` |
| `x^y`, `y` approssimato | — | `exp(y·ln x)` per `x > 0`; `x = 0`, `y > 0` → 0 | `x < 0` con `y` approssimato → `DomainError` (la parità di `q` non è determinabile) |
| `x!` | Intero `>= 0` → `ExactInteger` con stima preventiva dei bit | Dominio non intero: Q4 (parte di B1) | Intero negativo → `DomainError` |

#### 7.3.3 Confronti

| Confronto | Regola |
|---|---|
| Ordinamento tra due valori qualsiasi | **Esatto sui valori rappresentati**: ogni valore (`Int`, `Rat`, `BigDecimal`, `Double` finito tramite `BigDecimal(double)`) è un razionale finito; si confronta con aritmetica intera |
| `equals` di tipo | Uguaglianza **rappresentazionale**: stesso tipo, stesso valore normalizzato, stessa esattezza. `ExactRational(1/2)` ≠ `ApproxDecimal(0.5)` |
| Uguaglianza numerica (`numericEquals`) | Valori rappresentati uguali, indipendentemente da tipo ed esattezza |
| `ApproxDecimal` `equals`/`hashCode` | Indipendenti dalla scala (`1.0` = `1.00`): confronto con `compareTo == 0` e hash calcolato sul valore normalizzato. Lo zero va trattato esplicitamente; il comportamento di `stripTrailingZeros()` su zero va verificato su API 24 (Sezione 11) |
| Confronto tra approssimati come test logico per l'utente | Non previsto nell'MVP (nessun operatore di confronto nella grammatica) |

#### 7.3.4 Funzioni scientifiche per tipo di argomento

| Argomento | Risultato |
|---|---|
| Esatto, valore presente nella tabella 7.4 | Valore esatto, `EXACT` |
| Esatto, valore non nella tabella | `ApproxDecimal` a precisione `p`, `IRRATIONAL_RESULT` |
| `ApproxDecimal` | `ApproxDecimal`, `APPROXIMATE_INPUT` |
| `ApproxDouble` (post-MVP) | `ApproxDouble` tramite wrapper `StrictMath` |
| Fuori dominio (verifica esatta quando l'argomento è esatto) | `DomainError` |

### 7.4 Valori esatti delle funzioni (D6)

Per argomenti **razionali esatti** la tabella seguente è **completa**: per tutti gli altri argomenti razionali il risultato è irrazionale (teorema di Lindemann–Weierstrass per `exp`, `ln`, funzioni trigonometriche e iperboliche e loro inverse in radianti; teorema di Niven per i gradi). Non serve quindi alcuna euristica.

| Funzione | Valori esatti (argomento razionale esatto) |
|---|---|
| `sqrt`, radici e potenze razionali | Quando numeratore e denominatore sono potenze perfette (entro budget) |
| `exp`, `ln`, `log` (base 10) | `exp(0) = 1`; `ln(1) = 0`; `log(10^k) = k` per `k` intero |
| Trig./iperboliche e inverse, **radianti** | Solo nei punti banali: `sin(0) = tan(0) = asin(0) = atan(0) = sinh(0) = tanh(0) = 0`; `cos(0) = cosh(0) = 1`; `acos(1) = 0` |
| `sin`, `cos`, **gradi** | Riduzione esatta modulo 360; valori razionali solo in `{0, ±1/2, ±1}`: `sin` a 0, 30, 90, 150, 180, 210, 270, 330; `cos` a 0, 60, 90, 120, 180, 240, 270, 300 |
| `tan`, **gradi** | 0 a multipli di 180; `±1` a 45, 135 (mod 180); 90 mod 180 → `DomainError` |
| `asin`, `acos`, `atan`, **gradi** | `asin`: `0→0`, `±1/2→±30`, `±1→±90`; `acos`: `1→0`, `1/2→60`, `0→90`, `-1/2→120`, `-1→180`; `atan`: `0→0`, `±1→±45` |
| `abs`, `mod`, `!` su interi | Sempre esatti |

Argomenti **non razionali** (es. `sin(π)`, `ln(e)`, `sqrt(2)^2`): si veda la questione bloccante B2.

### 7.5 Potenze razionali e percorso `Double` (invariato da v2.4)

- Un esponente costante razionale (`1/3`, `-2/3`, oppure decimale digitato `0.2 = 1/5`) non viene convertito in anticipo in binario: si genera `POW_RATIONAL(base, p, q)` con `p/q` ridotto, `q > 0`.
- `p`, `q` sono `BigInteger` con `bitLength <= maxRationalExponentBits` (soglia più stretta per il tentativo di radice `q`-esima esatta); nessuna conversione cieca a `Long`. La parità di `q` si verifica in O(1) sul bit meno significativo.
- Reale con `x < 0`: `q` pari → `DomainError` (`(-8)^(2/4)` → `(-8)^(1/2)` → errore; `(-8)^0.333333` → `q = 10^6` pari → errore; `(-32)^0.2 = -2` esatto); `q` dispari → `(-1)^p·|x|^(p/q)`.
- Percorso `Double` (post-MVP): segno dalla parità di `p`; `StrictMath.cbrt` per `q = 3`.
- La potenza complessa principale `exp(w·Log z)`, `Arg ∈ (-π, π]`, resta distinta (post-MVP).

### 7.6 Trigonometria in radianti (D9)

- `|x| <= 10^100` ammesso (confronto esatto sul valore rappresentato); oltre → `TrigArgumentRangeExceeded`.
- π memorizzato come costante decimale di **almeno 250 cifre**, verificata contro un riferimento indipendente (es. mpmath offline).
- **Verifica di cifre sufficienti a ogni riduzione:** le cifre corrette del resto ridotto sono approssimativamente `Nπ − E − c`, dove `E` = numero di cifre della parte intera di `x/π` e `c` = cifre perse per cancellazione quando `x` è vicino a un multiplo di π/2. Se il resto ha meno di `p + g` cifre affidabili → `NumericalError(PRECISION_LIMIT)`, **mai** un risultato con cifre non corrette. Con `p = 100` ed `E ≈ 100`, 250 cifre lasciano circa 40–50 cifre di margine: la sufficienza va confermata con test sui casi peggiori (R3).
- Modalità gradi: riduzione esatta modulo 360 su razionali prima della conversione; il limite di D9 riguarda i radianti.

### 7.7 Precisione e accuratezza (invariato da v2.4)

- `BigDecimal` senza `MathContext`: `+ - *` esatte (entro i limiti 9.3); divisione non terminante → `ArithmeticException` (gestita, mai propagata).
- Singola operazione con `MathContext(p, rm)`: errore ≤ 0,5 unità dell'ultima cifra per `HALF_*`, < 1 unità per `UP/DOWN/CEILING/FLOOR`. Non si trasferisce agli algoritmi composti.
- Unità decimale alla precisione `p`: per `y ≠ 0`, `ulp10(y, p) = 10^(floor(log10|y|) − p + 1)`. `BigDecimal.ulp()` dipende dalla scala e non si usa come unità d'errore.
- Tre regimi di verifica: valori esatti (errore nullo); `|y| >= τ` (errore relativo massimo e multiplo di `ulp10`); vicino a zero `|y| < τ` (errore assoluto massimo proporzionale al condizionamento). Le soglie sono obiettivi finché non validate.

---

## 8. Numeri complessi (successivi all'MVP)

Invariato da v2.4, con D8:

- `ComplexRational` rinviato; previsti `ComplexDecimal` e `ComplexDouble` in `number`.
- **`ComplexDouble`** conserva `-0.0`. Tagli di ramo secondo IEEE-754/Kahan: per `x > 0`, `Arg(-x + 0.0i) = +π`, `Arg(-x − 0.0i) = −π`; `Log(-x ± 0.0i) = ln x ± iπ`; `sqrt(-x ± 0.0i) = ±i·sqrt(x)`.
- **`equals`** distingue `-0.0` da `+0.0` (uguaglianza rappresentazionale, coerente con `Double.equals`); `hashCode` coerente con `equals`; **`numericEquals`** confronta matematicamente (`-0.0` = `+0.0`). Invariante: nessun `NaN` nei valori validi.
- **`ComplexDecimal`**: `BigDecimal` non ha zero con segno; con parte immaginaria nulla vale sempre la chiusura sul bordo superiore: `Arg(-x + 0i) = +π`, `Log(-x) = ln x + iπ`, `sqrt(-x) = +i·sqrt(x)`.
- La differenza tra i due tipi è contratto pubblico, con test dedicati su `Log`, `sqrt`, `pow`, `asin`, `acos`, `atan`.

---

## 9. Sicurezza computazionale e budget

### 9.1 `ComputationBudget` (immutabile, `kernel`)

Valori provvisori, da calibrare con benchmark (anche su API 24): `maxInputChars`, `maxTokens`, `maxParserRecursionDepth`, `maxAstHeight`, `maxAstNodes`, `maxExactIntegerBits`, `maxExactRationalBits`, `maxRationalExponentBits`, `maxDecimalPrecision` (≤ 100), `maxDecimalScale`, `maxAbsExponent`, `maxFormattedChars`, `maxIterations`, `maxFunctionEvaluations`, `timeoutMillis`; post-MVP `maxMatrixDimension`, `maxCasRewriteSteps`.

### 9.2 `ExecutionContext` / `BudgetTracker` (per esecuzione)

- Creato per **ogni** esecuzione, mai condiviso tra esecuzioni; contiene il budget, `CancellationToken`, istante di avvio monotono (`System.nanoTime()`), contatori.
- Punti di controllo cooperativi: per token, per nodo, per istruzione di valutazione, per iterazione degli algoritmi numerici; verificano cancellazione, tempo e contatori.
- Ai confini pubblici ogni interruzione diventa `MathResult.Failure` (`Cancelled`, `TimeoutExceeded`, `BudgetExceeded`); nessuna eccezione non controllata esce dal motore.
- Parser, valutatore, funzioni scientifiche e (post-MVP) grafici e CAS condividono la stessa disciplina.

### 9.3 Scala, esponente e formattazione (invariato da v2.4)

- **Parsing del numero:** prima di costruire `BigDecimal`, `BigInteger` o `ExactRational`, si leggono segno, cifre significative ed esponente; la lettura dell'esponente si interrompe appena supera `maxAbsExponent`; si verifica `|scale| <= maxDecimalScale` e che il denominatore `10^k` rispetti `maxExactRationalBits`. `1E+1000000000` → errore in memoria O(1).
- **Prima di operazioni e conversioni:** stima preventiva di bit e scala risultanti (potenze, fattoriali, conversioni `ExactRational → ApproxDecimal`).
- **Prima della formattazione:** vietato `toPlainString()` senza controllo; oltre soglia si usa la notazione scientifica; la lunghezza stimata deve rispettare `maxFormattedChars` prima di allocare.
- Un budget cooperativo **non garantisce** l'assenza di `OutOfMemoryError`.

---

## 10. CAS e limiti funzionali (successivo all'MVP)

Invariato da v2.4:

- Domini delle variabili (`COMPLEX`, `REAL`, `NON_NEGATIVE_REAL`, `POSITIVE_REAL`, `INTEGER`): `sqrt(x^2) → abs(x)` su reali, `→ x` solo con `x >= 0`, invariato su complessi; `ln(x^2) → 2·ln(abs(x))` su reali non nulli.
- Semplificazione algebrica (valida su tutto il dominio) distinta dalle trasformazioni condizionate (es. `(x^2−1)/(x−1) → x+1` conserva `x ≠ 1`).
- Limiti e Taylor analizzano i nodi prima delle riscritture distruttive (`u^0 → 1`, `0·u → 0`, `u/u → 1`), preservando `0^0`, `1^∞`, `0·∞`, `0/0`, `∞/∞`.
- Perimetro v1 del CAS: canonicalizzazione con budget, derivate elementari, polinomi univariati su Q[x], Taylor di ordine limitato, equazioni elementari, fattorizzazione limitata (fattore comune, square-free, grado ≤ 2, prodotti notevoli, radici razionali con budget). Esclusi: fattorizzazione generale su Z[x] (lifting e ricombinazione), Risch, Gröbner, limiti arbitrari.
- **Non si promette un CAS generale.**

---

## 11. Compatibilità Android API 24

### 11.1 Regole operative

- `minSdk = 24`, mai innalzato automaticamente.
- Lint `NewApi` come errore bloccante, con analisi delle dipendenze.
- Test strumentali su emulatore o dispositivo **API 24** obbligatori per la Definition of Done.
- Collezioni: regole della Sezione 6.3.
- Funzioni matematiche `Double` (post-MVP) solo tramite wrapper interno su `java.lang.StrictMath`; bit-identità tra versioni Android non assunta (test con tolleranza).
- Da valutare in configurazione di build: `-Xjdk-release=8` sui moduli JVM, dopo verifica sul toolchain scelto.
- Prima di aggiungere Compose/Material 3: verificare il `minSdk` richiesto da ogni artefatto.
- **Da verificare su API 24 (nuovo):** comportamento di `BigDecimal.stripTrailingZeros()` sullo zero e coerenza di `equals`/`compareTo`/`hashCode` dell'implementazione `BigDecimal` di Android usata per la normalizzazione (7.3.3). Fino alla verifica, lo zero è trattato con un ramo esplicito.

### 11.2 Tabella API (riportata da v2.4, non riverificata in 003G)

| Classe | API | Introduzione Android | Su API 24 | Alternativa |
|---|---|---:|---|---|
| `BigInteger` | `byte/short/int/longValueExact()` | 31 | No | Controllo `bitLength() <= 7/15/31/63` (gli analoghi su `BigDecimal` sono API 1) |
| `BigInteger` | `sqrt()`, `sqrtAndRemainder()`, `TWO` | 33 | No | Newton intero proprio; `BigInteger.valueOf(2)` |
| `BigDecimal` | `sqrt(MathContext)` | 33 | No | Newton–Raphson proprio con cifre di guardia |
| `BigDecimal` | `TWO` | Java 19 | No | `BigDecimal.valueOf(2)` |
| `StrictMath` | `fma` | 33 | No | `BigDecimal` locale o decomposizione di Dekker |
| `StrictMath` | `multiplyExact(long,int)`, `floorDiv(long,int)`, `floorMod(long,int)` | 31 | No | Overload `(long,long)` (API 24) |
| `StrictMath` | `ceilDiv*`, `divideExact`, `clamp`, `TAU` | 34–37 | No | Implementazioni interne |
| `List`/`MutableList` | `removeFirst()`, `removeLast()` | 35 | No | Sezione 6.3 |

### 11.3 Licenze (correzione obbligatoria 5)

| Caso | Distribuzione | Obblighi |
|---|---|---|
| Libreria MIT **inclusa nell'APK** (dipendenza `implementation`/`api` o codice copiato nei sorgenti principali) | Sì: l'APK è una copia distribuita | Includere l'avviso di copyright e il testo della licenza MIT nell'app (es. schermata «Licenze open source»). **L'uso offline dell'app non elimina l'obbligo**: conta la distribuzione, non la connessione |
| `big-math` in **`testImplementation`** (D20) | No: non entra nel classpath di runtime né nell'APK | Nessun obbligo di attribuzione nell'app. Restano: rispetto della licenza per l'uso nello sviluppo; **divieto di copiare codice di `big-math` nei sorgenti principali** (renderebbe la libreria distribuita e richiederebbe l'attribuzione, oltre a violare D20) |
| Verifica | — | Controllo automatico che il classpath di runtime della release non contenga `ch.obermuhlner` |
| Altre componenti nell'APK (Kotlin standard library, AndroidX, Compose: generalmente Apache 2.0) | Sì | Anche queste richiedono gli avvisi di licenza (Apache 2.0: copia della licenza e contenuto degli eventuali file NOTICE). Modalità di generazione degli avvisi: Q9 |

Dati su `big-math` (riportati da v2.4, verificati in 003, non riverificati): licenza MIT, compilata per Java 8, nucleo basato su `java.math`. La licenza dell'app stessa **non è scelta** e non viene introdotta da questo documento.

---

## 12. MVP e roadmap

### 12.1 Funzioni dell'MVP

| Funzione | Stato | Motivazione | Dipendenze | Rischio | Criterio minimo di completamento |
|---|---|---|---|---|---|
| Interfaccia classica | Inclusa | Modalità principale | `app`, orchestratore | Medio (Compose su API 24) | Inserimento, modifica, valutazione e visualizzazione `=`/`≈` funzionanti su API 24 e su versione recente |
| Parser e AST | Inclusa | Base di tutto il motore | `expression`, `kernel` | **Alto** (grammatica) | Tutte le righe della tabella 5.6 (escluse Q) superate; fuzzing senza eccezioni non controllate |
| Aritmetica esatta | Inclusa | D4, D5, D7 | `number` | Medio | Matrice 7.3 coperta da test; limiti con `ExactLimitExceeded` |
| Aritmetica approssimata (`ApproxDecimal`) | Inclusa | D2, D6 | `number` | Medio | Precisione 34 e 100 verificate contro oracolo; arrotondamento documentato |
| Funzioni scientifiche principali (elenco: B1) | Inclusa | Requisito di prodotto | `scientific` | **Alto** (algoritmi `BigDecimal` a 100 cifre, prestazioni su dispositivi lenti) | Golden test contro mpmath/`big-math`; tabella 7.4; domini; tempo entro budget su API 24 |
| Gradi/radianti | Inclusa | Requisito di prodotto | `scientific`, orchestratore | Medio | Riduzione esatta in gradi; D9 in radianti; tabella 7.4 |
| Memoria e cronologia essenziali | Inclusa | Requisito di prodotto | orchestratore, `app` | Basso-medio (nomi: B3) | `Ans` e memoria conservano `Provenance`; cronologia limitata |
| Errori chiari | Inclusa | Requisito di prodotto | `kernel`, `app` | Basso | Ogni `MathError` ha messaggio italiano; `Cancelled` silenzioso |
| Test automatici del motore | Inclusa | Verificabilità | tutti | Medio | Matrice 13 eseguita in CI locale e su API 24 |
| Orchestratore (package) | Inclusa | Separare dominio e UI | `espressioni` | Basso | Nessuna logica di dominio nei composable; test JVM |
| Modalità naturale | Rinviata | Richiede editor 2D e layout tipografico | `app`, `expression` | Alto | — |
| Numeri complessi | Rinviata | Tagli di ramo, doppio percorso | `number`, `scientific` | Alto | — |
| Grafici | Rinviata | Campionamento, discontinuità | `graphing`, `calculus`, percorso `Double` | Alto | — |
| Matrici | Rinviata | Nuova sintassi e UI | `algebra` | Medio | — |
| Statistica | Rinviata | Nuova UI dati | `statistics` | Medio | — |
| Algebra avanzata / calcolo numerico | Rinviata | Non necessari all'MVP | `algebra`, `calculus` | Medio | — |
| CAS | Rinviato | Complessità e rischio di correttezza | `cas` | Molto alto | — |

### 12.2 Architettura futura vs implementazione attuale

| Elemento | Nell'architettura | Implementato nell'MVP |
|---|---|---|
| Moduli Gradle `numeri`, `espressioni`, `app` | Sì | Sì |
| Package `kernel`, `number`, `scientific` | Sì | Sì |
| Package `expression`, `orchestrator` | Sì | Sì |
| Package `algebra`, `statistics`, `calculus`, `graphing`, `cas` | Sì | **No** (non creati) |
| `ApproxDouble` | Sì | Tipo e test sì; nessun percorso utente |
| `ComplexDecimal`, `ComplexDouble` | Sì | No |
| `ScalarFunction` | Sì | No (serve a calculus/graphing) |

### 12.3 Roadmap (ordine, dopo congelamento e autorizzazione)

1. Progetto Android e struttura Gradle a tre moduli.
2. `kernel` (risultati, errori, budget, contesto).
3. `number` con test numerici completi.
4. `scientific` con golden test.
5. `expression` (lexer, parser, valutatore) con tabella 5.6.
6. Orchestratore.
7. UI classica in `app`, test su API 24.
8. Post-MVP, in ordine da decidere: modalità naturale, complessi, grafici, matrici, statistica, calcolo, CAS.

---

## 13. Matrice dei test e criteri di accettazione

| ID | Area | Criterio verificabile | Esempi | Fase |
|---|---|---|---|---|
| T01 | Lessico | Tutte le regole 5.1; errori con codice e posizione | `2e-3`, `2E-3`, `2e`, `2 e`, `2exp(x)`, `πx`, `\|x\|`, `xy` | MVP |
| T02 | Parser e AST | Confronto **strutturale** dell'AST (non solo del valore) per ogni riga 5.6 | Righe 1–81 | MVP |
| T03 | Precedenza | Righe 1–9, 25–28, 77–78 | `-2^2`, `1/2*x`, `-7 mod 3` | MVP |
| T04 | Moltiplicazione implicita | Ammissioni ed errori D13/D16 | `x y`, `x 2`, `(2)3`, `2(3)` | MVP |
| T05 | Funzioni adiacenti | Righe 29–40 | `sin x cos x`, `tan sin x cos x` | MVP |
| T06 | Esponenti negativi | Righe 10–24 | `2^-3x`, `2^-3^2`, `e^-x` | MVP |
| T07 | Potenze razionali | `(-8)^(1/3) = -2`, `(-8)^(2/3) = 4`, `(-8)^(-1/3) = -1/2`, `(-8)^(-2/3) = 1/4`, `(-8)^(1/2)` errore, `(-32)^0.2 = -2`, `(-8)^0.333333` errore, `2^(1/2)` `≈`; limiti di `p`, `q` | — | MVP |
| T08 | Overflow esatto | `ExactLimitExceeded` con `approximationAvailable`; «Calcola approssimazione» rivaluta; anche la rivalutazione può fallire in modo controllato | `10^(10^9)`, fattoriali grandi | MVP |
| T09 | Promozioni | Ogni cella di 7.3.1–7.3.4, incluso `ApproxDecimal` × `ApproxDouble` nelle due modalità e `MixedApproximationPaths` | — | MVP (celle `Double` testate a livello di `number`) |
| T10 | Esattezza | Tabella 7.4 completa; `sqrt(4) = 2` esatto; `sqrt(2)` `≈`; `1/3 + 0.5 = 5/6` esatto | — | MVP |
| T11 | Precisione | A 34 e 100 cifre: errore entro gli obiettivi dichiarati contro oracolo (mpmath offline, `big-math` in test); regimi esatto/regolare/vicino a zero | `exp`, `ln`, `sin` vicino ai multipli di π | MVP |
| T12 | Trig. in radianti | `sin(1e100)` calcolato o `PRECISION_LIMIT` (mai cifre errate); `sin(1.0000000001e100)` → `TrigArgumentRangeExceeded`; π memorizzato confrontato con riferimento a ≥ 250 cifre | — | MVP |
| T13 | Limiti di risorse | `1E+1000000000` rifiutato senza allocazioni proporzionali; AST profondo → `AstHeightExceeded` senza `StackOverflowError`; formattazione oltre `maxFormattedChars` rifiutata | — | MVP |
| T14 | Strutture dati | `equals`/`hashCode`/`toString` su AST all'altezza massima senza `StackOverflowError` su thread con stack ridotto; nessun `removeAt(0)` in cicli (verifica statica) | — | MVP |
| T15 | Cancellazione e tempo | Annullamento durante funzioni a 100 cifre e parsing lungo: risposta entro un intervallo da misurare; `TimeoutExceeded`; `Cancelled` non mostrato come errore | — | MVP |
| T16 | API 24 | Lint `NewApi` senza errori; suite strumentale su emulatore API 24 e su versione recente; nessun `NoSuchMethodError` | — | MVP |
| T17 | Licenze/dipendenze | Classpath di runtime della release senza `ch.obermuhlner` né altre librerie matematiche | — | MVP |
| T18 | Architettura | `numeri` senza dipendenze da `espressioni`; vincoli tra package verificati automaticamente (R1) | — | MVP |
| T19 | Regressione | Ogni difetto corretto produce un test permanente; golden test con provenienza documentata | — | MVP |
| T20 | Fuzzing | Lexer e parser con input casuali: solo `Success`/`Failure`, nessuna eccezione non controllata | — | MVP |
| T21 | Complessi e tagli di ramo | Sezione 8; `equals`/`numericEquals` con `-0.0` | — | **Post-MVP** |
| T22 | Grafici | Sezione 4.3 | `tan(x)`, `1/x`, `sqrt(x)` su viewport negativo | **Post-MVP** |
| T23 | CAS | Sezione 10 | `sqrt(x^2)` per dominio | **Post-MVP** |

**Accettazione dell'MVP:** T01–T20 superati; benchmark su almeno un dispositivo reale vicino ad API 24 documentati; nessuna questione bloccante aperta.

---

## 14. Questioni aperte e rischi residui

### 14.1 Questioni bloccanti per l'MVP (da decidere prima del congelamento)

| ID | Questione | Alternative | Proposta | Blocca |
|---|---|---|---|---|
| **B1** | Elenco esatto delle funzioni scientifiche dell'MVP e loro semantica | (a) `sqrt, cbrt, exp, ln, log` (base 10), `sin, cos, tan, asin, acos, atan, sinh, cosh, tanh, abs, !, mod`, potenza; (b) insieme ridotto; (c) insieme esteso (`cot, sec, csc`, `log` con base, radice n-esima…) | (a). Inoltre: `log` = base 10; `x!` solo su interi `>= 0` nell'MVP (Q4) | Registro dei nomi, `scientific`, test T10–T11 |
| **B2** | Argomenti non razionali con risultato matematicamente esatto: `sin(π)`, `cos(π/2)`, `ln(e)`, `sqrt(2)^2`. D6 chiede che i risultati esatti restino esatti, ma nell'MVP π ed `e` sono valori approssimati (le costanti simboliche stanno in `cas`, D22) | (a) Riconoscimento **strutturale** nell'AST di forme `q·π` (`π`, `qπ`, `π/n`, `qπ/n`) e `ln(e^q)` nel valutatore di `espressioni`, con esito esatto tramite tabella 7.4; nessuna dipendenza da `cas`; (b) calcolo approssimato: `sin(π)` mostra `≈` un residuo molto piccolo (es. ordine `10^-36`); (c) come (b) ma con regola di visualizzazione dei residui | (a) limitato a `q·π` e `ln(e^q)`; `sqrt(2)^2 ≈ 2` dichiarato come limite noto (nessun radicale simbolico prima del CAS). Va anche confermata l'interpretazione di D6: «esatto» = razionale ottenuto da operandi razionali senza valori irrazionali intermedi | Test T10–T12; comportamento visibile della trigonometria |
| **B3** | Nomi della sessione: `Ans`, registri di memoria (`M`? `A`–`F`?), comportamento di identificatori come `x` nell'MVP senza grafici | (a) `Ans` + memoria `M` con tasti dedicati; `x` → `UnknownSymbol`; (b) variabili `A`–`F` assegnabili; (c) altro | (a) | Registro dei nomi, orchestratore, UI |
| **B4** | Formato di visualizzazione dei risultati esatti e approssimati | Razionali: frazione / decimale con indicazione della periodicità / commutazione; approssimati: numero di cifre mostrate (≤ precisione), passaggio a notazione scientifica | Frazione ridotta con commutazione verso decimale; approssimati con cifre mostrate dipendenti dallo spazio, notazione scientifica oltre soglia, indicatore `≈` sempre visibile | UI dell'MVP (non blocca l'avvio di `numeri`) |

### 14.2 Questioni non bloccanti (proposta indicata, da confermare)

| ID | Questione | Alternative | Proposta |
|---|---|---|---|
| Q1 | `2^-sin(x)`: chiamata con parentesi come operando di un esponente con segno | Ammessa (coerente con `2^sin(x)`) / errore | Ammessa, con le stesse verifiche successive (`2^-sin(x)y` errore) |
| Q2 | Alias `E` (maiuscola) per la costante `e`, alias ASCII `pi` per `π`, simboli Unicode `×`, `÷`, `−` | Accettarli / rifiutarli | Rifiutarli nel lessico; la UI inserisce solo forme canoniche |
| Q3 | Identificatori con cifre: `x2`, `mod3` | (a) Regola attuale v2.4 `[A-Za-z_][A-Za-z0-9_]*`: `x2` = identificatore → `UnknownSymbol`; (b) solo lettere: `x2` = `x` seguito da numero → errore D16 | (b) se B3 non richiede nomi con cifre; in ogni caso messaggio con suggerimento `x^2` / `x*2` |
| Q4 | `x!` su non interi | Errore / funzione Gamma | Errore nell'MVP (`DomainError`) |
| Q5 | Conferma che il percorso approssimato dell'MVP è `ApproxDecimal` (derivato da D2 e D9) | — | Confermare |
| Q6 | Risultati approssimati sotto l'esponente minimo (`exp(-10^10)`) | Errore `UNDERFLOW` / zero con `≈` | Errore esplicito (nessuno zero silenzioso) |
| Q7 | `x^0` con `x` approssimato | `1` esatto / `1` approssimato | `1` con `APPROXIMATE` (mantiene l'invariante 7.2) |
| Q8 | Strumento per i test di architettura sugli import interni | Libreria di test dedicata / test JUnit che analizza gli import | Da scegliere all'impostazione del progetto (solo `testImplementation`) |
| Q9 | Generazione della schermata degli avvisi di licenza | Plugin dedicato / testo mantenuto a mano | Da scegliere prima della prima release |
| Q10 | `applicationId` / nome del package base | — | Da scegliere prima della creazione del progetto (indipendente dal nome del repository, che resta invariato) |
| Q11 | Numero `2.` (punto finale senza cifre) | Ammesso come `2` / errore | Errore (coerente con le forme numeriche elencate in v2.4) |

### 14.3 Rischi residui

| ID | Rischio | Mitigazione |
|---|---|---|
| R1 | Vincoli tra package interni allo stesso modulo Gradle non imposti dal compilatore | Test di architettura (T18) |
| R2 | Prestazioni delle funzioni `BigDecimal` a 100 cifre su dispositivi API 24 lenti | Benchmark precoci; budget di tempo; cancellazione |
| R3 | 250 cifre di π potrebbero non bastare nei casi peggiori vicino a multipli di π/2 con `\|x\|` vicino a `1e100` e `p = 100` | Verifica delle cifre sufficienti con `PRECISION_LIMIT` (7.6); ricerca dei casi peggiori nei test; eventuale aumento delle cifre memorizzate |
| R4 | `2e3`, `2e+3` sono numeri (2000), non `2*e+3`; `xe` è un identificatore | Messaggi e tastiera UI che distinguono tasto esponente e costante `e` |
| R5 | `e^-2x` è un errore (conseguenza di D17): l'utente potrebbe aspettarsi `e^(-2x)` | Messaggio con le due forme corrette |
| R6 | `2^sin(x)cos(x) = (2^sin(x))*cos(x)`: l'utente potrebbe aspettarsi l'intero prodotto all'esponente | Coerente con `2^3x`; anteprima dell'espressione interpretata |
| R7 | `sin x/2 = sin(x)/2` mentre `1/2x = 1/(2x)` | Coerente con le regole; anteprima interpretata |
| R8 | Budget cooperativo: `OutOfMemoryError` non escluso | Controlli preventivi (9.3); non promesso |
| R9 | Colonna v2.3 della Sezione 3 basata su fonti indirette | Fornire il testo integrale della v2.3 se si richiede un confronto puntuale |

---

## 15. Checklist di congelamento

| # | Voce | Stato |
|---:|---|---|
| 1 | Decisioni D1–D22 integrate senza modifiche | ✅ |
| 2 | Regola formale delle funzioni adiacenti con AST attesi | ✅ |
| 3 | Classificazione esiti e comunicazione UI | ✅ |
| 4 | Matrice delle promozioni completa (incluso `ApproxDecimal` × `ApproxDouble`) | ✅ |
| 5 | Strutture dati, complessità, AST non ricorsivo | ✅ |
| 6 | Licenze: APK vs `testImplementation` | ✅ |
| 7 | Confronto v2.3 → v2.4 → v2.5 | ✅ con limite: v2.3 da fonti indirette |
| 8 | Limiti di scala/esponente, budget, cancellazione, tagli di ramo, esponenti `BigInteger`, casi vicino a zero conservati | ✅ |
| 9 | Non-promesse dichiarate | ✅ |
| 10 | MVP e roadmap con criteri di completamento | ✅ |
| 11 | Matrice di test con complessi e grafici marcati post-MVP | ✅ |
| 12 | Questioni bloccanti B1–B4 decise | ❌ **Aperte** |
| 13 | Questioni Q1–Q11 confermate o rinviate esplicitamente | ❌ In attesa |
| 14 | Approvazione del committente | ❌ In attesa |

**Esito:** la v2.5 **non è definitiva**. Diventa congelabile dopo la decisione su B1–B4 (e la conferma o il rinvio esplicito di Q1–Q11), senza altre modifiche strutturali previste.
