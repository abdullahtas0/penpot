;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.handlers.export-motion
  (:require
   [app.common.spec :as us]
   [app.handlers.resources :as rsc]
   [app.jobs :as jobs]
   [app.jobs.utils :as job.utils]
   [app.renderer.motion :as rm]
   [cljs.spec.alpha :as s]
   [promesa.core :as p]))

(def max-moments 8)

(s/def ::file-id ::us/uuid)
(s/def ::page-id ::us/uuid)
(s/def ::board-id ::us/uuid)
(s/def ::motion-id ::us/uuid)
(s/def ::profile-id ::us/uuid)
(s/def ::name ::us/string)
(s/def ::width (s/and ::us/number pos?))
(s/def ::height (s/and ::us/number pos?))
(s/def ::reduced-motion ::us/boolean)

(s/def ::moment
  (s/and ::us/number #(<= 0 % 60000)))

(s/def ::moments
  (s/coll-of ::moment :kind vector? :min-count 1 :max-count max-moments))

(s/def ::t (s/and ::us/number #(<= 0 % 60000)))
(s/def ::distance ::us/number)

(s/def ::gesture
  (s/nilable (s/coll-of (s/keys :req-un [::t ::distance]) :kind vector? :min-count 1 :max-count 100)))

(s/def ::params
  (s/keys :req-un [::file-id ::page-id ::board-id ::motion-id ::name ::width ::height ::moments]
          :opt-un [::profile-id ::reduced-motion ::gesture]))

(defn- run-export
  [job auth-token resource params]
  (job.utils/track! (:id job) (:path resource))
  (jobs/check-cancelled! job)
  (->> (rm/render (assoc params :token auth-token) (:path resource))
       (p/mcat (fn [motion]
                 (->> (rsc/upload-resource auth-token resource)
                      (p/fmap #(assoc % :motion motion)))))
       (p/fmap #(dissoc % :path))))

(defn prepare
  [auth-token {:keys [name] :as params}]
  (let [resource (rsc/create :png name)]
    {:resource resource
     :total 1
     :headless false
     :run (fn [job] (run-export job auth-token resource params))}))
