;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.common.schema.generators
  (:refer-clojure :exclude [set subseq uuid filter map let boolean vector keyword int double not-empty])
  #?(:cljs (:require-macros [app.common.schema.generators :refer [defgen]]))
  (:require
   [app.common.math :as mth]
   [app.common.schema.registry :as sr]
   [app.common.uri :as u]
   [app.common.uuid :as uuid]
   [clojure.core :as c]
   [clojure.test.check.generators :as tg]
   [cuerdas.core :as str]
   [malli.generator :as mg]))

;; Schemas build their generators when they load, and those stay on the heap for
;; the whole process: hundreds of megabytes that only the tests use. A build or
;; a server turns them off with this flag.
#?(:clj  (def enabled? (not= "false" (System/getProperty "penpot.schema.generators")))
   :cljs (goog-define ^boolean enabled? true))

(defmacro let
  [& params]
  `(when enabled? (tg/let ~@params)))

(defmacro defgen
  "Like `defn`, but the function gives nil when the generators are disabled."
  [name & decl]
  (c/let [[doc decl] (if (string? (first decl)) [(first decl) (rest decl)] ["" decl])
          arities    (if (c/vector? (first decl)) (list decl) decl)]
    `(defn ~name ~doc
       ~@(for [[args & body] arities]
           `(~args (when enabled? ~@body))))))

(defgen sample
  ([g]
   (mg/sample g {:registry sr/default-registry}))
  ([g opts]
   (mg/sample g (assoc opts :registry sr/default-registry))))

(defgen generate
  ([g]
   (mg/generate g {:registry sr/default-registry}))
  ([g opts]
   (mg/generate g (assoc opts :registry sr/default-registry))))

(defgen generator
  ([s]
   (mg/generator s {:registry sr/default-registry}))
  ([s opts]
   (mg/generator s (assoc opts :registry sr/default-registry))))

(defgen small-double
  [& {:keys [min max] :or {min -100 max 100}}]
  (->> (tg/double* {:min min, :max max, :infinite? false, :NaN? false})
       (tg/fmap #(mth/precision % 2))))

(defgen small-int
  [& {:keys [min max] :or {min -100 max 100}}]
  (tg/large-integer* {:min min, :max max}))

(defgen word-string
  []
  (as-> tg/string-ascii $$
    (tg/resize 10 $$)
    (tg/fmap (fn [v] (apply str (re-seq #"[A-Za-z]+" v))) $$)
    (tg/such-that (fn [v] (>= (count v) 4)) $$ 100)
    (tg/fmap str/lower $$)))

(defgen word-keyword
  []
  (->> (word-string)
       (tg/fmap c/keyword)))

(defgen email
  []
  (->> (word-string)
       (tg/such-that (fn [v] (>= (count v) 4)))
       (tg/fmap str/lower)
       (tg/fmap (fn [v]
                  (str v "@example.net")))))

(defgen uri
  []
  (tg/let [scheme (tg/elements ["http" "https"])
           domain (as-> (word-string) $
                    (tg/such-that (fn [x] (> (count x) 5)) $ 100)
                    (tg/fmap str/lower $))
           ext    (tg/elements ["net" "com" "org" "app" "io"])]
    (u/uri (str scheme "://" domain "." ext))))

(defgen uuid
  []
  (tg/fmap (fn [_] (uuid/next)) (small-int)))

(defgen subseq
  "Given a collection, generates \"subsequences\" which are sequences
  of (not necessarily contiguous) elements from the original
  collection, in the same order. For collections of distinct elements
  this is effectively a subset generator, with an ordering guarantee."
  ([elements]
   (subseq [] elements))
  ([dest elements]
   (->> (apply tg/tuple (repeat (count elements) tg/boolean))
        (tg/fmap (fn [bools]
                   (into dest
                         (comp
                          (c/filter first)
                          (c/map second))
                         (c/map list bools elements)))))))

(defgen map-of
  ([kg vg]
   (tg/map kg vg {:min-elements 1 :max-elements 3}))
  ([kg vg opts]
   (tg/map kg vg opts)))

(defgen elements
  [s]
  (tg/elements s))

(defgen one-of
  [& gens]
  (tg/one-of (into [] gens)))

(defgen fmap
  [f g]
  (tg/fmap f g))

(defgen filter
  [pred gen]
  (tg/such-that pred gen 100))

(defgen mcat
  [f g]
  (tg/bind g f))

(defgen tuple
  [& opts]
  (apply tg/tuple opts))

(defgen vector
  [& opts]
  (apply tg/vector opts))

(defgen set
  [g]
  (tg/set g))

;; Static Generators

(def boolean (when enabled? tg/boolean))
(def text (word-string))
(def double (small-double))
(def int (small-int))
(def keyword (word-keyword))

(def any (when enabled? (tg/one-of [text boolean double int keyword])))

(def not-empty (when enabled? tg/not-empty))
