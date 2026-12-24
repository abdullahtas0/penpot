;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns common-tests.types.shape-easing-test
  (:require
   [app.common.math :as mth]
   [app.common.schema :as sm]
   [app.common.types.shape.easing :as ctse]
   [clojure.test :as t]
   [cuerdas.core :as str]))

(def valid?
  (sm/validator ctse/schema:easing))

(defn- near?
  [expected value]
  (< (mth/abs (- expected value)) 0.0001))

(t/deftest a-spring-goes-past-the-end-and-comes-back
  ;; With 500 ms, at 100, 250, 400 and 600 ms
  (t/is (near? 0.4233 (ctse/spring-value 0.3 0.2)))
  (t/is (near? 0.9841 (ctse/spring-value 0.3 0.5)))
  (t/is (near? 1.0393 (ctse/spring-value 0.3 0.8)))
  (t/is (near? 1.0007 (ctse/spring-value 0.3 1.2))))

(t/deftest a-spring-without-bounce-never-goes-past-the-end
  (t/is (near? 0 (ctse/spring-value 0 0)))
  (t/is (every? #(< (ctse/spring-value 0 (/ % 20)) 1) (range 40))))

(t/deftest the-bounce-has-a-limit
  (t/is (valid? (ctse/spring 0)))
  (t/is (valid? (ctse/spring 0.5)))
  (t/is (not (valid? (ctse/spring 0.6))))
  (t/is (not (valid? (ctse/spring -0.1)))))

(t/deftest the-other-easings-are-the-same-as-always
  (t/is (valid? :ease-out))
  (t/is (valid? [0.34 1.56 0.64 1]))
  (t/is (not (valid? :other)))
  (t/is (= "ease-out" (ctse/easing->css :ease-out)))
  (t/is (= "cubic-bezier(0.4, 0, 0.2, 1)" (ctse/easing->css [0.4 0 0.2 1])))
  (t/is (= 500 (ctse/play-duration 500 :ease-out))))

(t/deftest a-spring-plays-until-it-is-still
  (t/is (< 814 (ctse/play-duration 500 (ctse/spring 0.3)) 824))
  (t/is (zero? (ctse/play-duration 0 (ctse/spring 0.3)))))

(t/deftest the-css-of-a-spring-ends-in-its-place
  (let [css    (ctse/easing->css (ctse/spring 0.3))
        points (str/split (subs css 7 (dec (count css))) ", ")]
    (t/is (str/starts-with? css "linear("))
    (t/is (= ctse/css-points (count points)))
    (t/is (= "1" (peek (vec points))))
    (t/is (some #(> (parse-double %) 1.03) points))))

(t/deftest a-color-has-no-bounce
  (t/is (= (ctse/spring 0) (ctse/without-bounce (ctse/spring 0.4))))
  (t/is (= :ease (ctse/without-bounce :ease))))

(t/deftest the-value-of-a-curve-is-the-one-of-the-browser
  ;; Measured in Chrome
  (t/is (= 0.25 (ctse/easing-value :linear 0.25)))
  (t/is (near? 0.8024 (ctse/easing-value :ease 0.5)))
  (t/is (near? 0.3154 (ctse/easing-value :ease-in 0.5)))
  (t/is (near? 0.6846 (ctse/easing-value :ease-out 0.5)))
  (t/is (near? 0.5 (ctse/easing-value :ease-in-out 0.5)))
  (t/is (= [0 1] (mapv #(ctse/easing-value (ctse/spring 0.3) %) [0 1]))))

(defn- get-growth
  "Where a spring of 500 ms is along its `growing-time`."
  [bounce]
  (let [easing (ctse/spring bounce)
        end    (/ (ctse/growing-time 500 easing) (ctse/play-duration 500 easing))]
    (map #(ctse/easing-value easing (* end (/ % 100))) (range 101))))

(t/deftest a-spring-grows-until-its-first-turn
  (t/is (apply < (get-growth 0.3)))
  (t/is (< 1 (last (get-growth 0.3)))))

(t/deftest the-spring-with-more-bounce-grows-until-its-first-turn
  (t/is (apply < (get-growth 0.5)))
  (t/is (< 1.1 (last (get-growth 0.5)))))

(t/deftest the-other-curves-grow-all-the-time
  (t/is (= 500 (ctse/growing-time 500 :ease-out))))

(t/deftest a-spring-that-starts-still-is-the-usual-one
  (t/is (every? (fn [time]
                  (< (abs (- (ctse/spring-value 0.3 time)
                             (ctse/spring-position 0.3 0 1 0 time)))
                     0.000001))
                (range 0 2 0.1))))

(t/deftest a-spring-goes-on-with-its-velocity
  (let [step 0.0001]
    (t/is (= 0.4 (ctse/spring-position 0.2 0.4 1 3 0)))
    (t/is (< (abs (- 3 (/ (- (ctse/spring-position 0.2 0.4 1 3 step) 0.4) step))) 0.02))
    (t/is (< (abs (- 3 (/ (- (ctse/spring-position 0 0.4 1 3 step) 0.4) step))) 0.02))
    (t/is (< (abs (- 1 (ctse/spring-position 0.2 0.4 1 3 4))) 0.0001))))
