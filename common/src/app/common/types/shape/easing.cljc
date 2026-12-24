;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.common.types.shape.easing
  "The curves of the animations: a name, four numbers or a spring.

  A spring is said with its duration, that is the one of its animation, and how
  much it bounces, like in SwiftUI. It's not still when its duration ends: the
  time that it needs is `play-duration`."
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.common.math :as mth]
   [app.common.schema :as sm]
   [app.common.schema.generators :as sg]
   [app.common.types.token :as cto]
   [cuerdas.core :as str]))

(def easing-types
  #{:linear
    :ease
    :ease-in
    :ease-out
    :ease-in-out})

(def max-bounce
  "With more than this the points of `easing->css` are too far from the spring."
  0.5)

(def schema:spring
  [:map {:title "SpringEasing" :closed true}
   [:type [::sm/one-of #{:spring}]]
   [:bounce [::sm/number {:min 0 :max max-bounce}]]])

(def schema:easing
  "The name of a curve, its four numbers or a spring."
  [:or
   [::sm/one-of easing-types]
   [:and {:gen/gen (sg/elements [[0.4 0 0.2 1] [0.34 1.56 0.64 1]])}
    [:tuple ::sm/safe-number ::sm/safe-number ::sm/safe-number ::sm/safe-number]
    [:fn cto/valid-cubic-bezier?]]
   schema:spring])

(defn spring
  [bounce]
  {:type :spring :bounce bounce})

(defn spring?
  [easing]
  (and (map? easing) (= :spring (:type easing))))

(defn exp
  [value]
  #?(:clj  (Math/exp value)
     :cljs (js/Math.exp value)))

(defn spring-value
  "Where the spring is, being 0 where it starts and 1 where it ends. The time is
  in durations of the spring."
  [bounce time]
  (let [angular (* 2 mth/PI)
        damping (- 1 bounce)
        decay   (exp (- (* damping angular time)))]
    (if (>= damping 1)
      (- 1 (* decay (+ 1 (* angular time))))
      (let [root  (mth/sqrt (- 1 (* damping damping)))
            angle (* angular root time)]
        (- 1 (* decay (+ (mth/cos angle)
                         (* (/ damping root) (mth/sin angle)))))))))

(def ^:private settle-distance 0.001)

(def ^:private settle-step 0.002)

(def ^:private spring-settle
  "The durations that the spring needs to be still."
  (memoize
   (fn [bounce]
     ;; From the end, because a spring goes through its place many times
     (loop [time 6]
       (if (> (mth/abs (- 1 (spring-value bounce time))) settle-distance)
         (+ time settle-step)
         (recur (- time settle-step)))))))

(defn play-duration
  "The milliseconds that an animation with the easing really needs."
  [duration easing]
  (if (spring? easing)
    (mth/ceil (* duration (spring-settle (:bounce easing))))
    duration))

(defn growing-time
  "The milliseconds while the progress only grows. After them a spring with bounce
  goes back, so it's in the same place more than once."
  [duration easing]
  (let [{:keys [bounce]} (when (spring? easing) easing)]
    (if (and (some? bounce) (pos? bounce))
      (let [damping (- 1 bounce)]
        (/ (* 0.5 duration) (mth/sqrt (- 1 (* damping damping)))))
      (play-duration duration easing))))

(def css-points
  "With these ones the error is never more than the 0.2% of the way."
  100)

(def ^:private spring->css
  (memoize
   (fn [bounce]
     (let [settle (spring-settle bounce)
           last-n (dec css-points)]
       (dm/str "linear("
               (->> (range last-n)
                    (map #(mth/precision (spring-value bounce (* settle (/ % last-n))) 4))
                    (str/join ", "))
               ", 1)")))))

(defn easing->css
  "The timing function, for an animation that takes `play-duration`."
  [easing]
  (cond
    (keyword? easing) (d/name easing)
    (spring? easing)  (spring->css (:bounce easing))
    :else             (dm/str "cubic-bezier(" (str/join ", " easing) ")")))

(defn spring-position
  "Where the spring is when it doesn't start still. The velocity is in units per
  duration, and the time in durations."
  [bounce from to velocity time]
  (let [angular  (* 2 mth/PI)
        damping  (- 1 bounce)
        distance (- from to)
        decay    (exp (- (* damping angular time)))
        push     (+ velocity (* damping angular distance))]
    (if (>= damping 1)
      (+ to (* decay (+ distance (* push time))))
      (let [speed (* angular (mth/sqrt (- 1 (* damping damping))))
            angle (* speed time)]
        (+ to (* decay (+ (* distance (mth/cos angle))
                          (* (/ push speed) (mth/sin angle)))))))))

(def ^:private curves
  "What the browsers draw for each name."
  {:ease [0.25 0.1 0.25 1]
   :ease-in [0.42 0 1 1]
   :ease-out [0 0 0.58 1]
   :ease-in-out [0.42 0 0.58 1]})

(defn- bezier-value
  "The curve goes from 0 to 1 in both axes. The point for a time is searched by
  halves, because the time always grows with `t`."
  [[x1 y1 x2 y2] time]
  (let [at (fn [a b t]
             (let [r (- 1 t)]
               (+ (* 3 r r t a) (* 3 r t t b) (* t t t))))]
    (loop [low 0 high 1 turns 40]
      (let [t (/ (+ low high) 2.0)]
        (cond
          (zero? turns)            (at y1 y2 t)
          (< (at x1 x2 t) time)    (recur t high (dec turns))
          :else                    (recur low t (dec turns)))))))

(defn easing-value
  "The progress of an animation for the part of its time that went by, that goes
  from 0 to 1. The one of a spring is `play-duration`."
  [easing time]
  (cond
    (<= time 0)          0
    (>= time 1)          1
    (= :linear easing)   time
    (spring? easing)     (spring-value (:bounce easing) (* time (spring-settle (:bounce easing))))
    (keyword? easing)    (bezier-value (get curves easing) time)
    :else                (bezier-value easing time)))

(defn without-bounce
  "The easing for what can't go past its end, like a color."
  [easing]
  (if (spring? easing)
    (spring 0)
    easing))
