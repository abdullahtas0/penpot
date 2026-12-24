;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.main.ui.viewer.device
  "The screen where the prototype is seen: the window, a device that is drawn
  inside of it, or the phone that opened the page."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.main.data.viewer :as dv]
   [app.main.store :as st]
   [app.main.ui.components.dropdown :refer [dropdown]]
   [app.main.ui.ds.foundations.assets.icon :as i :refer [icon*]]
   [app.util.dom :as dom]
   [app.util.globals :as globals]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private max-phone-width 600)

(defn- phone?
  "Check if the page is in a phone. Its window can't be used, because without a
  viewport tag it's as wide as the one of a computer."
  []
  (let [screen (.-screen ^js globals/window)]
    (and (.-matches ^js (.matchMedia globals/window "(pointer: coarse)"))
         (< (min (.-width ^js screen) (.-height ^js screen)) max-phone-width))))

(defn use-phone
  "Check if the prototype has to take all the screen of a phone. In the meantime
  the page has the width of the phone."
  [enabled?]
  (let [phone? (and (mf/with-memo [] (phone?)) enabled?)]
    (mf/with-layout-effect [phone?]
      (when phone?
        (let [node (dom/create-element "meta")]
          (dom/set-attribute! node "name" "viewport")
          (dom/set-attribute! node "content" "width=device-width, initial-scale=1")
          (dom/append-child! (.-head globals/document) node)
          #(dom/remove! node))))
    phone?))

(defn get-screen-style
  "The style of the element that has the scroll, that is the screen."
  [{:keys [width height radius]} zoom]
  #js {:width (* width zoom)
       :height (* height zoom)
       :clipPath (dm/str "inset(0 round " (* radius zoom) "px)")})

(mf/defc device-frame*
  [{:keys [device zoom]}]
  (let [{:keys [width height radius]} device
        bezel  (* dv/device-bezel zoom)]
    [:div {:class (stl/css :device-frame)
           :data-testid "viewer-device-frame"
           :aria-hidden true
           :style {:width (+ (* width zoom) (* 2 bezel))
                   :height (+ (* height zoom) (* 2 bezel))
                   :border-radius (+ (* radius zoom) bezel)}}]))

(defn- get-label
  [{:keys [id width height]}]
  (let [size (dm/str " " width " × " height)]
    (case id
      :phone       (dm/str (tr "viewer.header.device.phone") size)
      :large-phone (dm/str (tr "viewer.header.device.large-phone") size)
      :tablet      (dm/str (tr "viewer.header.device.tablet") size))))

(mf/defc device-menu*
  [{:keys [device]}]
  (let [show*  (mf/use-state false)
        show?  (deref show*)
        toggle (mf/use-fn #(swap! show* not))
        hide   (mf/use-fn #(reset! show* false))
        id     (:id device)

        select-device
        (mf/use-fn
         (fn [event]
           (let [id (-> (dom/get-current-target event)
                        (dom/get-data "device")
                        (keyword))]
             (st/emit! (dv/set-device (when (not= :none id) id))))))

        options
        (into [{:id :none :label (tr "viewer.header.device.none")}]
              (map #(assoc % :label (get-label %)))
              dv/devices)]

    [:div {:class (stl/css :device-menu)}
     [:button {:type "button"
               :class (stl/css :device-button)
               :aria-expanded show?
               :aria-haspopup "menu"
               :on-click toggle}
      [:span {:class (stl/css :device-title)}
       (case id
         :phone       (tr "viewer.header.device.phone")
         :large-phone (tr "viewer.header.device.large-phone")
         :tablet      (tr "viewer.header.device.tablet")
         (tr "viewer.header.device"))]
      [:> icon* {:icon-id i/arrow-down
                 :size "s"
                 :class (stl/css :icon)}]]
     [:& dropdown {:show show?
                   :on-close hide}
      [:div {:class (stl/css :device-options)
             :role "menu"}
       (for [{:keys [label] :as option} options]
         (let [selected? (= (:id option) (d/nilv id :none))]
           [:button {:key (name (:id option))
                     :type "button"
                     :role "menuitemradio"
                     :aria-checked selected?
                     :class (stl/css-case :device-option true
                                          :selected selected?)
                     :data-device (name (:id option))
                     :on-click select-device}
            [:span {:class (stl/css :label)} label]
            (when selected?
              [:> icon* {:icon-id i/tick :size "s" :class (stl/css :icon)}])]))]]]))
