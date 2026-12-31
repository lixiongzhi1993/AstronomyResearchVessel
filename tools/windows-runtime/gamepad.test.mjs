// T-TEST Node test for the real WinMM registrations. No browser or headset required.
import assert from "node:assert/strict";
import test from "node:test";
import {installGamepad} from "./gamepad.mjs";

function runtime() {
    const api = {}, listeners = {};
    const bytes = Buffer.alloc(1200, 0xcc);
    let clock = 10, args = [];
    const memory = {
        writeU32: (p, value) => bytes.writeUInt32LE(value, p),
        readU32: p => bytes.readUInt32LE(p),
        writeU8: (p, value) => bytes.writeUInt8(value, p),
    };
    installGamepad({
        memory,
        readArg: i => args[i],
        registerDll(name) {
            assert.equal(name, "WINMM.DLL");
            return { register(key, count, run) {
                api[key] = (...values) => {
                    assert.equal(values.length, count);
                    args = values;
                    return run();
                };
            } };
        },
    }, {addEventListener: (k, f) => { listeners[k] = f; }}, () => clock);
    const send = (data = "pad1 132 -1 1 0.5 0 1 0") => listeners.message({data});
    return {api, bytes, send, listeners, read: memory.readU32, advance: dt => { clock += dt; }};
}

test("one slot, initially disconnected, focus loss and timeout disconnect it", () => {
    const {api, send, advance, listeners} = runtime();
    const read = () => api.joyGetPos(0, 8);
    assert.equal(api.joyGetNumDevs(), 1);
    assert.equal(read(), 167);
    send();
    advance(474);
    assert.equal(read(), 0);
    advance(1);
    assert.equal(read(), 167);
    for (const key of ["blur", "pagehide"]) {
        send();
        listeners[key]();
        assert.equal(read(), 167);
    }
    send();
    send("pad1 off");
    assert.equal(read(), 167);
});

test("axes and buttons preserve Android polarity, requested fields and structure bounds", () => {
    const {api, send, bytes, read} = runtime();
    send();
    assert.equal(api.joyGetPos(0, 16), 0);
    assert.deepEqual([16, 20, 24, 28, 32].map(read), [0, 65535, 65535, 132, 0xcccccccc]);
    bytes.writeUInt32LE(51, 32);
    assert.equal(api.joyGetPosEx(0, 32), 165);
    bytes.writeUInt32LE(52, 32);
    bytes.writeUInt32LE(0x81, 36);
    assert.equal(api.joyGetPosEx(0, 32), 0);
    assert.deepEqual([40, 44, 64, 68, 72].map(read), [0, 0xcccccccc, 132, 3, 0xcccccccc]);
    bytes.writeUInt32LE(0xff, 36);
    assert.equal(api.joyGetPosEx(0, 32), 0);
    assert.deepEqual([40,44,48,52,56,60,64,68,72,76].map(read),
        [0,65535,65535,32768,49151,0,132,3,65535,0xcccccccc]);
    send("pad1 0 0.0 -0.0 0 0 0.5 0");
    assert.equal(api.joyGetPosEx(0, 32), 0);
    assert.deepEqual([40,44,48,64,68].map(read), [32768,32768,32768,0,0]);
});

test("caps honor caller length for ANSI, Unicode and legacy callers", () => {
    for (const [id, base, length] of [["A",36,404],["W",68,728],["A",36,72]]) {
        const {api, send, bytes, read} = runtime();
        send();
        const call = api["joyGetDevCaps" + id];
        assert.equal(call(0, 12, 3), 165);
        assert.equal(call(0, 12, length), 0);
        assert.equal(bytes[12 + length], 0xcc);
        assert.equal(read(12 + base + 24), 10);
        assert.equal(read(12 + base + 4), 65535);
        if (length > 100) assert.equal(read(12 + base + 68), 6);
        assert.equal(bytes.toString(id === "A" ? "ascii" : "utf16le", 16, 12 + base).split("\0")[0], "Spatial gamepad");
    }
});

test("reject malformed frames, invalid axis ranges, masks and destinations", () => {
    const {api, send} = runtime();
    for (const value of ["1 0 0", "1 0 0 0 0.2 0 -1", "64 0 0 0 0 0 0", "4294967296 0 0 0 0 0 0",
        "1 1e20 0 0 0 0 0", "1 NaN 0 0 0 0 0", "1 0 0 0 0 0 Infinity", "1 0 0 0  0 0", "0 ".repeat(88)]) {
        send();
        send("pad1 " + value);
        assert.equal(api.joyGetPos(0, 12), 167);
    }
    send();
    assert.equal(api.joyGetPos(1, 12), 165);
    assert.equal(api.joyGetPos(0, 0), 165);
});
