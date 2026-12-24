import { z } from "zod";
import { Tool } from "../Tool";
import { PNGImageContent, TextContent, ToolResponse } from "../ToolResponse";
import "reflect-metadata";
import { PenpotMcpServer } from "../PenpotMcpServer";
import { ExecuteCodePluginTask } from "../tasks/ExecuteCodePluginTask";

/**
 * Arguments class for PreviewMotionTool
 */
export class PreviewMotionArgs {
    static schema = {
        shapeId: z
            .string()
            .min(1, "shapeId cannot be empty")
            .describe("Identifier of the shape that starts the motion, i.e. the one with it in `shape.motions`."),
        motionId: z
            .string()
            .optional()
            .describe("Identifier of the motion. If not provided, the first motion of the shape is used."),
        moments: z
            .array(z.number().min(0).max(60000))
            .min(1)
            .max(8)
            .optional()
            .describe(
                "Up to 8 moments to take a picture of, in milliseconds since the motion starts. " +
                    "For a 'scroll' motion, and a 'drag' one without a gesture, the part of the way instead, from 0 to 1. " +
                    "If not provided, some moments along the whole motion are used."
            ),
        gesture: z
            .array(z.object({ t: z.number().min(0).max(60000), distance: z.number() }))
            .min(1)
            .max(100)
            .optional()
            .describe(
                "Only for a 'drag' motion: how far the finger is from its start, in pixels along the axis, " +
                    "at each time in milliseconds. The last place is the release, " +
                    "and the later moments show where the layer goes then."
            ),
        reducedMotion: z
            .boolean()
            .default(false)
            .describe("Whether to show what people who asked their system for less motion see."),
        sessionId: Tool.SESSION_ID_SCHEMA,
    };

    shapeId!: string;

    motionId?: string;

    moments?: number[];

    gesture?: { t: number; distance: number }[];

    reducedMotion: boolean = false;

    sessionId?: string;
}

/**
 * The result of `penpotUtils.previewMotion`, where the image is a base64 string
 */
interface MotionPreview {
    image: string;
    trigger: string;
    duration: number;
    frames: object[];
    warnings: string[];
}

/**
 * Tool for seeing how a motion plays, without changing the file
 */
export class PreviewMotionTool extends Tool<PreviewMotionArgs> {
    /**
     * Creates a new PreviewMotionTool instance.
     *
     * @param mcpServer - The MCP server instance
     */
    constructor(mcpServer: PenpotMcpServer) {
        super(mcpServer, PreviewMotionArgs.schema);
    }

    public getToolName(): string {
        return "preview_motion";
    }

    public getToolDescription(): string {
        return (
            "Shows how a motion of a shape plays: returns one image with a picture for each moment, " +
            "the values of each layer in those moments and warnings about what looks wrong. " +
            "Use it after you create or change a motion, to check that it looks as intended."
        );
    }

    protected async executeCore(args: PreviewMotionArgs): Promise<ToolResponse> {
        const { motionId, moments, gesture, reducedMotion } = args;
        const options = { motionId, moments, gesture, reducedMotion };
        const code =
            `return penpotUtils.previewMotion(penpotUtils.findShapeById(${JSON.stringify(args.shapeId)}), ` +
            `${JSON.stringify(options)});`;

        const task = new ExecuteCodePluginTask({ code: code });
        const result = await this.mcpServer.pluginBridge.executePluginTask(task, args.sessionId);
        const { image, ...values } = result.data!.result as MotionPreview;

        return new ToolResponse([
            new PNGImageContent(Buffer.from(image, "base64")),
            new TextContent(JSON.stringify(values)),
        ]);
    }
}
