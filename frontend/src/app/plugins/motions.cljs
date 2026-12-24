;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.plugins.motions
  "The motions of the layers for the plugins: plain objects, that are read and
  written all at once."
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.common.files.helpers :as cfh]
   [app.common.json :as json]
   [app.common.math :as mth]
   [app.common.schema :as sm]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.motion :as ctsm]
   [app.common.uuid :as uuid]
   [app.main.data.persistence :as dwp]
   [app.main.data.workspace.motions :as dwm]
   [app.main.data.workspace.shapes :as dwsh]
   [app.main.repo :as rp]
   [app.main.store :as st]
   [app.plugins.register :as r]
   [app.plugins.system-events :as se]
   [app.plugins.utils :as u]
   [app.util.code-gen.json-motion :as json-motion]
   [app.util.http :as http]
   [app.util.object :as obj]
   [beicon.v2.core :as rx]
   [cuerdas.core :as str]))

(defn format-motion
  [motion]
  (json/->js motion))

(defn format-motions
  [motions]
  (json/->js (or motions [])))

(def ^:private default-shadow
  {:id nil
   :style :drop-shadow
   :offset-x 0
   :offset-y 4
   :blur 4
   :spread 0
   :hidden false})

(def ^:private decode-motions
  (sm/decode-fn ctsm/schema:motions (sm/json-transformer)))

(defn- complete-shadows
  "The targets with the usual values for what their shadows don't say."
  [targets]
  (if (and (vector? targets) (every? map? targets))
    (mapv (fn [target]
            (if (vector? (dm/get-in target [:look :shadow]))
              (update-in target [:look :shadow]
                         (partial mapv #(cond->> % (map? %) (merge default-shadow))))
              target))
          targets)
    targets))

(defn parse-motions
  "The motions of a plugin, that can leave out what has a usual value."
  [value]
  (when (or (nil? value) (array? value))
    (->> (json/->clj value)
         (mapv (fn [motion]
                 (if (map? motion)
                   (-> (d/without-nils motion)
                       (update :trigger #(cond-> % (string? %) keyword))
                       (ctsm/complete-motion)
                       (d/update-when :targets complete-shadows)
                       (update :id #(or % (uuid/next))))
                   motion)))
         (decode-motions))))

(defn- get-root-id
  "The outermost board of a layer, or itself."
  [objects shape-id]
  (->> (cfh/get-parent-ids objects shape-id)
       (cons shape-id)
       (remove uuid/zero?)
       (last)))

(defn get-problem
  "What is wrong in the motions of a layer, or nil."
  [objects shape-id motions]
  (let [explain (sm/explain ctsm/schema:motions motions)
        root-id (get-root-id objects shape-id)]
    (if (some? explain)
      (or (u/error-messages explain) "The motions are not valid")
      (some (fn [[index target-id]]
              (let [target (get objects target-id)
                    place  (dm/str "Field " index ".targets: ")]
                (cond
                  (nil? target)
                  (dm/str place "there is no layer with the id " target-id)

                  (cfh/svg-raw-shape? target)
                  (dm/str place "the elements of an imported svg can't move")

                  (not= root-id (get-root-id objects target-id))
                  (dm/str place "the layer " target-id " is not in the same board"))))
            (for [[index motion] (d/enumerate motions)
                  target         (:targets motion)]
              [index (:shape target)])))))

(defn- get-access-problem
  [plugin-id page-id]
  (cond
    (not (r/check-permission plugin-id "content:write"))
    "Plugin doesn't have 'content:write' permission"

    (not (u/page-active? page-id))
    "Cannot modify a page that is not currently active"))

(defn commit-motions
  [plugin-id ^js self value]
  (let [shape-id (obj/get self "$id")
        page-id  (obj/get self "$page")
        objects  (u/locate-objects (obj/get self "$file") page-id)
        motions  (parse-motions value)
        problem  (or (get-access-problem plugin-id page-id)
                     (if (nil? motions)
                       "It has to be a list of motions, or null"
                       (get-problem objects shape-id motions)))]
    (if (some? problem)
      (u/not-valid plugin-id :motions problem)
      (st/emit! (dwsh/update-shapes [shape-id]
                                    #(if (seq motions)
                                       (assoc % :motions motions)
                                       (dissoc % :motions)))
                (se/event plugin-id "set-motions")))))

(def ^:private preset-options
  #{:duration :delay :stagger :easing :bounce})

(defn- get-preset-problem
  [shape preset-id options]
  (cond
    (not (contains? (set ctsm/preset-ids) preset-id))
    (dm/str "The preset has to be one of: " (str/join ", " (map d/name ctsm/preset-ids)))

    (not (ctsm/can-have-preset? preset-id shape))
    (dm/str "The preset " (d/name preset-id) " is only for "
            (if (= :marquee preset-id) "boards" "texts"))

    (>= (count (:motions shape)) ctsm/max-motions)
    (dm/str "A layer can't have more than " ctsm/max-motions " motions")

    (not (every? preset-options (keys options)))
    (dm/str "The options can only be: " (str/join ", " (sort (map d/name preset-options))))))

(defn add-preset
  "Add one of the effects of the editor. Returns its motion."
  [plugin-id file-id page-id shape-id preset options]
  (u/check-shape-located file-id page-id shape-id)
  (let [objects   (u/locate-objects file-id page-id)
        shape     (get objects shape-id)
        preset-id (keyword preset)
        options   (d/without-nils (json/->clj options))
        problem   (or (get-access-problem plugin-id page-id)
                      (get-preset-problem shape preset-id options))]
    (if (some? problem)
      (u/not-valid plugin-id :addMotionPreset problem)
      (let [{:keys [bounce]} options
            motion  (-> (dwm/make-preset objects shape preset-id)
                        (merge (dissoc options :bounce))
                        (cond-> (some? bounce)
                          (assoc :easing (ctse/spring bounce))))
            motions (decode-motions [motion])
            problem (get-problem objects shape-id motions)]
        (if (some? problem)
          (u/not-valid plugin-id :addMotionPreset problem)
          (do
            (st/emit! (dwsh/update-shapes [shape-id] #(update % :motions ctsm/add-motion (first motions)))
                      (se/event plugin-id "add-motion-preset"))
            (format-motion (first motions))))))))

(def ^:private max-moments 8)

(def ^:private max-places 100)

(defn- by-progress?
  "Check if the moments are the part of the way, because the motion has no time."
  [{:keys [trigger]} gesture]
  (or (= :scroll trigger)
      (and (= :drag trigger) (nil? gesture))))

(defn- valid-gesture?
  [gesture]
  (and (sequential? gesture)
       (<= 1 (count gesture) max-places)
       (every? (fn [{:keys [t distance]}]
                 (and (number? t) (<= 0 t 60000) (number? distance)))
               gesture)
       (apply < (map :t gesture))))

(defn get-moments
  "The usual moments: more at the start, that is when things move the most. The
  ones of a gesture are more after the release."
  [motion gesture]
  (let [duration (ctsm/total-duration motion)
        end      (:t (last gesture) 0)
        moments  (cond
                   (some? gesture)            (into [0 (/ end 2)]
                                                    (map #(+ end (* duration %)))
                                                    [0 0.1 0.25 0.5 1])
                   (by-progress? motion nil)  nil
                   :else                      (map #(* duration %) [0 0.1 0.25 0.45 0.7 1]))]
    (if (some? moments)
      (into [] (comp (map mth/round) (distinct)) moments)
      [0 0.25 0.5 0.75 1])))

(defn- valid-moment?
  [motion gesture value]
  (and (number? value)
       (<= 0 value (if (by-progress? motion gesture) 1 60000))))

(defn- get-export-problem
  [plugin-id board motion motion-id moments gesture]
  (cond
    (not (r/check-permission plugin-id "content:read"))
    "Plugin doesn't have 'content:read' permission"

    (nil? motion)
    (dm/str "The shape doesn't have the motion " motion-id)

    (not (cfh/frame-shape? board))
    "The shape has to be in a board"

    (and (some? gesture) (not= :drag (:trigger motion)))
    "Only a drag has a gesture"

    (and (some? gesture) (not (valid-gesture? gesture)))
    (dm/str "The gesture has from 1 to " max-places
            " places with their `t`, each one later than the other, and their `distance`")

    (not (<= 1 (count moments) max-moments))
    (dm/str "There have to be from 1 to " max-moments " moments")

    (not (every? #(valid-moment? motion gesture %) moments))
    (if (by-progress? motion gesture)
      "The moments of a scroll, and of a drag without a gesture, go from 0 to 1"
      "The moments are milliseconds, from 0 to 60000")))

(defn export-motion
  "Pictures of a motion in some moments. They are of the preview, that reads the
  saved file, so what is pending has to be saved before."
  [plugin-id file-id page-id shape-id options]
  (u/check-shape-located file-id page-id shape-id)
  (let [objects   (u/locate-objects file-id page-id)
        shape     (get objects shape-id)
        {:keys [motion-id moments reduced-motion gesture]} (json/->clj options)
        motion    (if (some? motion-id)
                    (d/seek #(= motion-id (dm/str (:id %))) (:motions shape))
                    (first (:motions shape)))
        moments   (or moments (when (some? motion)
                                (get-moments motion (when (valid-gesture? gesture) gesture))))
        board     (get objects (get-root-id objects shape-id))
        problem   (get-export-problem plugin-id board motion motion-id moments gesture)]
    (js/Promise.
     (fn [resolve reject]
       (if (some? problem)
         (u/reject-not-valid reject :exportMotion problem)
         (do
           (st/emit! ::dwp/force-persist)
           (->> (rx/concat
                 (->> (dwp/wait-persisted 5000)
                      (rx/ignore))
                 (rp/cmd! :export {:cmd :export-motion
                                   :wait true
                                   :profile-id (:profile-id @st/state)
                                   :file-id file-id
                                   :page-id page-id
                                   :board-id (:id board)
                                   :motion-id (:id motion)
                                   :name (:name shape)
                                   :width (dm/get-in board [:selrect :width])
                                   :height (dm/get-in board [:selrect :height])
                                   :moments (vec moments)
                                   :gesture (some->> gesture (mapv #(select-keys % [:t :distance])))
                                   :reduced-motion (true? reduced-motion)}))
                (rx/mapcat (fn [{:keys [uri motion]}]
                             (->> (http/send! {:method :get
                                               :uri uri
                                               :response-type :blob
                                               :omit-default-headers true})
                                  (rx/mapcat #(.arrayBuffer ^js (:body %)))
                                  (rx/map #(doto (json/->js motion)
                                             (obj/set! "image" (js/Uint8Array. %)))))))
                (rx/tap #(st/emit! (se/event plugin-id "export-motion")))
                (rx/subs! resolve reject))))))))

(defn get-spec
  "The motions of the shape and of what is inside of it, or nil."
  [plugin-id file-id page-id shape-id]
  (u/check-shape-located file-id page-id shape-id)
  (if (r/check-permission plugin-id "content:read")
    (let [objects (u/locate-objects file-id page-id)]
      (some-> (json-motion/get-motion-data objects (cfh/get-children-with-self objects shape-id))
              (json/->js)))
    (u/not-valid plugin-id :getMotionSpec "Plugin doesn't have 'content:read' permission")))
