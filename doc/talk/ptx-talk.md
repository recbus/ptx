---
marp: true
title: ptx — Partial Transactions for Datomic
paginate: true
style: |
  section { padding: 40px 56px; }
---

# ptx
## Partial Transactions for Datomic

> The world was to me a secret which I desired to divine.

<!-- 40 minutes: Part One ~12, Part Two ~9.5, Q&A ~18.5. -->
<!-- One example throughout: numbered orders with numbered lines. -->
<!-- Before starting: REPL running with the dev and test aliases; demos dev/user/demo01.clj … demo04.clj loaded; Emacs font enlarged; pop-ups allowed for presenter view. -->
<!-- Open with a question: "Who has written a transaction function? Who has wanted two of them to cooperate?" -->

---

## Numbered orders, numbered lines

![bg right:50% contain](img/order.svg)

Everywhere in business: invoices, purchase orders, shipments.

- **order numbers**: sequentially assigned and globally unique
- **line numbers**: sequentially assigned and unique within an order

Simple to state. How can we do it in Datomic?

<!-- ~1 min. -->
<!-- Anchor the whole talk on this order: by the end of Part One we'll have built exactly this order -->
<!-- Point at the highlighted numbers. -->
<!-- Emphasize the "unique within an order" -->
<!-- The closing question is the question of the talk. -->

---

## Transaction functions are powerful

`(my.ns/f arg1 arg2)` or `[my.ns/f arg1 arg2]`

* they run in the privileged scope of the transaction against db-before
* they can abort the transaction by throwing an exception
* they produce output that is (recursively) expanded into the transaction data

<!-- ~0.75 min. -->
<!-- privileged to be inside the serialized transaction; stop-the-world ensures no race conditions with other writers -->
<!-- Datomic accepts tx-fn calls as lists or vectors; we write vectors (in Part Two, lists mean something else). -->
<!-- On Cloud, the fn must be allow-listed. -->
<!-- examples: counters, complex uniqueness constraints, state machines ... -->

---

## Transaction functions are simple

* their input is constrained by Datomic to db-before (and static, serializable parameters)
* their output is constrained by Datomic to tx-data, which is (recursively) expanded and concatenated into the transaction

<!-- ~0.75 min. -->
<!-- Dwell on "simple": Datomic fixes what goes in and what comes out; that independence is a virtue here, and it is exactly what bites us on "Why: limited composition". -->
<!-- Plant "recursive expansion" for "Nesting doesn't help". -->

---

## Numbering orders: `autoinc`

```clojure
(defn autoinc [db e attr]
  (let [max-v (ffirst (d/q {:query '{:find [(max ?v)] :in [$ ?a] :where [[_ ?a ?v]]}
                            :args [db attr]}))]
    [[:db/add e attr (inc (or max-v -1))]]))
```

```clojure
(d/transact conn {:tx-data '[{:db/id "o" :order/customer "Globex"}
                             [user.demo01/autoinc "o" :order/number]]})
```

The read (max) and the write (max + 1) happen in one transaction.

<!-- ~2.5 min: ~1 on the code, ~1.5 in the demo. -->
<!-- Read the code aloud: max, inc, one assertion. -->
<!-- The point: the read and the write share one transaction, so two clients can't get the same number. -->
<!-- The call is a vector: Datomic calls the function (this matters in Part Two). -->
<!-- Demo: switch to Emacs, dev/user/demo01.clj. -->
<!-- Back to the slides. -->
<!-- Transition: orders are numbered; now the lines. -->

---

## Numbering lines: `enumerate`

```clojure
(defn enumerate [db order lines]
  (let [max-n (or (ffirst (d/q {:query '{:find [(max ?n)] :in [$ ?o]
                                         :where [[?o :order/lines ?l]
                                                 [?l :line/number ?n]]}
                                :args [db order]}))
                  0)
        {number :order/number} (d/pull db [:order/number] order)]
    (map-indexed (fn [i l]
                   (let [n (+ max-n i 1)]
                     {:db/id l :line/number n :line/order+number [number n]}))
                 lines)))
```

```clojure
'[{:db/id [:order/number 1042]
   :order/lines [{:db/id "l1" :line/part "B"} {:db/id "l2" :line/part "C"}]}
  [user.demo02/enumerate [:order/number 1042] ["l1" "l2"]]]
```

<!-- ~2.5 min: ~1 on the code, ~1.5 in the demo. -->
<!-- Same shape as autoinc, scoped to one order: the highest line number of *this* order. -->
<!-- Here the order already exists (a lookup ref). -->
<!-- Uniqueness within an order: :line/order+number is a tuple [order-number line-number] with :db.unique/value, so Datomic rejects a second line 1 for the same order. -->
<!-- Datomic can't derive that tuple (a composite tuple needs both values on the line, but the order number lives on the order), so enumerate asserts it, and needs the order's number to do so. -->
<!-- Demo: switch to Emacs, dev/user/demo02.clj. -->
<!-- Back to the slides. -->
<!-- Transition: each tx-fn works on its own; now a new order with lines, the order from the start. -->
<!-- Ask "what about a new order?" and leave it hanging. -->

---

## The problem: a new order with lines

```clojure
'[{:db/id "o" :order/customer "Globex"
   :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
  [user.demo01/autoinc "o" :order/number]
  [user.demo02/enumerate "o" ["l0" "l1"]]]
```

```text
processing clause: [?o :order/lines ?l], message: Cannot resolve key: o
```

`enumerate` queries the order, and the order doesn't exist yet.

<!-- ~1 min. -->
<!-- Let the error sit for a moment. -->
<!-- enumerate receives "o", a tempid, and db-before has no such order. -->
<!-- autoinc is fine; enumerate needs to see what this same transaction creates. -->

---

## Why: limited composition

Every tx-fn in a transaction:

* sees the **same input db** (db-before)
* runs in **no guaranteed order**
* has **no means to convey** results to any other transaction function
* has its output recursively expanded **in isolation**

- the transaction composer can include `autoinc` and `enumerate` in the same tx-data, but this does not coordinate them or convey the results of one into the other
* Datomic composes tx-fns _juxt-wise_: they see the same input and their tx-data is concatenated

<!-- ~1 min. -->
<!-- Call back to "Transaction functions are simple": independence is the cause. -->
<!-- Name the term: juxt-wise composition. -->

---

## Nesting doesn't help

```clojure
(defn new-order [_db order lines]
  [['user.demo01/autoinc order :order/number]
   ['user.demo02/enumerate order lines]])
```

```clojure
'[{:db/id "o" :order/customer "Globex"
   :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
  [user.demo03/new-order "o" ["l0" "l1"]]]
```

Same error: nested calls are expanded against the same db-before.

* composition by nesting is static and **internal** to a tx-fn, never the composer's

<!-- ~1 min. -->
<!-- Anticipates "can't one tx-fn just call the other?" -->
<!-- Recursive expansion (from "Transaction functions are powerful") still evaluates against db-before. -->
<!-- Key line: composition is internal; the composer can't express it. -->

---

## Composition by hand

```clojure
(defn autoinc+enumerate [db order lines]
  (let [[[_ _ _ number]] (autoinc db order :order/number)]
    (into [[:db/add order :order/number number]]
          (map-indexed (fn [i l] {:db/id l :line/number (inc i)
                                  :line/order+number [number (inc i)]}))
          lines)))
```

- reuses `autoinc`, but **re-implements** `enumerate` (a new order: from 1)
- every new combination needs a new tx-fn

<!-- ~3 min: ~1 on the code, ~2 in the demo. -->
<!-- autoinc is reused because it's a plain function; enumerate is rewritten because it can't see the order, so we special-case "new order: start at 1". -->
<!-- Every new combination is a new tx-fn: this is the cost ptx removes. -->
<!-- The line keys need the order number, so autoinc+enumerate threads autoinc's number into them by hand. -->
<!-- Demo: switch to Emacs, dev/user/demo03.clj. -->
<!-- Forms 1 and 2 replay "The problem" and "Nesting doesn't help": show both errors. -->
<!-- Form 3 produces the order from the start at last. -->
<!-- Back to the slides. -->
<!-- End of Part One (~12 min). -->

---

# ptx
## Composition for the transaction composer

<!-- Part Two (~9.5 min). -->
<!-- One sentence: what if the composer could compose autoinc and enumerate, unchanged, in order? -->

---

## ptx: the model

```clojure
(def ptx0 '#{{:db/id "o" :order/customer "Globex"
              :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
             (user.demo01/autoinc "o" :order/number)})
(def ptx1 '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})
```

- `|` is one tx-fn: it **evaluates the ptxs in order** and returns one tx-data
- each ptx sees a **speculative db** with everything earlier ptxs produced
- the **unchanged** `autoinc` and `enumerate`, combined by the composer

<!-- ~1.5 min. -->
<!-- Walk the code: ptx0 is the order plus autoinc (as in Part One, but a list); ptx1 is enumerate with lrtids; then one ordinary transaction calls | with both. -->
<!-- Stress "unchanged": the same functions as in the autoinc and enumerate demos. -->
<!-- enumerate in ptx1 reads the order number autoinc assigned in ptx0 for the line keys: comp-wise composition at work. -->
<!-- ptx0 and ptx1 are the defs at the top of dev/user/demo04.clj, used in the demo on "Referring to earlier entities: lrtids". -->

---

## Juxt-wise and comp-wise composition

* a ptx is a **set**: its elements compose **juxt-wise** (same db, no order)
* successive ptxs compose **comp-wise**: each sees the effects of the ones before
* a **list** with a qualified symbol is a ptx-fn invocation: `(f db & args)`, the classic tx-fn signature
* ptx-fns are called by ptx itself: only `|` needs to be allow-listed; a **vector** invocation still goes to Datomic

<!-- ~1 min. -->
<!-- A set composes juxt-wise, like Datomic; the argument list of | composes comp-wise, the new thing. -->
<!-- Classic tx-fns are ptx-fns: there's no new API to learn. -->

---

## List form vs. vector form

Inside ptx data, the form decides who calls the function:

| | List `(my.ns/f …)` | Vector `[my.ns/f …]` |
|---|---|---|
| called by | ptx | Datomic |
| database | speculative: sees earlier ptxs | original: earlier ptxs invisible |
| lrtids in args | resolved | passed as is (likely provoking an error)|
| calls | once | every replay from its ptx on, and at commit |
| Cloud `:allow` | not consulted | enforced |

<!-- ~1 min. -->
<!-- Pays off the note on "Transaction functions are powerful": that's why Part One wrote vectors. -->
<!-- Don't read the table; pick two rows (database, calls). -->
<!-- Takeaway: lists by default; vectors for logic that must see only committed state. -->
<!-- The same function works either way; the form decides how it runs. -->

---

## Referring to earlier entities: lrtids

The speculative db has entity ids, not tempids:

```clojure
#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])}
```

- an **lrtid** `[:db/id "tempid"]` in ptx-fn arguments is replaced by the tempid's speculative entity id, however deeply nested
- unknown to earlier ptxs → the bare tempid
- only in list-form arguments: Datomic doesn't know lrtids (rejected in literal tx-data, passed as is to vector-form calls)

<!-- ~4 min: ~1 on the slide, ~3 in the demo. -->
<!-- Why they're needed: the speculative db has entity ids, tempids are just strings. -->
<!-- The composer knows which arguments are tempids, so the composer marks them. -->
<!-- If asked: :db/id entries of map arguments are left alone, and only string tempids qualify, so pull patterns survive. -->
<!-- Demo: switch to Emacs, dev/user/demo04.clj. -->
<!-- ptx0 and ptx1 are the ones on "ptx: the model". -->
<!-- Form 2 is the highlight. -->
<!-- Form 3: the order from the start again, with the unchanged enumerate. -->
<!-- Form 4: point at ::ptx-index 1 in the error. -->
<!-- Back to the slides. -->

---

## How it works

For each ptx *n*:

1. expand ptx *n* against the current speculative db
2. **replay**: `d/with` the original db + tx-data of ptxs 0…*n*, as **one** transaction
3. the result is the speculative db for ptx *n+1*

The final tx-data is exactly what was replayed last.

<!-- ~1 min. -->
<!-- Each step is a d/with of everything so far against the ORIGINAL db: a replay, not a chain. -->
<!-- If asked why not apply each ptx to the previous step's db: backup slide "Why replay, not sequential application?". -->

---

## Speculative eids out

`enumerate` emits the speculative eids it received:
`{:db/id 87960930222165 :line/number 1 :line/order+number [1043 1]}`

* speculative eids of **new** entities are mapped back to tempids → `"l0"`
* **pre-existing** eids are left alone (`:db/cas` needs them)
* the walk is structure-blind; a false match becomes a tempid string where Datomic expects a typed value, and is rejected

<!-- ~1 min. -->
<!-- enumerate received entity ids via lrtids and emits entity ids; ptx maps new entities' ids back to "l0" and "l1". -->
<!-- Existing entities keep their ids (:db/cas needs them; backup slide if asked). -->

---

## Errors and limitations

* one `ex-info`: "Partial transaction failed." with `::ptx-index` (and `::tx-data` when applying it failed); the cause is preserved
* replay work grows **quadratically** with the number of ptxs
* new entities without a tempid can't be referred to from later ptxs
* a list with a qualified symbol head is always a ptx-fn invocation
* the allow-list doesn't cover list-form calls: pass `|` only trusted ptx-data

<!-- ~1 min. -->
<!-- Make the trust point clearly for Cloud users: | will call any qualified symbol in a list. -->
<!-- End of Part Two and of the talk (~21.5 min). -->

---

# Questions?

https://github.com/recbus/ptx

#ptx on Clojurians

cch1@hapgood.com

> Had I a right, for my own benefit, to inflict this curse upon everlasting generations?

<!-- All quotes from Victor Frankenstein, in Mary Shelley's _Frankenstein_ -->

<!-- ~8 min. -->
<!-- teaser -->
<!-- The next slide indexes the backup slides: :db/cas and upserts, the structure-blind walk, environments, why replay. -->
<!-- The README covers list vs. vector form and lrtid rules in depth. -->

---

## Backup slides

- [`:db/cas` and upserts](#backup-dbcas-and-upserts)
- [The structure-blind walk](#backup-the-structure-blind-walk)
- [Environments](#backup-environments)
- [Why replay, not sequential application?](#backup-why-replay-not-sequential-application)

<!-- Click a link to jump to a backup slide; the browser's Back button returns here. -->

---

## Backup: `:db/cas` and upserts

- Datomic evaluates `:db/cas` **before** resolving tempids by upsert
- so `:db/cas` on an upserting tempid fails; on the eid it works
- hence ptx leaves pre-existing eids (and upsert targets) unmapped

<!-- If asked why existing entities keep their speculative ids. -->

---

## Backup: the structure-blind walk

- every integer in the tx-data is checked against new entities' speculative eids
- typed positions: a false match becomes a tempid string → rejected loudly
- untyped positions (vector-form tx-fn args): a false match would go unnoticed — vanishingly unlikely

<!-- If asked whether mapping every integer is safe. -->

---

## Backup: environments

- Datomic Local and Cloud (cloud and ion clients)
- tests run against Datomic Local
- running in production for two years (cloud and ion clients)
- ptx needs only `d/with` and `d/datoms`; tdq needs `d/q`, `d/since`, `d/history`
- peer library: not yet (a small adapter would suffice)

<!-- If asked about Cloud, Pro or the peer library. -->

---

## Backup: why replay, not sequential application?

| | Sequential | Replay |
|---|---|---|
| tempids | rewritten both ways, in all tx-data | **unify natively** |
| `:db/cas`, conflicts | checked against the previous step | **final-transaction semantics** |
| failures | may only surface at commit | **at the responsible ptx** |
| cost | linear | **quadratic** (small *n*) |

Datomic, not ptx, defines the semantics.

<!-- If asked why ptx replays instead of applying each ptx to the previous step's db. -->
<!-- Lead with tempids: they unify because every replay is one transaction. -->
<!-- Then :db/cas and conflicts: every step has commit semantics. -->
<!-- Concede the quadratic cost; transactions have a handful of ptxs. -->
