(ns user.demo01
  "Demo 1: numbering orders with the `autoinc` tx-fn.  Loading this namespace
  creates a fresh database; then evaluate the forms in the comment block one
  after another."
  (:require [datomic.client.api :as d]))

(def schema
  [{:db/ident :order/number :db/valueType :db.type/long :db/unique :db.unique/identity :db/cardinality :db.cardinality/one}
   {:db/ident :order/customer :db/valueType :db.type/string :db/cardinality :db.cardinality/one}
   {:db/ident :order/lines :db/valueType :db.type/ref :db/isComponent true :db/cardinality :db.cardinality/many}
   {:db/ident :line/part :db/valueType :db.type/string :db/cardinality :db.cardinality/one}
   {:db/ident :line/number :db/valueType :db.type/long :db/cardinality :db.cardinality/one}
   {:db/ident :line/order+number :db/valueType :db.type/tuple :db/tupleTypes [:db.type/long :db.type/long]
    :db/unique :db.unique/value :db/cardinality :db.cardinality/one
    :db/doc "The line's [order-number line-number]: line numbers are unique within an order."}])

(defn autoinc
  "Returns tx-data asserting, for `attr` of `e`, one more than the highest value
  of `attr` in `db` (0 if there is none)."
  [db e attr]
  (let [max-v (ffirst (d/q {:query '{:find [(max ?v)] :in [$ ?a] :where [[_ ?a ?v]]}
                            :args [db attr]}))]
    [[:db/add e attr (inc (or max-v -1))]]))

(def conn
  "A connection to a fresh database with the schema and an existing order, 1042."
  (let [client (d/client {:server-type :datomic-local :system "ptx-demo" :storage-dir :mem})
        arg-map {:db-name (str "demo01-" (random-uuid))}]
    (d/create-database client arg-map)
    (doto (d/connect client arg-map)
      (d/transact {:tx-data schema})
      (d/transact {:tx-data [{:order/number 1042 :order/customer "Acme"}]}))))

(comment
  ;; 1. autoinc is a plain function of a db: call it to see the tx-data it
  ;; produces.
  (autoinc (d/db conn) "o" :order/number)

  ;; 2. As a tx-fn, it reads and writes inside the (serialized) transaction:
  ;; two new orders, then all orders.
  (do (d/transact conn {:tx-data '[{:db/id "o" :order/customer "Globex"}
                                   [user.demo01/autoinc "o" :order/number]]})
      (d/transact conn {:tx-data '[{:db/id "o" :order/customer "Hooli"}
                                   [user.demo01/autoinc "o" :order/number]]})
      (d/q {:query '{:find [?n ?c]
                     :where [[?o :order/number ?n]
                             [?o :order/customer ?c]]}
            :args [(d/db conn)]}))
  )
