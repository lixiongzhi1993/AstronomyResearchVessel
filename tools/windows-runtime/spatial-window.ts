import { useLayoutEffect, useRef } from "preact/hooks";

/** The system window has its own caption and no guest taskbar. Use real WM_SIZE, so clicks stay 1:1. */
export function clientSize(border: number, caption: number, menu: number) {
    return {
        w: Math.max(1, window.innerWidth - 2 * border),
        h: Math.max(1, window.innerHeight - 2 * border - caption - menu),
    };
}

/** Only fit resizable main windows. A manual restore, fixed dialog, or tool palette keeps its own size. */
export function useSpatialWindow(
    available: boolean, canMaximize: boolean, maximized: boolean,
    maximize: () => void, resize: () => void
) {
    const first = useRef(true);
    const onResize = useRef(resize);
    onResize.current = resize;
    useLayoutEffect(() => {
        if (!available || !canMaximize || !first.current) return;
        first.current = false;
        if (!maximized) maximize();
    }, [available, canMaximize, maximized, maximize]);
    useLayoutEffect(() => {
        if (!available || !maximized) return;
        let scheduled = 0;
        function fit() {
            cancelAnimationFrame(scheduled);
            scheduled = requestAnimationFrame(() => onResize.current());
        }
        window.addEventListener("resize", fit);
        return () => {
            window.removeEventListener("resize", fit);
            cancelAnimationFrame(scheduled);
        };
    }, [available, maximized]);
}
