import { installGamepad } from "./gamepad.mjs";
import type { Emulator } from "./upstream/src/lib/emu/emulator";
import { getDCFont } from "./upstream/src/lib/emu/win32/gdi32/_helpers";
import { applyFont } from "./upstream/src/lib/gdi";
import { WM_KEYDOWN, WM_KEYUP } from "./upstream/src/lib/emu/win32/types";

/** Missing ANSI font and virtual keyboard calls used by classic desktop utilities. */
export function installCompatibility(emu: Emulator) {
    installGamepad(emu);
    const gdi = emu.registerDll("GDI32.DLL");
    const user = emu.registerDll("USER32.DLL");
    const shell = emu.registerDll("SHELL32.DLL");
    const arg = (index: number) => emu.readArg(index);
    const memory = emu.memory;

    // The guest has a private virtual drive, never a path to the headset's special folders.
    shell.register("SHGetSpecialFolderLocation", 3, () => {
        if (arg(2)) memory.writeU32(arg(2), 0);
        return 0x80004005; // E_FAIL
    });
    gdi.register("GetTextFaceA", 3, () => {
        const face = getDCFont(emu, arg(0)).faceName || "Tahoma";
        if (!arg(2)) return face.length + 1;
        const capacity = arg(1) | 0;
        if (capacity <= 0) return 0;
        const text = face.slice(0, capacity - 1);
        memory.writeCString(arg(2), text);
        return text.length;
    });
    gdi.register("GetCharWidthA", 4, () => {
        const first = arg(1), last = arg(2), out = arg(3);
        if (last > 255 || last < first || !out) return 0;
        const dc = emu.getDC(arg(0));
        if (!dc) return 0;
        dc.ctx.save();
        try {
            applyFont(dc.ctx, getDCFont(emu, arg(0)));
            for (let code = first; code <= last; ++code) {
                const width = dc.ctx.measureText(String.fromCharCode(code)).width;
                memory.writeU32(out + (code - first) * 4, Math.round(width));
            }
        } finally {
            dc.ctx.restore();
        }
        return 1;
    });
    const character = () => String.fromCharCode(arg(0) & 255);
    user.register("IsCharAlphaA", 1, () => Number(/[a-z]/i.test(character())));
    user.register("IsCharUpperA", 1, () => Number(/[A-Z]/.test(character())));
    user.register("IsCharLowerA", 1, () => Number(/[a-z]/.test(character())));
    user.register("SetKeyboardState", 1, () => {
        const bytes = arg(0);
        if (!bytes) return 0;
        for (let key = 0; key < 256; ++key) {
            if (memory.readU8(bytes + key) & 128) emu.keyStates.add(key);
            else emu.keyStates.delete(key);
        }
        return 1;
    });
    // Both events stay in the virtual process. No Android key or accessibility injection.
    user.register("keybd_event", 4, () => {
        const key = arg(0) & 255;
        const released = !!(arg(2) & 2);
        const scan = ((arg(1) & 255) << 16) | ((arg(2) & 1) << 24);
        if (released) emu.keyStates.delete(key);
        else emu.keyStates.add(key);
        if (emu.mainWindow) {
            emu.postMessage(emu.mainWindow, released ? WM_KEYUP : WM_KEYDOWN, key,
                (1 | scan | (released ? 0xc0000000 : 0)) >>> 0);
        }
        return 0;
    });
    // Do not offer the host's file picker or download directory to a guest.
    emu.fs.onFileSaveExternal = undefined;
}
