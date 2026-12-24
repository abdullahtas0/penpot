;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns exporter-tests.renderer-motion-test
  (:require
   [app.handlers.export :as export]
   [app.renderer.motion :as rm]
   [cljs.test :as t :include-macros true]))

(def ^:private screen {:x 0 :y 48 :width 400 :height 800})
(def ^:private board {:x 0 :y 48 :width 400 :height 2000})
(def ^:private owner {:x 100 :y 200 :width 100 :height 50})

(defn- make-frame
  [at rect]
  {:at at :layers [{:id "1" :layer "Card" :rect rect}]})

(t/deftest the-pictures-have-all-the-places-where-the-layers-go
  (t/is (= {:x 76 :y 126 :width 148 :height 148}
           (rm/get-clip {:owner owner :board board}
                        [(make-frame 0 (assoc owner :y 150)) (make-frame 100 owner)]
                        screen))))

(t/deftest the-pictures-do-not-leave-the-board
  (t/is (= {:x 0 :y 48 :width 224 :height 226}
           (rm/get-clip {:owner owner :board board}
                        [(make-frame 0 (assoc owner :x -300 :y -300))]
                        screen))))

(t/deftest the-pictures-do-not-have-what-is-behind-the-board
  (t/is (= {:x 1 :y 48 :width 389 :height 800}
           (rm/get-clip {:board {:x 0.4 :y 47.996 :width 390 :height 2000}} [] screen))))

(t/deftest without-layers-the-pictures-are-of-the-board
  (t/is (= screen (rm/get-clip {:board board} [] screen))))

(t/deftest the-pictures-are-big-enough-to-see-them
  (t/is (= 5 (rm/get-columns 5 148)))
  (t/is (= 4 (rm/get-columns 6 390)))
  (t/is (= 1 (rm/get-columns 1 1900))))

(t/deftest the-warnings-say-what-looks-wrong
  (let [info {:trigger "appear" :duration 1400 :moves false :board board}]
    (t/is (= ["The motion doesn't change anything."
              "It needs 1400 ms until everything is still."
              "Card goes out of the board at 0 ms, 100 ms."]
             (rm/get-warnings info [(make-frame 0 (assoc owner :x -50))
                                    (make-frame 100 (assoc owner :x -10))
                                    (make-frame 600 owner)])))))

(t/deftest a-loop-can-be-long
  (t/is (= [] (rm/get-warnings {:trigger "loop" :duration 4000 :moves true :board board}
                               [(make-frame 0 owner)]))))

(t/deftest a-drag-has-time-only-with-a-gesture
  (t/is (= "50 %" (rm/format-moment {:trigger "drag"} 0.5)))
  (t/is (= "50 %" (rm/format-moment {:trigger "scroll"} 0.5)))
  (t/is (= "200 ms" (rm/format-moment {:trigger "drag" :gesture [{:t 200 :distance 80}]} 200))))

(def ^:private params
  {:cmd "export-motion"
   :wait true
   :file-id "ce200000-0000-0000-0000-000000000001"
   :page-id "ce200000-0000-0000-0000-000000000002"
   :board-id "ce200000-0000-0000-0000-000000000003"
   :motion-id "ce200000-0000-0000-0000-000000000004"
   :name "Card"
   :width 390
   :height 844
   :moments [0 250]})

(t/deftest the-command-takes-up-to-eight-moments
  (t/is (= [0 250] (:moments (export/conform-params params))))
  (t/is (thrown? :default (export/conform-params (assoc params :moments []))))
  (t/is (thrown? :default (export/conform-params (assoc params :moments (vec (range 9))))))
  (t/is (thrown? :default (export/conform-params (assoc params :moments [-1])))))

(t/deftest the-command-takes-the-gesture-of-a-drag
  (let [gesture [{:t 200 :distance 80}]]
    (t/is (= gesture (:gesture (export/conform-params (assoc params :gesture gesture)))))
    (t/is (nil? (:gesture (export/conform-params (assoc params :gesture nil)))))
    (t/is (thrown? :default (export/conform-params (assoc params :gesture [{:t 200}]))))
    (t/is (thrown? :default (export/conform-params (assoc params :gesture [{:t -1 :distance 80}]))))))
