/**
 * Offline interaction test for the exact Android payload and the two bundled publisher archives.
 * Requires Node, Python 3, playwright-core and a Chromium-based browser. See README.md.
 */
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");
const { execFileSync } = require("node:child_process");
const { chromium } = require("playwright-core");

const assets = path.resolve(__dirname, "../../app/src/main/assets/windows");
const evidence = process.env.WIN32_EVIDENCE;
const viewport = { width: 796, height: 516 };
const presets = [
    ["Excalibur-3-XX-10.zip", "Excalibur-3-XX-10/Excal32.exe",
        "101ed3d944d57059797088366d9e8bdda4b85e95e0cdab71955efa68c67d7f90",
        "df24750d7dd5d591652781fe00240eadf6afd17cb8ca8f12bda6efa5d76d527b"],
    ["mpad30LE.zip", "metapad.exe",
        "9eb97d495ffd017472b1d640fb7f1b79625ac10c7b89a90f5c4778908a013683",
        "79c9102c4bb1e082fc1e8572454950bac6b60d90244aefdd967e1eeb09225490"],
];

function digest(bytes) {
    return crypto.createHash("sha256").update(bytes).digest("hex");
}

function verifiedProgram([archive, member, archiveHash, programHash]) {
    const file = path.join(assets, archive);
    assert.equal(digest(fs.readFileSync(file)), archiveHash);
    const exe = execFileSync(process.env.PYTHON || "python", ["-c",
        "import sys, zipfile; sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read(sys.argv[2]))",
        file, member]);
    assert.equal(digest(exe), programHash);
    return { exe, name: path.basename(member) };
}

async function launch(context, program, installation) {
    const page = await context.newPage();
    const origin = "https://" + installation + ".invalid";
    page.on("pageerror", error => console.error(program.name, error.message));
    await page.route("**/*", route => {
        const request = route.request();
        const url = new URL(request.url());
        const headers = { "Cache-Control": "no-store" };
        if (url.origin !== origin || request.method() !== "GET") return route.abort();
        if (url.pathname === "/program.exe") {
            return route.fulfill({ headers, body: program.exe, contentType: "application/octet-stream" });
        }
        if (url.pathname === "/index.html" || url.pathname === "/runner.js") {
            return route.fulfill({ headers, path: path.join(assets, url.pathname) });
        }
        return route.abort();
    });
    await page.goto(origin + "/index.html?name=" + encodeURIComponent(program.name));
    await page.waitForFunction(() => document.title.startsWith("win32/"));
    assert.equal(await page.title(), "win32/ready");
    return page;
}

async function snapshot(page, name) {
    assert.equal(await page.title(), "win32/ready");
    if (evidence) await page.screenshot({ path: path.join(evidence, name + ".png") });
}

async function menu(page, item) {
    await page.getByText("File", { exact: true }).first().click();
    await page.getByText(item, { exact: true }).first().click();
}

async function calculator(context) {
    const page = await launch(context, verifiedProgram(presets[0]), "app-a");
    await page.getByText("Excalibur RPN Calculator", { exact: true }).waitFor();
    for (const key of ["2", "ENTER", "3", "+"]) {
        await page.getByText(key, { exact: true }).first().click({ delay: 45 });
        await page.waitForTimeout(350); // Space clicks far enough apart for the Win32 message pump.
    }
    // The key itself also contains "5". Only the wide stack readout proves the operation ran.
    await page.waitForFunction(() => [...document.querySelectorAll("div")].some(node =>
        node.textContent.trim() === "5" && node.getBoundingClientRect().width > 70));
    await snapshot(page, "calculator");
    await menu(page, "Exit");
    await page.waitForFunction(() => document.title === "win32/closed");
    await page.close();
    console.log("PASS Excalibur 2 ENTER 3 + = 5, guest exit");
}

async function editor(context) {
    const program = verifiedProgram(presets[1]);
    const sample = "Mission 2026";
    const name = "MISSION104.TXT";
    const first = await launch(context, program, "app-b");
    // Resizable Win32 programs should follow the PICO window without resetting the editor.
    await first.waitForFunction(() => document.querySelector("textarea")?.clientWidth > window.innerWidth * .85);
    await first.locator("textarea").first().click();
    await first.keyboard.type(sample, { delay: 45 });
    await first.setViewportSize({ width: 949, height: 620 });
    await first.waitForFunction(() => document.querySelector("textarea")?.clientWidth > 900);
    await first.setViewportSize(viewport);
    await first.waitForFunction(() => document.querySelector("textarea")?.clientWidth < 810);
    assert.equal(await first.locator("textarea").first().inputValue(), sample);
    await menu(first, "Save As...");
    const box = first.locator("input:not([type=radio])").last();
    await box.fill("MISSION104。TXT"); // A common Android IME substitution for period.
    assert.equal(await box.getAttribute("inputmode"), "url");
    await first.keyboard.press("Enter");
    await first.getByText(/MISSION104\.TXT - metapad/i).first().waitFor();
    await snapshot(first, "saved");
    await first.close();

    const second = await launch(context, program, "app-b");
    await menu(second, "Open...");
    await second.getByText(name, { exact: true }).first().dblclick();
    await second.waitForFunction(value => document.querySelector("textarea")?.value === value, sample);
    await snapshot(second, "reopened");
    await second.close();

    const fresh = await launch(context, program, "app-c");
    await menu(fresh, "Open...");
    await fresh.locator("input:not([type=radio])").last().waitFor();
    assert.equal(await fresh.getByText(name, { exact: true }).count(), 0);
    await snapshot(fresh, "fresh-install");
    await fresh.close();
    console.log("PASS Metapad typing, resize, save, new view, reopen, fresh installation origin");
}

(async () => {
    if (evidence) fs.mkdirSync(evidence, { recursive: true });
    const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM });
    try {
        const context = await browser.newContext({ viewport, serviceWorkers: "block" });
        context.setDefaultTimeout(10000);
        await calculator(context);
        await editor(context);
        await context.close();
    } finally {
        await browser.close();
    }
})().catch(error => { console.error(error); process.exitCode = 1; });
