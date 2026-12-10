---
marp: true
title: tdq — Transaction Delta Queries for Datomic
paginate: true
style: |
  section { padding: 40px 56px; }
---

<!-- _paginate: false -->

# tdq
## Transaction Delta Queries for Datomic

What did that transaction change?

<!-- ~7.5 min plus Q&A: tdq ~5, bind ~2.5; split from the ptx talk. -->
<!-- Shift from producing changes to asking about them. -->
<!-- If the audience saw the ptx talk: bind will need to ask "what did the earlier ptxs change?" -->
<!-- Start the viewer from the repo root: npx @marp-team/marp-cli --no-stdin --allow-local-files --bespoke.progress -s doc/talk -->
<!-- Then open http://localhost:8080/tdq-talk.md and press p for the presenter view. -->
<!-- Before starting: REPL running with the dev and test aliases; dev/user/demo05.clj loaded (it loads demo01.clj for the schema and demo04.clj for the ptxs). -->

---

## Three databases

A tx result `{:db-before :db-after :tx-data :tempids}` gives:

| | |
|---|---|
| `$0` | `db-before` |
| `$delta` | `(d/history (d/since db-after t))`: exactly the changes |
| `$` | `db-after` |

Datomic resolves idents against all three.

<!-- ~1 min; leave by ~1:00. -->
<!-- $delta is exactly the changes, but as a database: idents resolve, unlike the raw datoms in :tx-data. -->

---

## Sugared delta clauses

```clojure
(tdq/q tx-result
       {:query '{:find [?number ?part ?n]
                 :tdq/where [[:db/add ?l :line/number ?n]]
                 :where [[?o :order/lines ?l]
                         [?o :order/number ?number]
                         [?l :line/part ?part]]}})
```

- `[op e a v tx]` against `$delta`; `op`: `:db/add`, `:db/retract`, `_`, `?var`
- `:where` is plain Datalog against `$` (db-after); `$0` and `$delta` by name
- the arg-map goes to `d/q`: `:args`, `:timeout`, `:limit`, …

<!-- ~1 min; leave by ~2:00. -->
<!-- Read the query: which lines got numbers, with their order and part. -->
<!-- The transaction creates order 1043 for Globex with lines B 1 and C 2 (the ptx talk's example); this query is form 2 of the demo on "Identity". -->
<!-- B1: the op comes first because assert vs. retract is the point of a delta query; trailing elements default to _ -->
<!-- B3: :args are the values of your :in inputs, positionally, as in d/q -->

---

## Identity

- **lookup refs** by op: `$` for `:db/add` (a fact of db-after), `$0` for `:db/retract` (a fact of db-before)
- **lrtids** `[:db/id "o"]` resolve against the result's `:tempids`
- **synthetic tx-results**: as-of dbs bracket a historical transaction

```clojure
{:db-before (d/as-of db (dec t)) :db-after (d/as-of db t)}
```

<!-- ~3 min: ~1 on the slide, ~2 in the demo; leave by ~5:00. -->
<!-- B1: beware reassignment: if a unique value changes hands, one lookup ref names different entities in add and retract clauses -->
<!-- B2: an unresolvable lrtid throws -->
<!-- B3: handy for tests and for auditing historical transactions -->
<!-- Demo: switch to Emacs, dev/user/demo05.clj. -->
<!-- Keep it short: forms 2 and 4 matter most. -->
<!-- Form 1 transacts ptxs; for an audience new to ptx, it's just a transaction creating an order with numbered lines. -->
<!-- Form 2 is the query on "Sugared delta clauses". -->
<!-- Form 5: the bracketed query reports part "C", not "D", because :where runs against that transaction's db-after. -->
<!-- Back to the slides. -->

---

## What's next: `bind`

ptxs consume values that earlier ptxs produced, found by a delta query:

```clojure
(com.recbus.ptx/|
  [#{{:db/id "o" :order/customer "Globex" :order/lines [...]}       ; inner ptx
     (user.demo01/autoinc "o" :order/number)}
   {?number {:query '{:find [?n]                                     ; tdq bindings
                      :tdq/where [[:db/add [:db/id "o"] :order/number ?n]]}}}
   #{(my.ns/key-lines ?number [[:db/id "l0"] [:db/id "l1"]])}])    ; body
```

<!-- ~1.5 min; leave by ~6:30. -->
<!-- Target syntax, not built yet. -->
<!-- A vector in the argument list of | is free to mean "binding form" because ptxs are sets. -->
<!-- ?number comes from a delta query over the inner ptx's replay, so the body needs no query of its own. -->
<!-- For an audience new to ptx: | runs ptxs (sets of tx-data and tx-fn calls) in order, each seeing a speculative db with the effects of the earlier ones. -->

---

## `bind`: the design

* a **binding form**: inner ptx → tdq queries over its replay → body with `?vars` substituted
* the delta is **cumulative** (all ptxs so far): replays share one basis
* **multiplicity**: zero → `nil`, one → the value, more → error (collections via Datomic's binding forms)
* new entities' eids are bound as **lrtids**, so they re-resolve in every later replay
* open: placeholder capture, collection syntax, error paths

<!-- ~1 min; leave by ~7:30. -->
<!-- Gradual reveal: advance once per bullet. -->
<!-- B2: a binding sees the changes of every earlier ptx, not only the inner one -->
<!-- B4: a bound speculative eid would be invalid in the next replay -->
<!-- B5: be candid and invite opinions in Q&A -->
<!-- End of the talk (~7:30). -->

---

<!-- _paginate: false -->

# Questions?

https://github.com/recbus/ptx

cch1@hapgood.com
