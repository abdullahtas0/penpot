import assert from "node:assert/strict";
import test from "node:test";
import { describeFor, easingCode, springConstants } from "./MotionSpecTool";

const spring = { type: "spring" as const, bounce: 0.3 };

test("a spring has the constants of the same movement", () => {
    assert.deepEqual(springConstants(500, 0.3), { stiffness: 157.91, damping: 17.59, dampingRatio: 0.7 });
});

test("a spring is written for each platform", () => {
    assert.match(
        easingCode("flutter", spring, 500),
        /^CupertinoMotion\(duration: Duration\(milliseconds: 500\), bounce: 0\.3\)/
    );
    assert.equal(easingCode("swiftui", spring, 500), ".spring(duration: 0.5, bounce: 0.3)");
    assert.equal(easingCode("compose", spring, 500), "spring(dampingRatio = 0.7f, stiffness = 157.91f)");
    assert.equal(easingCode("web", spring, 500), '{ type: "spring", stiffness: 157.91, damping: 17.59, mass: 1 }');
});

test("the curves with a name are the ones of the css everywhere", () => {
    assert.equal(easingCode("swiftui", "ease-out", 200), ".timingCurve(0, 0, 0.58, 1, duration: 0.2)");
    assert.equal(
        easingCode("compose", [0.4, 0, 0.2, 1], 200),
        "tween(durationMillis = 200, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))"
    );
    assert.equal(easingCode("web", "ease", 200), "200ms cubic-bezier(0.25, 0.1, 0.25, 1)");
});

test("the spec says what needs another solution on a phone", () => {
    const spec = {
        version: 1,
        motions: [
            { id: "1", trigger: "hover", duration: 500, easing: spring },
            { id: "2", trigger: "scroll", duration: 0, easing: "linear", unsupported: [{ feature: "look" }] },
        ],
        transitions: [{ duration: 300, easing: "linear" }],
    };

    const phone: any = describeFor("compose", spec);
    assert.equal(phone.motions[0].code, "spring(dampingRatio = 0.7f, stiffness = 157.91f)");
    assert.equal(phone.motions[1].code, undefined);
    assert.match(phone.transitions[0].code, /^tween/);
    assert.match(phone.notes.join(" "), /no pointer on a phone.*unsupported/);
    assert.doesNotMatch((describeFor("web", spec) as any).notes.join(" "), /phone|unsupported/);
});
