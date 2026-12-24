;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS SUBSIDIARY SL

(ns app.util.code-gen.script-motion
  "The script of the motions that the css can't play. It doesn't need any library,
  and it only has the parts that the exported layers use."
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.common.files.helpers :as cfh]
   [app.common.geom.rect :as grc]
   [app.common.math :as mth]
   [app.common.types.shape.easing :as ctse]
   [app.common.types.shape.motion :as ctsm]
   [app.util.code-gen.motion :as cgm]
   [cuerdas.core :as str]))

;; --- Runtime

(def ^:private area-part
  "// The place of an element in the page. It doesn't move with it
const addArea = (element) => {
  const area = document.createElement('i');
  const place = () => {
    area.style.left = `${element.offsetLeft}px`;
    area.style.top = `${element.offsetTop}px`;
    area.style.width = `${element.offsetWidth}px`;
    area.style.height = `${element.offsetHeight}px`;
  };
  area.ariaHidden = 'true';
  area.style.cssText = 'position: absolute; visibility: hidden; pointer-events: none;';
  place();
  addEventListener('resize', place);
  (element.offsetParent || document.body).append(area);
  return area;
};")

(def ^:private marquee-part
  "// Marquee: the content of a board going around with its copies
motions.marquee.forEach(({ selector, horizontal, start, length, distance, options, hoverSpeed }) => {
  all(selector).forEach((board) => {
    const { offsetWidth: width, offsetHeight: height } = board;
    const size = horizontal ? width : height;
    const first = Math.min(0, Math.floor((-start - length) / distance) + 1);
    const last = Math.max(1, Math.ceil((size - start) / distance));
    const mover = document.createElement('div');
    const track = board.cloneNode(false);

    board.style.height = `${height}px`;
    if (getComputedStyle(board).position === 'static') board.style.position = 'relative';
    mover.style.cssText = `position: absolute; left: ${-board.clientLeft}px; top: ${-board.clientTop}px;`;
    // It has the layout of the board, but it's not painted
    track.style.cssText = `position: absolute; left: 0; top: 0; margin: 0;
      width: ${width}px; height: ${height}px; opacity: 1; overflow: visible;
      background: none; border-color: transparent; border-image: none; box-shadow: none;
      filter: none; backdrop-filter: none; transform: none; translate: none; rotate: none;
      scale: none; transition: none; animation: none;`;
    track.append(...board.childNodes);
    for (let index = first; index <= last; index += 1) {
      const copy = index === 0 ? track : track.cloneNode(true);
      copy.style[horizontal ? 'left' : 'top'] = `${index * distance}px`;
      if (index !== 0) copy.ariaHidden = 'true';
      mover.append(copy);
    }
    board.append(mover);

    const end = horizontal ? `${-distance}px 0px` : `0px ${-distance}px`;
    const animation = mover.animate([{ translate: '0px 0px' }, { translate: end }], {
      ...options,
      iterations: Infinity,
    });
    new IntersectionObserver((entries) => {
      if (entries.at(-1).isIntersecting) animation.play();
      else animation.pause();
    }).observe(board);
    board.addEventListener('pointerenter', ({ pointerType }) => {
      if (pointerType !== 'touch') animation.updatePlaybackRate(hoverSpeed);
    });
    board.addEventListener('pointerleave', () => animation.updatePlaybackRate(1));
  });
});")

(def ^:private split-part
  "// Divide a text in words or letters. Returns them and how to leave it as before
const splitText = (element, by) => {
  const segmenter = new Intl.Segmenter(undefined, {
    granularity: by === 'word' ? 'word' : 'grapheme',
  });
  const nodes = [...element.querySelectorAll('.text-node')];
  const texts = nodes.map((node) => node.textContent);
  const pieces = [];

  nodes.forEach((node, position) => {
    const parts = [];
    for (const { segment, isWordLike } of segmenter.segment(texts[position])) {
      const word = by === 'letter' || isWordLike;
      const previous = parts.at(-1);
      if (!segment.trim()) {
        parts.push({ text: segment, space: true });
      } else if (previous && !previous.space && (!word || previous.open)) {
        // The punctuation goes with its word
        previous.text += segment;
        previous.open = previous.open && !word;
      } else {
        parts.push({ text: segment, open: !word });
      }
    }

    const capitalize = getComputedStyle(node).textTransform === 'capitalize';
    let word = null;
    node.replaceChildren();
    parts.forEach(({ text, space }) => {
      if (space) {
        word = null;
        node.append(text);
        return;
      }
      const piece = document.createElement('span');
      piece.style.display = 'inline-block';
      piece.textContent = text;
      pieces.push(piece);
      if (by === 'word') {
        node.append(piece);
        return;
      }
      if (word && capitalize) piece.style.textTransform = 'none';
      if (!word) {
        // The lines don't break in the middle of a word
        word = document.createElement('span');
        word.style.cssText = 'display: inline-block; white-space: nowrap;';
        node.append(word);
      }
      word.append(piece);
    });
  });

  return {
    pieces,
    restore: () => nodes.forEach((node, position) => {
      node.textContent = texts[position];
    }),
  };
};")

(def ^:private play-part
  "// Returns the functions that play the motion of an element, and that take it back
const prepare = (element, { frames, options, still }) => {
  const animation = element.animate(frames, { ...options, fill: 'both' });
  animation.pause();
  // The css can move it again after it
  animation.onfinish = () => still && animation.cancel();
  return {
    play: () => animation.play(),
    cancel: () => animation.cancel(),
    reset: () => {
      animation.pause();
      animation.currentTime = 0;
    },
  };
};")

(def ^:private play-pieces-part
  "// Like the other one, but the pieces of the text go one after the other
const prepareText = (element, target) => {
  const whole = prepare(element, target);
  const { frames, options, split } = target;
  let shown = false;
  let restore = null;
  return {
    play: async () => {
      shown = true;
      await document.fonts.ready;
      if (!shown || restore) return;
      const text = splitText(element, split.by);
      if (text.pieces.length < 2 || text.pieces.length > 400) {
        text.restore();
        whole.play();
        return;
      }
      restore = text.restore;
      const animations = text.pieces.map((piece, index) => piece.animate(frames, {
        ...options,
        delay: options.delay + index * split.each,
        fill: 'both',
      }));
      whole.cancel();
      animations.at(-1).onfinish = () => {
        restore?.();
        restore = null;
      };
    },
    reset: () => {
      shown = false;
      restore?.();
      restore = null;
      whole.reset();
    },
  };
};")

(defn- appear-part
  [split?]
  (dm/str
   "// The layers that wait to be in the screen
motions.appear.forEach(({ owner, amount, again, targets }) => {
  const [trigger] = all(owner);
  if (!trigger) return;
  const layers = targets.flatMap((target) => all(target.selector).map((element) => (
    " (if split? "target.split ? prepareText(element, target) : prepare(element, target)" "prepare(element, target)") "
  )));
  const area = addArea(trigger);
  // The ones that are bigger than the screen can't show more than what fits in it
  const fit = (screen, size) => (size > 0 ? Math.min(1, screen / size) : 1);
  const threshold = amount
    * fit(innerWidth, area.offsetWidth)
    * fit(innerHeight, area.offsetHeight);
  let shown = false;
  const observer = new IntersectionObserver((entries) => {
    const { isIntersecting, intersectionRatio } = entries.at(-1);
    if (!isIntersecting) {
      if (shown) layers.forEach(({ reset }) => reset());
      shown = false;
    } else if (!shown && intersectionRatio >= threshold - 0.001) {
      shown = true;
      layers.forEach(({ play }) => play());
      if (!again) observer.disconnect();
    }
  }, { threshold: [0, threshold] });
  observer.observe(area);
});"))

(def ^:private scroll-part
  "// The layers that go with the scroll, all in the same frame
const layers = new Map();
motions.scroll.forEach(({ owner, range: [start, end], targets }) => {
  const [trigger] = all(owner);
  if (!trigger) return;
  const area = addArea(trigger);
  targets.forEach(({ selector, frames, easing }) => all(selector).forEach((element) => {
    const animation = element.animate(frames, { duration: 1000, easing, fill: 'both' });
    animation.pause();
    layers.set(element, [...(layers.get(element) || []), { animation, area, start, end }]);
  }));
});
const getProgress = ({ area, start, end }) => {
  const { top, height } = area.getBoundingClientRect();
  const progress = (innerHeight - top) / (innerHeight + height);
  return Math.min(1, Math.max(0, (progress - start) / (end - start)));
};
let pending = false;
const move = () => {
  pending = false;
  const places = [...layers.values()].map((tracks) => (
    tracks.map((track) => ({ ...track, progress: getProgress(track) }))
  ));
  places.forEach((tracks) => {
    // With more than one, it's the last that started
    const current = tracks.filter(({ progress }) => progress > 0).at(-1) || tracks[0];
    tracks.forEach((track) => {
      if (track !== current) {
        track.animation.cancel();
        return;
      }
      if (track.animation.playState !== 'paused') track.animation.pause();
      track.animation.currentTime = track.progress * 1000;
    });
  });
};
const onScroll = () => {
  if (!pending) requestAnimationFrame(move);
  pending = true;
};
addEventListener('scroll', onScroll, { passive: true });
addEventListener('resize', onScroll);
move();")

(def ^:private state-part
  "// The layers that move when the pointer is over another one
motions.state.forEach(({ owner, selector, name, press }) => {
  const set = (active) => () => all(selector).forEach((element) => (
    element.classList.toggle(name, active)
  ));
  all(owner).forEach((element) => {
    const listen = (events, action) => events.forEach((event) => (
      element.addEventListener(event, action)
    ));
    if (press) {
      listen(['pointerdown'], set(true));
      listen(['pointerup', 'pointerleave', 'pointercancel'], set(false));
      return;
    }
    listen(['pointerenter'], ({ pointerType }) => pointerType !== 'touch' && set(true)());
    listen(['focus'], () => element.matches(':focus-visible') && set(true)());
    listen(['pointerleave', 'blur'], set(false));
  });
});")

(def ^:private drag-part
  "// The layers that go with the pointer. When it leaves, a spring takes them with
// the same speed, and that is why each frame is written here
const dragged = new Map();
const sample = (steps, at) => {
  const index = steps.findIndex((step, position) => position > 0 && at <= step.at);
  const end = index < 0 ? steps.length - 1 : index;
  const [a, b] = [steps[end - 1], steps[end]];
  const part = (at - a.at) / (b.at - a.at);
  const get = (key) => a[key] + (b[key] - a[key]) * part;
  return {
    x: get('x'),
    y: get('y'),
    rotate: get('rotate'),
    scale: Math.max(0, get('scale')),
    opacity: Math.min(1, Math.max(0, get('opacity'))),
  };
};
const draw = (element) => {
  const tracks = dragged.get(element);
  const { x, y, rotate, scale, opacity } = tracks
    .map(({ steps, progress }) => sample(steps, progress))
    .reduce((a, b) => ({
      x: a.x + b.x,
      y: a.y + b.y,
      rotate: a.rotate + b.rotate,
      scale: a.scale * b.scale,
      opacity: a.opacity * b.opacity,
    }));
  // Nothing stays in the ones that are in their place, so the css can move them
  const still = !x && !y && !rotate && scale === 1 && opacity === 1;
  element.style.transition = still ? '' : 'none';
  element.style.translate = x || y ? `${x}px ${y}px` : '';
  element.style.rotate = rotate ? `${rotate}deg` : '';
  element.style.scale = scale === 1 ? '' : `${scale}`;
  element.style.opacity = opacity === 1 ? '' : `${opacity * tracks[0].base}`;
};
// Out of the ends the layer goes slower, as if something was holding it
const limit = 0.15;
const rubber = (value) => limit * (1 - Math.exp(-value / limit));
const stretch = (value) => -limit * Math.log(1 - Math.min(value, 0.99 * limit) / limit);
const toProgress = (value) => {
  if (value < 0) return -rubber(-value);
  return value > 1 ? 1 + rubber(value - 1) : value;
};
const toValue = (progress) => {
  if (progress < 0) return -stretch(-progress);
  return progress > 1 ? 1 + stretch(progress - 1) : progress;
};
const spring = (bounce, from, to, velocity, time) => {
  const angular = 2 * Math.PI;
  const damping = 1 - bounce;
  const decay = Math.exp(-damping * angular * time);
  const push = velocity + damping * angular * (from - to);
  if (damping >= 1) return to + decay * (from - to + push * time);
  const speed = angular * Math.sqrt(1 - damping * damping);
  return to + decay * (
    (from - to) * Math.cos(speed * time) + (push / speed) * Math.sin(speed * time)
  );
};
let busy = null;
motions.drag.forEach(({ owner, axis, distance, release, snaps, duration, bounce, targets }) => {
  const [trigger] = all(owner);
  if (!trigger) return;
  const tracks = targets.flatMap(({ selector, origin, ...target }) => (
    all(selector).map((element) => {
      const track = { ...target, element, progress: 0 };
      if (origin) element.style.transformOrigin = origin;
      dragged.set(element, [...(dragged.get(element) || []), track]);
      return track;
    })
  ));
  const place = (event) => (axis === 'x' ? event.clientX : event.clientY);
  const near = (value) => snaps.reduce((a, b) => (
    Math.abs(value - b) < Math.abs(value - a) ? b : a
  ));
  const getEnd = (predicted) => {
    if (snaps) return near(predicted);
    return release === 'stay' && predicted >= 0.5 ? 1 : 0;
  };
  let progress = 0;
  let frame = null;
  let press = null;

  const move = (value) => {
    progress = value;
    tracks.forEach((track) => {
      track.progress = value;
      draw(track.element);
    });
  };
  const stop = () => {
    const moving = frame !== null;
    cancelAnimationFrame(frame);
    frame = null;
    return moving;
  };
  const settle = (to, velocity, onEnd) => {
    const from = progress;
    let start = null;
    const finish = () => {
      frame = null;
      move(to);
      onEnd?.();
    };
    const step = (time) => {
      start ??= time;
      const next = spring(bounce, from, to, velocity * duration / 1000, (time - start) / duration);
      if (time > start && Math.abs(next - to) < 0.0005 && Math.abs(next - progress) < 0.0005) {
        finish();
        return;
      }
      move(next);
      frame = requestAnimationFrame(step);
    };
    stop();
    if (reduced.matches || !duration) finish();
    else frame = requestAnimationFrame(step);
  };
  const getVelocity = (time) => {
    const recent = press.places.filter(([at]) => at >= time - 100);
    if (!recent.length || recent[0][0] >= time) return 0;
    return 1000 * (recent.at(-1)[1] - recent[0][1]) / (time - recent[0][0]);
  };

  const onMove = (event) => {
    if (event.pointerId !== press.id || (busy && busy !== trigger)) return;
    if (!press.dragging) {
      const x = Math.abs(event.clientX - press.x);
      const y = Math.abs(event.clientY - press.y);
      if (Math.hypot(x, y) <= 8 || (x > y ? 'x' : 'y') !== axis) return;
      // The first one that hears it is the one inside
      if (busy) return;
      busy = trigger;
      press.dragging = true;
      press.value = toValue(progress);
      press.places = [[press.time, progress]];
      trigger.style.cursor = 'grabbing';
      trigger.setPointerCapture(event.pointerId);
    }
    move(toProgress(press.value + (place(event) - place(press.event)) / distance));
    press.places = [...press.places.slice(-30), [event.timeStamp, progress]];
  };
  const onUp = (event) => {
    if (event.pointerId !== press.id) return;
    removeEventListener('pointermove', onMove);
    removeEventListener('pointerup', onUp);
    removeEventListener('pointercancel', onUp);
    if (press.dragging) {
      const velocity = getVelocity(event.timeStamp);
      // The browser thinks that it's a click too
      const onClick = (click) => {
        click.stopPropagation();
        click.preventDefault();
      };
      addEventListener('click', onClick, { capture: true, once: true });
      setTimeout(() => removeEventListener('click', onClick, { capture: true }));
      busy = null;
      trigger.style.cursor = 'grab';
      settle(getEnd(progress + velocity * 0.2), velocity);
    } else if (press.caught) {
      settle(getEnd(progress), 0);
    }
    press = null;
  };

  const touchAction = axis === 'x' ? 'pan-y' : 'pan-x';
  const { touchAction: other } = trigger.style;
  trigger.style.touchAction = other && other !== touchAction ? 'none' : touchAction;
  trigger.style.cursor = 'grab';
  trigger.style.userSelect = 'none';
  if (trigger.tabIndex < 0) trigger.tabIndex = 0;
  trigger.addEventListener('dragstart', (event) => event.preventDefault());
  trigger.addEventListener('pointerdown', (event) => {
    if (press || event.button !== 0) return;
    press = {
      event,
      id: event.pointerId,
      x: event.clientX,
      y: event.clientY,
      time: event.timeStamp,
      // What was going to its place stays in the hand
      caught: stop(),
    };
    addEventListener('pointermove', onMove);
    addEventListener('pointerup', onUp);
    addEventListener('pointercancel', onUp);
  });
  trigger.addEventListener('keydown', (event) => {
    if (event.target !== trigger || !['Enter', ' '].includes(event.key)) return;
    const stops = snaps || [0, 1];
    event.preventDefault();
    settle(stops.find((value) => value > progress + 0.01) ?? stops[0], 0, () => {
      if (release === 'back') settle(0, 0);
    });
  });
  move(0);
});")

;; --- Data

(defn- get-frames
  [steps base]
  (let [steps   (ctsm/complete-steps steps)
        changed (cgm/changed-values steps)]
    (mapv #(into {:offset (:at %)} (cgm/values->properties base changed %)) steps)))

(defn- gradient-text?
  "It's painted behind the letters, so they can't go away from it."
  [shape]
  (->> (tree-seq :children :children (:content shape))
       (some #(some :fill-color-gradient (:fills %)))
       (boolean)))

(defn- get-split
  [{:keys [target shape]}]
  (when (and (some? (:split target))
             (cfh/text-shape? shape)
             (not (gradient-text? shape)))
    (merge ctsm/default-split (:split target))))

(defn- group-motions
  "One element for each motion, with all its targets."
  [tracks f]
  (->> (group-by (juxt #(-> % :owner :id) #(-> % :motion :id)) tracks)
       (vals)
       (mapv f)))

(defn- get-appear
  [objects tracks]
  (let [{:keys [owner motion]} (first tracks)]
    {:owner (cgm/selector objects owner)
     :amount (get motion :amount ctsm/default-amount)
     :again (= :every-time (:repeat motion))
     :targets (mapv (fn [{:keys [target shape index] :as track}]
                      (let [split (get-split track)
                            end   (peek (ctsm/complete-steps (:steps target)))]
                        (cond-> {:selector (cgm/selector objects shape)
                                 :frames (get-frames (:steps target)
                                                     ;; The pieces are inside of the layer
                                                     (if split 1 (cgm/base-opacity objects shape)))
                                 :options {:duration (ctse/play-duration (:duration motion) (:easing motion))
                                           :delay (ctsm/target-delay motion index)
                                           :easing (ctse/easing->css (:easing motion))}
                                 :still (empty? (cgm/changed-values [end]))}
                          (some? split)
                          (assoc :split split))))
                    tracks)}))

(defn- get-scroll
  [objects tracks]
  (let [{:keys [owner motion]} (first tracks)]
    {:owner (cgm/selector objects owner)
     :range (get motion :range ctsm/default-range)
     :targets (mapv (fn [{:keys [target shape]}]
                      {:selector (cgm/selector objects shape)
                       :frames (get-frames (:steps target) (cgm/base-opacity objects shape))
                       :easing (ctse/easing->css (:easing motion))})
                    tracks)}))

(defn- get-drag
  [objects tracks]
  (let [{:keys [owner motion]}                (first tracks)
        {:keys [axis distance release snaps]} (:drag motion)]
    (d/without-nils
     {:owner (cgm/selector objects owner)
      :axis (d/name axis)
      :distance distance
      :release (some-> release d/name)
      :snaps (not-empty snaps)
      :duration (:duration motion)
      :bounce (-> motion :easing :bounce)
      :targets (mapv (fn [{:keys [target shape]}]
                       (d/without-nils
                        {:selector (cgm/selector objects shape)
                         :origin (cgm/get-origin motion)
                         :base (cgm/base-opacity objects shape)
                         :steps (ctsm/complete-steps (:steps target))}))
                     tracks)})))

(defn- get-marquee
  [objects {:keys [motion shape]}]
  (when-let [content (->> (map #(get objects %) (:shapes shape))
                          (remove :hidden)
                          (keep (comp grc/points->rect :points))
                          (seq)
                          (grc/join-rects))]
    (let [{:keys [direction speed hover-speed] :as marquee} (:marquee motion)
          selrect            (:selrect shape)
          {:keys [distance]} (ctsm/marquee-layout marquee selrect content)
          horizontal?        (contains? #{:left :right} direction)
          [start size]       (if horizontal? [:x :width] [:y :height])]
      {:selector (cgm/selector objects shape)
       :horizontal horizontal?
       :start (mth/precision (- (get content start) (get selrect start)) 2)
       :length (mth/precision (get content size) 2)
       :distance (mth/precision distance 2)
       :options {:duration (mth/precision (* 1000 (/ distance speed)) 0)
                 :direction (if (contains? #{:left :up} direction) "normal" "reverse")}
       :hoverSpeed hover-speed})))

(defn- get-state
  [objects {:keys [owner motion shape] :as track}]
  {:owner (cgm/selector objects owner)
   :selector (cgm/selector objects shape)
   :name (cgm/state-class track)
   :press (= :press (:trigger motion))})

(defn- indent
  [text]
  (->> (str/split text #"\n")
       (map #(if (str/blank? %) % (dm/str "  " %)))
       (str/join "\n")))

(defn generate-script
  "The script of all the motions that need it, or nil if there is none."
  [objects shapes]
  (let [tracks  (group-by #(cgm/script-kind objects %) (cgm/get-tracks objects shapes))
        motions (d/without-nils
                 {:marquee (not-empty (into [] (keep #(get-marquee objects %)) (:marquee tracks)))
                  :appear  (not-empty (group-motions (:appear tracks) #(get-appear objects %)))
                  :scroll  (not-empty (group-motions (:scroll tracks) #(get-scroll objects %)))
                  :state   (not-empty (mapv #(get-state objects %) (:state tracks)))
                  :drag    (not-empty (group-motions (:drag tracks) #(get-drag objects %)))})
        split?  (boolean (some :split (mapcat :targets (:appear motions))))]
    (when (seq motions)
      (dm/str
       "(() => {\n"
       (->> [(dm/str "const motions = " (js/JSON.stringify (clj->js motions) nil 2) ";")
             (dm/str "const all = (selector) => [...document.querySelectorAll(selector)];\n"
                     "const reduced = matchMedia('(prefers-reduced-motion: reduce)');")
             ;; They are how the page is used, so they also work with less motion
             (when (:drag motions) drag-part)
             (when (seq (dissoc motions :drag))
               "// Without them everything is already in its place
if (reduced.matches) return;")
             (when (or (:appear motions) (:scroll motions)) area-part)
             ;; It goes first, so the others find the copies
             (when (:marquee motions) marquee-part)
             (when split? split-part)
             (when (:appear motions) play-part)
             (when split? play-pieces-part)
             (when (:appear motions) (appear-part split?))
             (when (:scroll motions) scroll-part)
             (when (:state motions) state-part)]
            (remove nil?)
            (map indent)
            (str/join "\n\n"))
       "\n})();\n"))))
