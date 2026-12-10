(ns user.demo02
  "Demo 2: numbering the lines of an order with the `enumerate` tx-fn.  Load
  this namespace to create a fresh database; then evaluate the forms in the
  comment block one after another."
  (:require [datomic.client.api :as d]
            [user.demo01]))

(defn enumerate
  "Returns tx-data numbering `lines` after the highest line number of `order` in
  `db`, with each line's unique [order-number line-number]."
  [db order lines]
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

(def conn
  "A connection to a fresh database with the schema and a seeded order, 1042,
  with one line."
  (let [client (d/client {:server-type :datomic-local :system "ptx-demo" :storage-dir :mem})
        arg-map {:db-name (str "demo02-" (random-uuid))}]
    (d/create-database client arg-map)
    (doto (d/connect client arg-map)
      (d/transact {:tx-data user.demo01/schema}) ; same schema
      ;; Seed with a sample order
      (d/transact {:tx-data [{:order/number 1042 :order/customer "Acme"
                              :order/lines [{:line/part "A" :line/number 1 :line/order+number [1042 1]}]}]}))))

(comment
  ;; 1. enumerate is a plain function of a db: call it to see its tx-data.
  (enumerate (d/db conn) [:order/number 1042] ["l1" "l2"])

  ;; 2. As a tx-fn: add two lines to order 1042 and number them, then pull the
  ;; order.
  (do (d/transact conn {:tx-data '[{:db/id [:order/number 1042]
                                    :order/lines [{:db/id "l1" :line/part "B"}
                                                  {:db/id "l2" :line/part "C"}]}
                                   [user.demo02/enumerate [:order/number 1042] ["l1" "l2"]]]})
      (d/pull (d/db conn)
              '[:order/number {:order/lines [:line/part :line/number :line/order+number]}]
              [:order/number 1042]))

  ;; 3. The uniqueness constraint: a second line 1 for order 1042 is rejected.
  (try (d/transact conn {:tx-data [{:db/id [:order/number 1042]
                                    :order/lines [{:line/part "X" :line/number 1 :line/order+number [1042 1]}]}]})
       (catch Exception e (ex-message e)))
  )
