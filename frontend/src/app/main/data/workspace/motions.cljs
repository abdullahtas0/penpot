;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.main.data.workspace.motions
  "Edit the motions of the layers, from the prototype sidebar."
  (:require
   [app.common.files.helpers :as cfh]
   [app.common.types.shape.motion :as ctsm]
   [app.main.data.event :as ev]
   [app.main.data.workspace.shapes :as dwsh]
   [beicon.v2.core :as rx]
   [potok.v2.core :as ptk]))

(defn add-motion
  [shape-id trigger]
  (ptk/reify ::add-motion
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/of (dwsh/update-shapes [shape-id]
                                 #(update % :motions ctsm/add-motion (ctsm/default-motion trigger shape-id)))
             (ev/event {::ev/name "add-prototype-motion"
                        :trigger trigger})))))

(defn make-preset
  "The motion of a preset for a layer."
  [objects {:keys [id]} preset-id]
  (->> (cfh/get-children-ids objects id)
       (filter #(cfh/text-shape? objects %))
       (ctsm/preset-motion preset-id id)))

(defn add-preset
  "Add the same effect to each one of the layers, as only one change."
  [shape-ids preset-id]
  (ptk/reify ::add-preset
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/of (dwsh/update-shapes shape-ids
                                 (fn [{:keys [motions] :as shape} objects]
                                   (if (and (< (count motions) ctsm/max-motions)
                                            (ctsm/can-have-preset? preset-id shape))
                                     (update shape :motions ctsm/add-motion
                                             (make-preset objects shape preset-id))
                                     shape))
                                 {:with-objects? true})
             (ev/event {::ev/name "add-prototype-motion"
                        :preset preset-id})))))

(defn remove-motion
  [shape-id motion-id]
  (ptk/reify ::remove-motion
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/of (dwsh/update-shapes [shape-id]
                                 #(ctsm/update-motions % ctsm/remove-motion motion-id))))))

(defn update-motion
  [shape-id motion-id update-fn]
  (ptk/reify ::update-motion
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/of (dwsh/update-shapes [shape-id]
                                 #(ctsm/update-motions % ctsm/update-motion motion-id update-fn))))))

(defn move-motion
  "Move the motion some positions down, or up if they are negative."
  [shape-id motion-id positions]
  (ptk/reify ::move-motion
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/of (dwsh/update-shapes [shape-id]
                                 #(ctsm/update-motions % ctsm/move-motion motion-id positions))))))
