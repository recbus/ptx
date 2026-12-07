(ns user.demo05
  "Demo 5: asking what a transaction changed with tdq.  Loading this namespace
  creates a fresh database; then evaluate the forms in the comment block one
  after another."
  (:require [com.recbus.tdq :as tdq]
            [datomic.client.api :as d]
            [user.demo01]
            [user.demo04]))

(def conn
  "A connection to a fresh database with the schema and an existing order, 1042."
  (let [client (d/client {:server-type :datomic-local :system "ptx-demo" :storage-dir :mem})
        arg-map {:db-name (str "demo05-" (random-uuid))}]
    (d/create-database client arg-map)
    (doto (d/connect client arg-map)
      (d/transact {:tx-data user.demo01/schema})
      (d/transact {:tx-data [{:order/number 1042 :order/customer "Acme"
                              :order/lines [{:line/part "A" :line/number 1 :line/order+number [1042 1]}]}]}))))

(comment
  ;; 1. A transaction: the ptxs of demo04.clj create order 1043 with lines 1
  ;; and 2.
  (def tx-result
    (d/transact conn {:tx-data [(list 'com.recbus.ptx/| user.demo04/ptx0 user.demo04/ptx1)]}))

  ;; 2. Which lines were numbered?  A sugared clause against $delta; :where
  ;; against db-after.
  (tdq/q tx-result
         {:query '{:find [?number ?part ?n]
                   :tdq/where [[:db/add ?l :line/number ?n]]
                   :where [[?o :order/lines ?l]
                           [?o :order/number ?number]
                           [?l :line/part ?part]]}})

  ;; 3. Identity: an lrtid resolves against the result's :tempids ...
  (tdq/q tx-result
         {:query '{:find [?n]
                   :tdq/where [[:db/add [:db/id "o"] :order/number ?n]]}})
  ;; ... and a lookup ref in a :db/add clause against db-after.
  (def lines-added
    '{:find [?part]
      :tdq/where [[:db/add [:order/number 1043] :order/lines ?l]]
      :where [[?l :line/part ?part]]})
  (tdq/q tx-result {:query lines-added})

  ;; 4. The generated Datomic query: $0, $delta and $ prepended to :in, the
  ;; lookup ref joined through $.
  (tdq/rewrite lines-added (:tempids tx-result))

  ;; 5. A later transaction changes a line's part, C to D: one retraction and
  ;; one assertion, with the op bound to ?added.
  (def later-result
    (let [db (d/db conn)
          l (ffirst (d/q {:query '{:find [?l]
                                   :where [[?o :order/number 1043]
                                           [?o :order/lines ?l]
                                           [?l :line/part "C"]]}
                          :args [db]}))]
      (d/transact conn {:tx-data [[:db/add l :line/part "D"]]})))
  (tdq/q later-result
         {:query '{:find [?added ?part]
                   :tdq/where [[?added _ :line/part ?part]]}})
  ;; Bracketing the earlier, now historical, transaction with as-of dbs: the
  ;; same question as form 2, answered from the latest db.
  (let [db (d/db conn)
        t (:t (:db-after tx-result))]
    (tdq/q {:db-before (d/as-of db (dec t)) :db-after (d/as-of db t)}
           {:query '{:find [?number ?part ?n]
                     :tdq/where [[:db/add ?l :line/number ?n]]
                     :where [[?o :order/lines ?l]
                             [?o :order/number ?number]
                             [?l :line/part ?part]]}}))
  )
