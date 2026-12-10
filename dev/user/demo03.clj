(ns user.demo03
  "Demo 3: composing `autoinc` and `enumerate` by hand.  Load this namespace to
  create a fresh database; then evaluate the forms in the comment block one
  after another."
  (:require [datomic.client.api :as d]
            [user.demo01 :refer [autoinc]]
            [user.demo02]))

(defn new-order
  "Returns tx-data invoking `autoinc` and `enumerate` for a new `order` with
  `lines`: composition by nesting."
  [_db order lines]
  [['user.demo01/autoinc order :order/number]
   ['user.demo02/enumerate order lines]])

(defn autoinc+enumerate
  "Returns tx-data numbering the new `order` after the highest order number, and
  its `lines` from 1, with each line's unique [order-number line-number]."
  [db order lines]
  (let [[[_ _ _ number]] (autoinc db order :order/number)]
    (into [[:db/add order :order/number number]]
          (map-indexed (fn [i l] {:db/id l :line/number (inc i) :line/order+number [number (inc i)]}))
          lines)))

(def conn
  "A connection to a fresh database with the schema and a seeded order, 1042."
  (let [client (d/client {:server-type :datomic-local :system "ptx-demo" :storage-dir :mem})
        arg-map {:db-name (str "demo03-" (random-uuid))}]
    (d/create-database client arg-map)
    (doto (d/connect client arg-map)
      (d/transact {:tx-data user.demo01/schema})
      (d/transact {:tx-data [{:order/number 1042 :order/customer "Acme"
                              :order/lines [{:line/part "A" :line/number 1 :line/order+number [1042 1]}]}]}))))

(comment
  ;; 1. A new order with lines, autoinc and enumerate side by side: enumerate
  ;; queries the order, which doesn't exist in db-before.
  (try (d/transact conn {:tx-data '[{:db/id "o" :order/customer "Globex"
                                     :order/lines [{:db/id "l0" :line/part "B"}
                                                   {:db/id "l1" :line/part "C"}]}
                                    [user.demo01/autoinc "o" :order/number]
                                    [user.demo02/enumerate "o" ["l0" "l1"]]]})
       (catch Exception e (ex-message e)))

  ;; 2. Nesting doesn't help: the nested calls still see db-before.
  (try (d/transact conn {:tx-data '[{:db/id "o" :order/customer "Globex"
                                     :order/lines [{:db/id "l0" :line/part "B"}
                                                   {:db/id "l1" :line/part "C"}]}
                                    [user.demo03/new-order "o" ["l0" "l1"]]]})
       (catch Exception e (ex-message e)))

  ;; 3. Composition by hand: one tx-fn that reuses autoinc but must
  ;; re-implement enumerate for a new order.
  (autoinc+enumerate (d/db conn) "o" ["l0" "l1"])
  (do (d/transact conn {:tx-data '[{:db/id "o" :order/customer "Globex"
                                    :order/lines [{:db/id "l0" :line/part "B"}
                                                  {:db/id "l1" :line/part "C"}]}
                                   [user.demo03/autoinc+enumerate "o" ["l0" "l1"]]]})
      (d/pull (d/db conn)
              '[:order/number :order/customer {:order/lines [:line/part :line/number :line/order+number]}]
              [:order/number 1043]))
  )
