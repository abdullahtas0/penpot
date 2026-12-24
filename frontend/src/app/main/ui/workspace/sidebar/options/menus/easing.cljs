;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.main.ui.workspace.sidebar.options.menus.easing
  "The options of the selects with the curves of an animation. The ones that are
  not a name have their css as id, except the springs."
  (:require
   [app.common.data.macros :as dm]
   [app.common.types.shape.easing :as ctse]
   [app.main.ui.ds.foundations.assets.icon :as i]
   [app.util.i18n :refer [tr]]
   [cuerdas.core :as str]))

(def ^:private spring-prefix "spring:")

(def ^:private usual-bounces
  "The springs that have a name."
  #{0 0.15 0.3})

(defn get-easing-id
  [easing]
  (if (ctse/spring? easing)
    (dm/str spring-prefix (:bounce easing))
    (ctse/easing->css easing)))

(defn parse-easing-id
  "Nothing for the curve without a name, that is the one it already has."
  [id]
  (cond
    (str/starts-with? id spring-prefix)
    (ctse/spring (parse-double (subs id (count spring-prefix))))

    (contains? ctse/easing-types (keyword id))
    (keyword id)))

(defn easing-options
  []
  [{:icon i/easing-linear      :id "linear"      :label (tr "workspace.options.interaction-easing-linear")}
   {:icon i/easing-ease        :id "ease"        :label (tr "workspace.options.interaction-easing-ease")}
   {:icon i/easing-ease-in     :id "ease-in"     :label (tr "workspace.options.interaction-easing-ease-in")}
   {:icon i/easing-ease-out    :id "ease-out"    :label (tr "workspace.options.interaction-easing-ease-out")}
   {:icon i/easing-ease-in-out :id "ease-in-out" :label (tr "workspace.options.interaction-easing-ease-in-out")}])

(defn spring-options
  []
  (mapv (fn [[bounce label]]
          {:id (get-easing-id (ctse/spring bounce)) :label label})
        [[0 (tr "workspace.options.motion.spring-smooth")]
         [0.15 (tr "workspace.options.motion.spring-snappy")]
         [0.3 (tr "workspace.options.motion.spring-bouncy")]]))

(defn own-option
  "The option of an easing that is not in the lists, or nil."
  [easing]
  (cond
    (vector? easing)
    {:id (get-easing-id easing) :label (get-easing-id easing)}

    (and (ctse/spring? easing) (not (contains? usual-bounces (:bounce easing))))
    {:id (get-easing-id easing) :label (tr "workspace.options.motion.spring")}))
