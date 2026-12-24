;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.common.types.shape.motion
  "The motions of a layer: how it, or other layers of its board, move in the
  prototype without changing to another board.

  They live only in the layer that starts them. An interaction makes a change
  that stays (the board, an overlay); a motion goes back when what started it
  ends, or plays by itself."
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.common.math :as mth]
   [app.common.schema :as sm]
   [app.common.schema.generators :as sg]
   [app.common.types.color :as clr]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.shadow :as ctss]
   [app.common.types.token :as cto]
   [app.common.uuid :as uuid]))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; SCHEMA
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def max-motions 16)

(def trigger-types
  #{:hover :press :appear :scroll :loop :drag})

(def origin-types
  #{:center :top :bottom :left :right})

(def repeat-types
  "If a motion that starts when its layer appears plays again each time."
  #{:once :every-time})

(def direction-types
  "If each turn of a loop starts again, or goes back from where the previous one
  ended."
  #{:normal :alternate})

(def split-types
  "The pieces of a text that move one by one."
  #{:word :letter})

(def default-split
  {:by :word :each 60})

(def marquee-directions
  #{:left :right :up :down})

(def default-marquee
  "The speed is in pixels per second. While the pointer is over the board it's
  multiplied by the one of the hover."
  {:direction :left :speed 60 :gap 40 :hover-speed 0})

(def drag-axes
  #{:x :y})

(def release-types
  "Where a drag ends when it's released: where it started, or at the end if more
  than the half was done."
  #{:back :stay})

(def default-drag
  "The distance is the one that the pointer does to go to the end of the motion.
  The negative ones are to the left or up."
  {:axis :x :distance 160 :release :back})

(def default-snaps
  [0 0.5 1])

(def haptic-types
  "The vibration of the device. Only the apps have it."
  #{:light :medium :heavy :selection})

(def default-amount
  "The part of the layer that has to be visible to say that it appeared."
  0.2)

(def default-range
  "The part of the way of a layer through the screen where the scroll moves it:
  it goes from 0, when its top enters from below, to 1, when its bottom leaves
  above."
  [0 1])

(def neutral-values
  "What a layer has when it's where it was drawn."
  {:x 0 :y 0 :scale 1 :rotate 0 :opacity 1})

(def schema:step
  [:map {:title "MotionStep"}
   [:at [::sm/number {:min 0 :max 1}]]
   [:x {:optional true} ::sm/safe-number]
   [:y {:optional true} ::sm/safe-number]
   [:scale {:optional true} [::sm/number {:min 0 :max 100}]]
   [:rotate {:optional true} ::sm/safe-number]
   [:opacity {:optional true} [::sm/number {:min 0 :max 1}]]])

(defn- growing?
  [steps]
  (or (empty? steps)
      (apply < (map :at steps))))

(def schema:steps
  [:and {:title "MotionSteps"
         :gen/gen (sg/elements [[{:at 1 :scale 1.05}]
                                [{:at 0 :y 24 :opacity 0} {:at 1 :y 0 :opacity 1}]
                                [{:at 0 :x -4} {:at 0.5 :x 8 :rotate 3} {:at 1 :x 0}]])}
   [:vector {:min 1 :max 16} schema:step]
   [:fn {:error/message "the steps have to be sorted"} growing?]])

(def ^:private schema:look-fill
  "Without images, because nothing would keep their files, and without the
  colors of the libraries, because nothing would update them."
  [:and
   [:map {:title "MotionLookFill" :closed true}
    [:fill-opacity {:optional true} [::sm/number {:min 0 :max 1}]]
    [:fill-color {:optional true} clr/schema:hex-color]
    [:fill-color-gradient {:optional true} clr/schema:gradient]]
   [:fn #(not= (contains? % :fill-color) (contains? % :fill-color-gradient))]])

(def ^:private schema:look-stroke
  [:map {:title "MotionLookStroke" :closed true}
   [:stroke-color clr/schema:hex-color]
   [:stroke-opacity {:optional true} [::sm/number {:min 0 :max 1}]]
   [:stroke-width {:optional true} ::sm/non-negative-safe-number]
   [:stroke-style {:optional true} [::sm/one-of #{:solid :dotted :dashed :mixed}]]
   [:stroke-alignment {:optional true} [::sm/one-of #{:center :inner :outer}]]])

(def schema:look
  "How the layer is painted while the motion is active. The texts only change
  their fills."
  [:map {:title "MotionLook" :closed true}
   [:fills {:optional true} [:vector {:max 8 :gen/max 2} schema:look-fill]]
   [:strokes {:optional true} [:vector {:max 8 :gen/max 2} schema:look-stroke]]
   [:shadow {:optional true} [:vector {:max 8 :gen/max 1} ctss/schema:shadow]]
   [:r1 {:optional true} ::sm/non-negative-safe-number]
   [:r2 {:optional true} ::sm/non-negative-safe-number]
   [:r3 {:optional true} ::sm/non-negative-safe-number]
   [:r4 {:optional true} ::sm/non-negative-safe-number]])

(def look-triggers
  "The triggers with a state where the layer can have another look."
  #{:hover :press})

(def schema:time
  [::sm/int {:min 0 :max 60000}])

(def schema:tokens
  "The names of the tokens where the values come from. The motion always has the
  values too, to be played without them."
  [:map {:title "MotionTokens"}
   [:duration {:optional true} cto/schema:token-name]
   [:easing {:optional true} cto/schema:token-name]])

(def schema:split
  "The milliseconds are the ones between a piece and the next."
  [:map {:title "MotionSplit"}
   [:by [::sm/one-of split-types]]
   [:each schema:time]])

(def schema:target
  [:map {:title "MotionTarget"}
   [:shape ::sm/uuid]
   [:steps schema:steps]
   [:look {:optional true} schema:look]
   [:split {:optional true} schema:split]])

(def schema:range
  [:and {:title "MotionRange"
         :gen/gen (sg/elements [[0 1] [0 0.5] [0.25 0.75]])}
   [:tuple
    [::sm/number {:min 0 :max 1}]
    [::sm/number {:min 0 :max 1}]]
   [:fn {:error/message "the range has to grow"} (fn [[start end]] (< start end))]])

(def schema:marquee
  [:map {:title "MotionMarquee"}
   [:direction [::sm/one-of marquee-directions]]
   [:speed [::sm/number {:min 1 :max 5000}]]
   [:gap [::sm/number {:min 0 :max 10000}]]
   [:hover-speed [::sm/number {:min 0 :max 1}]]])

(def schema:drag
  "It ends as the release says, or in the nearest of the snaps."
  [:and {:title "MotionDrag"
         :gen/gen (sg/elements [default-drag
                                {:axis :y :distance -300 :snaps [0 0.4 1]}])}
   [:map
    [:axis [::sm/one-of drag-axes]]
    [:distance [::sm/number {:min -10000 :max 10000}]]
    [:release {:optional true} [::sm/one-of release-types]]
    [:snaps {:optional true} [:vector {:min 2 :max 5} [::sm/number {:min 0 :max 1}]]]]
   [:fn {:error/message "the distance can't be 0"} #(not (zero? (:distance %)))]
   [:fn {:error/message "the snaps have to be sorted"} #(or (nil? (:snaps %)) (apply < (:snaps %)))]
   [:fn {:error/message "it needs a release or some snaps, not both"}
    #(not= (contains? % :release) (contains? % :snaps))]])

(defn- valid-looks?
  [{:keys [trigger targets]}]
  (or (contains? look-triggers trigger)
      (not-any? :look targets)))

(defn- valid-splits?
  [{:keys [trigger targets]}]
  (or (= :appear trigger)
      (not-any? :split targets)))

(defn- valid-marquee?
  "It moves what is inside of its layer, so it can't have more targets."
  [{:keys [trigger targets marquee]}]
  (or (nil? marquee)
      (and (= :loop trigger)
           (= 1 (count targets)))))

(defn- valid-easing?
  "The scroll says where the layer is, so there is no time for a spring. What is
  released goes on with the speed that it had, that only a spring can do."
  [{:keys [trigger easing]}]
  (case trigger
    :scroll (not (ctse/spring? easing))
    :drag   (ctse/spring? easing)
    true))

(defn- valid-drag?
  [{:keys [trigger drag]}]
  (= (= :drag trigger) (some? drag)))

(def ^:private haptic-triggers
  "What nobody does by hand would make the device vibrate without end."
  #{:hover :press :appear :drag})

(defn can-have-haptic?
  [trigger]
  (contains? haptic-triggers trigger))

(defn- valid-haptic?
  [{:keys [trigger haptic]}]
  (or (nil? haptic) (can-have-haptic? trigger)))

(def ^:private schema:motion-attrs
  [:map {:title "Motion"}
   [:id ::sm/uuid]
   [:trigger [::sm/one-of trigger-types]]
   [:duration schema:time]
   [:delay schema:time]
   [:easing ctse/schema:easing]
   [:tokens {:optional true} schema:tokens]
   [:origin [::sm/one-of origin-types]]
   [:stagger {:optional true} schema:time]
   [:amount {:optional true} [::sm/number {:min 0 :max 1}]]
   [:repeat {:optional true} [::sm/one-of repeat-types]]
   [:range {:optional true} schema:range]
   [:direction {:optional true} [::sm/one-of direction-types]]
   [:marquee {:optional true} schema:marquee]
   [:drag {:optional true} schema:drag]
   [:haptic {:optional true} [::sm/one-of haptic-types]]
   [:targets [:vector {:min 1 :max 64 :gen/max 2} schema:target]]])

(def schema:motion
  [:and {:gen/gen (->> (sg/generator schema:motion-attrs)
                       (sg/fmap (fn [motion]
                                  (cond-> motion
                                    (not (valid-looks? motion))
                                    (update :targets (partial mapv #(dissoc % :look)))

                                    (not (valid-splits? motion))
                                    (update :targets (partial mapv #(dissoc % :split)))

                                    (not (valid-marquee? motion))
                                    (dissoc :marquee)

                                    (not (valid-easing? motion))
                                    (assoc :easing (if (= :drag (:trigger motion))
                                                     (ctse/spring 0.2)
                                                     :linear))

                                    (not (valid-haptic? motion))
                                    (dissoc :haptic)

                                    (not= :drag (:trigger motion))
                                    (dissoc :drag)

                                    (= :drag (:trigger motion))
                                    (update :drag #(or % default-drag))))))}
   schema:motion-attrs
   [:fn {:error/message "only a hover or a press can change the look"} valid-looks?]
   [:fn {:error/message "only what appears can divide a text"} valid-splits?]
   [:fn {:error/message "a marquee is a loop with only one target"} valid-marquee?]
   [:fn {:error/message "a scroll can't have a spring, and a drag needs one"} valid-easing?]
   [:fn {:error/message "a drag needs its field drag, that the others don't have"} valid-drag?]
   [:fn {:error/message "a scroll or a loop can't vibrate"} valid-haptic?]])

(def schema:motions
  [:vector {:max max-motions :gen/max 2} schema:motion])

(def check-motion
  (sm/check-fn schema:motion))

(def valid-motions?
  (sm/lazy-validator schema:motions))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; EDITION
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def ^:private default-steps
  {:hover  [{:at 1 :scale 1.05}]
   :press  [{:at 1 :scale 0.96}]
   :appear [{:at 0 :y 24 :opacity 0}]
   :scroll [{:at 0 :y -60} {:at 1 :y 60}]
   :loop   [{:at 1 :y -12}]
   :drag   [{:at 1 :x 160}]})

(def ^:private default-durations
  {:hover 200 :press 120 :appear 600 :scroll 0 :loop 2000 :drag 350})

(defn- default-easing
  [trigger]
  (case trigger
    :loop :ease-in-out
    :scroll :linear
    :drag (ctse/spring 0.2)
    :ease-out))

(defn default-target
  [trigger shape-id]
  {:shape shape-id
   :steps (get default-steps trigger)})

(defn default-motion
  [trigger shape-id]
  (cond-> {:id (uuid/next)
           :trigger trigger
           :duration (get default-durations trigger)
           :delay 0
           :easing (default-easing trigger)
           :origin :center
           :targets [(default-target trigger shape-id)]}
    (= :loop trigger)
    (assoc :direction :alternate)

    (= :drag trigger)
    (assoc :drag default-drag)))

(declare detach-token)

(defn set-trigger
  "Change what starts the motion. What only the previous trigger has is removed,
  and what nobody changed takes the value that is usual for the new one."
  [{previous :trigger :as motion} trigger]
  (if (= previous trigger)
    motion
    (cond-> (assoc motion :trigger trigger)
      (and (= (:duration motion) (get default-durations previous))
           (nil? (dm/get-in motion [:tokens :duration])))
      (assoc :duration (get default-durations trigger))

      (and (= (:easing motion) (default-easing previous))
           (nil? (dm/get-in motion [:tokens :easing])))
      (assoc :easing (default-easing trigger))

      (and (= :scroll trigger) (ctse/spring? (:easing motion)))
      (assoc :easing (default-easing trigger))

      ;; Everything follows the pointer at the same time
      (= :drag trigger)
      (-> (assoc :drag default-drag :delay 0)
          (dissoc :stagger)
          (cond-> (not (ctse/spring? (:easing motion)))
            (-> (assoc :easing (default-easing trigger))
                (detach-token :easing))))

      (= :drag previous)
      (dissoc :drag)

      (not (can-have-haptic? trigger))
      (dissoc :haptic)

      (not= :appear trigger)
      (dissoc :amount :repeat)

      (not= :scroll trigger)
      (dissoc :range)

      (= :loop trigger)
      (assoc :direction :alternate)

      (= :loop previous)
      (dissoc :direction :marquee)

      :always
      (update :targets
              (partial mapv
                       (fn [target]
                         (cond-> target
                           (or (some? (:marquee motion))
                               (= (:steps target) (get default-steps previous)))
                           (assoc :steps (get default-steps trigger))

                           (not (contains? look-triggers trigger))
                           (dissoc :look)

                           (not= :appear trigger)
                           (dissoc :split))))))))

(defn detach-token
  "Forget the token of an attribute, that keeps its value."
  [motion attr]
  (let [tokens (dissoc (:tokens motion) attr)]
    (if (empty? tokens)
      (dissoc motion :tokens)
      (assoc motion :tokens tokens))))

(defn set-value
  "Set by hand an attribute that can have a token."
  [motion attr value]
  (-> motion
      (assoc attr value)
      (detach-token attr)))

(defn- token-value->value
  "The value for the attribute, or nil if the one of the token can't be used."
  [attr value]
  (case attr
    :duration (when (number? value)
                (-> value (max 0) (min 60000) (mth/round) (int)))
    :easing   (when (cto/valid-cubic-bezier? value)
                (vec value))))

(defn set-token
  "Take the value of an attribute from a token, that has to be resolved."
  [motion attr {:keys [name resolved-value]}]
  (if-let [value (token-value->value attr resolved-value)]
    (-> motion
        (assoc attr value)
        (assoc-in [:tokens attr] name))
    motion))

(defn token-names
  "The names of the tokens that the motions use."
  [motions]
  (into [] (comp (mapcat (comp vals :tokens)) (distinct)) motions))

(defn rename-tokens
  "`renames` goes from the old names to the new ones."
  [motions renames]
  (mapv (fn [motion]
          (d/update-when motion :tokens update-vals #(get renames % %)))
        motions))

(defn set-token-values
  "The motions with the current values of their tokens. The ones of the tokens
  that are not there any more are kept."
  [motions resolved-tokens]
  (mapv (fn [motion]
          (reduce-kv (fn [motion attr token-name]
                       (if-let [token (get resolved-tokens token-name)]
                         (set-token motion attr (assoc token :name token-name))
                         motion))
                     motion
                     (:tokens motion)))
        motions))

(defn set-range-value
  "Change where the scroll starts to move the layers, with the index 0, or where
  it ends, with 1. The one that changes never goes past the other."
  [motion index value]
  (let [[start end] (get motion :range default-range)]
    (assoc motion :range
           (if (zero? index)
             [(-> value (max 0) (min (- end 0.01))) end]
             [start (-> value (max (+ start 0.01)) (min 1))]))))

(defn- move-end
  "The layers that go with the pointer have to do the same distance as it."
  [steps [previous-axis previous-distance] [axis distance]]
  (mapv (fn [{:keys [at] :as step}]
          (if (and (pos? at)
                   (== (get step previous-axis 0) (* at previous-distance)))
            (-> (dissoc step previous-axis)
                (assoc axis (* at distance)))
            step))
        steps))

(defn set-drag-value
  "Change one of the values of the drag. The ones that say where it ends exclude
  each other."
  [{:keys [drag] :as motion} attr value]
  (let [result (cond-> (assoc drag attr value)
                 (= :snaps attr)   (dissoc :release)
                 (= :release attr) (dissoc :snaps))
        way    (juxt :axis :distance)]
    (cond-> (assoc motion :drag result)
      (not= (way drag) (way result))
      (update :targets
              (partial mapv #(update % :steps move-end (way drag) (way result)))))))

(defn add-motion
  [motions motion]
  (conj (or motions []) (check-motion motion)))

(defn default-shadow
  [id]
  [{:id id
    :style :drop-shadow
    :color {:color clr/black :opacity 0.2}
    :offset-x 0
    :offset-y 12
    :blur 24
    :spread 0
    :hidden false}])

(def presets
  "The effects that are offered to start with. They become normal motions."
  [{:id :lift
    :trigger :hover
    :steps [{:at 1 :y -8}]
    :look {:shadow (default-shadow nil)}}
   {:id :grow
    :trigger :hover
    :steps [{:at 1 :scale 1.05}]}
   {:id :press
    :trigger :press
    :steps [{:at 1 :scale 0.96}]}
   {:id :reveal-text
    :trigger :hover
    :content? true
    :steps [{:at 0 :y 16 :opacity 0} {:at 1}]}
   {:id :fade-up
    :trigger :appear
    :steps [{:at 0 :y 24 :opacity 0}]}
   {:id :fade-in
    :trigger :appear
    :steps [{:at 0 :opacity 0}]}
   {:id :scale-in
    :trigger :appear
    :steps [{:at 0 :scale 0.9 :opacity 0}]}
   {:id :pop-in
    :trigger :appear
    :steps [{:at 0 :scale 0.6 :opacity 0}]
    :attrs {:duration 500 :easing (ctse/spring 0.3)}}
   {:id :spring-up
    :trigger :appear
    :steps [{:at 0 :y 48 :opacity 0}]
    :attrs {:duration 500 :easing (ctse/spring 0.2)}}
   {:id :split-words
    :trigger :appear
    :steps [{:at 0 :y 24 :opacity 0}]
    :split default-split}
   {:id :split-letters
    :trigger :appear
    :steps [{:at 0 :y 16 :opacity 0}]
    :split {:by :letter :each 30}}
   {:id :parallax
    :trigger :scroll
    :steps [{:at 0 :y -60} {:at 1 :y 60}]}
   {:id :float
    :trigger :loop
    :steps [{:at 1 :y -12}]}
   {:id :spin
    :trigger :loop
    :steps [{:at 1 :rotate 360}]
    :attrs {:direction :normal :easing :linear :duration 8000}}
   {:id :marquee
    :trigger :loop
    :steps [{:at 1}]
    :attrs {:direction :normal :easing :linear :marquee default-marquee}}
   {:id :swipe-card
    :trigger :drag
    :steps [{:at 1 :x 160 :rotate 12}]
    :attrs {:drag {:axis :x :distance 160 :release :stay}}}
   {:id :bottom-sheet
    :trigger :drag
    :steps [{:at 1 :y -320}]
    :attrs {:drag {:axis :y :distance -320 :snaps default-snaps}}}
   {:id :pull-down
    :trigger :drag
    :steps [{:at 1 :y 200 :scale 0.92}]
    :attrs {:drag {:axis :y :distance 200 :release :back}}}])

(defn can-have-preset?
  "Only the boards have layers that can go around inside of them, and only the
  texts can be divided."
  [preset-id shape]
  (case preset-id
    :marquee                      (= :frame (:type shape))
    (:split-words :split-letters) (= :text (:type shape))
    true))

(def preset-ids
  (mapv :id presets))

(defn complete-motion
  "The motion with the usual values for what it doesn't say, if its trigger is
  one of the known ones."
  [{:keys [trigger] :as motion}]
  (if (contains? trigger-types trigger)
    (cond-> (merge (dissoc (default-motion trigger nil) :targets) motion)
      (and (= :drag trigger) (map? (:drag motion)))
      (update :drag #(merge (cond-> default-drag (contains? % :snaps) (dissoc :release)) %)))
    motion))

(defn preset-motion
  "The motion of a preset for a layer. The ones that are for the content move the
  texts of the layer, or the layer if it has none."
  [preset-id shape-id text-ids]
  (let [{:keys [trigger steps look split content? attrs]} (d/seek #(= preset-id (:id %)) presets)
        targets (if (and content? (seq text-ids)) (take 64 text-ids) [shape-id])]
    (-> (default-motion trigger shape-id)
        (merge attrs)
        (assoc :targets (mapv #(d/without-nils {:shape % :steps steps :look look :split split}) targets)))))

(defn can-have-look?
  "The groups and the elements of a svg have nothing of their own to paint."
  [shape]
  (not (contains? #{:group :svg-raw} (:type shape))))

(defn- index-of-motion
  [motions id]
  (d/index-of-pred motions #(= id (:id %))))

(defn update-motion
  "It's not an error if the motion doesn't exist: it can be removed by another
  user at the same time."
  [motions id f & args]
  (if-let [index (index-of-motion motions id)]
    (update motions index #(check-motion (apply f % args)))
    motions))

(defn remove-motion
  [motions id]
  (d/removev #(= id (:id %)) motions))

(defn move-motion
  "Move the motion some positions down, or up if they are negative."
  [motions id positions]
  (if-let [index (index-of-motion motions id)]
    (let [others   (remove-motion motions id)
          position (-> (+ index positions) (max 0) (min (count others)))]
      (-> (subvec others 0 position)
          (conj (nth motions index))
          (into (subvec others position))))
    motions))

(defn- find-step
  [steps at]
  (d/seek #(== at (:at %)) steps))

(defn get-step-value
  "The value of an attribute in one of the steps. A step that doesn't exist is
  the drawn layer."
  [steps at attr]
  (get (find-step steps at) attr (get neutral-values attr)))

(defn- update-step
  "The steps and the values that are the same as the drawn layer are not kept,
  but there is always one step."
  [steps at attr value]
  (let [step   (or (find-step steps at) {:at at})
        step   (if (== value (get neutral-values attr))
                 (dissoc step attr)
                 (assoc step attr value))
        others (d/removev #(== at (:at %)) steps)]
    (if (and (= [:at] (keys step)) (seq others) (contains? #{0 1} at))
      others
      (into [] (sort-by :at (conj others step))))))

(defn set-step-value
  "Change one value of the steps of a target."
  [motion shape-id at attr value]
  (update motion :targets
          (fn [targets]
            (mapv #(cond-> %
                     (= shape-id (:shape %))
                     (update :steps update-step at attr value))
                  targets))))

(defn update-look
  "Change how a target is painted. Without any attribute there is no look."
  [motion shape-id f & args]
  (update motion :targets
          (fn [targets]
            (mapv (fn [target]
                    (if (= shape-id (:shape target))
                      (let [look (d/without-nils (apply f (:look target) args))]
                        (if (seq look)
                          (assoc target :look look)
                          (dissoc target :look)))
                      target))
                  targets))))

(defn set-split
  "Divide the text of a target, or leave it in one piece without `split`."
  [motion shape-id split]
  (update motion :targets
          (fn [targets]
            (mapv #(cond
                     (not= shape-id (:shape %)) %
                     (some? split)              (assoc % :split split)
                     :else                      (dissoc % :split))
                  targets))))

(defn add-target
  [motion shape-id]
  (cond-> motion
    (not-any? #(= shape-id (:shape %)) (:targets motion))
    (update :targets conj (default-target (:trigger motion) shape-id))))

(defn remove-target
  "The last target stays: a motion that moves nothing has to be removed."
  [motion shape-id]
  (cond-> motion
    (next (:targets motion))
    (update :targets #(d/removev (comp #{shape-id} :shape) %))))

(defn- update-targets
  "Replace the layer of each target with what `f` gives for it. The targets, and
  then the motions, that end without a layer are removed."
  [motions f]
  (into []
        (keep (fn [motion]
                (let [targets (into []
                                    (keep (fn [target]
                                            (when-let [id (f (:shape target))]
                                              (assoc target :shape id))))
                                    (:targets motion))]
                  (when (seq targets)
                    (assoc motion :targets targets)))))
        motions))

(defn remap-targets
  "Point the targets to the new layers of a copy. The ones that were not copied
  stay only if `keep?` is true for them."
  [motions ids-map keep?]
  (update-targets motions #(or (get ids-map %) (when (keep? %) %))))

(defn remove-targets
  "Remove the targets whose layer is in the set `ids`."
  [motions ids]
  (update-targets motions #(when-not (contains? ids %) %)))

(defn targets-any?
  "Check if any of the layers of the set `ids` is a target."
  [motions ids]
  (boolean (some (fn [motion]
                   (some #(contains? ids (:shape %)) (:targets motion)))
                 motions)))

(defn update-motions
  "Update the motions of a layer. A layer without them doesn't have the attr."
  [shape f & args]
  (if-let [motions (:motions shape)]
    (let [motions (apply f motions args)]
      (if (seq motions)
        (assoc shape :motions motions)
        (dissoc shape :motions)))
    shape))

(defn uses-motions?
  "Check if any of the layers has motions."
  [objects]
  (boolean (some #(seq (:motions %)) (vals objects))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; PLAY
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn complete-steps
  "The steps with all their values, and with the two ends."
  [steps]
  (let [steps (mapv #(merge neutral-values %) steps)]
    (cond-> steps
      (not (zero? (:at (first steps))))
      (->> (into [(assoc neutral-values :at 0)]))

      (not (== 1 (:at (peek steps))))
      (conj (assoc neutral-values :at 1)))))

(defn interpolate
  "The values between two of them, being `t` 0 the first and 1 the second. The
  easings can go out of that range."
  [from to t]
  (reduce-kv (fn [result k neutral]
               (let [a (get from k neutral)
                     b (get to k neutral)]
                 (assoc result k (+ a (* t (- b a))))))
             {}
             neutral-values))

(defn target-delay
  "Milliseconds that the target in that position waits."
  [motion index]
  (+ (:delay motion)
     (* index (get motion :stagger 0))))

(defn total-duration
  "The milliseconds until all the layers are still, or until they repeat."
  [{:keys [duration easing targets] :as motion}]
  (+ (target-delay motion (dec (count targets)))
     (ctse/play-duration duration easing)))

(defn sample
  "The values of the steps for a progress, that is 0 at the start and 1 at the
  end. The curves can go out of there: then the layer goes on with the way of the
  nearest two steps, but it's never turned over nor more than opaque."
  [steps progress]
  (let [steps    (complete-steps steps)
        [a b]    (or (d/seek (fn [[_ b]] (<= progress (:at b)))
                             (partition 2 1 steps))
                     (take-last 2 steps))]
    (-> (interpolate a b (/ (- progress (:at a))
                            (- (:at b) (:at a))))
        (update :scale max 0)
        (update :opacity #(-> % (max 0) (min 1))))))

(def ^:private max-overshoot
  "How far a drag can go out of its way, in parts of it."
  0.15)

(defn- rubber
  [distance]
  (* max-overshoot (- 1 (ctse/exp (- (/ distance max-overshoot))))))

(defn drag-progress
  "The progress for the part of the way that the pointer did. Out of the ends the
  layer goes slower, as if something was holding it."
  [value]
  (cond
    (neg? value) (- (rubber (- value)))
    (> value 1)  (+ 1 (rubber (- value 1)))
    :else        value))

(defn- ln
  [value]
  #?(:clj  (Math/log value)
     :cljs (js/Math.log value)))

(defn drag-value
  "The part of the way for a progress: the opposite of `drag-progress`. A spring
  can be further than what the pointer can do."
  [progress]
  (let [stretch (fn [distance]
                  (- (* max-overshoot
                        (ln (- 1 (/ (min distance (* 0.99 max-overshoot)) max-overshoot))))))]
    (cond
      (neg? progress) (- (stretch (- progress)))
      (> progress 1)  (+ 1 (stretch (- progress 1)))
      :else           progress)))

(def ^:private velocity-time
  "Milliseconds. The velocity of a release is the one of its last moments."
  100)

(defn release-velocity
  "The velocity, in ways per second, for the places where the drag was: pairs of
  a time in milliseconds and a progress, from the first to the last."
  [places time]
  (let [recent       (drop-while (fn [[at _]] (< at (- time velocity-time))) places)
        [start from] (first recent)
        [_ to]       (last recent)]
    (if (and (some? start) (< start time))
      (/ (* 1000 (- to from)) (- time start))
      0)))

(defn settle-progress
  "Where a released drag is some milliseconds later, being the velocity in ways
  per second."
  [{:keys [duration easing]} from to velocity elapsed]
  (if (pos? duration)
    (ctse/spring-position (:bounce easing) from to
                          (* velocity (/ duration 1000))
                          (/ elapsed duration))
    to))

(def ^:private prediction-time
  "Seconds. What is released goes where it would be after this time."
  0.2)

(defn release-progress
  "Where a drag ends. The velocity is in ways per second."
  [{:keys [release snaps]} progress velocity]
  (let [predicted (+ progress (* velocity prediction-time))]
    (cond
      (seq snaps)       (apply min-key #(mth/abs (- predicted %)) snaps)
      (= :stay release) (if (>= predicted 0.5) 1 0)
      :else             0)))

(defn- gesture-value
  "The part of the way in a moment of a gesture."
  [{:keys [distance]} gesture at]
  (let [[start end] (or (d/seek (fn [[_ end]] (<= at (:t end)))
                                (partition 2 1 gesture))
                        (repeat 2 (last gesture)))
        length      (- (:t end) (:t start))
        part        (if (pos? length) (-> (/ (- at (:t start)) length) (max 0) (min 1)) 1)]
    (/ (+ (:distance start) (* part (- (:distance end) (:distance start))))
       distance)))

(defn gesture-progress
  "The progress of a drag for a moment of a gesture, that is a list with the
  pixels that the pointer did in each time. The last one is the release."
  [{:keys [drag] :as motion} gesture at]
  (let [gesture  (into [{:t 0 :distance 0}] gesture)
        end      (:t (peek gesture))
        progress #(drag-progress (gesture-value drag gesture %))]
    (if (<= at end)
      (progress at)
      (let [start    (max 0 (- end velocity-time))
            from     (progress end)
            velocity (release-velocity [[start (progress start)] [end from]] end)]
        (settle-progress motion from (release-progress drag from velocity) velocity (- at end))))))

(def ^:private max-copies 8)

(defn marquee-layout
  "How far the content of a board goes in each turn of a marquee, and where its
  copies have to be so there is never a hole, being 0 the one that was drawn.
  The copies are limited, so if the content is too small the gap grows."
  [{:keys [direction gap]} board content]
  (let [[start size]   (if (contains? #{:left :right} direction)
                         [:x :width]
                         [:y :height])
        length         (get content size)
        board-start    (get board start)
        board-size     (get board size)
        ;; From the start of the content to each side of the board
        before         (- board-start (get content start))
        after          (+ before board-size)
        distance       (max 1
                            (+ length gap)
                            (/ board-size (- max-copies 3)))
        first-copy     (-> (/ (- before length) distance) (mth/floor) (inc) (min 0))
        last-copy      (-> (/ after distance) (mth/ceil) (max 1))]
    {:distance distance
     :copies (->> (range first-copy (inc last-copy))
                  ;; The drawn one is the first, and then the nearest
                  (sort-by abs)
                  (take max-copies)
                  (mapv #(* % distance)))}))

(defn apply-look
  "The layer painted with the look of a motion."
  [shape look]
  (if (= :text (:type shape))
    (if-let [fills (:fills look)]
      (d/update-when shape :position-data (partial mapv #(assoc % :fills fills)))
      shape)
    (merge shape look)))

(defn origin-point
  "The point of the layer that doesn't move when it's scaled or rotated."
  [selrect origin]
  (let [{:keys [x y width height]} selrect]
    {:x (+ x (case origin
               :left 0
               :right width
               (/ width 2)))
     :y (+ y (case origin
               :top 0
               :bottom height
               (/ height 2)))}))

(defn values->transform
  "The css transform for the values. The functions and their order are always the
  same, so the browser can animate from any of them to any other. The origin is
  part of it, because the `transform-origin` of the svg elements is not reliable."
  [{:keys [x y scale rotate]} center]
  (let [cx (:x center)
        cy (:y center)]
    (dm/str "translate(" (+ cx x) "px, " (+ cy y) "px)"
            " rotate(" rotate "deg)"
            " scale(" scale ")"
            " translate(" (- cx) "px, " (- cy) "px)")))
