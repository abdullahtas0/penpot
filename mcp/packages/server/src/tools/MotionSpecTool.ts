import { z } from "zod";
import { Tool } from "../Tool";
import { TextResponse, ToolResponse } from "../ToolResponse";
import "reflect-metadata";
import { PenpotMcpServer } from "../PenpotMcpServer";
import { ExecuteCodePluginTask } from "../tasks/ExecuteCodePluginTask";

const PLATFORMS = ["flutter", "swiftui", "compose", "web"] as const;

export type Platform = (typeof PLATFORMS)[number];

export type Easing = string | number[] | { type: "spring"; bounce: number };

/**
 * The curves of the CSS names, that are the ones Penpot uses
 */
const CURVES: Record<string, number[]> = {
    linear: [0, 0, 1, 1],
    ease: [0.25, 0.1, 0.25, 1],
    "ease-in": [0.42, 0, 1, 1],
    "ease-out": [0, 0, 0.58, 1],
    "ease-in-out": [0.42, 0, 0.58, 1],
};

/**
 * Arguments class for MotionSpecTool
 */
export class MotionSpecArgs {
    static schema = {
        shapeId: z
            .string()
            .min(1, "shapeId cannot be empty")
            .describe("Identifier of a shape, usually a whole board. The motions of everything inside are included."),
        platform: z.enum(PLATFORMS).describe("The platform of the code that will be written."),
        sessionId: Tool.SESSION_ID_SCHEMA,
    };

    shapeId!: string;

    platform!: Platform;

    sessionId?: string;
}

interface MotionData {
    id: string;
    trigger: string;
    duration: number;
    easing: Easing;
    unsupported?: object[];
}

interface MotionSpec {
    version: number;
    motions: MotionData[];
    transitions: { duration: number; easing: Easing }[];
}

function round(value: number, decimals: number): number {
    return Number(value.toFixed(decimals));
}

/**
 * Returns the constants of the spring with mass 1 that moves like the given one.
 *
 * @param duration - The duration of the spring, in milliseconds
 * @param bounce - The bounce of the spring, from 0 to 0.5
 */
export function springConstants(
    duration: number,
    bounce: number
): { stiffness: number; damping: number; dampingRatio: number } {
    const frequency = (2 * Math.PI) / (duration / 1000);
    const dampingRatio = 1 - bounce;
    return {
        stiffness: round(frequency ** 2, 2),
        damping: round(2 * dampingRatio * frequency, 2),
        dampingRatio: round(dampingRatio, 4),
    };
}

/**
 * Writes an easing with its duration as the code of a platform.
 *
 * @param platform - The platform of the code
 * @param easing - The easing as Penpot has it
 * @param duration - The duration, in milliseconds
 */
export function easingCode(platform: Platform, easing: Easing, duration: number): string {
    const seconds = round(duration / 1000, 3);

    if (typeof easing === "object" && !Array.isArray(easing)) {
        const { bounce } = easing;
        const { stiffness, damping, dampingRatio } = springConstants(duration, bounce);
        switch (platform) {
            case "flutter":
                return `CupertinoMotion(duration: Duration(milliseconds: ${duration}), bounce: ${bounce}) // package:motor`;
            case "swiftui":
                return `.spring(duration: ${seconds}, bounce: ${bounce})`;
            case "compose":
                return `spring(dampingRatio = ${dampingRatio}f, stiffness = ${stiffness}f)`;
            case "web":
                return `{ type: "spring", stiffness: ${stiffness}, damping: ${damping}, mass: 1 }`;
        }
    }

    const curve = (Array.isArray(easing) ? easing : (CURVES[easing] ?? CURVES.linear)).join(", ");
    switch (platform) {
        case "flutter":
            return `duration: Duration(milliseconds: ${duration}), curve: Cubic(${curve})`;
        case "swiftui":
            return `.timingCurve(${curve}, duration: ${seconds})`;
        case "compose":
            return `tween(durationMillis = ${duration}, easing = CubicBezierEasing(${curve
                .split(", ")
                .map((value) => `${value}f`)
                .join(", ")}))`;
        case "web":
            return `${duration}ms cubic-bezier(${curve})`;
    }
}

/**
 * Adds to each motion and transition its easing as the code of the platform, and what needs another solution there.
 */
export function describeFor(platform: Platform, spec: MotionSpec): object {
    // the scroll says where the layers are, so its motions don't take any time
    const withCode = <T extends { duration: number; easing: Easing; trigger?: string }>(item: T) =>
        item.trigger === "scroll" ? item : { ...item, code: easingCode(platform, item.easing, item.duration) };
    const hovers = platform === "web" ? [] : spec.motions.filter((motion) => motion.trigger === "hover");

    return {
        ...spec,
        platform,
        motions: spec.motions.map(withCode),
        transitions: spec.transitions.map(withCode),
        notes: [
            "Values that a step doesn't have are neutral: x 0, y 0, scale 1, rotate 0, opacity 1. " +
                "Without a step at 0 or at 1, that end is neutral.",
            "Distances are in the pixels of the design, that are the logical pixels of the platform. Times are in ms.",
            "The target number n, from 0, waits delay + n * stagger.",
            "Skip the movement when the person asked their system for less motion.",
            ...(hovers.length > 0
                ? [`There is no pointer on a phone: decide what replaces the hover of ${hovers.length} motion(s).`]
                : []),
            ...(platform !== "web" && spec.motions.some((motion) => motion.unsupported?.length)
                ? ["What is in `unsupported` has to be written by hand; tell the user about it."]
                : []),
        ],
    };
}

/**
 * Tool for getting the motions of a design as the data to write their code
 */
export class MotionSpecTool extends Tool<MotionSpecArgs> {
    /**
     * Creates a new MotionSpecTool instance.
     *
     * @param mcpServer - The MCP server instance
     */
    constructor(mcpServer: PenpotMcpServer) {
        super(mcpServer, MotionSpecArgs.schema);
    }

    public getToolName(): string {
        return "get_motion_spec";
    }

    public getToolDescription(): string {
        return (
            "Returns the motions and the animated transitions of a shape and everything inside it as JSON, " +
            "with their durations and curves written for Flutter, SwiftUI, Jetpack Compose or the web. " +
            "Use it before you write the code of an animated design, instead of guessing durations and curves."
        );
    }

    protected async executeCore(args: MotionSpecArgs): Promise<ToolResponse> {
        const code = `return penpotUtils.getMotionSpec(penpotUtils.findShapeById(${JSON.stringify(args.shapeId)}));`;
        const task = new ExecuteCodePluginTask({ code: code });
        const result = await this.mcpServer.pluginBridge.executePluginTask(task, args.sessionId);
        const spec = result.data!.result as MotionSpec | null;

        return new TextResponse(
            spec
                ? JSON.stringify(describeFor(args.platform, spec), null, 1)
                : "Neither the shape nor what is inside it has any motion."
        );
    }
}
