// Run with Node and playwright-core (Chromium or Edge). No browser is needed by Gradle.
// The offline HTML is the authoring source. Rasterize only SVGs, keeping the tablet's
// font scaling, native click targets and scroll controls independent of browser density.
const { chromium } = require('playwright-core')
const { createHash } = require('node:crypto')
const { readFileSync, writeFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { pathToFileURL } = require('node:url')

const dir = resolve(__dirname, '../../app/src/main/assets/help')
const html = resolve(dir, 'index.html')

async function exportManual() {
  const browser = await chromium.launch({ channel: process.env.HELP_BROWSER || 'msedge' })
  try {
    const tab = await browser.newPage({ viewport: { width: 960, height: 524 } })
    await tab.goto(pathToFileURL(html).href)
    const manual = await tab.evaluate(() => {
      const data = pages.map(p => ({
        id: p.id, chapter: p.t.owner.title, topic: p.t.id, title: p.t.title,
        heading: p.t.heading, links: p.t.links, action: p.action, gesture: p.gesture,
        diagram: p.diagram, caption: p.caption, steps: p.steps, tip: p.tip,
      }))
      const ids = new Set(data.map(p => p.id))
      const refs = [...data.flatMap(p => p.links), ...quick.flatMap(row => row.slice(1).map(pair => pair[0]))]
      if (ids.size !== data.length || refs.some(id => !ids.has(id))) throw Error('Bad help link')
      if (data.some(p => !art[p.diagram] || p.steps.length !== 3)) throw Error('Incomplete help page')
      return { pages: data, poses, quick }
    })
    const diagrams = [...new Set(manual.pages.map(p => p.diagram))]
    const images = [...diagrams, ...Object.keys(manual.poses).map(k => 'pose-' + k)]
    await tab.addStyleTag({ content: 'body{background:transparent}main{padding:0;margin:0;width:100%}main svg{display:block;width:100%}' })
    for (const name of images) {
      const pose = name.startsWith('pose-')
      const width = pose ? 160 : 640
      await tab.evaluate(({ name, pose, width }) => {
        const target = document.querySelector('main')
        target.style.width = width + 'px'
        target.innerHTML = pose ? icon(name.slice(5)) : picture(name, art[name])
      }, { name, pose, width })
      await tab.locator('main svg').screenshot({ path: resolve(dir, name + '.png'), omitBackground: true })
    }
    manual.sourceHash = createHash('sha256').update(readFileSync(html, 'utf8').replace(/\r\n/g, '\n')).digest('hex')
    writeFileSync(resolve(dir, 'manual.json'), JSON.stringify(manual, null, 2) + '\n')
    console.log(manual.pages.length, 'pages,', images.length, 'diagrams and poses')
  } finally {
    await browser.close()
  }
}
exportManual().catch(e => { console.error(e); process.exitCode = 1 })
