// A frame-rate cap and pause switch for the OSM page's animation frames.
// MapLibre has no frame-rate option: while the camera eases (every fix of a
// moving vehicle) it repaints on every display frame, which on a Mali-T860
// head unit means a pitched vector map plus the host's blur over it at the
// GPU's limit, into thermal shutdown. MapLibre schedules every frame through
// window.requestAnimationFrame (browser.frame, looked up at call time), so
// wrapping that one function caps the whole render loop: a frame request is
// held until its slot is due, and while the host reports the map covered
// (setMapPaused) it is held until the map shows again. Animations stay
// time-correct — MapLibre interpolates by the clock, not by frame count — so a
// capped ease covers the same ground in the same time with fewer frames.

// The map's frame-rate ceiling. 20-30 is the useful range: 30 and 20 divide a
// 60 Hz display evenly, values between alternate two and three vsyncs per
// frame. Interaction (drag, pinch) is capped too and stays usable at 25.
export const MAP_MAX_FPS = 25;

// Half a 60 Hz vsync: a frame due within this much of the current vsync runs
// now rather than one vsync late, so the cap does not round down to the next
// even divisor of the display rate.
const VSYNC_SLACK_MS = 8;

type FrameCallback = (now: number) => void;

export interface FrameSource {
    request(callback: FrameCallback): number;
    cancel(id: number): void;
}

export interface FrameCap {
    request(callback: FrameCallback): number;
    cancel(id: number): void;
    setPaused(paused: boolean): void;
}

// The cap over [source] (the page's native requestAnimationFrame pair). Every
// callback requested before a frame runs in that frame, as with the native
// function; frames run no closer together than 1000 / [maxFps] ms (within
// VSYNC_SLACK_MS), and none run while paused.
export function createFrameCap(source: FrameSource, maxFps: number = MAP_MAX_FPS): FrameCap {
    const intervalMs = 1000 / maxFps;
    const state = {
        nextId: 1,
        // The callbacks waiting for the next frame, by the id handed out.
        waiting: new Map<number, FrameCallback>(),
        // The native frame request in flight, 0 for none.
        nativeId: 0,
        // When the next frame may run; 0 until the first frame.
        dueMs: 0,
        paused: false,
    };

    function onNativeFrame(now: number): void {
        state.nativeId = 0;
        if (state.paused || state.waiting.size === 0) return;
        if (state.dueMs > 0 && now < state.dueMs - VSYNC_SLACK_MS) {
            schedule();
            return;
        }
        // Keep a steady cadence across frames, but restart it after an idle
        // stretch instead of bursting to catch up.
        state.dueMs = now - state.dueMs > intervalMs ? now + intervalMs : state.dueMs + intervalMs;
        const batch = [...state.waiting.values()];
        state.waiting.clear();
        for (const callback of batch) callback(now);
    }

    function schedule(): void {
        if (state.nativeId === 0 && !state.paused && state.waiting.size > 0) {
            state.nativeId = source.request(onNativeFrame);
        }
    }

    return {
        request(callback): number {
            const id = state.nextId;
            state.nextId += 1;
            state.waiting.set(id, callback);
            schedule();
            return id;
        },
        cancel(id): void {
            state.waiting.delete(id);
            if (state.waiting.size === 0 && state.nativeId !== 0) {
                source.cancel(state.nativeId);
                state.nativeId = 0;
            }
        },
        setPaused(paused): void {
            if (state.paused === paused) return;
            state.paused = paused;
            if (paused && state.nativeId !== 0) {
                source.cancel(state.nativeId);
                state.nativeId = 0;
            }
            // Held requests (MapLibre's pending repaint) run on the first frame
            // after the map shows again.
            schedule();
        },
    };
}

// Route the page's requestAnimationFrame through a cap; returns the cap for
// the pause switch. Call before the map is constructed.
export function installFrameCap(maxFps: number = MAP_MAX_FPS): FrameCap {
    const nativeRequest = window.requestAnimationFrame.bind(window);
    const nativeCancel = window.cancelAnimationFrame.bind(window);
    const cap = createFrameCap({ request: nativeRequest, cancel: nativeCancel }, maxFps);
    window.requestAnimationFrame = (callback) => cap.request(callback);
    window.cancelAnimationFrame = (id) => cap.cancel(id);
    return cap;
}
