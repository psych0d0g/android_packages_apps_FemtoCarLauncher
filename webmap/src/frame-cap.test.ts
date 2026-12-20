import { describe, expect, it } from "vite-plus/test";
import { createFrameCap, type FrameSource } from "./frame-cap";

// A manual vsync: tick(now) runs the native callbacks requested so far.
function fakeSource(): FrameSource & { tick(now: number): void; pending(): number } {
    const state = { nextId: 1, callbacks: new Map<number, (now: number) => void>() };
    return {
        request(callback): number {
            const id = state.nextId;
            state.nextId += 1;
            state.callbacks.set(id, callback);
            return id;
        },
        cancel(id): void {
            state.callbacks.delete(id);
        },
        tick(now): void {
            const batch = [...state.callbacks.values()];
            state.callbacks.clear();
            for (const callback of batch) callback(now);
        },
        pending(): number {
            return state.callbacks.size;
        },
    };
}

// Drive a continuously repainting client (MapLibre during an ease) over
// [durationMs] of 60 Hz vsyncs and count the frames it got.
function framesOver(fps: number, durationMs: number): number {
    const source = fakeSource();
    const cap = createFrameCap(source, fps);
    const frames = { count: 0 };
    const repaint = (): void => {
        frames.count += 1;
        cap.request(repaint);
    };
    cap.request(repaint);
    const vsyncs = Math.floor(durationMs / (1000 / 60)) + 1;
    for (const vsync of Array.from({ length: vsyncs }, (_, i) => i)) {
        source.tick(vsync * (1000 / 60));
    }
    return frames.count;
}

describe("createFrameCap", () => {
    it("caps a continuous repaint near the configured rate", () => {
        expect(framesOver(25, 10_000)).toBeGreaterThanOrEqual(245);
        expect(framesOver(25, 10_000)).toBeLessThanOrEqual(256);
        expect(framesOver(30, 10_000)).toBeLessThanOrEqual(302);
    });

    it("runs every callback requested before a frame in that frame", () => {
        const source = fakeSource();
        const cap = createFrameCap(source, 25);
        const seen: number[] = [];
        cap.request(() => seen.push(1));
        cap.request(() => seen.push(2));
        source.tick(0);
        expect(seen).toEqual([1, 2]);
    });

    it("drops a cancelled callback and releases the native request", () => {
        const source = fakeSource();
        const cap = createFrameCap(source, 25);
        const seen: number[] = [];
        const id = cap.request(() => seen.push(1));
        cap.cancel(id);
        expect(source.pending()).toBe(0);
        source.tick(0);
        expect(seen).toEqual([]);
    });

    it("holds requests while paused and runs them after resume", () => {
        const source = fakeSource();
        const cap = createFrameCap(source, 25);
        const seen: number[] = [];
        cap.setPaused(true);
        cap.request(() => seen.push(1));
        expect(source.pending()).toBe(0);
        source.tick(0);
        expect(seen).toEqual([]);
        cap.setPaused(false);
        source.tick(100);
        expect(seen).toEqual([1]);
    });
});
