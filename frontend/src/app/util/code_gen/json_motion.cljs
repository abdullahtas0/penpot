;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.util.code-gen.json-motion
  "The motions as data, for the platforms that are not a browser. It has the same
  names as the model, and the ids of the motions and of the layers, so who reads
  it can ask about them."
  (:require
   [app.common.data :as d]
   [app.common.files.helpers :as cfh]
   [app.common.json :as json]
   [app.common.types.shape.smart-animate :as ctsa]))

(def ^:private version 1)

(def ^:private motion-attrs
  [:id :trigger :duration :delay :stagger :easing :tokens :origin :amount :repeat
   :range :direction :drag :haptic])

(defn- get-name
  "Two motions of the same layer can have the same trigger, so from the second
  one the name has a number."
  [owner trigger position]
  (cond-> (str (:name owner) " " (name trigger))
    (pos? position) (str " " (inc position))))

(defn- format-target
  [objects {:keys [shape steps]}]
  {:id    shape
   :layer (get-in objects [shape :name])
   :steps steps})

(defn- get-features
  "What the other platforms can't take from the motion."
  [objects owner {:keys [marquee targets]}]
  (concat
   (when (some? marquee)
     [{:id (:id owner) :layer (:name owner) :feature :marquee}])
   (for [{:keys [shape] :as target} targets
         feature                    [:look :split]
         :when                      (some? (get target feature))]
     {:id shape :layer (get-in objects [shape :name]) :feature feature})))

(defn- format-motion
  [objects owner position motion]
  ;; A target can be a layer that somebody removed
  (let [targets     (filterv #(contains? objects (:shape %)) (:targets motion))
        unsupported (get-features objects owner (assoc motion :targets targets))]
    (when (seq targets)
      (-> (select-keys motion motion-attrs)
          (d/without-nils)
          (assoc :name (get-name owner (:trigger motion) position)
                 :owner-id (:id owner)
                 :owner (:name owner)
                 :targets (mapv #(format-target objects %) targets))
          (cond-> (seq unsupported)
            (assoc :unsupported (vec unsupported)))))))

(defn- format-motions
  [objects owner]
  (loop [motions (seq (:motions owner))
         counts  {}
         result  []]
    (if-let [{:keys [trigger] :as motion} (first motions)]
      (let [formatted (format-motion objects owner (get counts trigger 0) motion)]
        (recur (next motions)
               (cond-> counts (some? formatted) (update trigger (fnil inc 0)))
               (cond-> result (some? formatted) (conj formatted))))
      result)))

(defn- get-shared
  "The layers that go from one board to the other, without the boards."
  [objects orig-id dest-id]
  (rest (:pairs (ctsa/match-shapes objects orig-id dest-id))))

(defn- format-transition
  [objects shape {:keys [event-type destination animation]}]
  (let [orig (cfh/get-root-frame objects (:id shape))
        dest (get objects destination)]
    (when (and (some? orig)
               (some? dest)
               (not= (:id orig) (:id dest)))
      (let [shared (get-shared objects (:id orig) (:id dest))]
        {:from-id    (:id orig)
         :from       (:name orig)
         :to-id      (:id dest)
         :to         (:name dest)
         :trigger-id (:id shape)
         :trigger    event-type
         :duration   (:duration animation)
         :easing     (:easing animation)
         :shared     (mapv #(get-in objects [(:orig %) :name]) shared)
         :shared-ids (mapv (juxt :orig :dest) shared)}))))

(defn- format-transitions
  [objects shape]
  (->> (:interactions shape)
       (filter #(= :smart-animate (get-in % [:animation :animation-type])))
       (keep #(format-transition objects shape %))))

(defn get-motion-data
  "The motions and the transitions of the shapes, or nil if there is none."
  [objects shapes]
  (let [shapes      (remove :hidden shapes)
        motions     (into [] (mapcat #(format-motions objects %)) shapes)
        transitions (into [] (mapcat #(format-transitions objects %)) shapes)]
    (when (or (seq motions) (seq transitions))
      {:version version
       :motions motions
       :transitions transitions})))

(defn generate-motion-json
  [objects shapes]
  (some-> (get-motion-data objects shapes)
          (json/encode :indent 2)))
