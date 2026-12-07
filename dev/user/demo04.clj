(ns user.demo04
  "Demo 4: composing the unchanged `autoinc` and `enumerate` with ptx.  Loading
  this namespace creates a fresh database; then evaluate the forms in the
  comment block one after another."
  (:require [com.recbus.ptx :as ptx]
            [datomic.client.api :as d]
            [user.demo01]
            [user.demo02]))

(def ptx0
  "A new order with two lines, numbered by `autoinc`."
  '#{{:db/id "o" :order/customer "Globex"
      :order/lines [{:db/id "l0" :line/part "B"} {:db/id "l1" :line/part "C"}]}
     (user.demo01/autoinc "o" :order/number)})

(def ptx1
  "The order's lines, numbered by `enumerate`, which sees the order of `ptx0`."
  '#{(user.demo02/enumerate [:db/id "o"] [[:db/id "l0"] [:db/id "l1"]])})

(def conn
  "A connection to a fresh database with the schema and an existing order, 1042."
  (let [client (d/client {:server-type :datomic-local :system "ptx-demo" :storage-dir :mem})
        arg-map {:db-name (str "demo04-" (random-uuid))}]
    (d/create-database client arg-map)
    (doto (d/connect client arg-map)
      (d/transact {:tx-data user.demo01/schema})
      (d/transact {:tx-data [{:order/number 1042 :order/customer "Acme"
                              :order/lines [{:line/part "A" :line/number 1 :line/order+number [1042 1]}]}]}))))

(comment
  ;; 1. The ptxs: the order and autoinc, then enumerate.  Lists, so ptx calls
  ;; them; lrtids refer to the entities of ptx0.
  ptx0
  ptx1

  ;; 2. | is a plain function of a db: call it to see the tx-data it generates.
  ;; Tempids "l0" and "l1", not speculative eids: ordinary tx-data.
  (ptx/| (d/with-db conn) ptx0 ptx1)

  ;; 3. As a tx-fn: one transaction, order 1043 with lines 1 and 2.
  (let [{{o "o"} :tempids db :db-after}
        (d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0 ptx1)]})]
    (d/pull db '[:order/number :order/customer {:order/lines [:line/part :line/number :line/order+number]}] o))

  ;; 4. A failure, attributed to its ptx: ptx1 refers to a tempid ("order")
  ;; that no earlier ptx used, so enumerate queries an unknown entity.
  (try (d/transact conn {:tx-data [(list 'com.recbus.ptx/| ptx0
                                         '#{(user.demo02/enumerate [:db/id "order"] [[:db/id "l0"] [:db/id "l1"]])})]})
       (catch Exception e [(ex-message e) (ex-data e) (ex-message (ex-cause e))]))
  )
