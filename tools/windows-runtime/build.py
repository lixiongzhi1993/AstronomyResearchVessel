"""Rebuild only the WebView payload. Regular Gradle builds use the pinned local assets."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parents[1] / "app/src/main/assets/windows"
REVISION = "41d35ce0a30252c7608f996358b6c81e513c9349"
ARCHIVE_HASH = "699c09b09c487d49ae92005e01e102031f776fbf088146a719807b9d1b37782a"
URL = f"https://codeload.github.com/lqs/retrotick/zip/{REVISION}"


def replace_once(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f"Runtime source changed around {old[:60]!r}")
    return source.replace(old, new)


def omit_until(text, first, next_line):
    start = text.index(first)
    end = text.index(next_line, start)
    return text[:start] + text[end:]


def adapt_components(source):
    """Keep the emulator view, let Android own window lifecycle, permission and file selection."""
    # Replace only the pinned, unimplemented joystick registrations. The adapter
    # uses WinMM's regular import table, never an Android JS interface.
    winmm = source / "lib/emu/win32/winmm.ts"
    text = winmm.read_text(encoding="utf-8")
    head, marker, stub = text.partition("  // Joystick APIs")
    if not marker or stub.count("winmm.register(") != 5 or stub.count("JOYERR_UNPLUGGED") != 5:
        raise ValueError("Unexpected WinMM joystick implementation")
    winmm.write_text(head + "}\n", encoding="utf-8")
    view = source / "components/EmulatorView.tsx"
    text = view.read_text(encoding="utf-8")
    text = omit_until(text, "      // Wire up browser download", "      onSetupEmulator?.(emu);")
    text = omit_until(text, "      (globalThis as typeof globalThis & { __emu?", "      onRegisterCloseHandler?.")
    text = replace_once(text, "setCrashInfo({ eip, description }); onReady?.();",
                        "window.dispatchEvent(new Event('guest-unsupported'));")
    text = omit_until(text, "        if (emu.isConsole) {\n          // Keep window open", "        onStop();")
    text = replace_once(text, "emu.onReboot = () => { location.reload(); };", "emu.onReboot = onStop;")
    text = replace_once(text, "console.error('Emulator error:', err);", "window.dispatchEvent(new Event('guest-unsupported'));")
    text = replace_once(text, "setWindowPos({ x, y });\n        }\n        if (canvas",
                        "setWindowPos({ x: Math.max(0, (window.innerWidth - wnd.width) / 2), "
                        "y: Math.max(0, (window.innerHeight - wnd.height) / 2) });\n        }\n        if (canvas")
    text = replace_once(text, "      emu.postMessage(emu.mainWindow, WM_SYSCOMMAND, SC_MINIMIZE, 0);",
                        "      // The spatial window handles minimize and restore.")
    text = "import { clientSize, useSpatialWindow } from '../../../spatial-window';\n" + text
    text = replace_once(text, "      const TASKBAR_HEIGHT = 30;\n      const dw = window.innerWidth;\n"
                        "      const dh = window.innerHeight - captionH - menuH - TASKBAR_HEIGHT;",
                        "      const { w: dw, h: dh } = clientSize(getBorderWidth(windowStyle), captionH, menuH);")
    text = replace_once(text, "[maximized, windowPos, canvasSize, menus.length, applyCanvasToEmu]",
                        "[maximized, windowPos, canvasSize, menus.length, applyCanvasToEmu, windowStyle]")
    text = replace_once(text, "  const handleTitleBarDblClick = useCallback(() => {", """
  useSpatialWindow(
    hasMainWindow && windowReady && !isConsole && !minimized,
    !!(windowStyle & WS_MAXIMIZEBOX) && !!(windowStyle & WS_THICKFRAME),
    maximized,
    handleMaximize,
    () => {
      const emu = emuRef.current;
      if (!emu?.mainWindow) return;
      emu.screenWidth = window.innerWidth;
      emu.screenHeight = window.innerHeight;
      const caption = (windowStyle & WS_CAPTION) === WS_CAPTION ? 21 : 0;
      const size = clientSize(getBorderWidth(windowStyle), caption, menus.length ? 20 : 0);
      if (size.w === canvasSize.w && size.h === canvasSize.h) return;
      setCanvasSize(size);
      applyCanvasToEmu(size.w, size.h);
    },
  );

  const handleTitleBarDblClick = useCallback(() => {""")
    view.write_text(text, encoding="utf-8")
    dialog = source / "components/win2k/FileDialog.tsx"
    text = replace_once(dialog.read_text(encoding="utf-8"), "['C', 'D', 'Z']", "['C', 'D']")
    text = omit_until(text, "  const onImportFromPC =", "  const onNewFolder =")
    text = omit_until(text, "          {/* --- Import from PC button", "        </div>\n      </Window>")
    # Avoid controlled-input echoes during Android IME composition. A Chinese period is a
    # common substitution for a file extension separator and is lost by ANSI Win32 programs.
    text = replace_once(text, "  const [fileName, setFileName] = useState(initialFileName || '');", """
  const nameBox = useRef<HTMLInputElement>(null);
  const setFileName = useCallback((name: string) => {
    if (nameBox.current) nameBox.current.value = name;
  }, []);""")
    text = replace_once(text, "    const name = fileName.trim();",
                        r"    const name = (nameBox.current?.value || '').trim().replace(/[。．﹒]\s*/g, '.');")
    text = replace_once(text, "[fileName, currentDir, entries, navigateTo, confirmOpen]",
                        "[currentDir, entries, navigateTo, confirmOpen]")
    text = replace_once(text, "              value={fileName}\n"
                        "              onInput={(e) => setFileName((e.target as HTMLInputElement).value)}",
                        """              ref={nameBox}
              defaultValue={initialFileName || ''}
              inputMode="url" autoCapitalize="off" autoCorrect="off"
              spellCheck={false} autoComplete="off" """.rstrip())
    dialog.write_text(text, encoding="utf-8")
    # Programmatic autofocus resets userEditing. The very first keystroke must also mark it active,
    # otherwise the Win32 EN_CHANGE echo jumps the caret to zero before the second character.
    edit = source / "components/win2k/Edit.tsx"
    text = replace_once(edit.read_text(encoding="utf-8"), "    onTextChange((e.target",
                        "    userEditing.current = true;\n    onTextChange((e.target")
    edit.write_text(text, encoding="utf-8")


def build(dest, archive, offline):
    if archive is None:
        archive = dest / "upstream.zip"
        urllib.request.urlretrieve(URL, archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != ARCHIVE_HASH:
        raise ValueError("Unexpected RetroTick archive")
    upstream = dest / "upstream"
    with zipfile.ZipFile(archive) as bundle:
        for entry in bundle.infolist():
            relative = entry.filename.removeprefix(f"retrotick-{REVISION}/")
            if entry.is_dir() or not (relative == "LICENSE" or relative.startswith("src/")):
                continue
            target = upstream / relative
            if not target.resolve().is_relative_to(upstream):
                raise ValueError("Unexpected path")
            target.parent.mkdir(exist_ok=True, parents=True)
            target.write_bytes(bundle.read(entry))
    adapt_components(upstream / "src")
    for name in ("package.json", "package-lock.json", "runner.tsx", "compat.ts", "spatial-window.ts", "gamepad.mjs"):
        shutil.copyfile(HERE / name, dest / name)
    npm = shutil.which("npm.cmd") or shutil.which("npm")
    subprocess.run([npm, "ci", "--ignore-scripts", "--no-fund", "--no-audit",
                    *(["--offline"] if offline else [])], cwd=dest, check=True)
    subprocess.run(["node", "node_modules/esbuild/bin/esbuild", "runner.tsx", "--bundle",
                    "--jsx=automatic", "--jsx-import-source=preact", "--minify", "--target=chrome110",
                    "--pure:console.log", "--pure:console.debug", "--pure:console.warn", "--pure:console.error",
                    "--outfile=runner.js"], cwd=dest, check=True)
    sections = [
        ("RetroTick " + REVISION + " (modified)", upstream / "LICENSE"),
        ("Preact 10.29.1", dest / "node_modules/preact/LICENSE"),
        ("clsx 2.1.1", dest / "node_modules/clsx/license"),
        ("fflate 0.8.2", dest / "node_modules/fflate/LICENSE"),
    ]
    (dest / "NOTICE.txt").write_text(
        "\n\n".join(f"{label}\n\n{path.read_text(encoding='utf-8').strip()}" for label, path in sections) + "\n",
        encoding="utf-8", newline="\n",
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if args.offline and not args.archive:
        parser.error("--offline requires --archive")
    with tempfile.TemporaryDirectory(prefix="arv-win32-") as temp:
        work = Path(temp).resolve()
        build(work, args.archive, args.offline)
        for name in ("runner.js", "NOTICE.txt"):
            payload = (work / name).read_bytes()
            print(name, len(payload), hashlib.sha256(payload).hexdigest())
            if args.check:
                if payload != (ASSETS / name).read_bytes():
                    raise SystemExit(f"Stale {name}")
            else:
                (ASSETS / name).write_bytes(payload)


if __name__ == "__main__":
    main()
