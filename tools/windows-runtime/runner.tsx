import { render } from "preact";
import { EmulatorView } from "./upstream/src/components/EmulatorView";
import { parsePE } from "./upstream/src/lib/pe";
import { installCompatibility } from "./compat";

// Limited outbound channel. Never hand a Java object to guest-controlled content.
let finished = false;
function report(state: "ready" | "closed" | "incompatible" | "failed" | "minimize") {
    if (finished) return;
    finished = state !== "ready" && state !== "minimize";
    document.title = "win32/" + state;
}

window.addEventListener("error", () => report("failed"));
window.addEventListener("unhandledrejection", () => report("failed"));
window.addEventListener("guest-unsupported", () => report("incompatible"));

async function run() {
    const response = await fetch("/program.exe", { cache: "no-store", credentials: "omit" });
    if (!response.ok) throw Error("missing executable");
    const arrayBuffer = await response.arrayBuffer();
    const peInfo = parsePE(arrayBuffer);
    if (peInfo.isNE || peInfo.isMZ || peInfo.coffHeader.machine !== 0x14c ||
        (peInfo.coffHeader.characteristics & 0x2000)) {
        report("incompatible");
        return;
    }
    const exeName = new URLSearchParams(location.search).get("name") || "application.exe";
    render(<EmulatorView
        arrayBuffer={arrayBuffer} peInfo={peInfo} exeName={exeName}
        onSetupEmulator={installCompatibility}
        onStop={() => report("closed")}
        onMinimize={() => {
            report("minimize");
            setTimeout(() => report("ready"), 250);
        }}
        onReady={() => report("ready")}
    />, document.getElementById("app")!);
}

run().catch(() => report("failed"));
