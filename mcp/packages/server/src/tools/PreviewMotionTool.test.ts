import assert from "node:assert/strict";
import test from "node:test";
import { ExecuteCodePluginTask } from "../tasks/ExecuteCodePluginTask";
import type { PenpotMcpServer } from "../PenpotMcpServer";
import { PreviewMotionTool } from "./PreviewMotionTool";

const PNG = Buffer.from([0x89, 0x50, 0x4e, 0x47]).toString("base64");

/**
 * Creates the tool with a plugin that always answers the same and keeps the code that it received.
 */
function createTool(result: object): { tool: PreviewMotionTool; codes: string[] } {
    const codes: string[] = [];
    const server = {
        isMultiUserMode: () => false,
        pluginBridge: {
            executePluginTask: async (task: ExecuteCodePluginTask) => {
                codes.push(task.params.code);
                return { success: true, data: { result } };
            },
        },
    } as unknown as PenpotMcpServer;
    return { tool: new PreviewMotionTool(server), codes };
}

test("preview_motion returns the pictures and the values without the image", async () => {
    const values = {
        trigger: "appear",
        duration: 819,
        frames: [{ at: 0, layers: [{ id: "1", layer: "Card", x: 0, y: 48, scale: 1, rotate: 0, opacity: 0 }] }],
        warnings: ["The motion doesn't change anything."],
    };
    const { tool } = createTool({ ...values, image: PNG });

    const response = await (tool as any).executeCore({ shapeId: "1", reducedMotion: false });

    assert.equal(response.content.length, 2);
    assert.deepEqual(
        { type: response.content[0].type, data: response.content[0].data, mimeType: response.content[0].mimeType },
        { type: "image", data: PNG, mimeType: "image/png" }
    );
    assert.deepEqual(JSON.parse(response.content[1].text), values);
});

test("preview_motion sends its arguments as data", async () => {
    const { tool, codes } = createTool({ image: PNG, frames: [], warnings: [] });

    await (tool as any).executeCore({
        shapeId: '"); evil("',
        motionId: "2",
        moments: [0, 250],
        gesture: [{ t: 200, distance: 80 }],
        reducedMotion: true,
    });

    assert.deepEqual(codes, [
        'return penpotUtils.previewMotion(penpotUtils.findShapeById("\\"); evil(\\""), ' +
            '{"motionId":"2","moments":[0,250],"gesture":[{"t":200,"distance":80}],"reducedMotion":true});',
    ]);
});
