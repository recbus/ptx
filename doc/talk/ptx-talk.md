---
marp: true
title: ptx — Partial Transactions for Datomic
paginate: true
style: |
  section { padding: 40px 56px; }
  section.top { place-content: start; }
---

<!-- _paginate: false -->

# ptx
## Partial Transactions for Datomic

> The world was to me a secret which I desired to divine.

<!-- 40 minutes: Part One ~16.75, Part Two ~13.25, Q&A ~10; each slide notes when to leave it by the presenter-view timer. -->
<!-- One example throughout: numbered orders with numbered lines. -->
<!-- Start the viewer from the repo root: npx @marp-team/marp-cli --no-stdin --allow-local-files --bespoke.progress -s doc/talk -->
<!-- Then open http://localhost:8080/ptx-talk.md and press p for the presenter view. -->
<!-- Before starting: REPL running with the dev and test aliases; demos dev/user/demo01.clj … demo04.clj loaded; Emacs font enlarged; pop-ups allowed for presenter view. -->
<!-- Open with a question: "Who has written a transaction function? Who has wanted two of them to cooperate?" -->

---

## Numbered orders, numbered lines

![bg right:50% contain](img/order.svg)

Everywhere in business: invoices, purchase orders, shipments.

- order number*: sequentially assigned and globally unique
- line numbers: sequentially assigned and unique within an order

Simple to state. How can we do it in Datomic?

<!-- ~1.25 min; leave by ~1:15. -->
<!-- Anchor the whole talk on this order: by the end of Part One we'll have built exactly this order -->
<!-- Point at the highlighted numbers. -->
<!-- B2: emphasize "unique within an order" -->
<!-- The closing question is the question of the talk. -->

---

## Transaction functions are powerful

`(my.ns/f arg1 arg2)` or `[my.ns/f arg1 arg2]`

* they run in the privileged scope of the transaction against db-before
* they can abort the transaction by throwing an exception
* they produce output that is (recursively) expanded into the transaction data

<!-- ~1 min; leave by ~2:15. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- Datomic accepts both forms; Part One writes vectors (in Part Two, lists mean something else). -->
<!-- On Cloud, the fn must be allow-listed. -->
<!-- B1: privileged to be inside the serialized transaction; stop-the-world ensures no race conditions with other writers -->
<!-- B3: output may include further tx-fn calls; plant this for "Nesting doesn't help" -->
<!-- examples: counters, complex uniqueness constraints, state machines ... -->

---

## Transaction functions are simple

* their input is constrained by Datomic to db-before (and static, serializable parameters)
* their output is constrained by Datomic to tx-data, which is (recursively) expanded and concatenated into the transaction

<!-- ~1 min; leave by ~3:15. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- Dwell on "simple": this independence is a virtue, and it is exactly what bites us on "Why: limited composition". -->
<!-- B1: not even what other tx-fns in the same transaction produce -->
<!-- B2: "concatenated" sets up juxt-wise composition -->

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

<!-- ~3 min: ~1.25 on the code, ~1.75 in the demo; leave by ~6:15. -->
<!-- Read the code aloud: max, inc, one assertion. -->
<!-- Because the read and the write share one transaction, two clients can't get the same number. -->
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

<!-- ~3 min: ~1.25 on the code, ~1.75 in the demo; leave by ~9:15. -->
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

<!-- ~1.25 min; leave by ~10:30. -->
<!-- Let the error sit for a moment. -->
<!-- enumerate receives "o", a tempid, and db-before has no such order. -->
<!-- autoinc is fine; enumerate needs to see what this same transaction creates. -->

---

## Why: limited composition

Datomic only supports _juxt-wise_ composition, where each tx-fn:

* sees the same input db (db-before)
* runs in no guaranteed order
* has no means to convey results to any other transaction function
* has its output recursively expanded in isolation


<!-- ~1.25 min; leave by ~11:45. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- Call back to "Transaction functions are simple": independence is the cause. -->
<!-- juxt-wise: like ((juxt f g) db-before), with the results concatenated -->
<!-- B2: the order can't matter, because none sees another's effects -->
<!-- B3: autoinc can't hand its new order number to enumerate -->
<!-- B4: sets up "Nesting doesn't help" -->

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

* nested calls are (recursively) expanded, but against the **same db-before**
* composition by nesting is fixed at the definition site, not at the call site

<!-- ~1.25 min; leave by ~13:00. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- B1: regardless of the level of nesting or recursion -->
<!-- B2: static -->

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

- reuses `autoinc`, but re-implements `enumerate` (a new order: from 1)
- every new combination needs a new tx-fn

<!-- ~3.75 min: ~1.25 on the code, ~2.5 in the demo; leave by ~16:45. -->
<!-- B1: autoinc is a plain function, so it's reused; enumerate can't see the new order, so its logic is special-cased -->
<!-- B1: the line keys need the order number, so autoinc's number is threaded into them by hand -->
<!-- B2: this is the cost ptx removes -->
<!-- Demo: switch to Emacs, dev/user/demo03.clj. -->
<!-- Forms 1 and 2 replay "The problem" and "Nesting doesn't help": show both errors. -->
<!-- Form 3 produces the order from the start at last. -->
<!-- Back to the slides. -->
<!-- End of Part One (~16:45). -->

---

<!-- _paginate: false -->

# ptx
## Composition for the transaction composer

<!-- Part Two (~13.25 min): from ~16:45 to ~30:00. -->
<!-- One sentence: what if the composer could compose autoinc and enumerate, unchanged, in order? -->
<!-- ptx moves composition from the definition site to the call site. -->

---

<!-- _class: top -->

## ptx: the model

```clojure
(def ptx0 '#{{:db/id "o" :order/customer "Globex"
              :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
             (user.demo01/autoinc "o" :order/number)})
(def ptx1 '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})
```

- `|` is one transaction function: it evaluates the ptxs in order and returns one aggregate tx‑data collection
- ptxs compose comp-wise: the result of transacting ptx<sub>n-1</sub> is conveyed to ptx<sub>n</sub>
- list form tx-fn invocations are promoted to ptx semantics but syntax remains the same

<!-- ~2 min; leave by ~18:45. -->
<!-- Walk the code: ptx0 is the order plus autoinc (as in Part One, but a list); ptx1 is enumerate with lrtids; then one ordinary transaction calls | with both. -->
<!-- B1: the only tx-fn Datomic calls; its output is ordinary tx-data -->
<!-- B2: speculative database -->
<!-- B3: the same autoinc and enumerate as in the demos; enumerate in ptx1 reads the order number autoinc assigned in ptx0 -->
<!-- ptx0 and ptx1 are the defs at the top of dev/user/demo04.clj, used in the demo on "Speculative eids out". -->

---

<!-- _class: top -->

## How it works

```clojure
(def ptx0 '#{{:db/id "o" :order/customer "Globex"
              :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
             (user.demo01/autoinc "o" :order/number)})
(def ptx1 '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})
```

For each ptx<sub>n</sub>:

1. expand ptx<sub>n</sub> against the current speculative db
2. speculatively transact the expanded tx-data of ptx<sub>0</sub>…ptx<sub>n</sub> against the original db
3. the result is the speculative db for ptx<sub>n+1</sub>

The final tx-data is the concatenation of the accumulated effective tx-data of each ptx.

<!-- ~1.25 min; leave by ~20:00. -->
<!-- B1: the initial speculative database is the database passed into the wrapping | function -->
<!-- B2: always against the original db (db-before): a replay, not a chain; tempids unify because it's one transaction -->
<!-- B2: if asked why not apply each ptx to the previous step's db: tempid unification -->
<!-- B3: we also accumulate the tempids, which is essential for tx-fn evaluation -->

---

<!-- _class: top -->

## Tempids in

```clojure
(def ptx0 '#{{:db/id "o" :order/customer "Globex"
              :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
             (user.demo01/autoinc "o" :order/number)})
(def ptx1 '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})
```

A speculative ptx transaction binds its tempids to entity ids.  Subsequent tx-fns need them.

- an **lrtid** `[:db/id "tempid"]` in ptx-fn arguments is replaced by the tempid's entity id, however deeply nested
- if unknown to earlier ptxs the lrtid is replaced by the bare tempid string
- only list-form tx-fn arguments are translated

<!-- ~1.25 min; leave by ~21:15. -->
<!-- tempids are bound to either persistent or speculative eids depending on complex unification logic -->
<!-- tempid bindings are needed to query -->
<!-- B1: the composer knows which arguments are tempids, so the composer marks them -->
<!-- B1: "lookup-ref tempid" -->
<!-- B1: if asked about maps: {:db/id "o"} in an argument is left alone, even though its entry looks like an lrtid because of map context -->
<!-- B1: a map can carry an lrtid as a value: {:db/id [:db/id "o"]} resolves -->
<!-- B1: if asked about pull patterns: [:db/id :order/number] is left alone; only a string after :db/id makes an lrtid -->
<!-- B2: the ptx-fn then gets an ordinary tempid, as in plain tx-data -->
<!-- B3: an lrtid in literal tx-data or a vector-form call reaches Datomic, which rejects it: a misplaced lrtid fails loudly -->
<!-- B3: list vs. vector form comes shortly, on "Juxt-wise and comp-wise composition" and "List form vs. vector form" -->

---

<!-- _class: top -->

## Speculative eids out

```clojure
(def ptx0 '#{{:db/id "o" :order/customer "Globex"
              :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
             (user.demo01/autoinc "o" :order/number)})
(def ptx1 '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})
```

A tx-fn can emit speculative eids — but they have only a transient existence and must be converted back to tempids.  From the output of `enumerate`:

`{:db/id 87960930222165 :line/number 1 :line/order+number [1043 1]}`

* speculative eids of **new** entities are mapped back to tempids → `"l0"`
* **pre-existing** eids are left alone (`:db/cas` needs them)

<!-- ~5 min: ~1.25 on the slide, ~3.75 in the demo; leave by ~26:15. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- they came in via lrtids -->
<!-- B1: each replay gives a new entity's tempid a new speculative eid, so only the tempid is stable -->
<!-- B2: upsert targets too; backup "`:db/cas` and upserts" if asked -->
<!-- B1: the walk is structure-blind; a false match becomes a tempid string where Datomic expects a typed value, and is rejected -->
<!-- B1: backup "The structure-blind walk" if asked -->
<!-- Demo: switch to Emacs, dev/user/demo04.clj. -->
<!-- Form 1 is the highlight. -->
<!-- Form 2: the order from the start again, with the unchanged enumerate. -->
<!-- Form 3: point at ::ptx-index 1 in the error. -->
<!-- Back to the slides. -->

---

## Juxt-wise and comp-wise composition

* a ptx is a **set**: its elements compose _juxt-wise_ (same db, no order)
* successive ptxs compose _comp-wise_: each sees the effects of the ones before
* lists are evaluated by ptx while vectors are passed through to Datomic for evaluation

<!-- ~1.25 min; leave by ~27:30. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- B1: what Datomic already does -->
<!-- B2: the argument list of | is the new thing -->
<!-- B3: a list's fn gets the speculative db first, the classic (f db & args) signature: classic tx-fns are ptx-fns, with no new API to learn or function to write -->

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

<!-- ~1.25 min; leave by ~28:45. -->
<!-- Pays off the note on "Transaction functions are powerful": that's why Part One wrote vectors. -->
<!-- Don't read the table; pick two rows (database, calls). -->
<!-- The same function works either way. -->
<!-- Takeaway: lists by default; vectors for logic that must see only committed state. -->

---

## Errors and limitations

* one `ex-info`: "Partial transaction failed." with `::ptx-index` (and `::tx-data` when applying it failed); the cause is preserved
* replay work grows **quadratically** with the number of ptxs
* new entities without a tempid can't be referred to from later ptxs
* a list with a qualified symbol head is always a ptx-fn invocation
* the allow-list doesn't cover list-form calls: pass `|` only trusted ptx-data

<!-- ~1.25 min; leave by ~30:00. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- B1: the index is the ptx's position in the argument list of | -->
<!-- B2: real transactions have a handful of ptxs -->
<!-- B3: a map without :db/id has no tempid for an lrtid to name; it fails with :db.error/invalid-entity-id -->
<!-- B5: make this clear for Cloud users: | calls any qualified symbol in a list -->
<!-- End of Part Two and of the talk (~30:00). -->

---

<!-- _paginate: false -->

# Questions?

https://github.com/recbus/ptx

#ptx on Clojurians

cch1@hapgood.com

> Had I a right, for my own benefit, to inflict this curse upon everlasting generations?

<!-- All quotes from Victor Frankenstein, in Mary Shelley's _Frankenstein_ -->

<!-- ~10 min of Q&A; until ~40:00. -->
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

<!-- If asked why existing entities (including upsert targets) keep their persistent eids. -->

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
