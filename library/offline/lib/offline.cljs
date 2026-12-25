;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns lib.offline
  "Renders what a build context holds, with the headless render-wasm and no
  server: the offline counterpart of the exporter's `app.wasm.render`. The
  host passes `loadFont`, so where the TTF bytes come from stays outside."
  (:require
   [app.common.data :as d]
   [app.common.files.builder :as fb]
   [app.common.fonts :as cfnt]
   [app.common.geom.matrix :as gmt]
   [app.common.geom.point :as gpt]
   [app.common.geom.rect :as grc]
   [app.common.geom.shapes.common :as gco]
   [app.common.json :as json]
   [app.common.render-wasm.helpers :as h]
   [app.common.render-wasm.mem :as mem]
   [app.common.render-wasm.wasm :as wasm-bridge]
   [app.common.types.path :as path]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.images :as images]
   [app.common.types.shape.motion :as ctsm]
   [app.common.uuid :as uuid]
   [app.wasm :as wasm]
   [app.wasm.serialize :as serialize]
   [clojure.walk :as walk]
   [promesa.core :as p]))

(defn init
  "Loads the engine from `dir` (render-wasm.js and render-wasm.wasm)."
  [dir]
  (p/fmap (constantly true) (wasm/init! 1920 1080 dir)))

(defn- scene-of
  [state file-id page-id]
  (let [file-id (if file-id (uuid/parse file-id) (first (keys (::fb/files state))))
        data    (get-in state [::fb/files file-id :data])
        page-id (if page-id (uuid/parse page-id) (first (:pages data)))]
    (or (get-in data [:pages-index page-id :objects])
        (throw (js/Error. "page not found")))))

(defn- family-uuid
  [id]
  (uuid/from-unsigned-parts (aget id 0) (aget id 1) (aget id 2) (aget id 3)))

(defn- request-font
  "Asks the host for a TTF: a google `url`, or the `file` name of a bundled one."
  [load-font {:keys [font-uuid weight style]}]
  (let [builtin? (= uuid/zero font-uuid)
        url      (when-not builtin? (cfnt/resolve-ttf-url font-uuid weight style))]
    (if (or builtin? url)
      (p/do (load-font #js {:url url
                            :file (when builtin? (cfnt/resolve-ttf-file weight style))}))
      (p/resolved nil))))

(defn- fallback-fonts
  [scene]
  (let [texts (for [shape (vals scene)
                    :when (= :text (:type shape))
                    node  (tree-seq :children :children (:content shape))
                    :when (string? (:text node))]
                (:text node))]
    (distinct
     (cond-> (cfnt/add-noto-fonts [] (reduce cfnt/collect-used-languages #{} texts))
       (some cfnt/contains-emoji? texts) (cfnt/add-emoji-font)))))

(defn- provision-fallbacks!
  [scene load-font]
  (p/all
   (for [{:keys [font-id weight style is-emoji]} (fallback-fonts scene)
         :let [font-uuid (cfnt/gfont-id->uuid font-id)]
         :when font-uuid]
     (->> (request-font load-font {:font-uuid font-uuid :weight weight :style style})
          (p/fmap (fn [bytes]
                    (when bytes
                      (wasm/store-font! {:id (uuid/get-u32 font-uuid) :weight weight :style style
                                         :emoji? (boolean is-emoji) :fallback? true}
                                        bytes))))))))

(defn- provision-images!
  [state scene]
  (p/all
   (for [id    (images/scene-image-ids scene)
         :when (not (wasm/image-cached? id))
         :let  [blob (or (get-in state [::fb/blobs id :blob])
                         (get-in state [::fb/blobs (get-in state [::fb/file-media id :media-id]) :blob]))]
         :when blob]
     (->> (.arrayBuffer ^js blob)
          (p/fmap (fn [bytes] (wasm/store-image! id bytes)))))))

(defn- use-shape!
  [id]
  (let [buf (uuid/get-u32 id)]
    (h/call wasm-bridge/internal-module "_use_shape" (aget buf 0) (aget buf 1) (aget buf 2) (aget buf 3))))

(defn- text-dimensions
  [id]
  (do
    (use-shape! id)
    (let [ptr (h/call wasm-bridge/internal-module "_get_text_dimensions")]
      (when-not (zero? ptr)
        (let [offset (mem/->offset-32 ptr)
              heap   (mem/get-heap-f32)
              result #js {:width (aget heap offset) :height (aget heap (+ offset 1)) :maxWidth (aget heap (+ offset 2))}]
          (mem/free)
          result)))))

(defn- load-scene!
  [state scene root-ids load-font]
  (serialize/serialize-scene! scene)
  (wasm/clear-fonts!)
  (->> (p/all [(provision-images! state scene) (provision-fallbacks! scene load-font)])
       (p/mcat (fn [_]
                 (wasm/provision-fonts!
                  root-ids
                  (fn [{:keys [id weight style]}]
                    (request-font load-font {:font-uuid (family-uuid id) :weight weight :style style})))))
       (p/fmap (fn [_]
                 (doseq [shape (vals scene) :when (= :text (:type shape))]
                   (wasm/update-text-layout! (:id shape)))))))

;; --- MOTIONS

(defn- find-motion
  [scene id]
  (or (some (fn [shape] (d/seek #(= id (:id %)) (:motions shape))) (vals scene))
      (throw (js/Error. "motion not found"))))

(defn- values->matrix
  "The same transform as `ctsm/values->transform`, but as a matrix."
  [{:keys [x y scale rotate]} center]
  (let [center (gpt/point center)
        origin (gpt/negate center)]
    (-> (gmt/translate-matrix (gpt/add center (gpt/point x y)))
        (gmt/multiply (gmt/rotate-matrix rotate))
        (gmt/multiply (gmt/scale-matrix (gpt/point scale scale)))
        (gmt/multiply (gmt/translate-matrix origin)))))

(defn- move-shape
  "Shapes keep absolute geometry, so each one is moved on its own. What is
  inside of it (texts, corners) scales with its transform."
  [{:keys [type selrect transform] :as shape} matrix]
  (if (or (= :path type) (= :bool type))
    (let [content (path/transform-content (:content shape) matrix)
          selrect (path/calc-selrect content)]
      (assoc shape :content content :selrect selrect :points (grc/rect->points selrect)))
    (let [center    (grc/rect->center selrect)
          after     (gpt/transform center matrix)
          delta     (gpt/subtract after center)
          linear    (assoc matrix :e 0 :f 0)
          transform (gmt/multiply linear (or transform (gmt/matrix)))
          selrect   (-> selrect
                        (update :x + (:x delta))
                        (update :y + (:y delta))
                        (grc/update-rect :position))]
      (-> shape
          (assoc :selrect selrect :x (:x selrect) :y (:y selrect))
          (assoc :transform transform :transform-inverse (gmt/inverse transform))
          (assoc :points (gco/transform-points (grc/rect->points selrect) after transform))))))

(defn- tree-ids
  [scene id]
  (tree-seq (constantly true) #(get-in scene [% :shapes]) id))

(defn- target-progress
  [{:keys [duration easing trigger] :as motion} index ms]
  (if (contains? #{:scroll :drag} trigger)
    (/ ms (max 1 duration))
    (let [needed (max 1 (ctse/play-duration duration easing))]
      (ctse/easing-value easing (/ (- ms (ctsm/target-delay motion index)) needed)))))

(defn- paint-look
  [shape look]
  (if (= :text (:type shape))
    (cond-> shape
      (:fills look)
      (update :content (fn [content]
                         (walk/postwalk #(cond-> % (:text %) (assoc :fills (:fills look))) content))))
    (ctsm/apply-look shape look)))

(defn- scene-at
  "The scene while a motion is played, `ms` after its trigger."
  [scene motion ms]
  (reduce-kv
   (fn [scene index {:keys [shape steps look]}]
     (let [values (ctsm/sample steps (target-progress motion index ms))
           target (get scene shape)
           ;; Too small can't be inverted
           values (update values :scale max 0.001)
           matrix (values->matrix values (ctsm/origin-point (:selrect target) (:origin motion)))
           scene  (reduce #(update %1 %2 move-shape matrix) scene (tree-ids scene shape))]
       (cond-> (update-in scene [shape :opacity] #(* (or % 1) (:opacity values)))
         ;; The shadows are drawn even without opacity
         (< (:opacity values) 0.005)
         (assoc-in [shape :hidden] true)

         (and look (pos? ms))
         (update shape paint-look look))))
   scene
   (:targets motion)))

(defn motions
  "What the code needs of every motion of a page: the times, the curve in css,
  the steps, and the layers by name."
  [context ^js opts]
  (let [scene (scene-of (deref context) (some-> opts (unchecked-get "fileId")) (some-> opts (unchecked-get "pageId")))]
    (json/->js
     (vec
      (for [shape  (vals scene)
            motion (:motions shape)]
        (-> motion
            (assoc :shape-id (:id shape) :shape-name (:name shape))
            (assoc :css-easing (ctse/easing->css (:easing motion)))
            (assoc :play-duration (ctse/play-duration (:duration motion) (:easing motion)))
            (assoc :total-duration (ctsm/total-duration motion))
            (update :targets (partial mapv #(assoc % :name (get-in scene [(:shape %) :name]))))))))))

;; What the editor stores of every text line, so the viewer paints them without measuring
(def ^:private entry-size 9)

(defn- line-data
  [content heapu32 heapf32 offset]
  (let [paragraph (aget heapu32 offset)
        span      (aget heapu32 (+ offset 1))
        start     (aget heapu32 (+ offset 2))
        end       (aget heapu32 (+ offset 3))
        height    (aget heapf32 (+ offset 7))
        element   (get-in content [:children 0 :children paragraph :children span])]
    (when (:text element)
      (-> (select-keys element [:font-id :font-family :font-weight :font-style :text-transform :text-decoration :fills])
          (assoc :x (aget heapf32 (+ offset 4))
                 :y (+ (aget heapf32 (+ offset 5)) height)
                 :width (aget heapf32 (+ offset 6))
                 :height height
                 :direction (if (zero? (aget heapu32 (+ offset 8))) "rtl" "ltr")
                 :font-size (str (:font-size element) "px")
                 :letter-spacing (str (:letter-spacing element) "px")
                 :text (subs (:text element) start end))
          (d/without-nils)))))

(defn- position-data
  [{:keys [id content]}]
  (use-shape! id)
  (let [offset  (mem/->offset-32 (h/call wasm-bridge/internal-module "_calculate_position_data"))
        heapu32 (mem/get-heap-u32)
        heapf32 (mem/get-heap-f32)
        result  (into []
                      (keep #(line-data content heapu32 heapf32 (+ offset 1 (* % entry-size))))
                      (range (aget heapu32 offset)))]
    (mem/free)
    result))

(defn layout-texts
  "Writes in the context where every line of its texts is. Without it the file
  is right in the editor, but the viewer breaks the lines by itself until then."
  [context ^js opts]
  (let [state   (deref context)
        file-id (first (keys (::fb/files state)))
        base    [::fb/files file-id :data :pages-index]]
    (->> (reduce
          (fn [result page-id]
            (p/mcat
             (fn [state]
               (let [scene (get-in state (conj base page-id :objects))]
                 (p/fmap (fn [_]
                           (reduce (fn [state {:keys [id] :as shape}]
                                     (assoc-in state (conj base page-id :objects id :position-data) (position-data shape)))
                                   state
                                   (filter #(= :text (:type %)) (vals scene))))
                         (load-scene! state scene (get-in scene [uuid/zero :shapes]) (unchecked-get opts "loadFont")))))
             result))
          (p/resolved state)
          (get-in state [::fb/files file-id :data :pages]))
         (p/fmap (fn [state] (reset! context state) true)))))

(defn- top-boards
  [scene]
  (get-in scene [uuid/zero :shapes]))

(defn render
  "Renders shapes to bytes. `opts`: loadFont, ids (default: the top boards),
  scale, type (png jpeg webp svg pdf), fileId, pageId, and motion ({id, ms}) to
  see a moment of it. Resolves to an array of {id, name, bytes}."
  [context ^js opts]
  (let [state (deref context)
        scene (scene-of state (unchecked-get opts "fileId") (unchecked-get opts "pageId"))
        scene (if-let [motion (unchecked-get opts "motion")]
                (scene-at scene
                          (find-motion scene (uuid/parse (unchecked-get motion "id")))
                          (unchecked-get motion "ms"))
                scene)
        ids   (if-let [ids (unchecked-get opts "ids")] (mapv uuid/parse ids) (top-boards scene))
        scale (or (unchecked-get opts "scale") 1)
        type  (or (unchecked-get opts "type") "png")]
    (->> (load-scene! state scene ids (unchecked-get opts "loadFont"))
         (p/fmap (fn [_]
                   (into-array
                    (for [id ids]
                      #js {:id (str id)
                           :name (get-in scene [id :name])
                           :bytes (case type
                                    "svg" (wasm/render-shape-svg id scale)
                                    "pdf" (wasm/render-shape-pdf id)
                                    (wasm/render-shape-raster id scale (keyword type)))})))))))

(defn measure-text
  "Resolves to {<id>: {width, height, maxWidth}} for every text shape."
  [context ^js opts]
  (let [state (deref context)
        scene (scene-of state (unchecked-get opts "fileId") (unchecked-get opts "pageId"))
        out   #js {}]
    (->> (load-scene! state scene (top-boards scene) (unchecked-get opts "loadFont"))
         (p/fmap (fn [_]
                   (doseq [{:keys [id type]} (vals scene) :when (= :text type)]
                     (unchecked-set out (str id) (text-dimensions id)))
                   out)))))

(defn shape-tree
  "Every shape of a page as plain JSON, keyed by id."
  [context ^js opts]
  (json/->js (scene-of (deref context) (some-> opts (unchecked-get "fileId")) (some-> opts (unchecked-get "pageId")))))

(defn font-info
  "The weights that a font has (`[\"400\" \"400italic\"]`), or nil when it's unknown."
  [font-id]
  (when-let [font (d/seek #(= font-id (:id %)) cfnt/catalog)]
    (into-array (map (fn [{:keys [weight style]}]
                       (str weight (when (= "italic" style) "italic")))
                     (:variants font)))))
