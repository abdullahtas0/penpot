;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns frontend-tests.plugins.motions-test
  (:require
   [app.common.test-helpers.files :as cthf]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.motion :as ctsm]
   [app.main.data.helpers :as dsh]
   [app.main.data.workspace.undo :as dwu]
   [app.main.store :as st]
   [app.plugins.api :as api]
   [app.plugins.register :as r]
   [cljs.test :as t :include-macros true]
   [frontend-tests.helpers.state :as ths]
   [frontend-tests.helpers.wasm :as thw]
   [frontend-tests.tokens.helpers.state :as tohs]))

(defn- with-shape
  "Calls `f` with the store and a rectangle inside of a board."
  [f]
  (thw/with-wasm-mocks*
    (fn []
      (let [store          (ths/setup-store (cthf/sample-file :file1 :page-label :page1))
            _              (set! st/state store)
            ^js context    (api/create-context "00000000-0000-0000-0000-000000000000")
            ^js board      (.createBoard context)
            ^js shape      (.createRectangle context)]
        (.appendChild board shape)
        (f store shape)))))

(defn- get-motions
  [store ^js shape]
  (get-in (dsh/lookup-page-objects @store) [(aget shape "$id") :motions]))

(defn- make-motion
  [^js shape]
  #js {:trigger "appear"
       :duration 500
       :easing #js {:type "spring" :bounce 0.3}
       :targets #js [#js {:shape (.-id shape)
                          :steps #js [#js {:at 0 :y 48 :opacity 0}]}]})

(t/deftest the-motions-are-kept-like-the-ones-of-the-editor
  (with-shape
    (fn [store ^js shape]
      (set! (.-motions shape) #js [(make-motion shape)])
      (let [[motion :as motions] (get-motions store shape)]
        (t/is (ctsm/valid-motions? motions))
        (t/is (= (ctse/spring 0.3) (:easing motion)))
        (t/is (= [{:shape (aget shape "$id") :steps [{:at 0 :y 48 :opacity 0}]}]
                 (:targets motion)))))))

(t/deftest without-motions-the-shape-does-not-have-the-attribute
  (with-shape
    (fn [store ^js shape]
      (set! (.-motions shape) #js [(make-motion shape)])
      (set! (.-motions shape) nil)
      (t/is (not (contains? (get (dsh/lookup-page-objects @store) (aget shape "$id")) :motions))))))

(t/deftest without-the-permission-the-motions-do-not-change
  (with-shape
    (fn [store ^js shape]
      (with-redefs [r/check-permission (constantly false)]
        (set! (.-motions shape) #js [(make-motion shape)])
        (.addMotionPreset shape "lift"))
      (t/is (nil? (get-motions store shape))))))

(t/deftest the-whole-list-is-a-single-step-to-undo
  (with-shape
    (fn [store ^js shape]
      (st/emit! (tohs/watch-undo-stack))
      (let [count-steps #(count (get-in @store [:workspace-undo :items]))
            before      (count-steps)]
        (set! (.-motions shape) #js [(make-motion shape) (make-motion shape)])
        (t/is (= 2 (count (get-motions store shape))))
        (t/is (= (inc before) (count-steps)))
        (st/emit! dwu/undo)
        (t/is (empty? (get-motions store shape)))))))
