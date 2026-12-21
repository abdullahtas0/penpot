;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.main.ui.workspace.webgl-unavailable-modal
  (:require-macros [app.main.style :as stl])
  (:require
   [app.main.data.common :as dcm]
   [app.main.data.modal :as modal]
   [app.main.store :as st]
   [app.main.ui.ds.buttons.button :refer [button*]]
   [app.main.ui.ds.foundations.typography :as t]
   [app.main.ui.ds.foundations.typography.text :refer [text*]]
   [app.main.ui.ds.layout.modal :refer [modal-header* modal-content* modal-footer*]]
   [app.main.ui.modal :refer [dialog*]]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(defn- close-and-go-dashboard
  []
  (st/emit! (modal/hide)
            (dcm/go-to-dashboard-recent)))

(def ^:const webgl-troubleshooting-url "https://help.penpot.app/user-guide/first-steps/troubleshooting-webgl/")

#_{:clojure-lsp/ignore [:clojure-lsp/unused-public-var]}
(mf/defc webgl-unavailable-modal*
  {::mf/register modal/components
   ::mf/register-as :webgl-unavailable}
  [_]
  [:> dialog* {:size "large"
               :on-close close-and-go-dashboard}
   [:> modal-header* {:title (tr "webgl.modals.webgl-unavailable.title")}]

   [:> modal-content* {:class (stl/css :modal-content)}
    [:> text* {:as "p" :typography t/body-large :class (stl/css :modal-text)}
     (tr "webgl.modals.webgl-unavailable.message")]
    [:hr {:class (stl/css :modal-divider)}]
    [:> text* {:as "p" :typography t/body-medium :class (stl/css :modal-text)}
     (tr "webgl.modals.webgl-unavailable.troubleshooting.before")
     [:a {:href webgl-troubleshooting-url
          :target "_blank"
          :rel "noopener noreferrer"
          :class (stl/css :link)}
      (tr "webgl.modals.webgl-unavailable.troubleshooting.link")]
     (tr "webgl.modals.webgl-unavailable.troubleshooting.after")]]

   [:> modal-footer* {}
    [:> button* {:on-click close-and-go-dashboard
                 :variant "secondary"}
     (tr "webgl.modals.webgl-unavailable.cta-dashboard")]
    [:> button* {:to webgl-troubleshooting-url :target "_blank" :variant "primary"}
     (tr "webgl.modals.webgl-unavailable.cta-troubleshooting")]]])
