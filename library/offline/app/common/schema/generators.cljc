;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.common.schema.generators
  "Stands in for the real namespace in the offline build. Schemas build their
  test-data generators when they load, and those stay on the heap for the whole
  process; nothing outside the tests ever asks for one."
  (:refer-clojure :exclude [set subseq uuid filter map let boolean vector keyword int double not-empty])
  #?(:cljs (:require-macros [app.common.schema.generators])))

(defmacro let
  [& _params]
  nil)

(defn sample [& _] nil)
(defn generate [& _] nil)
(defn generator [& _] nil)
(defn small-double [& _] nil)
(defn small-int [& _] nil)
(defn word-string [& _] nil)
(defn word-keyword [& _] nil)
(defn email [& _] nil)
(defn uri [& _] nil)
(defn uuid [& _] nil)
(defn subseq [& _] nil)
(defn map-of [& _] nil)
(defn elements [& _] nil)
(defn one-of [& _] nil)
(defn fmap [& _] nil)
(defn filter [& _] nil)
(defn mcat [& _] nil)
(defn tuple [& _] nil)
(defn vector [& _] nil)
(defn set [& _] nil)

(def boolean nil)
(def text nil)
(def double nil)
(def int nil)
(def keyword nil)
(def any nil)
(def not-empty nil)
