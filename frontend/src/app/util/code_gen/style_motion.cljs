;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.util.code-gen.style-motion
  "The css of the motions that the browser plays by itself: the ones of the pointer
  and the loops."
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.common.files.helpers :as cfh]
   [app.common.math :as mth]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.motion :as ctsm]
   [app.main.ui.shapes.text.styles :as sts]
   [app.util.code-gen.common :as cgc]
   [app.util.code-gen.motion :as cgm]
   [app.util.code-gen.style-css :as css]
   [cuerdas.core :as str]))

(defn- format-rule
  [selector properties]
  (dm/str selector " {\n"
          (str/join "\n" (map (fn [[k v]] (dm/str "  " (d/name k) ": " v ";")) properties))
          "\n}"))

(defn- indent
  [text]
  (->> (str/lines text)
       (map #(dm/str "  " %))
       (str/join "\n")))

(defn- token->variable
  [token-name]
  (dm/str "--" (str/replace token-name #"[^a-zA-Z0-9_-]+" "-")))

(defn- get-value
  "The value of an attribute, that can be changed with the variable of its token."
  [motion attr value]
  (if-let [token-name (dm/get-in motion [:tokens attr])]
    (dm/str "var(" (token->variable token-name) ", " value ")")
    value))

(defn- get-duration
  "The time of a spring is not the one of its token, that is in the note."
  [{:keys [duration easing] :as motion}]
  (if (ctse/spring? easing)
    (dm/str (ctse/play-duration duration easing) "ms")
    (get-value motion :duration (dm/str duration "ms"))))

(defn- get-easing
  [motion]
  (get-value motion :easing (ctse/easing->css (:easing motion))))

(defn- get-delay
  [{:keys [motion index]}]
  (dm/str (ctsm/target-delay motion index) "ms"))

;; --- Hover and press

(def ^:private look-properties
  "The ones that the look can change, with the value that removes them."
  {:background "none"
   :border "none"
   :border-start-start-radius "0"
   :border-start-end-radius "0"
   :border-end-end-radius "0"
   :border-end-start-radius "0"
   :box-shadow "none"})

(defn- text-color
  [shape fills]
  (unchecked-get (sts/generate-text-styles shape {:fills fills}) "color"))

(defn- can-export-look?
  "The layers that are drawn with a svg have their paint inside of it, and the
  gradients of the texts need more than a color."
  [objects {:keys [target shape]}]
  (let [look (:look target)]
    (or (nil? look)
        (and (not (cgc/svg-markup? shape))
             (not (cgc/has-wrapper? objects shape))
             (if (cfh/text-shape? shape)
               (some? (-> look :fills first :fill-color))
               (not (cgc/svg-markup? (ctsm/apply-look shape look))))))))

(defn- get-look-properties
  [objects options {:keys [target shape] :as track}]
  (let [look (:look target)]
    (when (and (some? look)
               (can-export-look? objects track)
               (not (cfh/text-shape? shape)))
      (let [painted (ctsm/apply-look shape look)
            value   (fn [shape property]
                      (some-> (css/shape->css-property shape objects property options)
                              (css/format-css-value options)))]
        (into []
              (keep (fn [[property empty-value]]
                      (let [current (value shape property)
                            other   (value painted property)]
                        (when (not= current other)
                          [property (d/nilv other empty-value)]))))
              look-properties)))))

(def ^:private bounce-properties
  "The only ones that can go past their end."
  #{:translate :rotate :scale})

(defn- join-transition
  [motion properties delay]
  (let [get-timing (fn [property]
                     (let [motion (cond-> motion
                                    (not (contains? bounce-properties property))
                                    (update :easing ctse/without-bounce))]
                       (dm/str (get-duration motion) " " (get-easing motion) " " delay)))]
    [:transition (->> properties
                      (map first)
                      (map #(dm/str (d/name %) " " (get-timing %)))
                      (str/join ", "))]))

(defn- without-spring
  "The motion for the browsers that don't know the `linear` function."
  [motion]
  (dissoc (assoc motion :easing :ease-out) :tokens))

(defn- get-transitions
  "The properties for a transition. A browser forgets the ones that it doesn't
  understand, so before a spring there is another curve."
  [{:keys [motion]} properties delay]
  (cond->> [(join-transition motion properties delay)]
    (ctse/spring? (:easing motion))
    (cons (join-transition (without-spring motion) properties delay))))

(defn- state-selector
  [objects {:keys [owner shape] :as track} state]
  (cond
    (= (:id owner) (:id shape))
    (dm/str (cgm/selector objects owner) state)

    (cgm/inside? objects track)
    (dm/str (cgm/selector objects owner) state " " (cgm/selector objects shape))

    :else
    (dm/str (cgm/selector objects shape) "." (cgm/state-class track))))

(defn- get-end
  [{:keys [target]}]
  (peek (ctsm/complete-steps (:steps target))))

(defn- get-start
  [{:keys [target]}]
  (first (ctsm/complete-steps (:steps target))))

(defn- text-look
  [objects {:keys [target shape] :as track}]
  (when (and (:look target)
             (cfh/text-shape? shape)
             (can-export-look? objects track))
    (text-color shape (-> target :look :fills))))

(defn- generate-states
  "The rules of a layer that moves with the pointer: how it is, and what changes
  with each one of its motions."
  [objects options [_ tracks]]
  (let [tracks  (sort-by #(if (= :press (-> % :motion :trigger)) 1 0) tracks)
        shape   (:shape (first tracks))
        base    (cgm/base-opacity objects shape)
        place   (cgm/selector objects shape)
        changed (cgm/changed-values (mapcat (juxt get-start get-end) tracks))
        ;; It can wait in a place that is not the one where it was drawn
        waiting (d/seek #(seq (cgm/changed-values [%])) (map get-start tracks))
        origin  (some #(cgm/get-origin (:motion %)) tracks)
        states  (mapv (fn [track]
                        {:track track
                         :color (text-look objects track)
                         :properties (into (cgm/values->properties base changed (get-end track))
                                           (get-look-properties objects options track))})
                      tracks)
        ;; What any of them changes comes back too
        all     (->> (mapcat :properties states)
                     (map #(vector (first %)))
                     (distinct))

        make-rules
        (fn [state {:keys [track color properties]}]
          (let [selector (state-selector objects track state)
                delay    (get-delay track)]
            (cond-> []
              (seq properties)
              (conj (format-rule selector
                                 (into properties (get-transitions track properties delay))))
              (some? color)
              (conj (format-rule (dm/str selector " .text-node")
                                 (into [[:color color]]
                                       (get-transitions track [[:color]] delay)))))))

        get-rules
        (fn [trigger inside? state]
          (->> states
               (filter #(and (= trigger (-> % :track :motion :trigger))
                             (= inside? (cgm/inside? objects (:track %)))))
               (mapcat #(make-rules state %))))

        hovers (get-rules :hover true ":hover")]
    (concat
     (when (seq all)
       [(format-rule place
                     (cond-> []
                       (some? waiting) (into (cgm/values->properties base changed waiting))
                       (some? origin)  (conj [:transform-origin origin])
                       :always         (into (get-transitions (first tracks) all "0ms"))))])
     (when (some :color states)
       [(format-rule (dm/str place " .text-node")
                     (get-transitions (first tracks) [[:color]] "0ms"))])
     ;; A touch screen would leave it as if the finger was still there
     (when (seq hovers)
       [(dm/str "@media (hover: hover) {\n"
                (indent (str/join "\n\n" hovers))
                "\n}")])
     (get-rules :hover true ":focus-visible")
     (get-rules :hover false nil)
     (get-rules :press true ":active")
     (get-rules :press false nil))))

;; --- Loops

(defn- keyframes-name
  [{:keys [motion index]}]
  (dm/str "motion-" (subs (dm/str (:id motion)) 24 36) "-" index))

(def ^:private baked-steps
  "The frames of a curve that is written in the keyframes."
  60)

(defn- baked?
  "Check if the curve has to be in the keyframes. The css starts it again in each
  one of them, and here it goes from the first to the last."
  [{:keys [motion target]}]
  (and (< 2 (count (ctsm/complete-steps (:steps target))))
       (not= :linear (:easing motion))))

(defn- get-loop-steps
  [{:keys [motion target] :as track}]
  (if (baked? track)
    (mapv (fn [index]
            (let [at (/ index baked-steps)]
              (assoc (ctsm/sample (:steps target) (ctse/easing-value (:easing motion) at))
                     :at at)))
          (range (inc baked-steps)))
    (ctsm/complete-steps (:steps target))))

(defn- get-animation
  [{:keys [motion] :as track}]
  (dm/str (get-duration motion) " "
          (if (baked? track) "linear" (get-easing motion)) " "
          (get-delay track) " "
          "infinite "
          (d/name (get motion :direction :normal)) " "
          "backwards "
          (keyframes-name track)))

(defn- generate-loops
  [objects [_ tracks]]
  (let [shape  (:shape (first tracks))
        base   (cgm/base-opacity objects shape)
        origin (some #(cgm/get-origin (:motion %)) tracks)]
    (conj
     (mapv (fn [{:keys [target] :as track}]
             (let [steps   (get-loop-steps track)
                   changed (cgm/changed-values (ctsm/complete-steps (:steps target)))]
               (dm/str "@keyframes " (keyframes-name track) " {\n"
                       (->> steps
                            (map (fn [{:keys [at] :as step}]
                                   (indent (format-rule (dm/str (mth/precision (* 100 at) 2) "%")
                                                        (cgm/values->properties base changed step)))))
                            (str/join "\n"))
                       "\n}")))
           tracks)
     (format-rule (cgm/selector objects shape)
                  (cond-> []
                    (some? origin)
                    (conj [:transform-origin origin])

                    (some #(and (ctse/spring? (-> % :motion :easing)) (not (baked? %))) tracks)
                    (conj [:animation (->> tracks
                                           (map #(update % :motion without-spring))
                                           (map get-animation)
                                           (str/join ", "))])

                    :always
                    (conj [:animation (str/join ", " (map get-animation tracks))]))))))

;; --- All

(defn- get-note
  "What is not here, and where it is."
  [objects {:keys [owner motion target shape moves?] :as track}]
  (let [kind (cgm/script-kind objects track)
        what (cond
               (= kind :marquee)     "marquee"
               (some? (:split target)) "split text"
               (= kind :appear)      "moves when it appears"
               (= kind :scroll)      "moves with the scroll"
               (= kind :drag)        "moves with a drag"
               (= kind :state)       (dm/str "moved by " (:name owner)))
        fixed (cond
                (and (ctse/spring? (:easing motion))
                     (dm/get-in motion [:tokens :duration]))
                (dm/get-in motion [:tokens :duration])

                (and (cgm/css-loop? track)
                     (baked? track)
                     (dm/get-in motion [:tokens :easing]))
                (dm/get-in motion [:tokens :easing]))]
    (cond
      (not moves?)
      (dm/str (:name shape) ": moved by " (:name owner) ", but it's not in this code")

      (some? kind)
      (dm/str (:name shape) ": " what ", see the JS tab")

      (and (cgm/state? track) (not (can-export-look? objects track)))
      (dm/str (:name shape) ": its other look can't be written in CSS")

      (some? fixed)
      (dm/str (:name shape) ": it doesn't follow the token " fixed ", copy it again if it changes"))))

(defn generate-style
  "The rules of all the motions, or nil if there is none."
  [objects shapes options]
  (let [tracks (cgm/get-tracks objects shapes)
        states (->> tracks
                    (filter cgm/state?)
                    (group-by #(-> % :shape :id)))
        loops  (->> tracks
                    (filter cgm/css-loop?)
                    (group-by #(-> % :shape :id)))
        notes  (->> tracks
                    (keep #(get-note objects %))
                    (distinct)
                    ;; A name could close the comment
                    (map #(dm/str "/* " (str/replace % "*/" "") " */")))
        moved  (->> (concat states loops)
                    (map (fn [[_ tracks]] (cgm/selector objects (:shape (first tracks)))))
                    (distinct))]
    (when (seq tracks)
      (str/join "\n\n"
                (concat
                 ["/* Motions */"]
                 (when (seq notes) [(str/join "\n" notes)])
                 (mapcat #(generate-states objects options %) states)
                 (mapcat #(generate-loops objects %) loops)
                 (when (seq moved)
                   [(dm/str "@media (prefers-reduced-motion: reduce) {\n"
                            (indent (format-rule (str/join ",\n" (mapcat #(vector % (dm/str % " .text-node")) moved))
                                                 [[:animation "none !important"]
                                                  [:transition "none !important"]]))
                            "\n}")]))))))
