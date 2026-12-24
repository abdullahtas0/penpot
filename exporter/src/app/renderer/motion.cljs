;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.renderer.motion
  "Pictures of a motion in some moments, all of them in one image.

  They are of the same preview that people see: the page of the viewer finds an
  object that says that somebody is going to take pictures, and leaves there the
  functions to start the motion and to go to any moment of it."
  (:require
   [app.browser :as bw]
   [app.common.data :as d]
   [app.common.exceptions :as ex]
   [app.common.math :as mth]
   [app.common.uri :as u]
   [app.config :as cf]
   [app.util.shell :as sh]
   [cuerdas.core :as str]
   [promesa.core :as p]))

(def ^:private header-height 48)
(def ^:private frame-margin 24)
(def ^:private strip-width 1600)
(def ^:private strip-gap 16)
(def ^:private min-frame-width 360)

(def ^:private slow-time
  "Milliseconds. More than this, whoever waits for the motion notices it."
  1000)

;; --- Geometry

(defn- join
  [a b]
  (let [x (min (:x a) (:x b))
        y (min (:y a) (:y b))]
    {:x x
     :y y
     :width (- (max (+ (:x a) (:width a)) (+ (:x b) (:width b))) x)
     :height (- (max (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)}))

(defn- intersect
  "Nothing if they don't touch each other."
  [a b]
  (let [x      (max (:x a) (:x b))
        y      (max (:y a) (:y b))
        width  (- (min (+ (:x a) (:width a)) (+ (:x b) (:width b))) x)
        height (- (min (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)]
    (when (and (pos? width) (pos? height))
      {:x x :y y :width width :height height})))

(defn- grow
  [{:keys [x y width height]} margin]
  {:x (- x margin)
   :y (- y margin)
   :width (+ width (* 2 margin))
   :height (+ height (* 2 margin))})

(defn- round
  [{:keys [x y width height]}]
  (let [left (mth/floor x)
        top  (mth/floor y)]
    {:x left
     :y top
     :width (max 1 (- (mth/ceil (+ x width)) left))
     :height (max 1 (- (mth/ceil (+ y height)) top))}))

(defn- whole-pixels
  "Without the pixels of the border that also have what is behind."
  [{:keys [x y width height]}]
  (let [left (mth/ceil (- x 0.01))
        top  (mth/ceil (- y 0.01))]
    {:x left
     :y top
     :width (max 1 (- (mth/floor (+ x width 0.01)) left))
     :height (max 1 (- (mth/floor (+ y height 0.01)) top))}))

(defn get-clip
  "What the pictures show: the layer that starts the motion and all the places
  where the layers go, without leaving the board."
  [{:keys [owner board]} frames screen]
  (let [visible (or (some-> board (intersect screen) (whole-pixels)) screen)
        rects   (cond->> (mapcat #(map :rect (:layers %)) frames)
                  (some? owner) (cons owner))]
    (round (or (when (seq rects)
                 (intersect (grow (reduce join rects) frame-margin) visible))
               visible))))

(defn get-columns
  "How many pictures fit in each row without being too small to see them."
  [total width]
  (let [frame-width (min width min-frame-width)]
    (-> (mth/floor (/ (+ strip-width strip-gap) (+ frame-width strip-gap)))
        (max 1)
        (min total))))

;; --- Warnings

(defn- out-of-board?
  [board rect]
  (or (< (:x rect) (- (:x board) 1))
      (< (:y rect) (- (:y board) 1))
      (> (+ (:x rect) (:width rect)) (+ (:x board) (:width board) 1))
      (> (+ (:y rect) (:height rect)) (+ (:y board) (:height board) 1))))

(defn format-moment
  "The scroll has no time, and neither the drag if nobody says how it's done."
  [{:keys [trigger gesture]} at]
  (if (or (= "scroll" trigger)
          (and (= "drag" trigger) (nil? gesture)))
    (str (mth/round (* 100 at)) " %")
    (str at " ms")))

(defn get-warnings
  [{:keys [trigger duration moves board] :as info} frames]
  (cond-> []
    (not moves)
    (conj "The motion doesn't change anything.")

    (and (contains? #{"hover" "press" "appear"} trigger)
         (> duration slow-time))
    (conj (str "It needs " duration " ms until everything is still."))

    (some? board)
    (into (for [[_ items] (->> (for [{:keys [at layers]} frames
                                     {:keys [rect] :as layer} layers
                                     :when (out-of-board? board rect)]
                                 (assoc layer :at at))
                               (group-by :id))]
            (str (:layer (first items)) " goes out of the board at "
                 (str/join ", " (map #(format-moment info (:at %)) items)) ".")))))

;; --- Page

(defn- get-init-script
  "The page is open with the address that the exporter can reach, that can be
  other than the public one, and has to ask there for its data."
  [uri gesture]
  (let [origin (.-origin (js/URL. (str uri)))]
    (str "globalThis.penpotMotionCapture = " (js/JSON.stringify #js {:gesture (clj->js gesture)}) ";"
         "Object.defineProperty(globalThis, 'penpotTrustedOrigins', "
         "{value: btoa(" (js/JSON.stringify origin) "), writable: false});")))

(def ^:private start-script
  (js* "(id) => {
  const capture = globalThis.penpotMotionCapture;
  capture.info = capture.start ? capture.start(id) : null;
  return capture.info;
 }"))

(def ^:private seek-script
  "Two frames, so the browser already painted it."
  (js* "async ([id, at]) => {
  globalThis.penpotMotionCapture.seek(id, at);
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  return globalThis.penpotMotionCapture.seek(id, at);
 }"))

(defn- start
  "The page shows other boards until it goes to the one of the motion."
  [page motion-id]
  (-> (.waitForFunction ^js page start-script (str motion-id) #js {:timeout 20000})
      (p/then #(.jsonValue ^js %))
      (p/then #(js->clj % :keywordize-keys true))
      (p/catch (fn [cause]
                 (ex/raise :type :not-found
                           :code :motion-not-found
                           :hint "the preview doesn't have the motion"
                           :cause cause)))))

(defn- seek
  [page motion-id at]
  (p/let [layers (.evaluate ^js page seek-script #js [(str motion-id) at])]
    {:at at :layers (js->clj layers :keywordize-keys true)}))

(defn- map-serial
  "The page can only be in one moment."
  [f items]
  (reduce (fn [result item]
            (p/let [result result
                    value  (f item)]
              (conj result value)))
          (p/resolved [])
          items))

(defn- shoot
  [page motion-id clip at]
  (p/do
    (seek page motion-id at)
    (.screenshot ^js page #js {:type "png" :clip (clj->js clip)})))

(defn- get-strip-html
  [labels images clip]
  (let [columns (get-columns (count images) (:width clip))
        width   (min (:width clip)
                     (mth/floor (/ (- strip-width (* strip-gap (inc columns))) columns)))]
    (str "<!doctype html><body style=\"margin:0;width:max-content;background:#777;color:#fff;"
         "font:16px sans-serif;display:grid;grid-template-columns:repeat(" columns ",auto);"
         "gap:" strip-gap "px;padding:" strip-gap "px\">"
         (str/join (map (fn [label ^js image]
                          (str "<div><div style=\"padding-bottom:4px\">" label "</div>"
                               "<img style=\"display:block;width:" width "px\" "
                               "src=\"data:image/png;base64," (.toString image "base64") "\"></div>"))
                        labels
                        images))
         "</body>")))

(defn- make-strip
  [page labels images clip path]
  (p/let [strip (.newPage ^js (.context ^js page))]
    (p/do
      (.setContent ^js strip (get-strip-html labels images clip) #js {:waitUntil "load"})
      (.screenshot ^js (.locator ^js strip "body") #js {:type "png" :path path})
      (.close ^js strip))))

(defn- format-frame
  [{:keys [layers] :as frame}]
  (assoc frame :layers (mapv (fn [{:keys [values] :as layer}]
                               (merge (select-keys layer [:id :layer])
                                      (d/update-vals values #(mth/precision % 3))))
                             layers)))

(defn render
  "Leave the image in `path`. Returns the values of the layers in each moment and
  what looks wrong."
  [{:keys [file-id page-id board-id motion-id token width height moments reduced-motion gesture]} path]
  (let [uri      (-> (cf/get-internal-uri)
                     (u/ensure-path-slash)
                     (assoc :query (u/map->query-string {:screen "viewer"
                                                         :file-id file-id
                                                         :page-id page-id
                                                         :frame-id board-id
                                                         :section "interactions"
                                                         :index 0})))
        width    (-> (mth/ceil width) (max 320) (min 1920))
        height   (-> (mth/ceil height) (max 480) (min 1080))
        viewport #js {:width width :height (+ height header-height)}
        screen   {:x 0 :y header-height :width width :height height}
        options  #js {:screen viewport
                      :viewport viewport
                      :locale "en-US"
                      :reducedMotion (if reduced-motion "reduce" "no-preference")
                      :storageState #js {:cookies (bw/create-cookies uri {:token token})}
                      :userAgent bw/default-user-agent}]
    (bw/exec! options
              (fn [page]
                (p/do
                  (.addInitScript ^js page (get-init-script uri gesture))
                  (bw/nav! page (str uri) {:wait-until "domcontentloaded"})
                  (p/let [_       (start page motion-id)
                          _       (bw/wait-for-fonts page)
                          _       (bw/wait-for-images page)
                          ;; Now the layers are in their last place
                          info    (p/fmap #(assoc % :gesture gesture) (start page motion-id))
                          frames  (map-serial #(seek page motion-id %) moments)
                          clip    (get-clip info frames screen)
                          images  (map-serial #(shoot page motion-id clip %) moments)
                          _       (make-strip page
                                              (map #(format-moment info %) moments)
                                              images
                                              clip
                                              (sh/schedule-deletion path))]
                    {:trigger (:trigger info)
                     :duration (:duration info)
                     :frames (mapv format-frame frames)
                     :warnings (get-warnings info frames)}))))))
