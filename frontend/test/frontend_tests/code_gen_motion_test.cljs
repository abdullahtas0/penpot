;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns frontend-tests.code-gen-motion-test
  (:require
   [app.common.geom.matrix :as gmt]
   [app.common.geom.rect :as grc]
   [app.common.json :as json]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.motion :as ctsm]
   [app.common.uuid :as uuid]
   [app.util.code-gen :as cg]
   [cljs.test :as t :include-macros true]
   [cuerdas.core :as str]))

(def ^:private board #uuid "00000000-0000-0000-0000-0000000000b1")
(def ^:private card #uuid "00000000-0000-0000-0000-0000000000c1")
(def ^:private title #uuid "00000000-0000-0000-0000-0000000000d1")
(def ^:private badge #uuid "00000000-0000-0000-0000-0000000000e1")

(defn- make-shape
  [id type parent-id name & {:as attrs}]
  (let [rect (grc/make-rect 0 0 100 50)]
    (merge {:id id :type type :name name :parent-id parent-id :frame-id board
            :selrect rect :points (grc/rect->points rect)
            :transform (gmt/matrix) :transform-inverse (gmt/matrix)
            :fills [{:fill-color "#ffffff" :fill-opacity 1}]}
           attrs)))

(def ^:private title-content
  {:type "root"
   :children [{:type "paragraph-set"
               :children [{:type "paragraph"
                           :children [{:text "Fewest moves" :font-size "20"
                                       :fills [{:fill-color "#000000" :fill-opacity 1}]}]}]}]})

(defn- make-objects
  "A board with a card, that has a title inside, and a badge beside it."
  [motions]
  (reduce-kv (fn [objects id motions]
               (assoc-in objects [id :motions] motions))
             {board (make-shape board :frame uuid/zero "Board" :shapes [card badge])
              card  (make-shape card :frame board "Card" :shapes [title])
              title (make-shape title :text card "Title" :content title-content)
              badge (make-shape badge :rect board "Badge")}
             motions))

(defn- make-motion
  [trigger target-id steps & {:as attrs}]
  (-> (ctsm/default-motion trigger target-id)
      (assoc-in [:targets 0 :steps] steps)
      (merge attrs)))

(defn- get-style
  "The part of the css with the motions."
  [motions]
  (let [objects (make-objects motions)
        code    (cg/generate-style-code objects "css" [(get objects board)] (vals objects))]
    (second (str/split code "/* Motions */"))))

(defn- get-script
  [motions]
  (let [objects (make-objects motions)]
    (cg/generate-script-code objects (vals objects))))

(defn- has?
  [text part]
  (str/includes? (str text) part))

(t/deftest without-motions-there-is-nothing-new
  (t/is (nil? (get-style {})))
  (t/is (nil? (get-script {}))))

(t/deftest hover-is-only-css
  (let [motions {card [(make-motion :hover card [{:at 1 :scale 1.05}]
                                    :duration 200 :easing :ease-out)]}
        style   (get-style motions)]
    (t/is (has? style "@media (hover: hover) {\n  .card-0000000000c1:hover {\n    scale: 1.05;"))
    (t/is (has? style ".card-0000000000c1:focus-visible {\n  scale: 1.05;"))
    (t/is (has? style ".card-0000000000c1 {\n  transition: scale 200ms ease-out 0ms;\n}"))
    (t/is (has? style "@media (prefers-reduced-motion: reduce)"))
    (t/is (nil? (get-script motions)))))

(t/deftest press-goes-after-hover
  (let [style (get-style {card [(make-motion :press card [{:at 1 :scale 0.96}])
                                (make-motion :hover card [{:at 1 :scale 1.05}])]})]
    (t/is (< (str/index-of style ":focus-visible") (str/index-of style ":active")))))

(t/deftest hover-of-a-layer-inside-that-starts-hidden
  (let [style (get-style {card [(make-motion :hover title [{:at 0 :y 16 :opacity 0} {:at 1}])]})]
    (t/is (has? style ".title-0000000000d1 {\n  translate: 0px 16px;\n  opacity: 0;"))
    (t/is (has? style ".card-0000000000c1:hover .title-0000000000d1 {\n    translate: 0px 0px;\n    opacity: 1;"))))

(t/deftest hover-changes-the-look
  (let [motion (assoc-in (make-motion :hover card [{:at 1 :y -8}])
                         [:targets 0 :look]
                         {:fills [{:fill-color "#ff0000" :fill-opacity 1}]})
        style  (get-style {card [motion]})]
    (t/is (has? style "background: #ff0000FF;"))
    (t/is (re-find #"transition: translate [^;]*, background " style))))

(t/deftest hover-of-another-layer-needs-the-script
  (let [motion  (make-motion :hover badge [{:at 1 :scale 2}])
        motions {card [motion]}
        style   (get-style motions)
        script  (get-script motions)]
    (t/is (has? style "/* Badge: moved by Card, see the JS tab */"))
    (t/is (re-find #"\.badge-0000000000e1\.motion-[0-9a-f]{12} \{\n  scale: 2;" style))
    (t/is (has? script "motions.state"))
    (t/is (not (has? script "IntersectionObserver")))))

(t/deftest the-tokens-are-variables
  (let [style (get-style {card [(make-motion :hover card [{:at 1 :scale 1.05}]
                                             :duration 200
                                             :easing [0.4 0 0.2 1]
                                             :tokens {:duration "motion.fast" :easing "motion.out"})]})]
    (t/is (has? style (str "scale var(--motion-fast, 200ms) "
                           "var(--motion-out, cubic-bezier(0.4, 0, 0.2, 1)) 0ms")))))

(t/deftest loops-are-keyframes
  (let [motions {badge [(make-motion :loop badge [{:at 1 :rotate 360}]
                                     :duration 8000 :easing :linear :direction :normal)]}
        style   (get-style motions)]
    (t/is (re-find #"@keyframes motion-[0-9a-f]{12}-0 \{\n  0% \{\n    rotate: 0deg;" style))
    (t/is (re-find #"animation: 8000ms linear 0ms infinite normal backwards motion-" style))
    (t/is (nil? (get-script motions)))))

(t/deftest a-name-cannot-close-the-comment
  (let [objects (-> (make-objects {card [(make-motion :appear card [{:at 0 :opacity 0}])]})
                    (assoc-in [card :name] "A */ b"))
        code    (cg/generate-style-code objects "css" [(get objects board)] (vals objects))]
    (t/is (has? code "/* A  b: moves when it appears, see the JS tab */"))))

(t/deftest the-script-only-has-what-is-used
  (let [script (get-script {card [(make-motion :appear card [{:at 0 :y 24 :opacity 0}])]})]
    (t/is (has? script "motions.appear"))
    (t/is (has? script "prefers-reduced-motion"))
    (t/is (not (has? script "motions.scroll")))
    (t/is (not (has? script "motions.marquee")))
    (t/is (not (has? script "Segmenter")))))

(t/deftest the-script-divides-the-texts
  (let [motion  (assoc-in (make-motion :appear title [{:at 0 :y 24 :opacity 0}])
                          [:targets 0 :split] {:by :letter :each 30})
        motions {title [motion]}]
    (t/is (has? (get-style motions) "/* Title: split text, see the JS tab */"))
    (t/is (has? (get-script motions) "Segmenter"))
    (t/is (re-find #"\"split\": \{\s*\"by\": \"letter\",\s*\"each\": 30" (get-script motions)))))

(t/deftest the-script-of-a-marquee
  (let [motion (merge (ctsm/preset-motion :marquee card nil)
                      {:marquee {:direction :left :speed 50 :gap 20 :hover-speed 0}})
        script (get-script {card [motion]})]
    (t/is (has? script "\"distance\": 120"))
    (t/is (has? script "\"duration\": 2400"))
    (t/is (has? (get-style {card [motion]}) "/* Card: marquee, see the JS tab */"))))

(t/deftest a-spring-has-another-curve-for-the-old-browsers
  (let [style (get-style {card [(make-motion :hover card [{:at 1 :scale 1.05}]
                                             :duration 500 :easing (ctse/spring 0.3))]})]
    (t/is (re-find #"transition: scale 500ms ease-out 0ms;\n +transition: scale 8\d\dms linear\(0, [^)]*, 1\) 0ms;"
                   style))))

(t/deftest a-color-does-not-bounce
  (let [motion (assoc-in (make-motion :hover card [{:at 1 :y -8}]
                                      :duration 500 :easing (ctse/spring 0.3))
                         [:targets 0 :look]
                         {:fills [{:fill-color "#ff0000" :fill-opacity 1}]})
        style  (get-style {card [motion]})
        flat   (ctse/easing->css (ctse/spring 0))]
    (t/is (has? style (str "background " (ctse/play-duration 500 (ctse/spring 0)) "ms " flat)))))

(t/deftest a-spring-says-that-it-does-not-follow-its-token
  (let [style (get-style {card [(make-motion :hover card [{:at 1 :scale 1.05}]
                                             :duration 500
                                             :easing (ctse/spring 0.3)
                                             :tokens {:duration "motion.fast"})]})]
    (t/is (has? style "Card: it doesn't follow the token motion.fast"))
    (t/is (not (has? style "var(--motion-fast")))))

(t/deftest the-curve-of-a-loop-with-more-steps-goes-over-all-of-them
  (let [steps [{:at 0 :x 0} {:at 0.5 :x 20} {:at 1 :x 0}]
        style (get-style {badge [(make-motion :loop badge steps
                                              :duration 1000 :easing :ease-out :direction :normal)]})]
    ;; In the middle of its time the ease-out already did the 68%
    (t/is (re-find #"50% \{\n    translate: 12\.6\d+px 0px;" style))
    (t/is (re-find #"animation: 1000ms linear 0ms infinite" style))))

(t/deftest the-script-plays-the-springs
  (let [script (get-script {card [(make-motion :appear card [{:at 0 :y 24 :opacity 0}]
                                               :duration 500 :easing (ctse/spring 0.3))]})]
    (t/is (re-find #"\"duration\": 8\d\d," script))
    (t/is (has? script "\"easing\": \"linear(0, "))))

;; --- The data for the other platforms

(t/deftest the-script-of-a-drag
  (let [motions {card [(make-motion :drag card [{:at 1 :x 160 :rotate 12}])]}
        script  (get-script motions)]
    (t/is (has? script "motions.drag"))
    (t/is (has? script "\"axis\": \"x\""))
    (t/is (has? script "\"distance\": 160"))
    (t/is (has? script "\"release\": \"back\""))
    (t/is (has? script "\"bounce\": 0.2"))
    ;; It also works with less motion
    (t/is (not (has? script "if (reduced.matches) return;")))
    (t/is (has? (get-style motions) "/* Card: moves with a drag, see the JS tab */"))))

(t/deftest the-script-without-drags-does-not-have-them
  (let [script (get-script {card [(make-motion :appear card [{:at 0 :opacity 0}])]})]
    (t/is (not (has? script "motions.drag")))
    (t/is (has? script "if (reduced.matches) return;"))))

(defn- get-json
  [objects]
  (some-> (cg/generate-motion-json objects (vals objects))
          (json/decode)))

(t/deftest the-json-of-a-card-with-a-spring-and-two-targets
  (let [id     #uuid "00000000-0000-0000-0000-0000000000f1"
        motion (make-motion :appear card [{:at 0 :y 24 :opacity 0}]
                            :id id
                            :duration 500
                            :stagger 40
                            :easing (ctse/spring 0.3)
                            :tokens {:duration "motion.slow"})
        motion (update motion :targets conj {:shape title :steps [{:at 0 :scale 0.9}]})
        data   (get-json (make-objects {card [motion]}))]
    (t/is (= {:version 1
              :motions [{:id (str id)
                         :name "Card appear"
                         :owner-id (str card)
                         :owner "Card"
                         :trigger "appear"
                         :duration 500
                         :delay 0
                         :stagger 40
                         :easing {:type "spring" :bounce 0.3}
                         :tokens {:duration "motion.slow"}
                         :origin "center"
                         :targets [{:id (str card) :layer "Card" :steps [{:at 0 :y 24 :opacity 0}]}
                                   {:id (str title) :layer "Title" :steps [{:at 0 :scale 0.9}]}]}]
              :transitions []}
             data))))

(t/deftest the-json-of-a-smart-animate-transition
  (let [other      #uuid "00000000-0000-0000-0000-0000000000b2"
        other-card #uuid "00000000-0000-0000-0000-0000000000c2"
        navigate   {:event-type :click
                    :action-type :navigate
                    :destination other
                    :animation {:animation-type :smart-animate :duration 450 :easing :ease-out}}
        objects    (-> (make-objects {})
                       (assoc uuid/zero (make-shape uuid/zero :frame uuid/zero "Root" :shapes [board other]))
                       (assoc-in [board :frame-id] uuid/zero)
                       (assoc-in [badge :interactions] [navigate])
                       (assoc other (make-shape other :frame uuid/zero "Detail"
                                                :frame-id uuid/zero :shapes [other-card]))
                       (assoc other-card (make-shape other-card :frame other "Card"
                                                     :frame-id other :shapes [])))
        data       (get-json objects)]
    (t/is (= [] (:motions data)))
    (t/is (= [{:from-id (str board)
               :from "Board"
               :to-id (str other)
               :to "Detail"
               :trigger-id (str badge)
               :trigger "click"
               :duration 450
               :easing "ease-out"
               :shared ["Card"]
               :shared-ids [[(str card) (str other-card)]]}]
             (:transitions data)))))

(t/deftest the-json-says-what-the-other-platforms-can-not-take
  (let [split   (assoc-in (make-motion :appear title [{:at 0 :opacity 0}])
                          [:targets 0 :split] {:by :word :each 30})
        look    (assoc-in (make-motion :hover card [{:at 1 :y -8}])
                          [:targets 0 :look] {:fills [{:fill-color "#ff0000" :fill-opacity 1}]})
        marquee (ctsm/preset-motion :marquee card nil)
        motions (:motions (get-json (make-objects {title [split] card [look marquee]})))]
    (t/is (= #{{:id (str title) :layer "Title" :feature "split"}
               {:id (str card) :layer "Card" :feature "look"}
               {:id (str card) :layer "Card" :feature "marquee"}}
             (into #{} (mapcat :unsupported) motions)))))

(t/deftest two-motions-with-the-same-trigger-have-different-names
  (let [make #(make-motion :hover card [{:at 1 :y %}])
        data (get-json (make-objects {card [(make -8) (make 8)]}))]
    (t/is (= ["Card hover" "Card hover 2"] (mapv :name (:motions data))))))

(t/deftest the-names-of-the-json-are-the-ones-of-javascript
  (let [objects (make-objects {card [(make-motion :hover card [{:at 1 :y -8}])]})
        code    (cg/generate-motion-json objects (vals objects))]
    (t/is (has? code "\n      \"ownerId\": "))
    (t/is (not (has? code "owner-id")))))

(t/deftest there-is-no-json-without-motions
  (t/is (nil? (get-json (make-objects {})))))
