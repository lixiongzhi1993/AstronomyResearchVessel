// One private WebView per Win32 process. No access to device IDs, text, pose, or network.
const INVALID = 165, UNPLUGGED = 167;
const STALE_MS = 475;
const MASK = 0x3bf; // A B X Y, shoulders, Start, stick buttons. No system keys.

function decode(value) {
    if (typeof value !== "string" || value.length > 128 || !value.startsWith("pad1 ")) return null;
    const fields = value.slice(5).split(" ");
    if (fields.length !== 7 || fields.some(s => !/^-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?$/.test(s))) return null;
    const [buttons, lx, ly, rx, ry, lt, rt] = fields.map(Number);
    if (!Number.isInteger(buttons) || buttons < 0 || buttons > MASK || (buttons & ~MASK) ||
        [lx, ly, rx, ry].some(n => Math.abs(n) > 1) || lt < 0 || rt < 0 || lt > 1 || rt > 1) return null;
    const stick = n => Math.round((n + 1) * 32767.5);
    const trigger = n => Math.round(n * 65535);
    return {buttons, axes: [stick(lx), stick(ly), trigger(lt), stick(ry), stick(rx), trigger(rt)]};
}

/** JOYINFO + JOYINFOEX and ANSI/wide JOYCAPS, using the guest's 32-bit ABI. */
export function installGamepad(emu, surface = window, now = () => performance.now()) {
    const winmm = emu.registerDll("WINMM.DLL");
    const mem = emu.memory;
    const arg = i => emu.readArg(i);
    let report = null;
    let deadline = 0;
    const clear = () => { report = null; };
    surface.addEventListener("message", event => {
        if (typeof event.data !== "string" || !event.data.startsWith("pad1 ")) return;
        report = decode(event.data); // Includes explicit "pad1 off" and malformed messages.
        deadline = now() + STALE_MS;
    });
    surface.addEventListener("pagehide", clear);
    surface.addEventListener("blur", clear);
    function poll(run) {
        if (arg(0) !== 0 || !arg(1)) return INVALID;
        if (now() >= deadline) clear();
        return report ? run(arg(1), report) : UNPLUGGED;
    }

    // NumDevs counts supported slots. Applications detect presence via joyGetPos.
    winmm.register("joyGetNumDevs", 0, () => 1);
    winmm.register("joyGetPos", 2, () => poll((p, {axes, buttons}) => {
        for (let i = 0; i < 3; ++i) mem.writeU32(p + 4 * i, axes[i]);
        mem.writeU32(p + 12, buttons);
        return 0;
    }));
    winmm.register("joyGetPosEx", 2, () => poll((p, {axes, buttons}) => {
        if (mem.readU32(p) < 52) return INVALID;
        const flags = mem.readU32(p + 4);
        for (let i = 0; i < 6; ++i) if (flags & (1 << i)) mem.writeU32(p + 8 + 4 * i, axes[i]);
        if (flags & 0x80) {
            mem.writeU32(p + 32, buttons);
            mem.writeU32(p + 36, buttons ? 32 - Math.clz32(buttons & -buttons) : 0);
        }
        if (flags & 0x240) mem.writeU32(p + 40, 0xffff);
        return 0;
    }));

    for (const [suffix, stride] of [["A", 1], ["W", 2]]) {
        winmm.register("joyGetDevCaps" + suffix, 3, () => poll(p => {
            const base = 4 + 32 * stride;
            const length = Math.min(arg(2) >>> 0, base + 76 + (32 + 260) * stride);
            if (length < base + 36) return INVALID;
            for (let n = 0; n < length; ++n) mem.writeU8(p + n, 0);
            const name = "Spatial gamepad";
            for (let i = 0; i < name.length; ++i) mem.writeU8(p + 4 + i * stride, name.charCodeAt(i));
            const fields = [0, 65535, 0, 65535, 0, 65535, 10, 1, 1000, 0, 65535, 0, 65535, 0, 65535, 15, 6, 6, 10];
            for (let i = 0; i < fields.length && base + 4 * i + 4 <= length; ++i) {
                mem.writeU32(p + base + 4 * i, fields[i]);
            }
            return 0;
        }));
    }
}
