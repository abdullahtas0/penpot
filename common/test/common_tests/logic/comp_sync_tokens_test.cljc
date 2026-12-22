;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns common-tests.logic.comp-sync-tokens-test
  "A component sync sets the copies to the values of their tokens as the
  destination file resolves them, not to the values their main shapes hold
  in the library (issue #13654)."
  (:require
   [app.common.files.changes-builder :as pcb]
   [app.common.logic.libraries :as cll]
   [app.common.test-helpers.components :as cthc]
   [app.common.test-helpers.compositions :as ctho]
   [app.common.test-helpers.files :as cthf]
   [app.common.test-helpers.ids-map :as cthi]
   [app.common.test-helpers.shapes :as cths]
   [app.common.test-helpers.tokens :as ctht]
   [app.common.types.tokens-lib :as ctob]
   [app.common.types.tokens-status :as ctos]
   [clojure.test :as t]))

(t/use-fixtures :each cthi/test-fixture)

(defn- setup-library
  "A library whose active set `Mobile` resolves `red` to `#f37575`. A frame
  applies `red` and becomes the main of `component1`."
  []
  (-> (ctht/sample-file-with-tokens
       :file-id :library
       :lib-fn #(-> %
                    (ctob/add-set (ctob/make-token-set :id (cthi/new-id! :set-mobile)
                                                       :name "Mobile"))
                    (ctob/add-set (ctob/make-token-set :id (cthi/new-id! :set-desktop)
                                                       :name "Desktop"))
                    (ctob/add-token (cthi/id :set-mobile)
                                    (ctob/make-token :id (cthi/new-id! :red-mobile)
                                                     :name "red"
                                                     :type :color
                                                     :value "#f37575"))
                    (ctob/add-token (cthi/id :set-desktop)
                                    (ctob/make-token :id (cthi/new-id! :red-desktop)
                                                     :name "red"
                                                     :type :color
                                                     :value "#ec1c1c")))
       :status-fn #(ctos/set-tokens-status % #{} #{(cthi/id :set-mobile)}))
      (ctho/add-frame :frame1)
      (ctht/apply-token-to-shape :frame1 "red" [:fill] [:fill] "#f37575")
      (cthc/make-component :component1 :frame1)))

(defn- setup-consumer
  "A file with a copy of `component1` whose fill resolves `red` to `#ec1c1c`,
  the value of the `Desktop` set the library does not activate."
  [library]
  (-> (cthf/sample-file :consumer)
      (cthc/instantiate-component :component1 :c-frame1 :library library)
      (ctht/apply-token-to-shape :c-frame1 "red" [:fill] [:fill] "#ec1c1c")))

(defn- sync-changes
  [library consumer resolved-tokens]
  (cll/generate-sync-file-changes
   (pcb/empty-changes)
   nil
   :components
   (:id consumer)
   nil
   (:id library)
   {(:id library) library (:id consumer) consumer}
   (:id consumer)
   false
   resolved-tokens))

(t/deftest sync-uses-the-destination-resolved-token-values
  (let [library  (setup-library)
        consumer (setup-consumer library)
        ;; Without the destination tokens, the sync copies the library value
        library-changes  (sync-changes library consumer nil)
        ;; With the destination tokens, the copy already holds the value it
        ;; resolves to, so the sync has nothing to change
        resolved         {"red" {:name "red" :resolved-value "#ec1c1c"}}
        consumer-changes (sync-changes library consumer resolved)]

    (t/is (seq (:redo-changes library-changes))
          "the library value differs from the copy and the sync would copy it")

    (t/is (empty? (:redo-changes consumer-changes))
          "the value the copy resolves to matches and the sync has nothing to do")))
